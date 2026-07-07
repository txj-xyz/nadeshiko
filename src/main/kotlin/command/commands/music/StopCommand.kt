package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction

class StopCommand : ISlashCommand {
    override val name = "stop"
    override val description = "Stop playback and clear the queue"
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

        manager.stop()
        response.respond { content = "Stopped playback and cleared the queue." }
    }
}
