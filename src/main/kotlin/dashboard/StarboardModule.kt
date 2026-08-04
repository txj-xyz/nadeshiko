package dashboard

import NadeshikoBot
import dev.kord.common.Color
import dev.kord.common.entity.Snowflake
import dev.kord.core.behavior.channel.createMessage
import dev.kord.core.behavior.edit
import dev.kord.core.behavior.getChannelOfOrNull
import dev.kord.core.entity.Message
import dev.kord.core.entity.ReactionEmoji
import dev.kord.core.entity.channel.TextChannel
import dev.kord.core.event.message.MessageCreateEvent
import dev.kord.core.event.message.ReactionAddEvent
import dev.kord.core.event.message.ReactionRemoveEvent
import dev.kord.core.on
import dev.kord.rest.builder.message.embed
import kotlinx.coroutines.flow.toList
import org.slf4j.LoggerFactory

private val STAR_COLOR = Color(0xFFAC33)

/**
 * Reaction-driven starboard: messages that collect enough of the configured emoji get
 * mirrored into the guild's starboard channel, with the star count kept in sync on the
 * posted copy as reactions come and go. See [StarboardRegistry] for persistence.
 */
class StarboardModule(
    private val nadeshiko: NadeshikoBot,
    private val registry: StarboardRegistry,
) {
    private val logger = LoggerFactory.getLogger(StarboardModule::class.java)

    fun registerListeners() {
        nadeshiko.bot.on<ReactionAddEvent> {
            handleReactionChange(guildId, channelId, messageId, emoji) { getMessage() }
        }
        nadeshiko.bot.on<ReactionRemoveEvent> {
            handleReactionChange(guildId, channelId, messageId, emoji) { getMessage() }
        }
        nadeshiko.bot.on<MessageCreateEvent> { handleAutoStar(this) }
    }

    private suspend fun handleAutoStar(event: MessageCreateEvent) {
        val guildId = event.guildId ?: return
        val config = registry.getConfig(guildId) ?: return
        if (config.locked || !config.autoStar) return
        val channelId = event.message.channelId
        if (channelId == config.channelId || channelId in registry.getIgnoredChannels(guildId)) return
        runCatching { event.message.addReaction(configuredEmoji(config)) }
            .onFailure { logger.debug("Auto-star reaction failed in guild {}: {}", guildId, it.message) }
    }

    private suspend fun handleReactionChange(
        guildId: Snowflake?,
        channelId: Snowflake,
        messageId: Snowflake,
        emoji: ReactionEmoji,
        fetchMessage: suspend () -> Message,
    ) {
        val gid = guildId ?: return
        val config = registry.getConfig(gid) ?: run {
            logger.debug("Ignoring reaction in guild {} — no starboard configured", guildId)
            return
        }
        if (config.locked) {
            logger.debug("Ignoring reaction in guild {} — starboard is locked", gid)
            return
        }
        if (channelId == config.channelId || channelId in registry.getIgnoredChannels(gid)) {
            logger.debug("Ignoring reaction in guild {} — channel {} is the starboard or ignored", gid, channelId)
            return
        }
        if (!emojiMatches(config, emoji)) {
            logger.debug(
                "Ignoring reaction in guild {} — emoji {} doesn't match configured {}/{}",
                gid, emoji, config.emojiUnicode, config.emojiCustomId,
            )
            return
        }

        val guild = runCatching { nadeshiko.bot.getGuildOrNull(gid) }.getOrNull() ?: run {
            logger.warn("Could not resolve guild {} for a starboard reaction", gid)
            return
        }
        val starboardChannel = runCatching { guild.getChannelOfOrNull<TextChannel>(config.channelId) }.getOrNull() ?: run {
            logger.warn("Starboard channel {} in guild {} is missing or not a text channel", config.channelId, gid)
            return
        }
        val message = runCatching { fetchMessage() }.getOrNull() ?: run {
            logger.debug("Could not fetch message {} in guild {} (deleted?)", messageId, gid)
            return
        }

        val authorId = message.author?.id
        val count = message.getReactors(emoji).toList().count { user ->
            user.id != nadeshiko.bot.selfId && (config.allowSelfStar || user.id != authorId)
        }
        logger.debug(
            "Message {} in guild {} has {} qualifying star(s), needs {} (allowSelfStar={})",
            messageId, gid, count, config.starLimit, config.allowSelfStar,
        )
        val content = starboardContent(count, config, channelId)

        val existingEntry = registry.getEntry(messageId)
        if (existingEntry != null) {
            val existingMessage = runCatching { starboardChannel.getMessageOrNull(existingEntry.starboardMessageId) }.getOrNull()
            if (existingMessage != null) {
                // Never un-post once a message has made the starboard — just keep the count current.
                runCatching { existingMessage.edit { this.content = content } }
                return
            }
            // The starboard post (or its channel) is gone — drop the stale mapping and fall
            // through to a fresh repost below, if the message still qualifies.
            registry.removeEntry(messageId)
        }

        if (count < config.starLimit) return

        logger.info("Posting message {} from guild {} to starboard ({} stars)", messageId, gid, count)
        val sourceChannelNsfw = runCatching { guild.getChannelOfOrNull<TextChannel>(channelId)?.isNsfw }.getOrNull() ?: false
        val msgAuthor = message.author
        val posted = runCatching {
            starboardChannel.createMessage {
                this.content = content
                embed {
                    if (msgAuthor != null) {
                        author {
                            name = msgAuthor.username
                            icon = msgAuthor.avatarHash?.let {
                                "https://cdn.discordapp.com/avatars/${msgAuthor.id.value}/$it.png?size=64"
                            }
                        }
                    }
                    description = message.content.ifBlank { null }
                    color = STAR_COLOR
                    timestamp = message.timestamp
                    // allowNsfw only gates the image embed, not the post itself — the message
                    // still reaches the starboard either way.
                    if (!sourceChannelNsfw || config.allowNsfw) {
                        message.attachments.firstOrNull { it.isImage }?.let { image = it.url }
                    }
                    if (config.showJumpLink) {
                        field("Jump to message", false) { "https://discord.com/channels/$gid/$channelId/$messageId" }
                    }
                }
            }
        }.getOrElse {
            logger.error("Failed to post message {} from guild {} to starboard", messageId, gid, it)
            return
        }

        registry.upsertEntry(StarboardEntry(messageId, gid, channelId, posted.id))
    }

    private fun emojiMatches(config: StarboardConfig, emoji: ReactionEmoji): Boolean = when (emoji) {
        is ReactionEmoji.Unicode -> config.emojiCustomId == null && emoji.name == config.emojiUnicode
        is ReactionEmoji.Custom -> config.emojiCustomId == emoji.id
    }

    private fun configuredEmoji(config: StarboardConfig): ReactionEmoji =
        config.emojiCustomId?.let { ReactionEmoji.Custom(it, config.emojiCustomName ?: "star", config.emojiCustomAnimated) }
            ?: ReactionEmoji.Unicode(config.emojiUnicode ?: "⭐")

    private fun starboardContent(count: Int, config: StarboardConfig, sourceChannelId: Snowflake): String {
        val emojiText = config.emojiCustomId?.let { id ->
            "<${if (config.emojiCustomAnimated) "a" else ""}:${config.emojiCustomName ?: "star"}:$id>"
        } ?: (config.emojiUnicode ?: "⭐")
        return "$emojiText **$count** <#$sourceChannelId>"
    }
}
