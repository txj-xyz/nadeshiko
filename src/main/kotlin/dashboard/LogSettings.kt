package dashboard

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
class LogSettings {
    private val disabled: MutableSet<LogCategory> = ConcurrentHashMap.newKeySet()

    fun isEnabled(category: LogCategory): Boolean = category !in disabled

    fun setEnabled(category: LogCategory, enabled: Boolean) {
        if (enabled) disabled.remove(category) else disabled.add(category)
    }

    fun snapshot(): List<Pair<LogCategory, Boolean>> = LogCategory.entries.map { it to isEnabled(it) }
}
