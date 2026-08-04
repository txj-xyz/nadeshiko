package music

import dev.arbjerg.lavalink.protocol.v4.Track
import dev.kord.common.entity.Snowflake
import dev.schlaubi.lavakord.LavaKord
import dev.schlaubi.lavakord.audio.Link
import dev.schlaubi.lavakord.audio.player.Player
import dev.schlaubi.lavakord.audio.player.applyFilters
import dev.schlaubi.lavakord.kord.getLink
import java.util.concurrent.ConcurrentLinkedDeque

class GuildMusicManager(
    val guildId: Snowflake,
    private val lavalink: LavaKord,
    initialVolume: Int = 100,
) {
    private val _queue = ConcurrentLinkedDeque<Track>()

    val link: Link get() = lavalink.getLink(guildId)
    val player: Player get() = link.player

    val queue: List<Track> get() = _queue.toList()
    val currentTrack: Track? get() = player.playingTrack
    val isPaused: Boolean get() = player.paused
    val queueSize: Int get() = _queue.size
    val isIdle: Boolean get() = currentTrack == null && _queue.isEmpty()
    @Volatile
    var volume: Int = initialVolume.coerceIn(1, 200)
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
        val next = _queue.poll() ?: return false
        play(next)
        return true
    }

    suspend fun play(track: Track) {
        player.playTrack(track) { volume = this@GuildMusicManager.volume }
    }

    suspend fun setVolume(newVolume: Int): Int {
        volume = newVolume.coerceIn(1, 200)
        player.applyFilters { volume = this@GuildMusicManager.volume / 100f }
        return volume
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
            player.stopTrack()
            false
        }
    }

    suspend fun stop() {
        clearQueue()
        player.stopTrack()
    }

    suspend fun togglePause(): Boolean {
        val newPaused = !player.paused
        player.pause(newPaused)
        return newPaused
    }
}
