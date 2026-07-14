package command

import NadeshikoBot
import dashboard.BanRegistry
import dashboard.CommandUsageLog
import dashboard.FeatureRegistry
import dashboard.GuildRegistry
import dashboard.UsageEntry
import dev.kord.common.entity.Snowflake
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock
import org.slf4j.LoggerFactory
import util.collectRateLimited

class SlashCommandRegistryImpl(
    private val impl: NadeshikoBot,
    commands: List<ISlashCommand>,
    private val featureRegistry: FeatureRegistry,
    private val guildRegistry: GuildRegistry,
    private val usageLog: CommandUsageLog,
    private val banRegistry: BanRegistry,
) : ISlashCommandProvider, ISlashCommandHandler {
    private val logger = LoggerFactory.getLogger(SlashCommandRegistryImpl::class.java)
    private val commandMap: Map<String, ISlashCommand> = commands.associateBy { it.name }

    override suspend fun registerAllGlobal() {
        commandMap.values.forEach { command ->
            impl.bot.createGlobalChatInputCommand(command.name, command.description) {
                command.register(this)
            }
            logger.debug("Registered global slash command: /${command.name}")
        }
    }

    override suspend fun registerForGuild(guildId: Snowflake) {
        commandMap.values.forEach { command ->
            impl.bot.createGuildChatInputCommand(guildId, command.name, command.description) {
                command.register(this)
            }
            logger.debug("Registered slash command /{} for guild {}", command.name, guildId)
        }
    }

    override suspend fun clearAllGlobal() {
        impl.bot.rest.interaction.createGlobalApplicationCommands(impl.bot.selfId, emptyList())
        logger.debug("Cleared all global slash commands")
    }

    override suspend fun clearForGuild(guildId: Snowflake) {
        impl.bot.rest.interaction.createGuildApplicationCommands(impl.bot.selfId, guildId, emptyList())
        logger.debug("Cleared all slash commands for guild {}", guildId)
    }

    fun commands(): List<ISlashCommand> = commandMap.values.toList()

    override suspend fun handle(interaction: ChatInputCommandInteraction) {
        val command = commandMap[interaction.invokedCommandName] ?: run {
            logger.warn("Received unknown slash command: /${interaction.invokedCommandName}")
            return
        }

        val guildId: Snowflake? = (interaction as? GuildChatInputCommandInteraction)?.guildId

        // User banned from the bot by admin
        if (banRegistry.isBanned(interaction.user.id.toString())) {
            interaction.deferEphemeralResponse().respond { content = "You are banned from using this bot." }
            return
        }

        // Guild disabled by admin
        if (guildId != null && !guildRegistry.isGuildEnabled(guildId)) {
            interaction.deferEphemeralResponse().respond { content = "This bot is currently disabled in this server." }
            return
        }

        // Global music module
        if (command.module == CommandModule.MUSIC && !featureRegistry.musicEnabled) {
            interaction.deferEphemeralResponse().respond { content = "Music commands are currently disabled." }
            return
        }

        // Global command disable
        if (!featureRegistry.isCommandEnabled(command.name)) {
            interaction.deferEphemeralResponse().respond { content = "This command is currently disabled." }
            return
        }

        // Per-guild command disable
        if (guildId != null && !guildRegistry.isCommandEnabledForGuild(command.name, guildId)) {
            interaction.deferEphemeralResponse().respond { content = "This command is currently disabled in this server." }
            return
        }

        val userId = interaction.user.id.toString()
        val userName = runCatching { interaction.user.username }.getOrDefault("unknown")
        val entry = UsageEntry(
            commandName = command.name,
            userId = userId,
            userName = userName,
            guildId = guildId?.toString() ?: "dm",
            timestamp = Clock.System.now(),
            success = true,
        )
        usageLog.record(entry)
        impl.webhookLogger.commandUsage(entry)

        logger.debug("[{}] /{} by {}", guildId, command.name, userName)
        try {
            command.execute(bot = impl, interaction = interaction)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Error executing /{}", command.name, e)
            impl.webhookLogger.commandError(command.name, guildId?.toString() ?: "dm", userName, e)
            throw e
        }
    }
}
