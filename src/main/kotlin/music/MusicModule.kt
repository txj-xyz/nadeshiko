package music

import NadeshikoBot
import config.MusicConfig
import dashboard.MusicSettingsRegistry
import dev.kord.common.entity.Snowflake
import dev.kord.core.event.user.VoiceStateUpdateEvent
import dev.kord.core.on
import dev.schlaubi.lavakord.LavaKord
import dev.schlaubi.lavakord.audio.TrackEndEvent
import dev.schlaubi.lavakord.audio.TrackExceptionEvent
import dev.schlaubi.lavakord.audio.TrackStartEvent
import dev.schlaubi.lavakord.audio.TrackStuckEvent
import dev.schlaubi.lavakord.audio.on
import dev.schlaubi.lavakord.kord.getLink
import dev.schlaubi.lavakord.kord.lavakord
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class MusicModule(
    private val nadeshiko: NadeshikoBot,
    config: MusicConfig,
    private val settingsRegistry: MusicSettingsRegistry,
) {
    private val logger = LoggerFactory.getLogger(MusicModule::class.java)
    private val managers = ConcurrentHashMap<Snowflake, GuildMusicManager>()
    private val disconnectJobs = ConcurrentHashMap<Snowflake, Job>()

    val lavalink: LavaKord = nadeshiko.bot.lavakord {
        plugins {
            install(YoutubePlugin)
        }
        link {
            autoReconnect = true
            autoMigrateOnDisconnect = true
            retry = linear(2.seconds, 60.seconds, 10)
        }
    }

    init {
        lavalink.addNode(config.lavalink.host, config.lavalink.password)
        logger.info("MusicModule initialized, node: {}", config.lavalink.host)
        setupLavalinkEvents()
        setupVoiceStateListener()
    }

    private fun setupLavalinkEvents() {
        lavalink.on<TrackStartEvent>(scope = lavalink) {
            managers[Snowflake(guildId)]?.trackStarted(track)
            nadeshiko.webhookLogger.music(
                title = "▶ Now playing",
                description = track.info.title,
                guildId = guildId.toString(),
            )
        }

        lavalink.on<TrackEndEvent>(scope = lavalink) {
            if (!reason.mayStartNext) return@on
            val manager = managers[Snowflake(guildId)] ?: return@on
            val started = if (reason.name == "FINISHED") {
                manager.handleNaturalTrackEnd(track)
            } else {
                manager.handleFailedTrack()
            }
            if (!started) {
                logger.debug("Queue exhausted in guild {}", guildId)
            }
        }

        lavalink.on<TrackExceptionEvent>(scope = lavalink) {
            logger.error(
                "Track exception in guild {} — '{}': {}",
                guildId, track.info.title, exception.message
            )
            nadeshiko.webhookLogger.music(
                title = "Track error",
                description = "**${track.info.title}**\n```${exception.message ?: "unknown error"}```",
                guildId = guildId.toString(),
                isError = true,
            )
            // Lavalink follows this with a LOAD_FAILED TrackEndEvent, which owns
            // advancing the queue. Advancing here too would skip two tracks.
        }

        lavalink.on<TrackStuckEvent>(scope = lavalink) {
            logger.warn(
                "Track stuck in guild {} after {} threshold, skipping",
                guildId, threshold
            )
            nadeshiko.webhookLogger.music(
                title = "Track stuck",
                description = "**${track.info.title}** made no progress for $threshold, skipping",
                guildId = guildId.toString(),
                isError = true,
            )
            managers[Snowflake(guildId)]?.handleFailedTrack()
        }
    }

    private fun setupVoiceStateListener() {
        nadeshiko.bot.on<VoiceStateUpdateEvent> {
            val guildId = state.guildId

            if (state.userId == nadeshiko.bot.selfId) {
                if (state.channelId == null) {
                    cancelDisconnectTimer(guildId)
                    destroyManager(guildId)
                }
                return@on
            }

            val link = managers[guildId]?.link ?: return@on
            val botChannelId = link.lastChannelId?.let { Snowflake(it) } ?: return@on

            val wasInBotChannel = old?.channelId == botChannelId
            val isInBotChannel = state.channelId == botChannelId
            if (!wasInBotChannel && !isInBotChannel) return@on

            val guild = kord.getGuildOrNull(guildId) ?: return@on
            val usersInChannel = guild.voiceStates
                .filter { it.channelId == botChannelId && it.userId != nadeshiko.bot.selfId }
                .count()

            if (usersInChannel == 0) {
                scheduleDisconnect(guildId)
            } else {
                cancelDisconnectTimer(guildId)
            }
        }
    }

    private fun scheduleDisconnect(guildId: Snowflake) {
        if (disconnectJobs.containsKey(guildId)) return
        val guildSettings = settingsRegistry.getSettings(guildId)
        if (guildSettings.alwaysOn) {
            logger.debug("Skipping auto-disconnect for guild {} — 24/7 mode is on", guildId)
            return
        }
        val timeout = guildSettings.autoDisconnectMinutes.minutes
        logger.info("Scheduling auto-disconnect for guild {} in {} (empty channel)", guildId, timeout)
        disconnectJobs[guildId] = lavalink.launch {
            delay(timeout)
            val manager = managers[guildId] ?: return@launch
            logger.info("Auto-disconnecting from guild {} — channel empty for {}", guildId, timeout)
            manager.stop()
            lavalink.getLink(guildId).disconnectAudio()
            destroyManager(guildId)
        }
    }

    private fun cancelDisconnectTimer(guildId: Snowflake) {
        disconnectJobs.remove(guildId)?.also {
            it.cancel()
            logger.debug("Cancelled auto-disconnect timer for guild {}", guildId)
        }
    }

    /**
     * Called after a dashboard settings change. If 24/7 mode was just turned on,
     * cancel any disconnect timer already counting down for this guild — without
     * this the bot would still drop at the *old* deadline despite the new setting.
     * Turning 24/7 off deliberately doesn't retroactively (re)schedule anything;
     * the next voice-state change re-evaluates the channel normally.
     */
    fun applySettingsChange(guildId: Snowflake) {
        if (settingsRegistry.getSettings(guildId).alwaysOn) {
            cancelDisconnectTimer(guildId)
        }
    }

    fun getOrCreateManager(guildId: Snowflake): GuildMusicManager =
        managers.getOrPut(guildId) {
            GuildMusicManager(guildId, lavalink, settingsRegistry.getSettings(guildId).defaultVolume)
        }

    fun getManager(guildId: Snowflake): GuildMusicManager? = managers[guildId]

    fun getAllSessions(): Map<Snowflake, GuildMusicManager> = managers.toMap()

    fun destroyManager(guildId: Snowflake) {
        cancelDisconnectTimer(guildId)
        managers.remove(guildId)
        logger.debug("Destroyed music manager for guild {}", guildId)
    }

    suspend fun stopForGuild(guildId: Snowflake) {
        try {
            managers[guildId]?.stop()
            lavalink.getLink(guildId).disconnectAudio()
        } catch (e: Exception) {
            logger.error("Error stopping session for guild {} via dashboard", guildId, e)
        }
        disconnectJobs.remove(guildId)?.cancel()
        managers.remove(guildId)
        logger.info("Stopped music session for guild {} via dashboard", guildId)
    }

    suspend fun stopAll() {
        val count = managers.size
        managers.keys.toList().forEach { guildId ->
            try {
                managers[guildId]?.stop()
                lavalink.getLink(guildId).disconnectAudio()
            } catch (e: Exception) {
                logger.error("Error stopping session for guild {} during stopAll", guildId, e)
            }
        }
        disconnectJobs.values.forEach { it.cancel() }
        disconnectJobs.clear()
        managers.clear()
        logger.info("Stopped {} music session(s) via dashboard", count)
    }
}
