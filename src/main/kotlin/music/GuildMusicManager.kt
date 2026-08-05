package music

import dev.arbjerg.lavalink.protocol.v4.Track
import dev.arbjerg.lavalink.protocol.v4.PlayerUpdate
import dev.arbjerg.lavalink.protocol.v4.toOmissible
import dev.kord.common.entity.Snowflake
import dev.schlaubi.lavakord.LavaKord
import dev.schlaubi.lavakord.UnsafeRestApi
import dev.schlaubi.lavakord.audio.Link
import dev.schlaubi.lavakord.audio.player.Player
import dev.schlaubi.lavakord.kord.getLink
import dev.schlaubi.lavakord.rest.updatePlayer
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.time.Clock
import kotlin.time.Instant

class GuildMusicManager(
    val guildId: Snowflake,
    private val lavalink: LavaKord,
    initialVolume: Int = 100,
) {
    private val _queue = ConcurrentLinkedDeque<Track>()
    @Volatile private var trackedCurrentTrack: Track? = null
    @Volatile private var fallbackPositionMs: Long = 0
    @Volatile private var fallbackPositionAt: Instant = Clock.System.now()
    @Volatile private var trackedPaused: Boolean = false

    val link: Link get() = lavalink.getLink(guildId)
    val player: Player get() = link.player

    val queue: List<Track> get() = _queue.toList()
    // Normal playback paths update trackedCurrentTrack immediately. The player
    // fallback recovers metadata when Lavalink preserved a player across a bot
    // reconnect/restart and no new TrackStart event was emitted to this process.
    val currentTrack: Track?
        get() = trackedCurrentTrack ?: runCatching { player.playingTrack }.getOrNull()
    val isPaused: Boolean get() = trackedPaused
    val positionMs: Long
        get() {
            val playerPosition = runCatching { player.position }.getOrDefault(-1L)
            if (playerPosition >= 0) return playerPosition
            val track = currentTrack ?: return 0
            val elapsed = if (trackedPaused) 0 else (Clock.System.now() - fallbackPositionAt).inWholeMilliseconds
            return (fallbackPositionMs + elapsed).coerceIn(0, track.info.length)
        }
    val queueSize: Int get() = _queue.size
    val isIdle: Boolean get() = currentTrack == null && _queue.isEmpty()
    @Volatile
    var volume: Int = initialVolume.coerceIn(1, 200)
        private set
    @Volatile
    var looping: Boolean = false
        private set

    fun enqueue(track: Track) {
        _queue.offer(track)
    }

    fun enqueueAll(tracks: List<Track>) {
        tracks.forEach { _queue.offer(it) }
    }

    fun clearQueue() {
        _queue.clear()
    }

    /**
     * Removes the track at [index] in the queue. Returns the removed track,
     * or null if the index is out of bounds.
     */
    fun removeAt(index: Int): Track? = synchronized(_queue) {
        val list = _queue.toMutableList()
        if (index !in list.indices) return null
        val removed = list.removeAt(index)
        _queue.clear()
        list.forEach { _queue.offer(it) }
        removed
    }

    /**
     * Swaps the track at [index] with its neighbor [delta] positions away (-1 up, +1 down).
     * Returns the moved track, or null if either position is out of bounds.
     */
    fun moveTrack(index: Int, delta: Int): Track? = synchronized(_queue) {
        val list = _queue.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return null
        val moved = list[index]
        list[index] = list[target]
        list[target] = moved
        _queue.clear()
        list.forEach { _queue.offer(it) }
        moved
    }

    suspend fun playNext(): Boolean {
        val next = _queue.poll() ?: run {
            clearTrackedPlayback()
            return false
        }
        play(next)
        return true
    }

    suspend fun play(track: Track) {
        trackStarted(track)
        player.playTrack(track) { volume = this@GuildMusicManager.volume }
    }

    @OptIn(UnsafeRestApi::class)
    suspend fun setVolume(newVolume: Int): Int {
        volume = newVolume.coerceIn(1, 200)
        // Volume is a first-class Lavalink player update. Sending it directly avoids
        // rebuilding the entire filters payload for every slider movement.
        link.node.updatePlayer(
            guildId.value,
            request = PlayerUpdate(volume = volume.toOmissible()),
        )
        return volume
    }

    fun trackStarted(track: Track) {
        trackedCurrentTrack = track
        fallbackPositionMs = track.info.position.coerceAtLeast(0)
        fallbackPositionAt = Clock.System.now()
        trackedPaused = false
    }

    suspend fun handleNaturalTrackEnd(endedTrack: Track): Boolean {
        if (looping && currentTrack?.encoded == endedTrack.encoded) {
            play(endedTrack)
            return true
        }
        clearTrackedPlayback()
        return playNext()
    }

    suspend fun handleFailedTrack(): Boolean {
        clearTrackedPlayback()
        return playNext()
    }

    fun toggleLoop(): Boolean {
        looping = !looping
        return looping
    }

    /**
     * Skips the current track. If the queue has a next track it starts immediately;
     * otherwise the player is stopped.
     */
    suspend fun skip(): Boolean {
        val next = _queue.poll()
        return if (next != null) {
            play(next)
            true
        } else {
            clearTrackedPlayback()
            player.stopTrack()
            false
        }
    }

    suspend fun stop() {
        clearQueue()
        clearTrackedPlayback()
        player.stopTrack()
    }

    suspend fun togglePause(): Boolean {
        val newPaused = !isPaused
        fallbackPositionMs = positionMs
        fallbackPositionAt = Clock.System.now()
        player.pause(newPaused)
        trackedPaused = newPaused
        return newPaused
    }

    private fun clearTrackedPlayback() {
        trackedCurrentTrack = null
        fallbackPositionMs = 0
        fallbackPositionAt = Clock.System.now()
        trackedPaused = false
    }
}
