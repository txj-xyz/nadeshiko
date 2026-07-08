import command.ISlashCommand
import command.SlashCommandRegistryImpl
import command.commands.HelpCommand
import command.commands.PingCommand
import command.commands.music.DisconnectCommand
import command.commands.music.NowPlayingCommand
import command.commands.music.PauseCommand
import command.commands.music.PlayCommand
import command.commands.music.QueueCommand
import command.commands.music.SkipCommand
import command.commands.music.StopCommand
import dashboard.BanRegistry
import dashboard.CommandUsageLog
import dashboard.DashboardServer
import dashboard.FeatureRegistry
import dashboard.GuildRegistry
import dashboard.WebhookLogger
import dev.kord.core.event.interaction.ChatInputCommandInteractionCreateEvent
import dev.kord.core.on
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import music.MusicModule
import org.slf4j.LoggerFactory

suspend fun main() {
    println("starting...")
    NadeshikoBot().start()
}

class NadeshikoBot : NadeshikoBase() {
    private lateinit var registry: SlashCommandRegistryImpl
    var musicModule: MusicModule? = null
    val featureRegistry = FeatureRegistry()
    val guildRegistry = GuildRegistry()
    val usageLog = CommandUsageLog()
    val banRegistry = BanRegistry()
    val webhookLogger = WebhookLogger(featureRegistry)
    val startTime: Instant = Clock.System.now()

    override suspend fun afterConfiguration() {
        if (rawConfig.dashboard.enabled) {
            val dashboard = DashboardServer(this, rawConfig)
            coroutineScope {
                launch { dashboard.start() }
                super.afterConfiguration()
            }
        } else {
            super.afterConfiguration()
        }
    }

    override suspend fun setupHandlers() {
        bot.on<ChatInputCommandInteractionCreateEvent> {
            registry.handle(interaction)
        }
    }

    @Volatile
    private var initialized = false

    override suspend fun afterReady() {
        // ReadyEvent fires on every gateway reconnect — only initialize once.
        // Re-running would create a duplicate MusicModule (orphaning live
        // sessions) and re-register every global command against Discord's
        // rate-limited bucket, delaying interaction responses past the 3s
        // deadline ("Unknown interaction" 404s).
        if (initialized) {
            logger.info("Gateway reconnected — skipping re-initialization")
            return
        }
        initialized = true

        val commands = buildList<ISlashCommand> {
            add(PingCommand())
            add(HelpCommand())
            if (rawConfig.music.enabled) {
                musicModule = MusicModule(this@NadeshikoBot, rawConfig.music)
                add(PlayCommand())
                add(SkipCommand())
                add(StopCommand())
                add(QueueCommand())
                add(PauseCommand())
                add(NowPlayingCommand())
                add(DisconnectCommand())
            }
        }
        featureRegistry.initCommands(commands.map { it.name }.toSet())
        logger.debug("Loaded {} commands (music: {})", commands.size, rawConfig.music.enabled)
        registry = SlashCommandRegistryImpl(this, commands, featureRegistry, guildRegistry, usageLog, banRegistry)
        registry.registerAllGlobal()
    }

    fun getCommands(): List<ISlashCommand> = if (::registry.isInitialized) registry.commands() else emptyList()

    companion object {
        private val logger = LoggerFactory.getLogger(NadeshikoBot::class.java)
    }
}
