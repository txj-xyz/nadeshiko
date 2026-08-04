package command

import NadeshikoBot
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder

enum class CommandModule { GENERAL, FUN, MUSIC }

interface ISlashCommand {
    val name: String
    val description: String
    val module: CommandModule get() = CommandModule.GENERAL

    fun register(builder: ChatInputCreateBuilder) {}

    suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction)
}
