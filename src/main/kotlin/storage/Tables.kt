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

/** Per-guild starboard config — mirrors StarboardRegistry.configs. One row per guild that has created a starboard. */
object StarboardSettingsTable : Table("starboard_settings") {
    val guildId = varchar("guild_id", 32)
    val channelId = varchar("channel_id", 32)
    val starLimit = integer("star_limit").default(3)
    val allowNsfw = bool("allow_nsfw").default(false)
    val showJumpLink = bool("show_jump_link").default(true)
    val allowSelfStar = bool("allow_self_star").default(false)
    val locked = bool("locked").default(false)
    val autoStar = bool("auto_star").default(false)
    // Exactly one of emojiUnicode or (emojiCustomId, emojiCustomName) is set at a time.
    val emojiUnicode = varchar("emoji_unicode", 16).nullable().default("⭐")
    val emojiCustomId = varchar("emoji_custom_id", 32).nullable()
    val emojiCustomName = varchar("emoji_custom_name", 100).nullable()
    val emojiCustomAnimated = bool("emoji_custom_animated").default(false)
    override val primaryKey = PrimaryKey(guildId)
}

/** Channels excluded from starring — mirrors StarboardRegistry.ignoredChannels. */
object StarboardIgnoredChannelsTable : Table("starboard_ignored_channels") {
    val guildId = varchar("guild_id", 32)
    val channelId = varchar("channel_id", 32)
    override val primaryKey = PrimaryKey(guildId, channelId)
}

/** Original message -> starboard post mapping — mirrors StarboardRegistry.entries. */
object StarboardEntriesTable : Table("starboard_entries") {
    val originalMessageId = varchar("original_message_id", 32)
    val guildId = varchar("guild_id", 32)
    val originalChannelId = varchar("original_channel_id", 32)
    val starboardMessageId = varchar("starboard_message_id", 32)
    override val primaryKey = PrimaryKey(originalMessageId)
}

/** Per-guild music behavior — mirrors MusicSettingsRegistry.settings. Rows only exist once customized. */
object MusicSettingsTable : Table("music_settings") {
    val guildId = varchar("guild_id", 32)
    val autoDisconnectMinutes = integer("auto_disconnect_minutes").default(5)
    // 24/7 mode — the bot never auto-disconnects for an empty voice channel.
    val alwaysOn = bool("always_on").default(false)
    val defaultVolume = integer("default_volume").default(100)
    val maxQueueSize = integer("max_queue_size").default(5000)
    val allowPlaylists = bool("allow_playlists").default(true)
    override val primaryKey = PrimaryKey(guildId)
}

/** Per-guild automod behavior — mirrors AutomodRegistry.configs. Rows only exist once customized. */
object AutomodSettingsTable : Table("automod_settings") {
    val guildId = varchar("guild_id", 32)
    val enabled = bool("enabled").default(false)
    val linkFilterEnabled = bool("link_filter_enabled").default(false)
    // 0 disables the check.
    val mentionSpamThreshold = integer("mention_spam_threshold").default(5)
    val capsSpamThreshold = integer("caps_spam_threshold").default(0)
    val action = varchar("action", 20).default("DELETE")
    val timeoutSeconds = integer("timeout_seconds").default(60)
    override val primaryKey = PrimaryKey(guildId)
}

/** Per-guild banned word/phrase list — mirrors AutomodRegistry.bannedWords. */
object AutomodBannedWordsTable : Table("automod_banned_words") {
    val guildId = varchar("guild_id", 32)
    val word = varchar("word", 200)
    override val primaryKey = PrimaryKey(guildId, word)
}

/** Channels exempt from automod — mirrors AutomodRegistry.ignoredChannels. */
object AutomodIgnoredChannelsTable : Table("automod_ignored_channels") {
    val guildId = varchar("guild_id", 32)
    val channelId = varchar("channel_id", 32)
    override val primaryKey = PrimaryKey(guildId, channelId)
}

/** Users exempt from automod — mirrors AutomodRegistry.ignoredUsers. */
object AutomodIgnoredUsersTable : Table("automod_ignored_users") {
    val guildId = varchar("guild_id", 32)
    val userId = varchar("user_id", 32)
    override val primaryKey = PrimaryKey(guildId, userId)
}
