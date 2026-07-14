import config.ConfigProvider
import config.NadeshikoConfig
import dev.kord.core.Kord
import dev.kord.core.event.gateway.ReadyEvent
import dev.kord.core.on
import dev.kord.gateway.DefaultGateway
import dev.kord.gateway.ratelimit.IdentifyRateLimiter
import dev.kord.gateway.retry.LinearRetry
import kotlinx.coroutines.Dispatchers
import org.slf4j.LoggerFactory
import util.guard
import kotlin.time.Duration.Companion.seconds

abstract class NadeshikoBase {
    private val logger = LoggerFactory.getLogger(NadeshikoBase::class.java)
    lateinit var rawConfig: NadeshikoConfig
    lateinit var bot: Kord
    val isKordInitialized: Boolean get() = ::bot.isInitialized

    /**
     * Start the bot
     *
     * `NOTE: This function suspends forever once called.`
     */
    suspend fun start() {
        beforeConfiguration()
        rawConfig = ConfigProvider.load().guard { throw IllegalStateException(it) }
        afterConfiguration()
    }

    /**
     * Before we load the config file we can do something.
     */
    open fun beforeConfiguration() {
        logger.debug("Before config fired")
    }

    /**
     * Directly after the config file is loaded we can do something
     *
     * `NOTE: This function suspends forever once called.`
     */
    open suspend fun afterConfiguration() {
        logger.debug("Nadeshiko has been configured!")
        // Kord's DefaultGateway defaults to LinearRetry(2s, 20s, 10), and that
        // counter is only reset when start() is first called — never on a
        // successful reconnect. Every transient disconnect (e.g. the
        // EOFException OkHttp throws when a network blip silently kills the
        // websocket) permanently consumes one of the 10 tries, so a long-running
        // bot eventually exhausts them and the gateway shuts down for good
        // ("retry limit exceeded, gateway closing") without ever reconnecting
        // again. Use a effectively-unlimited retry budget instead.
        bot = Kord(rawConfig.token) {
            gateways { resources, shards ->
                val identifyRateLimiter = IdentifyRateLimiter(resources.maxConcurrency, Dispatchers.Default)
                shards.map {
                    DefaultGateway {
                        client = resources.httpClient
                        this.identifyRateLimiter = identifyRateLimiter
                        reconnectRetry = LinearRetry(2.seconds, 20.seconds, Int.MAX_VALUE)
                    }
                }
            }
        }
        bot.on<ReadyEvent> { afterReady() }
        setupHandlers()
        bot.login()
    }

    /**
     * This is executed before the bot logs in.
     * Typically used to load commands and handlers related to the bot before we need to login
     */
    open suspend fun setupHandlers() {}

    /**
     * After the bot is ready we print out a message
     */
    open suspend fun afterReady() {

        logger.debug("Nadeshiko started")
    }
}