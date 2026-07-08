package music

import dev.arbjerg.lavalink.protocol.v4.Track
import dev.kord.common.entity.Snowflake
import dev.schlaubi.lavakord.LavaKord
import dev.schlaubi.lavakord.audio.Link
import dev.schlaubi.lavakord.audio.player.Player
import dev.schlaubi.lavakord.kord.getLink
import java.util.concurrent.ConcurrentLinkedDeque

class GuildMusicManager(
    val guildId: Snowflake,
    private val lavalink: LavaKord
) {
    private val _queue = ConcurrentLinkedDeque<Track>()

    val link: Link get() = lavalink.getLink(guildId)
    val player: Player get() = link.player

    val queue: List<Track> get() = _queue.toList()
    val currentTrack: Track? get() = player.playingTrack
    val isPaused: Boolean get() = player.paused
    val queueSize: Int get() = _queue.size
    val isIdle: Boolean get() = currentTrack == null && _queue.isEmpty()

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

    suspend fun playNext(): Boolean {
        val next = _queue.poll() ?: return false
        player.playTrack(next)
        return true
    }

    /**
     * Skips the current track. If the queue has a next track it starts immediately;
     * otherwise the player is stopped.
     */
    suspend fun skip(): Boolean {
        val next = _queue.poll()
        return if (next != null) {
            player.playTrack(next)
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
