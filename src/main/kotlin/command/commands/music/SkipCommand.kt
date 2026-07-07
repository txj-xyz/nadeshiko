package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction

class SkipCommand : ISlashCommand {
    override val name = "skip"
    override val description = "Skip the current track"
    override val module = CommandModule.MUSIC

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val music = bot.musicModule ?: run {
            response.respond { content = "The music module is not enabled." }
            return
        }

        val guildId = (interaction as? GuildChatInputCommandInteraction)?.guildId ?: run {
            response.respond { content = "This command can only be used in a server." }
            return
        }

        val manager = music.getManager(guildId) ?: run {
            response.respond { content = "Nothing is playing." }
            return
        }

        val skipped = manager.currentTrack
        if (skipped == null) {
            response.respond { content = "Nothing is playing right now." }
            return
        }

        val hasNext = manager.skip()
        response.respond {
            content = if (hasNext)
                "Skipped **${skipped.info.title}** — now playing **${manager.currentTrack?.info?.title ?: "..."}**"
            else
                "Skipped **${skipped.info.title}** — queue is now empty."
        }
    }
}
