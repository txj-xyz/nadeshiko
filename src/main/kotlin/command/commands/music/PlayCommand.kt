package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.arbjerg.lavalink.protocol.v4.LoadResult
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string
import dev.schlaubi.lavakord.audio.Link
import dev.schlaubi.lavakord.kord.connectAudio
import dev.schlaubi.lavakord.rest.loadItem

class PlayCommand : ISlashCommand {
    override val name = "play"
    override val description = "Play a track or add it to the queue"
    override val module = CommandModule.MUSIC

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("query", "YouTube URL, Spotify URL, or search query") {
            required = true
        }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val music = bot.musicModule ?: run {
            response.respond { content = "The music module is not enabled." }
            return
        }

        val guildInteraction = interaction as? GuildChatInputCommandInteraction ?: run {
            response.respond { content = "This command can only be used in a server." }
            return
        }
        val guildId = guildInteraction.guildId

        val voiceState = interaction.user.asMember(guildId).getVoiceState()
        val channelId = voiceState.channelId ?: run {
            response.respond { content = "You need to be in a voice channel first." }
            return
        }

        val manager = music.getOrCreateManager(guildId)
        val link = manager.link
        val settings = bot.musicSettingsRegistry.getSettings(guildId)

        if (link.state == Link.State.NOT_CONNECTED || link.state == Link.State.DESTROYED) {
            link.connectAudio(channelId)
        } else if (link.lastChannelId != channelId.value) {
            response.respond { content = "I'm already playing in another voice channel." }
            return
        }

        val query = interaction.command.strings["query"]!!
        val search = if (query.startsWith("http://") || query.startsWith("https://")) query
                     else "ytsearch:$query"

        when (val result = link.loadItem(search)) {
            is LoadResult.TrackLoaded -> {
                val track = result.data
                if (manager.currentTrack == null) {
                    manager.play(track)
                    response.respond { content = "Now playing: **${track.info.title}** by ${track.info.author}" }
                } else {
                    if (manager.queueSize >= settings.maxQueueSize) {
                        response.respond { content = "The queue is full (${settings.maxQueueSize} tracks)." }
                        return
                    }
                    manager.enqueue(track)
                    response.respond { content = "Added to queue: **${track.info.title}** — position #${manager.queueSize}" }
                }
            }

            is LoadResult.PlaylistLoaded -> {
                if (!settings.allowPlaylists) {
                    response.respond { content = "Playlists are disabled in this server's music settings." }
                    return
                }
                val tracks = result.data.tracks
                val available = (settings.maxQueueSize - manager.queueSize).coerceAtLeast(0)
                val accepted = if (manager.currentTrack == null) tracks.take(available + 1) else tracks.take(available)
                val first = accepted.firstOrNull() ?: run {
                    response.respond { content = "The queue is full (${settings.maxQueueSize} tracks)." }
                    return
                }
                if (manager.currentTrack == null) {
                    manager.play(first)
                    manager.enqueueAll(accepted.drop(1))
                } else {
                    manager.enqueueAll(accepted)
                }
                response.respond {
                    content = "Queued playlist **${result.data.info.name}** — ${accepted.size} track(s)"
                }
            }

            is LoadResult.SearchResult -> {
                val track = result.data.tracks.firstOrNull() ?: run {
                    response.respond { content = "No results found for: $query" }
                    return
                }
                if (manager.currentTrack == null) {
                    manager.play(track)
                    response.respond { content = "Now playing: **${track.info.title}** by ${track.info.author}" }
                } else {
                    if (manager.queueSize >= settings.maxQueueSize) {
                        response.respond { content = "The queue is full (${settings.maxQueueSize} tracks)." }
                        return
                    }
                    manager.enqueue(track)
                    response.respond { content = "Added to queue: **${track.info.title}** — position #${manager.queueSize}" }
                }
            }

            is LoadResult.NoMatches -> response.respond { content = "No matches found for: $query" }
            is LoadResult.LoadFailed -> response.respond {
                content = "Failed to load track: ${result.data.message ?: "Unknown error"}"
            }
        }
    }
}
