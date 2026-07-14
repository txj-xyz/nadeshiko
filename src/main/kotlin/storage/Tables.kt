package storage

import org.jetbrains.exposed.v1.core.Table

/**
 * Single-row table for global settings that are typed scalars rather than
 * sets (musicEnabled, logWebhook). Exactly one row (id = 1) exists after
 * [DatabaseFactory.init] runs; application code never inserts a second row.
 */
object BotSettingsTable : Table("bot_settings") {
    val id = integer("id")
    val musicEnabled = bool("music_enabled").default(true)
    val logWebhook = varchar("log_webhook", 512).nullable()
    override val primaryKey = PrimaryKey(id)
}

/** Global command disables — mirrors FeatureRegistry.disabledCommands. */
object DisabledCommandsTable : Table("disabled_commands") {
    val name = varchar("name", 100)
    override val primaryKey = PrimaryKey(name)
}

/** Per-guild bot disables — mirrors GuildRegistry.disabledGuilds. */
object DisabledGuildsTable : Table("disabled_guilds") {
    val guildId = varchar("guild_id", 32)
    override val primaryKey = PrimaryKey(guildId)
}

/** Per-guild-per-command disables — mirrors GuildRegistry.guildCommandDisabled. */
object GuildDisabledCommandsTable : Table("guild_disabled_commands") {
    val guildId = varchar("guild_id", 32)
    val commandName = varchar("command_name", 100)
    override val primaryKey = PrimaryKey(guildId, commandName)
}

/** Bot-wide user bans — mirrors BanRegistry.bannedUsers. */
object BannedUsersTable : Table("banned_users") {
    val userId = varchar("user_id", 32)
    override val primaryKey = PrimaryKey(userId)
}

/** Disabled webhook log categories — mirrors LogSettings.disabled. Stores enum .name(). */
object DisabledLogCategoriesTable : Table("disabled_log_categories") {
    val category = varchar("category", 50)
    override val primaryKey = PrimaryKey(category)
}
