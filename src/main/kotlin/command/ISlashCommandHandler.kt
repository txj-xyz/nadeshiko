package command

import dev.kord.core.entity.interaction.ChatInputCommandInteraction

interface ISlashCommandHandler {
    suspend fun handle(interaction: ChatInputCommandInteraction)
}
