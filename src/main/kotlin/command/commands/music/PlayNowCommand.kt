package command.commands.music

import NadeshikoBot
import command.CommandModule
import command.ISlashCommand
import dev.arbjerg.lavalink.protocol.v4.LoadResult
import dev.kord.core.behavior.interaction.response.respond
import dev.kord.core.entity.interaction.ChatInputCommandInteraction
import dev.kord.core.entity.interaction.GuildChatInputCommandInteraction
import dev.kord.rest.builder.interaction.ChatInputCreateBuilder
import dev.kord.rest.builder.interaction.string
import dev.schlaubi.lavakord.audio.Link
import dev.schlaubi.lavakord.kord.connectAudio
import dev.schlaubi.lavakord.rest.loadItem

class PlayNowCommand : ISlashCommand {
    override val name = "playnow"
    override val description = "Immediately replace the current song"
    override val module = CommandModule.MUSIC

    override fun register(builder: ChatInputCreateBuilder) {
        builder.string("query", "YouTube URL, Spotify URL, or search query") { required = true }
    }

    override suspend fun execute(bot: NadeshikoBot, interaction: ChatInputCommandInteraction) {
        val response = interaction.deferPublicResponse()
        val music = bot.musicModule ?: run {
            response.respond { content = "The music module is not enabled." }
            return
        }
        val guildId = (interaction as? GuildChatInputCommandInteraction)?.guildId ?: run {
            response.respond { content = "This command can only be used in a server." }
            return
        }
        val channelId = interaction.user.asMember(guildId).getVoiceState().channelId ?: run {
            response.respond { content = "You need to be in a voice channel first." }
            return
        }
        val manager = music.getOrCreateManager(guildId)
        val link = manager.link
        if (link.state == Link.State.NOT_CONNECTED || link.state == Link.State.DESTROYED) {
            link.connectAudio(channelId)
        } else if (link.lastChannelId != channelId.value) {
            response.respond { content = "I'm already playing in another voice channel." }
            return
        }

        val query = interaction.command.strings["query"]!!
        val target = if (query.startsWith("http://") || query.startsWith("https://")) query else "ytsearch:$query"
        val track = when (val result = link.loadItem(target)) {
            is LoadResult.TrackLoaded -> result.data
            is LoadResult.PlaylistLoaded -> result.data.tracks.firstOrNull()
            is LoadResult.SearchResult -> result.data.tracks.firstOrNull()
            is LoadResult.NoMatches -> null
            is LoadResult.LoadFailed -> null
        }
        if (track == null) {
            response.respond { content = "No playable track found for: $query" }
            return
        }
        manager.play(track)
        response.respond { content = "Playing now: **${track.info.title}** by ${track.info.author}" }
    }
}
