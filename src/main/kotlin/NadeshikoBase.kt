import config.ConfigProvider
import config.NadeshikoConfig
import dev.kord.core.Kord
import dev.kord.core.event.gateway.ReadyEvent
import dev.kord.core.on
import org.slf4j.LoggerFactory
import util.guard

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
        bot = Kord(rawConfig.token)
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