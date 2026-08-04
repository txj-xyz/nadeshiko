package command.commands

import NadeshikoBot
import command.ISlashCommand
import command.CommandModule
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction

class CoinflipCommand : ISlashCommand {
    override val module = CommandModule.FUN
    override val name = "coinflip"
    override val description = "Flip a coin"

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val result = if (Math.random() < 0.5) "Heads" else "Tails"
        response.respond {
            content = "🪙 **$result**"
        }
    }
}
