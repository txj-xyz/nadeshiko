package dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import storage.DisabledLogCategoriesTable
import java.util.concurrent.ConcurrentHashMap

enum class LogCategory(val displayName: String, val description: String) {
    COMMAND_USAGE("Command Usage", "Every slash command invocation, per server"),
    COMMAND_ERROR("Command Errors", "Unhandled exceptions thrown while executing a command"),
    GUILD_JOIN_LEAVE("Server Join/Leave", "The bot being added to or removed from a server"),
    BOT_STATUS("Bot Status", "Startup and gateway reconnect events"),
    MUSIC("Music Events", "Tracks starting, erroring, or getting stuck"),
    MODERATION("Moderation", "Users being banned or unbanned from the bot"),
    ADMIN_ACTION("Admin Actions", "Dashboard toggles: commands, servers, and webhook changes"),
}

/** Per-category on/off switches for [WebhookLogger], toggled from the dashboard. */
class LogSettings(private val db: Database) {
    private val disabled: MutableSet<LogCategory> = ConcurrentHashMap.newKeySet()

    init {
        transaction(db) {
            DisabledLogCategoriesTable.selectAll().forEach { row ->
                // Defensive: ignore rows whose stored name no longer maps to a
                // LogCategory constant (e.g. after a future rename/removal).
                runCatching { LogCategory.valueOf(row[DisabledLogCategoriesTable.category]) }
                    .getOrNull()?.let(disabled::add)
            }
        }
    }

    fun isEnabled(category: LogCategory): Boolean = category !in disabled

    suspend fun setEnabled(category: LogCategory, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            transaction(db) {
                if (enabled) {
                    DisabledLogCategoriesTable.deleteWhere { DisabledLogCategoriesTable.category eq category.name }
                } else {
                    DisabledLogCategoriesTable.insertIgnore { it[DisabledLogCategoriesTable.category] = category.name }
                }
            }
        }
        if (enabled) disabled.remove(category) else disabled.add(category)
    }

    fun snapshot(): List<Pair<LogCategory, Boolean>> = LogCategory.entries.map { it to isEnabled(it) }
}
