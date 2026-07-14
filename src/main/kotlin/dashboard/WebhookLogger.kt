package dashboard

import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import kotlin.time.Clock

private const val COLOR_GREEN = 0x23A55A
private const val COLOR_RED = 0xF23F42
private const val COLOR_BLURPLE = 0x5865F2
private const val COLOR_YELLOW = 0xF0B232

@Serializable
private data class WebhookEmbedField(
    val name: String,
    val value: String,
    val inline: Boolean = true,
)

@Serializable
private data class WebhookEmbed(
    val title: String,
    val description: String,
    val color: Int,
    val timestamp: String,
    val fields: List<WebhookEmbedField> = emptyList(),
)

@Serializable
private data class WebhookPayload(
    val username: String,
    val embeds: List<WebhookEmbed>,
)

/**
 * Sends bot activity to the single global Discord webhook configured by
 * admins via the dashboard. Each [LogCategory] can be toggled independently —
 * disabled categories are dropped before ever touching the network.
 * Fire-and-forget: failures are logged and never block the caller.
 */
class WebhookLogger(
    private val featureRegistry: FeatureRegistry,
    private val logSettings: LogSettings,
) {
    private val logger = LoggerFactory.getLogger(WebhookLogger::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(Json { encodeDefaults = true }) }
    }

    private fun send(category: LogCategory, embed: WebhookEmbed) {
        if (!logSettings.isEnabled(category)) return
        val url = featureRegistry.logWebhook ?: return
        scope.launch {
            try {
                val response = client.post(url) {
                    contentType(ContentType.Application.Json)
                    setBody(WebhookPayload(username = "Nadeshiko Logs", embeds = listOf(embed)))
                }
                if (!response.status.isSuccess()) {
                    logger.warn(
                        "Global log webhook returned {}: {}",
                        response.status, response.bodyAsText().take(200),
                    )
                }
            } catch (e: Exception) {
                logger.warn("Failed to send global log webhook: {}", e.message)
            }
        }
    }

    fun commandUsage(entry: UsageEntry) {
        send(
            LogCategory.COMMAND_USAGE,
            WebhookEmbed(
                title = "/${entry.commandName}",
                description = "**${entry.userName}** (`${entry.userId}`) used `/${entry.commandName}`",
                color = if (entry.success) COLOR_GREEN else COLOR_RED,
                timestamp = entry.timestamp.toString(),
                fields = listOf(WebhookEmbedField("Server", entry.guildId)),
            ),
        )
    }

    fun commandError(commandName: String, guildId: String, userName: String, error: Throwable) {
        val reason = (error.message ?: error::class.simpleName ?: "Unknown error").take(500)
        send(
            LogCategory.COMMAND_ERROR,
            WebhookEmbed(
                title = "⚠ Error in /$commandName",
                description = "**$userName** triggered an unhandled error:\n```$reason```",
                color = COLOR_RED,
                timestamp = Clock.System.now().toString(),
                fields = listOf(WebhookEmbedField("Server", guildId)),
            ),
        )
    }

    fun guildJoin(guildName: String, guildId: String) {
        send(
            LogCategory.GUILD_JOIN_LEAVE,
            WebhookEmbed(
                title = "➕ Joined a server",
                description = "**$guildName** (`$guildId`)",
                color = COLOR_GREEN,
                timestamp = Clock.System.now().toString(),
            ),
        )
    }

    fun guildLeave(guildName: String, guildId: String) {
        send(
            LogCategory.GUILD_JOIN_LEAVE,
            WebhookEmbed(
                title = "➖ Left a server",
                description = "**$guildName** (`$guildId`)",
                color = COLOR_RED,
                timestamp = Clock.System.now().toString(),
            ),
        )
    }

    fun botStatus(message: String, isUp: Boolean) {
        send(
            LogCategory.BOT_STATUS,
            WebhookEmbed(
                title = if (isUp) "🟢 Bot status" else "🔴 Bot status",
                description = message,
                color = if (isUp) COLOR_GREEN else COLOR_RED,
                timestamp = Clock.System.now().toString(),
            ),
        )
    }

    fun music(title: String, description: String, guildId: String, isError: Boolean = false) {
        send(
            LogCategory.MUSIC,
            WebhookEmbed(
                title = title,
                description = description,
                color = if (isError) COLOR_RED else COLOR_BLURPLE,
                timestamp = Clock.System.now().toString(),
                fields = listOf(WebhookEmbedField("Server", guildId)),
            ),
        )
    }

    fun moderation(description: String) {
        send(
            LogCategory.MODERATION,
            WebhookEmbed(
                title = "🔨 Moderation",
                description = description,
                color = COLOR_YELLOW,
                timestamp = Clock.System.now().toString(),
            ),
        )
    }

    fun adminAction(description: String) {
        send(
            LogCategory.ADMIN_ACTION,
            WebhookEmbed(
                title = "🛠 Admin action",
                description = description,
                color = COLOR_BLURPLE,
                timestamp = Clock.System.now().toString(),
            ),
        )
    }
}
