package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction

class LoopCommand : ISlashCommand {
    override val name = "loop"
    override val description = "Toggle looping for the current song"
    override val module = CommandModule.MUSIC

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val guildId = (interaction as? GuildChatInputCommandInteraction)?.guildId ?: run {
            response.respond { content = "This command can only be used in a server." }
            return
        }
        val manager = bot.musicModule?.getManager(guildId)
        if (manager?.currentTrack == null) {
            response.respond { content = "Nothing is playing right now." }
            return
        }
        val looping = manager.toggleLoop()
        response.respond { content = if (looping) "🔁 Looping the current song." else "Looping is off." }
    }
}
