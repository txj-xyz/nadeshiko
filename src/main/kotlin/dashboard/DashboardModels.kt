package dashboard

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ── Session data ──────────────────────────────────────────────────────────

@Serializable
data class UserSession(
    val discordId: String,
    val username: String,
    val avatar: String?,
    val isAdmin: Boolean,
    val userGuilds: List<DiscordGuildPartial>,
)

@Serializable
data class OAuthStateSession(val state: String)

// ── Discord API wire types ────────────────────────────────────────────────

@Serializable
internal data class DiscordTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String,
    @SerialName("expires_in") val expiresIn: Int,
    @SerialName("refresh_token") val refreshToken: String? = null,
    val scope: String,
)

@Serializable
internal data class DiscordUser(
    val id: String,
    val username: String,
    val avatar: String? = null,
    @SerialName("global_name") val globalName: String? = null,
)

@Serializable
data class DiscordGuildPartial(
    val id: String,
    val name: String,
    val icon: String? = null,
    val owner: Boolean = false,
    val permissions: String = "0",
)

fun DiscordGuildPartial.canManage(): Boolean {
    val bits = permissions.toLongOrNull() ?: 0L
    return owner || (bits and 0x8L != 0L) || (bits and 0x20L != 0L)
}

fun DiscordGuildPartial.iconUrl(): String? =
    icon?.let { "https://cdn.discordapp.com/icons/$id/$it.png?size=64" }

// ── Global stats (WebSocket) ──────────────────────────────────────────────

@Serializable
data class BotStats(
    val uptimeSeconds: Long,
    val guildCount: Int,
    val activeMusicSessions: Int,
    val musicModuleEnabled: Boolean,
    val musicSessions: List<GuildMusicSessionInfo>,
    val commands: List<CommandInfo>,
)

@Serializable
data class GuildMusicSessionInfo(
    val guildId: String,
    val currentTrack: String?,
    val currentTrackArtwork: String?,
    val durationMs: Long,
    val positionMs: Long,
    val queueSize: Int,
    val isPaused: Boolean,
)

@Serializable
data class CommandInfo(
    val name: String,
    val description: String,
    val enabled: Boolean,
    val isMusic: Boolean,
)

// ── REST responses ────────────────────────────────────────────────────────

@Serializable
data class MeResponse(
    val discordId: String,
    val username: String,
    val avatar: String?,
    val isAdmin: Boolean,
)

@Serializable
data class ToggleMusicResponse(val musicEnabled: Boolean)

@Serializable
data class ToggleCommandResponse(val name: String, val enabled: Boolean)

// ── Guild list / detail ───────────────────────────────────────────────────

@Serializable
data class GuildListItem(
    val id: String,
    val name: String,
    val icon: String?,
    val botPresent: Boolean,
    val enabled: Boolean,
    val canManage: Boolean,
    val inviteUrl: String?,
    val hasMusic: Boolean,
)

@Serializable
data class GuildDetailResponse(
    val id: String,
    val name: String,
    val icon: String?,
    val enabled: Boolean,
    val musicSession: GuildMusicSessionInfo?,
    val queue: List<QueueTrackInfo> = emptyList(),
    val commands: List<GuildCommandState>,
    val logs: List<GuildLogEntry>,
)

@Serializable
data class QueueTrackInfo(
    val title: String,
    val author: String?,
    val durationMs: Long,
    val artworkUrl: String?,
)

@Serializable
data class GuildCommandState(
    val name: String,
    val description: String,
    val globallyEnabled: Boolean,
    val guildEnabled: Boolean,
    val isMusic: Boolean,
)

@Serializable
data class GuildLogEntry(
    val commandName: String,
    val userId: String,
    val userName: String,
    val timestamp: Long,
    val success: Boolean,
)

@Serializable
data class GuildToggleResponse(val id: String, val enabled: Boolean)

@Serializable
data class GuildCommandToggleResponse(val name: String, val guildEnabled: Boolean)

@Serializable
data class PauseResponse(val isPaused: Boolean)

@Serializable
data class BanListResponse(val bannedUserIds: List<String>)

@Serializable
data class WebhookUpdateRequest(val url: String? = null)

@Serializable
data class WebhookResponse(val url: String?)

// ── Log categories ────────────────────────────────────────────────────────

@Serializable
data class LogCategoryInfo(
    val name: String,
    val displayName: String,
    val description: String,
    val enabled: Boolean,
)

@Serializable
data class LogCategoryToggleResponse(val name: String, val enabled: Boolean)
