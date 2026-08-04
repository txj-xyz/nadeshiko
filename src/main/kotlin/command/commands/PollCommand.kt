package command.commands

import NadeshikoBot
import command.ISlashCommand
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.ReactionEmoji
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string
import dev.kord.rest.builder.message.embed

private val POLL_EMOJIS = listOf("1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "6️⃣", "7️⃣", "8️⃣", "9️⃣", "🔟")

class PollCommand : ISlashCommand {
    override val name = "poll"
    override val description = "Create a reaction poll with up to 10 choices"

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("question", "What should people vote on?") { required = true }
        builder.string("options", "Choices separated by commas") { required = true }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val question = interaction.command.strings["question"].orEmpty().trim()
        val options = interaction.command.strings["options"]
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        if (question.isEmpty() || options.size !in 2..10 || options.any { it.length > 100 }) {
            response.respond { content = "Use a question and 2-10 comma-separated choices (100 characters each at most)." }
            return
        }

        val sent = response.respond {
            embed {
                title = question
                description = options.mapIndexed { index, option -> "${POLL_EMOJIS[index]}  $option" }.joinToString("\n\n")
                footer { text = "Poll by ${interaction.user.username}" }
            }
        }
        options.indices.forEach { index ->
            runCatching { sent.message.addReaction(ReactionEmoji.Unicode(POLL_EMOJIS[index])) }
        }
    }
}
