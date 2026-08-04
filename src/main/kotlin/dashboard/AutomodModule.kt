package dashboard

import NadeshikoBot
import dev.kord.common.entity.Permission
import dev.kord.core.behavior.channel.createMessage
import dev.kord.core.behavior.edit
import dev.kord.core.event.message.MessageCreateEvent
import dev.kord.core.on
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

private val URL_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

// Below this many letters, caps-ratio checks are too noisy ("OK", "NO" etc. would
// constantly false-positive) to be worth running at all.
private const val MIN_LETTERS_FOR_CAPS_CHECK = 10

private const val WARN_NOTICE_LIFETIME_SECONDS = 8L

/**
 * Per-guild spam/content filter: scans new messages against [AutomodRegistry]'s
 * configured banned words, link filter, and mention-/caps-spam thresholds, then
 * applies the configured action. Members with Administrator or Manage Messages
 * are always exempt, on top of the explicit ignored-channel/-user lists.
 */
class AutomodModule(
    private val nadeshiko: NadeshikoBot,
    private val registry: AutomodRegistry,
) {
    private val logger = LoggerFactory.getLogger(AutomodModule::class.java)

    fun registerListeners() {
        nadeshiko.bot.on<MessageCreateEvent> { handleMessage(this) }
    }

    private suspend fun handleMessage(event: MessageCreateEvent) {
        val guildId = event.guildId ?: return
        if (event.message.author?.isBot != false) return

        val config = registry.getConfig(guildId)
        if (!config.enabled) return

        val channelId = event.message.channelId
        if (channelId in registry.getIgnoredChannels(guildId)) return

        val authorId = event.message.author?.id ?: return
        if (authorId in registry.getIgnoredUsers(guildId)) return

        val member = event.member ?: return
        val perms = runCatching { member.getPermissions() }.getOrNull()
        if (perms != null && (Permission.Administrator in perms || Permission.ManageMessages in perms)) return

        val content = event.message.content
        val mentionCount = event.message.mentionedUserIds.size + event.message.mentionedRoleIds.size
        val violation = detectViolation(content, config, registry.getBannedWords(guildId), mentionCount) ?: return

        logger.info("Automod: {} in guild {} channel {} by {}", violation, guildId, channelId, authorId)
        when (config.action) {
            AutomodAction.DELETE -> runCatching { event.message.delete("Automod: $violation") }
            AutomodAction.WARN -> {
                runCatching {
                    val notice = event.message.channel.createMessage("${member.mention}, automod warning: **$violation**")
                    nadeshiko.bot.launch {
                        delay(WARN_NOTICE_LIFETIME_SECONDS.seconds)
                        runCatching { notice.delete() }
                    }
                }
            }
            AutomodAction.TIMEOUT -> {
                runCatching { event.message.delete("Automod: $violation") }
                runCatching {
                    member.edit {
                        communicationDisabledUntil = Clock.System.now() + config.timeoutSeconds.seconds
                        reason = "Automod: $violation"
                    }
                }
            }
        }
        nadeshiko.usageLog.record(
            UsageEntry(
                commandName = "Automod",
                userId = authorId.toString(),
                userName = member.username,
                guildId = guildId.toString(),
                timestamp = Clock.System.now(),
                success = true,
                source = LogSource.DISCORD,
                detail = "$violation · ${config.action.name.lowercase()}",
            )
        )
        nadeshiko.webhookLogger.moderation(
            "Automod handled a message from <@$authorId> in <#$channelId>: **$violation** (action: ${config.action.name.lowercase()})"
        )
    }

    private fun detectViolation(
        content: String,
        config: AutomodConfig,
        bannedWords: Set<String>,
        mentionCount: Int,
    ): String? {
        if (content.isBlank()) return null
        val lower = content.lowercase()

        for (word in bannedWords) {
            if (word.isNotEmpty() && lower.contains(word)) return "banned word"
        }

        if (config.linkFilterEnabled && URL_REGEX.containsMatchIn(content)) return "link not allowed"

        if (config.mentionSpamThreshold > 0 && mentionCount >= config.mentionSpamThreshold) return "mention spam"

        if (config.capsSpamThreshold > 0) {
            val letters = content.filter { it.isLetter() }
            if (letters.length >= MIN_LETTERS_FOR_CAPS_CHECK) {
                val upperRatio = letters.count { it.isUpperCase() } * 100 / letters.length
                if (upperRatio >= config.capsSpamThreshold) return "excessive caps"
            }
        }

        return null
    }
}
