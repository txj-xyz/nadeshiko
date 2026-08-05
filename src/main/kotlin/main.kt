import command.ISlashCommand
import command.SlashCommandRegistryImpl
import command.commands.CoinflipCommand
import command.commands.ChooseCommand
import command.commands.EightBallCommand
import command.commands.HelpCommand
import command.commands.PingCommand
import command.commands.PollCommand
import command.commands.RockPaperScissorsCommand
import command.commands.RollCommand
import command.commands.TimestampCommand
import command.commands.UptimeCommand
import command.commands.music.*
import dashboard.*
import dev.kord.core.event.guild.GuildCreateEvent
import dev.kord.core.event.guild.GuildDeleteEvent
import dev.kord.core.event.interaction.ChatInputCommandInteractionCreateEvent
import dev.kord.core.on
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import music.MusicModule
import org.jetbrains.exposed.v1.jdbc.Database
import org.slf4j.LoggerFactory
import storage.DatabaseFactory
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

suspend fun main() {
    println("starting...")
    NadeshikoBot().start()
}

class NadeshikoBot : NadeshikoBase() {
    private lateinit var registry: SlashCommandRegistryImpl
    var musicModule: MusicModule? = null
    private lateinit var database: Database

    lateinit var featureRegistry: FeatureRegistry
        private set
    lateinit var guildRegistry: GuildRegistry
        private set
    val usageLog = CommandUsageLog()
    lateinit var banRegistry: BanRegistry
        private set
    lateinit var logSettings: LogSettings
        private set
    lateinit var webhookLogger: WebhookLogger
        private set
    lateinit var starboardRegistry: StarboardRegistry
        private set
    lateinit var musicSettingsRegistry: MusicSettingsRegistry
        private set
    lateinit var automodRegistry: AutomodRegistry
        private set
    private lateinit var starboardModule: StarboardModule
    private lateinit var automodModule: AutomodModule
    val startTime: Instant = Clock.System.now()

    // Discord streams a GUILD_CREATE for every guild the bot is already in right
    // after READY — without this grace window every restart would be logged as
    // the bot "joining" all of its existing servers.
    @Volatile
    private var readyAt: Instant? = null

    override suspend fun afterConfiguration() {
        // The registries need a Database handle, which only exists once
        // rawConfig is loaded — so they're constructed here rather than as
        // eager properties, before Kord logs in or the dashboard starts.
        withContext(Dispatchers.IO) {
            database = DatabaseFactory.init(rawConfig.database.path)
            featureRegistry = FeatureRegistry(database)
            guildRegistry = GuildRegistry(database)
            banRegistry = BanRegistry(database)
            logSettings = LogSettings(database)
            starboardRegistry = StarboardRegistry(database)
            musicSettingsRegistry = MusicSettingsRegistry(database)
            automodRegistry = AutomodRegistry(database)
        }
        webhookLogger = WebhookLogger(featureRegistry, logSettings)
        starboardModule = StarboardModule(this, starboardRegistry)
        automodModule = AutomodModule(this, automodRegistry)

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
        starboardModule.registerListeners()
        automodModule.registerListeners()
        bot.on<ChatInputCommandInteractionCreateEvent> {
            registry.handle(interaction)
        }
        bot.on<GuildCreateEvent> {
            val elapsedSinceReady = readyAt?.let { Clock.System.now() - it }
            if (elapsedSinceReady != null && elapsedSinceReady > 10.seconds) {
                webhookLogger.guildJoin(guild.name, guild.id.toString())
            }
        }
        bot.on<GuildDeleteEvent> {
            // `unavailable = true` means the guild is having an outage, not that the bot left it
            if (!unavailable) {
                webhookLogger.guildLeave(guild?.name ?: "Unknown server", guildId.toString())
            }
        }
    }

    @Volatile
    private var initialized = false

    override suspend fun afterReady() {
        readyAt = Clock.System.now()

        // ReadyEvent fires on every gateway reconnect — only initialize once.
        // Re-running would create a duplicate MusicModule (orphaning live
        // sessions) and re-register every global command against Discord's
        // rate-limited bucket, delaying interaction responses past the 3s
        // deadline ("Unknown interaction" 404s).
        if (initialized) {
            logger.info("Gateway reconnected — skipping re-initialization")
            webhookLogger.botStatus("Gateway reconnected", isUp = true)
            return
        }
        initialized = true
        webhookLogger.botStatus("Bot is online", isUp = true)

        val commands = buildList<ISlashCommand> {
            add(PingCommand())
            add(HelpCommand())
            add(EightBallCommand())
            add(CoinflipCommand())
            add(RollCommand())
            add(RockPaperScissorsCommand())
            add(ChooseCommand())
            add(PollCommand())
            add(TimestampCommand())
            add(UptimeCommand())
            if (rawConfig.music.enabled) {
                musicModule = MusicModule(this@NadeshikoBot, rawConfig.music, musicSettingsRegistry)
                add(PlayCommand())
                add(SkipCommand())
                add(StopCommand())
                add(QueueCommand())
                add(PauseCommand())
                add(NowPlayingCommand())
                add(DisconnectCommand())
                add(PlayNowCommand())
                add(LoopCommand())
                add(VolumeCommand())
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
