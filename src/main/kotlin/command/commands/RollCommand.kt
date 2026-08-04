package command.commands

import NadeshikoBot
import command.ISlashCommand
import command.CommandModule
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string
import kotlin.random.Random

private val DICE_NOTATION = Regex("""^(\d{1,2})d(\d{1,4})$""", RegexOption.IGNORE_CASE)
private const val MAX_DICE = 20

class RollCommand : ISlashCommand {
    override val module = CommandModule.FUN
    override val name = "roll"
    override val description = "Roll some dice (e.g. 2d6, defaults to 1d6)"

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("dice", "Dice notation, e.g. 2d6") { required = false }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val notation = interaction.command.strings["dice"]?.trim()?.ifEmpty { null } ?: "1d6"
        val match = DICE_NOTATION.matchEntire(notation)
        if (match == null) {
            response.respond { content = "Couldn't parse `$notation` — try something like `2d6` or `1d20`." }
            return
        }
        val (countStr, sidesStr) = match.destructured
        val count = countStr.toInt()
        val sides = sidesStr.toInt()
        if (count !in 1..MAX_DICE || sides !in 2..1000) {
            response.respond { content = "Keep it reasonable — 1-$MAX_DICE dice, 2-1000 sides." }
            return
        }

        val rolls = List(count) { Random.nextInt(1, sides + 1) }
        val total = rolls.sum()
        val breakdown = if (count > 1) " (${rolls.joinToString(" + ")})" else ""
        response.respond {
            content = "🎲 **$notation** → **$total**$breakdown"
        }
    }
}
