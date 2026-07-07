package command.commands

import NadeshikoBot
import command.ISlashCommand
import dev.kord.core.behavior.interaction.respondPublic
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction

class PingCommand : ISlashCommand {
    override val name = "ping"
    override val description = "Check if the bot is alive"

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()

        response.respond {
            content = "Pong!"
        }
    }
}
