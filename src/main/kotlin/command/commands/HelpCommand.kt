package command.commands

import NadeshikoBot
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.message.embed

class HelpCommand() : ISlashCommand {
    override val name = "help"
    override val description = "Show all available commands."

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferEphemeralResponse()
        response.respond {
            embed {
                title = "Available Commands"
                bot.getCommands().forEach { command ->
                    field {
                        name = "/${command.name}"
                        value = command.description
                        inline = false
                    }
                }
            }
        }
    }
}
