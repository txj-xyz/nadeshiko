package command.commands

import NadeshikoBot
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string
import kotlin.time.Clock

class TimestampCommand : ISlashCommand {
    override val name = "timestamp"
    override val description = "Create a Discord timestamp that displays in everyone's local time"

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("unix", "Unix timestamp in seconds (defaults to now)") { required = false }
        builder.string("style", "How Discord should display it") {
            required = false
            choice("Date and time", "F")
            choice("Relative", "R")
            choice("Short date", "d")
            choice("Short time", "t")
        }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val raw = interaction.command.strings["unix"]?.trim()
        val epoch = raw?.toLongOrNull() ?: if (raw.isNullOrEmpty()) Clock.System.now().epochSeconds else null
        if (epoch == null || epoch < 0) {
            response.respond { content = "That isn't a valid Unix timestamp in seconds." }
            return
        }
        val style = interaction.command.strings["style"] ?: "F"
        response.respond { content = "`<t:$epoch:$style>` → <t:$epoch:$style>" }
    }
}
