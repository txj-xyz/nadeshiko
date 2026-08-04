package dashboard

import NadeshikoBot
import dev.kord.common.entity.Permission
import dev.kord.common.entity.Snowflake
import dev.kord.core.behavior.getChannelOfOrNull
import dev.kord.core.entity.Guild
import dev.kord.core.entity.channel.TopGuildMessageChannel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import util.collectRateLimited

/**
 * Sends operator-authored announcements into guild text channels via the
 * bot's own presence — distinct from [WebhookLogger], which posts activity
 * logs to a single external webhook.
 */
class BroadcastService(private val bot: NadeshikoBot) {

    // getEffectivePermissions() throws if the bot's member can't be resolved for this
    // guild — treat that as "can't post here" rather than failing the whole request.
    private suspend fun TopGuildMessageChannel.isPostable(): Boolean {
        val perms = runCatching { getEffectivePermissions(bot.bot.selfId) }.getOrNull() ?: return false
        return perms.contains(Permission.ViewChannel) && perms.contains(Permission.SendMessages)
    }

    // Prefers the guild's configured system channel so announcements land
    // somewhere members already expect; falls back to the first postable
    // text channel in display order.
    private suspend fun findAnnouncementChannel(guild: Guild): TopGuildMessageChannel? {
        val system = guild.getSystemChannel()
        if (system != null && system.isPostable()) return system

        return guild.channels
            .filterIsInstance<TopGuildMessageChannel>()
            .toList()
            .sortedBy { it.rawPosition }
            .firstOrNull { it.isPostable() }
    }

    /** Broadcasts [message] to every guild the bot is in, one at a time to stay within Discord's rate limits. */
    suspend fun broadcastToAllGuilds(message: String): List<BroadcastResult> {
        if (!bot.isKordInitialized) return emptyList()
        val results = mutableListOf<BroadcastResult>()
        bot.bot.guilds.collectRateLimited { guild ->
            val outcome = runCatching {
                val channel = findAnnouncementChannel(guild) ?: error("No channel the bot can post in")
                channel.createMessage(message)
            }
            results += BroadcastResult(
                guildId = guild.id.toString(),
                guildName = guild.name,
                success = outcome.isSuccess,
                error = outcome.exceptionOrNull()?.message,
            )
        }
        return results
    }

    /** Lists channels in [guildId] the bot can currently post an announcement in, or null if the guild is unknown. */
    suspend fun listAnnouncementChannels(guildId: Snowflake): List<GuildChannelInfo>? {
        if (!bot.isKordInitialized) return null
        val guild = bot.bot.getGuildOrNull(guildId) ?: return null
        return guild.channels
            .filterIsInstance<TopGuildMessageChannel>()
            .toList()
            .filter { it.isPostable() }
            .sortedBy { it.rawPosition }
            .map { GuildChannelInfo(it.id.toString(), it.name) }
    }

    /** Sends [message] to a specific [channelId] within [guildId]. */
    suspend fun broadcastToChannel(guildId: Snowflake, channelId: Snowflake, message: String): Result<Unit> {
        if (!bot.isKordInitialized) return Result.failure(IllegalStateException("Bot is not connected yet"))
        return runCatching {
            val guild = bot.bot.getGuildOrNull(guildId) ?: error("Guild not found")
            val channel = guild.getChannelOfOrNull<TopGuildMessageChannel>(channelId) ?: error("Channel not found")
            channel.createMessage(message)
        }.map { }
    }
}
