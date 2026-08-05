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
    val volume: Int,
    val looping: Boolean,
)

@Serializable
data class CommandInfo(
    val name: String,
    val description: String,
    val enabled: Boolean,
    val isMusic: Boolean,
    val isFun: Boolean,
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
    val isFun: Boolean,
)

@Serializable
data class GuildLogEntry(
    val commandName: String,
    val userId: String,
    val userName: String,
    val timestamp: Long,
    val success: Boolean,
    val source: String,
    val detail: String? = null,
)

@Serializable
data class GuildToggleResponse(val id: String, val enabled: Boolean)

@Serializable
data class GuildCommandToggleResponse(val name: String, val guildEnabled: Boolean)

@Serializable
data class PauseResponse(val isPaused: Boolean)

@Serializable
data class MusicPlaylistInfo(val name: String, val trackCount: Int)

@Serializable
data class MusicSearchResponse(
    val results: List<QueueTrackInfo>,
    val playlist: MusicPlaylistInfo? = null,
)

@Serializable
data class QueueSongRequest(val query: String, val index: Int, val action: String = "QUEUE")

@Serializable
data class QueueSongResponse(val playing: Boolean, val track: QueueTrackInfo, val queuedCount: Int = 1)

@Serializable
data class GuildVoiceChannelInfo(val id: String, val name: String, val userCount: Int)

@Serializable
data class MusicSettingsResponse(
    val autoDisconnectMinutes: Int,
    val alwaysOn: Boolean,
    val defaultVolume: Int,
    val maxQueueSize: Int,
    val allowPlaylists: Boolean,
)

@Serializable
data class MusicSettingsUpdateRequest(
    val autoDisconnectMinutes: Int? = null,
    val alwaysOn: Boolean? = null,
    val defaultVolume: Int? = null,
    val maxQueueSize: Int? = null,
    val allowPlaylists: Boolean? = null,
)

@Serializable
data class MusicVolumeUpdateRequest(val volume: Int)

@Serializable
data class MusicVolumeResponse(val volume: Int)

@Serializable
data class MusicLoopResponse(val looping: Boolean)

@Serializable
data class ConnectVoiceRequest(val channelId: String)

@Serializable
data class MoveQueueTrackRequest(val direction: String)

@Serializable
data class BanListResponse(val bannedUserIds: List<String>)

@Serializable
data class WebhookUpdateRequest(val url: String? = null)

@Serializable
data class WebhookResponse(val url: String?)

// ── Broadcast (admin only) ────────────────────────────────────────────────

@Serializable
data class BroadcastRequest(val message: String)

@Serializable
data class BroadcastResult(
    val guildId: String,
    val guildName: String,
    val success: Boolean,
    val error: String? = null,
)

@Serializable
data class BroadcastResponse(val results: List<BroadcastResult>)

@Serializable
data class GuildChannelInfo(val id: String, val name: String)

@Serializable
data class GuildBroadcastRequest(val channelId: String, val message: String)

@Serializable
data class GuildBroadcastResponse(val ok: Boolean, val error: String? = null)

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

// ── Starboard ────────────────────────────────────────────────────────────

@Serializable
data class StarboardConfigResponse(
    val channelId: String?,
    val channelName: String?,
    val starLimit: Int,
    val allowNsfw: Boolean,
    val showJumpLink: Boolean,
    val allowSelfStar: Boolean,
    val locked: Boolean,
    val autoStar: Boolean,
    val emojiUnicode: String?,
    val emojiCustomId: String?,
    val emojiCustomName: String?,
    val emojiCustomAnimated: Boolean,
    val ignoredChannelIds: List<String>,
)

@Serializable
data class StarboardCreateRequest(val name: String)

@Serializable
data class StarboardSettingsUpdateRequest(
    val starLimit: Int? = null,
    val allowNsfw: Boolean? = null,
    val showJumpLink: Boolean? = null,
    val allowSelfStar: Boolean? = null,
    val locked: Boolean? = null,
    val autoStar: Boolean? = null,
    val emojiUnicode: String? = null,
    val emojiCustomId: String? = null,
    val emojiCustomName: String? = null,
    val emojiCustomAnimated: Boolean? = null,
    val ignoredChannelIds: List<String>? = null,
)

@Serializable
data class GuildEmojiInfo(val id: String, val name: String, val animated: Boolean, val url: String)

// ── Bot nickname (guild managers) ──────────────────────────────────────────

@Serializable
data class NicknameResponse(val nickname: String?)

@Serializable
data class NicknameUpdateRequest(val nickname: String?)

// ── Automod (guild managers) ───────────────────────────────────────────────

@Serializable
data class AutomodConfigResponse(
    val enabled: Boolean,
    val linkFilterEnabled: Boolean,
    val mentionSpamThreshold: Int,
    val capsSpamThreshold: Int,
    val action: String,
    val timeoutSeconds: Int,
    val bannedWords: List<String>,
    val ignoredChannelIds: List<String>,
    val ignoredUserIds: List<String>,
)

@Serializable
data class AutomodSettingsUpdateRequest(
    val enabled: Boolean? = null,
    val linkFilterEnabled: Boolean? = null,
    val mentionSpamThreshold: Int? = null,
    val capsSpamThreshold: Int? = null,
    val action: String? = null,
    val timeoutSeconds: Int? = null,
)

@Serializable
data class AutomodBannedWordsUpdateRequest(val words: List<String>)

@Serializable
data class AutomodIgnoredChannelsUpdateRequest(val channelIds: List<String>)

@Serializable
data class AutomodIgnoredUsersUpdateRequest(val userIds: List<String>)
