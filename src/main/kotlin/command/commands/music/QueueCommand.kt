package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction
import dev.kord.rest.builder.message.embed

private const val PAGE_SIZE = 10

class QueueCommand : ISlashCommand {
    override val name = "queue"
    override val description = "Show the current playback queue"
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
        if (manager == null || manager.isIdle) {
            response.respond { content = "The queue is empty." }
            return
        }

        val current = manager.currentTrack
        val queued = manager.queue

        response.respond {
            embed {
                title = "Queue"

                if (current != null) {
                    field {
                        name = "Now Playing"
                        value = "**${current.info.title}** by ${current.info.author} `[${current.info.length.formatDuration()}]`"
                        inline = false
                    }
                }

                if (queued.isNotEmpty()) {
                    val preview = queued.take(PAGE_SIZE)
                    field {
                        name = "Up Next"
                        value = preview.mapIndexed { i, t ->
                            "`${i + 1}.` **${t.info.title}** — ${t.info.author} `[${t.info.length.formatDuration()}]`"
                        }.joinToString("\n")
                        inline = false
                    }

                    if (queued.size > PAGE_SIZE) {
                        footer { text = "...and ${queued.size - PAGE_SIZE} more" }
                    }
                } else if (current != null) {
                    field {
                        name = "Up Next"
                        value = "Queue is empty."
                        inline = false
                    }
                }
            }
        }
    }
}

internal fun Long.formatDuration(): String {
    val hours = this / 3_600_000L
    val minutes = (this % 3_600_000L) / 60_000L
    val seconds = (this % 60_000L) / 1_000L
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
    else "%d:%02d".format(minutes, seconds)
}
