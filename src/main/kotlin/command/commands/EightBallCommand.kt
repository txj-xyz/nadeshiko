package command.commands

import NadeshikoBot
import command.ISlashCommand
import command.CommandModule
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string

private val RESPONSES = listOf(
    "It is certain.", "Without a doubt.", "Yes, definitely.", "You may rely on it.",
    "As I see it, yes.", "Most likely.", "Outlook good.", "Signs point to yes.",
    "Reply hazy, try again.", "Ask again later.", "Better not tell you now.",
    "Cannot predict now.", "Concentrate and ask again.", "Don't count on it.",
    "My reply is no.", "My sources say no.", "Outlook not so good.", "Very doubtful.",
)

class EightBallCommand : ISlashCommand {
    override val module = CommandModule.FUN
    override val name = "8ball"
    override val description = "Ask the magic 8-ball a question"

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("question", "What do you want to ask?") { required = true }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val question = interaction.command.strings["question"]!!
        response.respond {
            content = "🎱 **${question}**\n${RESPONSES.random()}"
        }
    }
}
