package dashboard

import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Instant

/** Where an activity-log entry originated — shown as a badge in the dashboard. */
enum class LogSource { DISCORD, WEB }

data class UsageEntry(
    val commandName: String,
    val userId: String,
    val userName: String,
    val guildId: String,
    val timestamp: Instant,
    val success: Boolean,
    val source: LogSource = LogSource.DISCORD,
    // Extra human-readable context a bare command name doesn't carry — e.g. which
    // track was queued, which channel was joined, what a toggle was flipped to.
    val detail: String? = null,
)

class CommandUsageLog(private val maxPerGuild: Int = 200) {
    private val logs = ConcurrentHashMap<String, ArrayDeque<UsageEntry>>()

    fun record(entry: UsageEntry) {
        val deque = logs.getOrPut(entry.guildId) { ArrayDeque() }
        synchronized(deque) {
            deque.addFirst(entry)
            if (deque.size > maxPerGuild) deque.removeLast()
        }
    }

    fun getForGuild(guildId: String, limit: Int = 50): List<UsageEntry> {
        val deque = logs[guildId] ?: return emptyList()
        synchronized(deque) { return deque.take(limit).toList() }
    }
}
