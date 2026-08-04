package command.commands

import NadeshikoBot
import command.ISlashCommand
import command.CommandModule
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string

private val CHOICES = listOf("rock", "paper", "scissors")
private val EMOJI = mapOf("rock" to "🪨", "paper" to "📄", "scissors" to "✂️")

// beats[x] = what x beats
private val BEATS = mapOf("rock" to "scissors", "paper" to "rock", "scissors" to "paper")

class RockPaperScissorsCommand : ISlashCommand {
    override val module = CommandModule.FUN
    override val name = "rps"
    override val description = "Play rock-paper-scissors against the bot"

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("choice", "rock, paper, or scissors") {
            required = true
            CHOICES.forEach { choice(it, it) }
        }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val userChoice = interaction.command.strings["choice"]!!.lowercase()
        if (userChoice !in CHOICES) {
            response.respond { content = "Pick rock, paper, or scissors." }
            return
        }
        val botChoice = CHOICES.random()
        val result = when {
            userChoice == botChoice -> "It's a tie!"
            BEATS[userChoice] == botChoice -> "You win!"
            else -> "I win!"
        }
        response.respond {
            content = "${EMOJI[userChoice]} vs ${EMOJI[botChoice]} — **$result**"
        }
    }
}
