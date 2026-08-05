package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.integer

class VolumeCommand : ISlashCommand {
    override val name = "volume"
    override val description = "Set music volume from 1 to 200 percent"
    override val module = CommandModule.MUSIC

    override fun register(builder: ChatInputCreateBuilder) {
        builder.integer("level", "Volume percentage from 1 to 200") {
            required = true
            minValue = 1
            maxValue = 200
        }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val guildId = (interaction as? GuildChatInputCommandInteraction)?.guildId ?: run {
            response.respond { content = "This command can only be used in a server." }
            return
        }
        val manager = bot.musicModule?.getManager(guildId) ?: run {
            response.respond { content = "There isn't an active music session." }
            return
        }
        val level = interaction.command.integers["level"]?.toInt() ?: 100
        val volume = manager.setVolume(level)
        response.respond { content = "🔊 Volume set to **$volume%**." }
    }
}
