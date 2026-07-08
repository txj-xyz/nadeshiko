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

private const val COLOR_GREEN = 0x23A55A
private const val COLOR_RED = 0xF23F42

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
    val fields: List<WebhookEmbedField>,
)

@Serializable
private data class WebhookPayload(
    val username: String,
    val embeds: List<WebhookEmbed>,
)

/**
 * Sends command-usage log entries to the single global Discord webhook
 * configured by admins via the dashboard. Fire-and-forget: failures are
 * logged and never block command handling.
 */
class WebhookLogger(private val featureRegistry: FeatureRegistry) {
    private val logger = LoggerFactory.getLogger(WebhookLogger::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(Json { encodeDefaults = true }) }
    }

    fun notify(entry: UsageEntry) {
        val url = featureRegistry.logWebhook ?: return
        scope.launch {
            try {
                val response = client.post(url) {
                    contentType(ContentType.Application.Json)
                    setBody(
                        WebhookPayload(
                            username = "Nadeshiko Logs",
                            embeds = listOf(
                                WebhookEmbed(
                                    title = "/${entry.commandName}",
                                    description = "**${entry.userName}** (`${entry.userId}`) used `/${entry.commandName}`",
                                    color = if (entry.success) COLOR_GREEN else COLOR_RED,
                                    timestamp = entry.timestamp.toString(),
                                    fields = listOf(
                                        WebhookEmbedField("Server", entry.guildId),
                                    ),
                                )
                            ),
                        )
                    )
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
}
