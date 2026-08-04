package command.commands

import NadeshikoBot
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import kotlin.time.Clock

class UptimeCommand : ISlashCommand {
    override val name = "uptime"
    override val description = "Show how long the bot has been online"

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        var seconds = (Clock.System.now() - bot.startTime).inWholeSeconds.coerceAtLeast(0)
        val days = seconds / 86_400
        seconds %= 86_400
        val hours = seconds / 3_600
        seconds %= 3_600
        val minutes = seconds / 60
        seconds %= 60
        val parts = buildList {
            if (days > 0) add("${days}d")
            if (hours > 0 || days > 0) add("${hours}h")
            if (minutes > 0 || hours > 0 || days > 0) add("${minutes}m")
            add("${seconds}s")
        }
        response.respond { content = "I've been online for **${parts.joinToString(" ")}**." }
    }
}
