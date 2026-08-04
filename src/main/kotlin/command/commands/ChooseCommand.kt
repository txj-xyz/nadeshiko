package command.commands

import NadeshikoBot
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string

class ChooseCommand : ISlashCommand {
    override val name = "choose"
    override val description = "Randomly choose from a comma-separated list"

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("options", "Choices separated by commas") { required = true }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val options = interaction.command.strings["options"]
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (options.size !in 2..25) {
            response.respond { content = "Give me between 2 and 25 comma-separated choices." }
            return
        }
        response.respond { content = "I choose: **${options.random()}**" }
    }
}
