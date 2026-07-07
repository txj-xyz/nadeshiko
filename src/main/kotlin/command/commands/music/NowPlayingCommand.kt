package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction
import dev.kord.rest.builder.message.embed

class NowPlayingCommand : ISlashCommand {
    override val name = "nowplaying"
    override val description = "Show what's currently playing"
    override val module = CommandModule.MUSIC

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferEphemeralResponse()
        val music = bot.musicModule ?: run {
            response.respond { content = "The music module is not enabled." }
            return
        }

        val guildId = (interaction as? GuildChatInputCommandInteraction)?.guildId ?: run {
            response.respond { content = "This command can only be used in a server." }
            return
        }

        val manager = music.getManager(guildId)
        val track = manager?.currentTrack ?: run {
            response.respond { content = "Nothing is playing right now." }
            return
        }

        val position = manager.player.position
        val length = track.info.length
        val progress = buildProgressBar(position, length)

        response.respond {
            embed {
                title = track.info.title
                url = track.info.uri
                description = "by **${track.info.author}**"
                field {
                    name = if (manager.isPaused) "Paused" else "Progress"
                    value = "`$progress` `${position.formatDuration()} / ${length.formatDuration()}`"
                    inline = false
                }
                if (manager.queueSize > 0) {
                    field {
                        name = "Up next"
                        value = "${manager.queueSize} track(s) in queue"
                        inline = true
                    }
                }
                track.info.artworkUrl?.let { thumbnail { url = it } }
            }
        }
    }

    private fun buildProgressBar(position: Long, length: Long, width: Int = 20): String {
        if (length <= 0) return "▬".repeat(width)
        val filled = ((position.toDouble() / length) * width).toInt().coerceIn(0, width)
        return "▬".repeat(filled) + "🔘" + "▬".repeat(width - filled)
    }
}
