package dashboard

import NadeshikoBot
import command.CommandModule
import config.NadeshikoConfig
import dev.arbjerg.lavalink.protocol.v4.LoadResult
import dev.arbjerg.lavalink.protocol.v4.Track
import dev.kord.common.entity.Snowflake
import dev.kord.core.behavior.createTextChannel
import dev.kord.core.behavior.getChannelOfOrNull
import dev.kord.core.entity.Guild
import dev.kord.core.entity.channel.TextChannel
import dev.kord.core.entity.channel.TopGuildMessageChannel
import dev.kord.core.entity.channel.VoiceChannel
import dev.schlaubi.lavakord.audio.Link
import dev.schlaubi.lavakord.kord.connectAudio
import dev.schlaubi.lavakord.rest.loadItem
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation as ClientContentNegotiation
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.http.content.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.sessions.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlin.time.Clock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.security.SecureRandom
import java.util.Base64

// Discord hard-rejects message content over this length with a 400.
private const val MAX_BROADCAST_LENGTH = 2000

// Number of candidate tracks returned from a dashboard music search.
private const val MAX_SEARCH_RESULTS = 8

// Keep automod payloads bounded so one dashboard request cannot create an
// unreasonably large in-memory/SQLite rule set.
private const val MAX_BANNED_WORDS = 100
private const val MAX_AUTOMOD_IGNORES = 100

class DashboardServer(
    private val bot: NadeshikoBot,
    private val config: NadeshikoConfig,
) {
    private val logger = LoggerFactory.getLogger(DashboardServer::class.java)
    private val json = Json {
        ignoreUnknownKeys = true
        // Discord's legacy (unversioned) API returns some fields as numbers
        // where v10 uses strings — lenient parsing accepts both
        isLenient = true
        // Without this, kotlinx.serialization omits any field whose value equals
        // its declared default (e.g. `queue: List<...> = emptyList()` when the
        // queue is actually empty) — the dashboard frontend then sees the key
        // missing entirely instead of `[]`/false/etc, which crashes any template
        // binding that assumes the field is always present (e.g. `queue.length`).
        encodeDefaults = true
    }
    private val httpClient = HttpClient(io.ktor.client.engine.cio.CIO) {
        install(ClientContentNegotiation) { json(json) }
    }
    private val broadcastService = BroadcastService(bot)

    suspend fun start() {
        logger.debug("Starting dashboard on port {}", config.dashboard.port)
        embeddedServer(CIO, port = config.dashboard.port) {
            install(ContentNegotiation) { json(json) }
            install(WebSockets)
            install(Sessions) {
                cookie<UserSession>("session", SessionStorageMemory()) {
                    cookie.path = "/"
                    cookie.httpOnly = true
                    cookie.maxAgeInSeconds = 604800L
                }
                cookie<OAuthStateSession>("oauth_state", SessionStorageMemory()) {
                    cookie.path = "/"
                    cookie.httpOnly = true
                    cookie.maxAgeInSeconds = 300L
                }
            }
            configureRouting()
        }.start(wait = true)
    }

    // ── Permission helpers ────────────────────────────────────────────────

    private fun UserSession.canManageGuild(guildId: String): Boolean {
        if (isAdmin) return true
        return userGuilds.any { it.id == guildId && it.canManage() }
    }

    private fun buildInviteUrl(guildId: String? = null): String {
        val base = "https://discord.com/api/oauth2/authorize" +
            "?client_id=${config.clientId}" +
            "&permissions=8" +
            "&scope=bot%20applications.commands"
        return if (!guildId.isNullOrEmpty()) "$base&guild_id=$guildId" else base
    }

    // ── Music session helper ──────────────────────────────────────────────

    private fun buildMusicSessionInfo(guildId: Snowflake): GuildMusicSessionInfo? {
        val manager = bot.musicModule?.getAllSessions()?.get(guildId) ?: return null
        val track = manager.currentTrack
        return GuildMusicSessionInfo(
            guildId = guildId.toString(),
            currentTrack = track?.info?.title,
            currentTrackArtwork = track?.info?.artworkUrl,
            durationMs = track?.info?.length ?: 0L,
            positionMs = if (track != null) manager.positionMs else 0L,
            queueSize = manager.queueSize,
            isPaused = manager.isPaused,
            volume = manager.volume,
            looping = manager.looping,
        )
    }

    private fun Track.toQueueTrackInfo() = QueueTrackInfo(
        title = info.title,
        author = info.author,
        durationMs = info.length,
        artworkUrl = info.artworkUrl,
    )

    private fun MusicGuildSettings.toResponse() = MusicSettingsResponse(
        autoDisconnectMinutes = autoDisconnectMinutes,
        alwaysOn = alwaysOn,
        defaultVolume = defaultVolume,
        maxQueueSize = maxQueueSize,
        allowPlaylists = allowPlaylists,
    )

    private fun isTrackUrl(query: String): Boolean =
        query.startsWith("http://") || query.startsWith("https://")

    // Every dashboard action that changes guild state records itself here so the
    // Activity tab shows web-panel actions alongside Discord slash commands instead
    // of only ever showing the latter (which is all CommandUsageLog captured before).
    private fun logWebAction(guildId: String, session: UserSession, action: String, detail: String? = null) {
        bot.usageLog.record(
            UsageEntry(
                commandName = action,
                userId = session.discordId,
                userName = session.username,
                guildId = guildId,
                timestamp = Clock.System.now(),
                success = true,
                source = LogSource.WEB,
                detail = detail,
            )
        )
    }

    private data class TrackSearchResult(
        val tracks: List<Track>,
        val playlistName: String? = null,
    )

    // Plain text is treated as a YouTube search term; a pasted URL (track or playlist)
    // is loaded directly. Playlist identity is retained so the dashboard can clearly
    // distinguish "queue this one track" from "queue the entire playlist".
    private suspend fun searchTracks(link: Link, query: String): TrackSearchResult {
        val target = if (isTrackUrl(query)) query else "ytsearch:$query"
        return when (val result = link.loadItem(target)) {
            is LoadResult.SearchResult -> TrackSearchResult(result.data.tracks)
            is LoadResult.TrackLoaded -> TrackSearchResult(listOf(result.data))
            is LoadResult.PlaylistLoaded -> TrackSearchResult(
                tracks = result.data.tracks,
                playlistName = result.data.info.name,
            )
            is LoadResult.NoMatches -> {
                logger.debug("Dashboard search '{}' — Lavalink reported no matches", query)
                TrackSearchResult(emptyList())
            }
            is LoadResult.LoadFailed -> {
                // Distinct from NoMatches: Lavalink itself errored (source plugin failure,
                // node issue, etc). Logged at warn so a "results are always empty" report is
                // diagnosable from the bot logs instead of looking identical to zero matches.
                logger.warn(
                    "Dashboard search '{}' failed: {}", query,
                    result.data.message ?: "unknown Lavalink error",
                )
                TrackSearchResult(emptyList())
            }
        }
    }

    private fun Application.configureRouting() {
        routing {
            // ── Static assets + SPA fallback ─────────────────────────────
            // Serves Angular build output; unknown paths fall back to
            // index.html so Angular's client-side router handles them.

            staticResources("/", "static") {
                default("index.html")
            }

            // ── Discord OAuth2 ────────────────────────────────────────────

            get("/auth/discord") {
                val state = generateState()
                call.sessions.set(OAuthStateSession(state))
                val url = "https://discord.com/api/oauth2/authorize" +
                    "?client_id=${config.clientId}" +
                    "&redirect_uri=${config.dashboard.redirectUri.encodeURLParameter()}" +
                    "&response_type=code" +
                    "&scope=identify%20guilds" +
                    "&state=$state"
                call.respondRedirect(url)
            }

            get("/auth/callback") {
                val code = call.parameters["code"] ?: run {
                    call.respondText("Missing code", status = HttpStatusCode.BadRequest)
                    return@get
                }
                val state = call.parameters["state"]
                val expectedState = call.sessions.get<OAuthStateSession>()?.state
                call.sessions.clear<OAuthStateSession>()

                if (state == null || state != expectedState) {
                    call.respondText("Invalid OAuth state", status = HttpStatusCode.BadRequest)
                    return@get
                }

                try {
                    val tokenRes = httpClient.submitForm(
                        "https://discord.com/api/oauth2/token",
                        formParameters = parameters {
                            append("client_id", config.clientId)
                            append("client_secret", config.clientSecret)
                            append("grant_type", "authorization_code")
                            append("code", code)
                            append("redirect_uri", config.dashboard.redirectUri)
                        }
                    )
                    if (!tokenRes.status.isSuccess()) {
                        logger.error("Discord token exchange failed: {}", tokenRes.status)
                        call.respondText("Token exchange failed", status = HttpStatusCode.InternalServerError)
                        return@get
                    }
                    val token = tokenRes.body<DiscordTokenResponse>()

                    val userRes = httpClient.get("https://discord.com/api/v10/users/@me") {
                        header(HttpHeaders.Authorization, "Bearer ${token.accessToken}")
                    }
                    val discordUser = userRes.body<DiscordUser>()

                    // Fetch user's guild list (requires guilds scope)
                    val userGuilds: List<DiscordGuildPartial> = runCatching {
                        httpClient.get("https://discord.com/api/v10/users/@me/guilds") {
                            header(HttpHeaders.Authorization, "Bearer ${token.accessToken}")
                        }.body<List<DiscordGuildPartial>>()
                    }.getOrElse { e ->
                        logger.error("Failed to fetch user guilds for {} — sidebar will be empty", discordUser.username, e)
                        emptyList()
                    }

                    // authorizedUserIds controls admin status only — all Discord users can log in
                    val isAdmin = discordUser.id in config.dashboard.authorizedUserIds

                    call.sessions.set(
                        UserSession(
                            discordId = discordUser.id,
                            username = discordUser.username,
                            avatar = discordUser.avatar,
                            isAdmin = isAdmin,
                            userGuilds = userGuilds,
                        )
                    )
                    logger.info(
                        "Dashboard login: {} ({}) admin={} guilds={} manageable={}",
                        discordUser.username, discordUser.id, isAdmin,
                        userGuilds.size, userGuilds.count { it.canManage() },
                    )
                    call.respondRedirect("/")
                } catch (e: Exception) {
                    logger.error("OAuth callback error", e)
                    call.respondText("Authentication failed", status = HttpStatusCode.InternalServerError)
                }
            }

            get("/auth/logout") {
                call.sessions.clear<UserSession>()
                call.respondRedirect("/")
            }

            // ── Public config ─────────────────────────────────────────────

            get("/api/config/invite") {
                call.respond(mapOf("url" to buildInviteUrl()))
            }

            // ── Global API ────────────────────────────────────────────────

            get("/api/me") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                call.respond(MeResponse(session.discordId, session.username, session.avatar, session.isAdmin))
            }

            get("/api/stats") {
                call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                call.respond(buildGlobalStats())
            }

            post("/api/features/music/toggle") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@post }
                val newEnabled = !bot.featureRegistry.musicEnabled
                bot.featureRegistry.setMusicEnabled(newEnabled)
                if (!newEnabled) bot.musicModule?.stopAll()
                logger.info("Music module toggled {} via dashboard", if (newEnabled) "ON" else "OFF")
                bot.webhookLogger.adminAction("Music module toggled **${if (newEnabled) "ON" else "OFF"}**")
                call.respond(ToggleMusicResponse(newEnabled))
            }

            post("/api/features/command/{name}/toggle") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@post }
                val name = call.parameters["name"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                val newEnabled = bot.featureRegistry.toggleCommand(name) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                logger.info("Command /{} toggled {} via dashboard", name, if (newEnabled) "ON" else "OFF")
                bot.webhookLogger.adminAction("Command `/$name` toggled **${if (newEnabled) "ON" else "OFF"}** globally")
                call.respond(ToggleCommandResponse(name, newEnabled))
            }

            // ── Guild list ────────────────────────────────────────────────

            // Personal view for every user (admins included): guilds where the
            // user has manage permissions — bot-present ones are manageable,
            // the rest are invite targets.
            get("/api/guilds") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }

                // Bot guild map is empty until Kord is ready, but invite targets still show
                val botGuildMap = if (bot.isKordInitialized) {
                    runCatching { bot.bot.guilds.toList() }.getOrDefault(emptyList())
                        .associateBy { it.id.toString() }
                } else emptyMap()

                val items = session.userGuilds.filter { it.canManage() }.map { userGuild ->
                    val botGuild = botGuildMap[userGuild.id]
                    if (botGuild != null) {
                        GuildListItem(
                            id = userGuild.id,
                            name = botGuild.name,
                            icon = botGuild.data.icon?.let {
                                "https://cdn.discordapp.com/icons/${botGuild.id.value}/$it.png?size=64"
                            },
                            botPresent = true,
                            enabled = bot.guildRegistry.isGuildEnabled(botGuild.id),
                            canManage = true,
                            inviteUrl = null,
                            hasMusic = bot.musicModule?.getAllSessions()?.containsKey(botGuild.id) == true,
                        )
                    } else {
                        GuildListItem(
                            id = userGuild.id,
                            name = userGuild.name,
                            icon = userGuild.iconUrl(),
                            botPresent = false,
                            enabled = false,
                            canManage = true,
                            inviteUrl = buildInviteUrl(userGuild.id),
                            hasMusic = false,
                        )
                    }
                }

                call.respond(items)
            }

            // Admin view: every guild the bot is in, regardless of the admin's
            // personal membership.
            get("/api/admin/guilds") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@get }

                val items = if (bot.isKordInitialized) {
                    runCatching { bot.bot.guilds.toList() }.getOrDefault(emptyList()).map { guild ->
                        GuildListItem(
                            id = guild.id.toString(),
                            name = guild.name,
                            icon = guild.data.icon?.let {
                                "https://cdn.discordapp.com/icons/${guild.id.value}/$it.png?size=64"
                            },
                            botPresent = true,
                            enabled = bot.guildRegistry.isGuildEnabled(guild.id),
                            canManage = true,
                            inviteUrl = null,
                            hasMusic = bot.musicModule?.getAllSessions()?.containsKey(guild.id) == true,
                        )
                    }
                } else emptyList()

                call.respond(items)
            }

            // ── Guild detail ──────────────────────────────────────────────

            get("/api/guilds/{id}") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@get }

                val snowflake = Snowflake(guildId)
                val guild = bot.bot.getGuildOrNull(snowflake) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }

                val commands = bot.getCommands().map { cmd ->
                    GuildCommandState(
                        name = cmd.name,
                        description = cmd.description,
                        globallyEnabled = bot.featureRegistry.isCommandEnabled(cmd.name),
                        guildEnabled = bot.guildRegistry.isCommandEnabledForGuild(cmd.name, snowflake),
                        isMusic = cmd.module == CommandModule.MUSIC,
                        isFun = cmd.module == CommandModule.FUN,
                    )
                }

                // Guild managers may inspect activity for the guilds they manage.
                val logs = bot.usageLog.getForGuild(guildId).map { e ->
                    GuildLogEntry(
                        commandName = e.commandName,
                        userId = e.userId,
                        userName = e.userName,
                        timestamp = e.timestamp.epochSeconds,
                        success = e.success,
                        source = e.source.name,
                        detail = e.detail,
                    )
                }

                val queue = bot.musicModule?.getManager(snowflake)?.queue?.map { it.toQueueTrackInfo() } ?: emptyList()

                call.respond(
                    GuildDetailResponse(
                        id = guildId,
                        name = guild.name,
                        icon = guild.data.icon?.let {
                            "https://cdn.discordapp.com/icons/${guild.id.value}/$it.png?size=64"
                        },
                        enabled = bot.guildRegistry.isGuildEnabled(snowflake),
                        musicSession = buildMusicSessionInfo(snowflake),
                        queue = queue,
                        commands = commands,
                        logs = logs,
                    )
                )
            }

            // ── Guild enable/disable (admin only) ─────────────────────────

            post("/api/guilds/{id}/toggle") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@post }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                val snowflake = Snowflake(guildId)
                val newEnabled = !bot.guildRegistry.isGuildEnabled(snowflake)
                bot.guildRegistry.setGuildEnabled(snowflake, newEnabled)
                logger.info("Guild {} {} via dashboard", guildId, if (newEnabled) "enabled" else "disabled")
                bot.webhookLogger.adminAction("Server `$guildId` **${if (newEnabled) "enabled" else "disabled"}**")
                logWebAction(guildId, session, "Server toggle", if (newEnabled) "Enabled" else "Disabled")
                call.respond(GuildToggleResponse(guildId, newEnabled))
            }

            // ── Guild music stop ──────────────────────────────────────────

            post("/api/guilds/{id}/music/stop") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val snowflake = Snowflake(guildId)
                bot.musicModule?.stopForGuild(snowflake)
                logger.info("Music stopped for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Stop & Disconnect")
                call.respond(mapOf("ok" to true))
            }

            // ── Guild music pause / skip / queue edit ─────────────────────

            post("/api/guilds/{id}/music/pause") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                if (manager.currentTrack == null) {
                    call.respond(HttpStatusCode.Conflict); return@post
                }
                val paused = manager.togglePause()
                logger.info("Music {} for guild {} via dashboard", if (paused) "paused" else "resumed", guildId)
                logWebAction(guildId, session, if (paused) "Pause" else "Resume")
                call.respond(PauseResponse(paused))
            }

            post("/api/guilds/{id}/music/start") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                if (manager.currentTrack != null || !manager.playNext()) {
                    call.respond(HttpStatusCode.Conflict); return@post
                }
                logger.info("Queued playback started for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Start Queue", manager.currentTrack?.info?.title)
                call.respond(mapOf("ok" to true))
            }

            post("/api/guilds/{id}/music/skip") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                val skipped = manager.currentTrack?.info?.title
                manager.skip()
                logger.info("Track skipped for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Skip Track", skipped)
                call.respond(mapOf("ok" to true))
            }

            post("/api/guilds/{id}/music/queue/clear") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                // Only the upcoming queue is cleared — the currently playing track (if any)
                // keeps playing, matching what "clear queue" means everywhere else in the UI.
                val clearedCount = manager.queueSize
                manager.clearQueue()
                logger.info("Queue cleared for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Clear Queue", "$clearedCount track${if (clearedCount == 1) "" else "s"}")
                call.respond(mapOf("ok" to true))
            }

            delete("/api/guilds/{id}/music/queue/{index}") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@delete
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@delete }
                val index = call.parameters["index"]?.toIntOrNull() ?: run {
                    call.respond(HttpStatusCode.BadRequest); return@delete
                }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@delete }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@delete
                }
                val removed = manager.removeAt(index) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@delete
                }
                logger.info("Removed '{}' from queue at {} for guild {} via dashboard", removed.info.title, index, guildId)
                logWebAction(guildId, session, "Remove From Queue", removed.info.title)
                call.respond(mapOf("ok" to true))
            }

            post("/api/guilds/{id}/music/queue/{index}/move") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                val index = call.parameters["index"]?.toIntOrNull() ?: run {
                    call.respond(HttpStatusCode.BadRequest); return@post
                }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                val body = call.receive<MoveQueueTrackRequest>()
                val delta = if (body.direction == "up") -1 else 1
                val moved = manager.moveTrack(index, delta) ?: run {
                    call.respond(HttpStatusCode.BadRequest); return@post
                }
                logger.info("Moved '{}' {} in queue for guild {} via dashboard", moved.info.title, body.direction, guildId)
                logWebAction(guildId, session, "Reorder Queue", "Moved '${moved.info.title}' ${body.direction}")
                call.respond(mapOf("ok" to true))
            }

            // ── Guild music voice connect (guild managers) ─────────────────

            get("/api/guilds/{id}/music/voice-channels") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@get }
                val guild = bot.bot.getGuildOrNull(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }
                call.respond(listGuildVoiceChannels(guild))
            }

            post("/api/guilds/{id}/music/connect") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@post }
                val music = bot.musicModule ?: run { call.respond(HttpStatusCode.ServiceUnavailable); return@post }
                val snowflake = Snowflake(guildId)
                val guild = bot.bot.getGuildOrNull(snowflake) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                val body = call.receive<ConnectVoiceRequest>()
                val channelId = Snowflake(body.channelId)
                val voiceChannel = guild.getChannelOfOrNull<VoiceChannel>(channelId) ?: run {
                    call.respond(HttpStatusCode.BadRequest); return@post
                }

                val existedBefore = music.getManager(snowflake) != null
                val manager = music.getOrCreateManager(snowflake)
                val connected = runCatching {
                    if (manager.link.state == Link.State.NOT_CONNECTED || manager.link.state == Link.State.DESTROYED) {
                        manager.link.connectAudio(channelId)
                    }
                }
                if (connected.isFailure) {
                    logger.error("Failed to connect to voice channel {} in guild {}", channelId, guildId, connected.exceptionOrNull())
                    // Only tear down the manager if we just created it — a retry on an existing
                    // session shouldn't wipe out an established queue.
                    if (!existedBefore) music.destroyManager(snowflake)
                    call.respond(HttpStatusCode.InternalServerError); return@post
                }
                logger.info("Connected to voice channel {} in guild {} via dashboard", channelId, guildId)
                logWebAction(guildId, session, "Connect To Voice", "#${voiceChannel.name}")
                call.respond(mapOf("ok" to true))
            }

            // ── Guild music settings: auto-disconnect timeout, 24/7 mode ───

            get("/api/guilds/{id}/music/settings") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                val settings = bot.musicSettingsRegistry.getSettings(Snowflake(guildId))
                call.respond(settings.toResponse())
            }

            put("/api/guilds/{id}/music/settings") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                val body = call.receive<MusicSettingsUpdateRequest>()
                if (body.autoDisconnectMinutes != null && body.autoDisconnectMinutes !in 1..60) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                if (body.defaultVolume != null && body.defaultVolume !in 1..200) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                if (body.maxQueueSize != null && body.maxQueueSize !in 10..5000) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                val snowflake = Snowflake(guildId)
                val updated = bot.musicSettingsRegistry.updateSettings(
                    snowflake,
                    body.autoDisconnectMinutes,
                    body.alwaysOn,
                    body.defaultVolume,
                    body.maxQueueSize,
                    body.allowPlaylists,
                )
                bot.musicModule?.applySettingsChange(snowflake)
                if (body.defaultVolume != null) {
                    bot.musicModule?.getManager(snowflake)?.setVolume(updated.defaultVolume)
                }
                logger.info(
                    "Music settings updated for guild {} via dashboard: autoDisconnectMinutes={} alwaysOn={} defaultVolume={} maxQueueSize={} allowPlaylists={}",
                    guildId, updated.autoDisconnectMinutes, updated.alwaysOn, updated.defaultVolume,
                    updated.maxQueueSize, updated.allowPlaylists,
                )
                logWebAction(
                    guildId, session, "Update Music Settings",
                    "Disconnect: ${updated.autoDisconnectMinutes}min · Volume: ${updated.defaultVolume}% · Queue: ${updated.maxQueueSize}",
                )
                call.respond(updated.toResponse())
            }

            put("/api/guilds/{id}/music/volume") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                val body = call.receive<MusicVolumeUpdateRequest>()
                if (body.volume !in 1..200) { call.respond(HttpStatusCode.BadRequest); return@put }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@put
                }
                val volume = manager.setVolume(body.volume)
                logWebAction(guildId, session, "Set Music Volume", "$volume%")
                call.respond(MusicVolumeResponse(volume))
            }

            post("/api/guilds/{id}/music/loop") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                if (manager.currentTrack == null) { call.respond(HttpStatusCode.Conflict); return@post }
                val looping = manager.toggleLoop()
                logWebAction(guildId, session, "Loop Current Track", if (looping) "On" else "Off")
                call.respond(MusicLoopResponse(looping))
            }

            // ── Guild music search / queue-by-search (guild managers) ─────

            get("/api/guilds/{id}/music/search") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                val query = call.request.queryParameters["q"]?.trim()
                if (query.isNullOrEmpty()) { call.respond(HttpStatusCode.BadRequest); return@get }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }
                val search = searchTracks(manager.link, query)
                val results = search.tracks.take(MAX_SEARCH_RESULTS).map { it.toQueueTrackInfo() }
                val playlist = search.playlistName?.let { MusicPlaylistInfo(it, search.tracks.size) }
                call.respond(MusicSearchResponse(results, playlist))
            }

            post("/api/guilds/{id}/music/queue") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val manager = bot.musicModule?.getManager(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                val body = call.receive<QueueSongRequest>()
                if (body.query.isBlank()) { call.respond(HttpStatusCode.BadRequest); return@post }
                val action = body.action.uppercase()
                if (action != "QUEUE" && action != "PLAY_NOW" && action != "QUEUE_PLAYLIST") {
                    call.respond(HttpStatusCode.BadRequest); return@post
                }
                val settings = bot.musicSettingsRegistry.getSettings(Snowflake(guildId))
                val search = searchTracks(manager.link, body.query)

                if (action == "QUEUE_PLAYLIST") {
                    val playlistName = search.playlistName ?: run {
                        call.respond(HttpStatusCode.BadRequest); return@post
                    }
                    if (!settings.allowPlaylists) {
                        call.respond(HttpStatusCode.Conflict); return@post
                    }
                    val available = (settings.maxQueueSize - manager.queueSize).coerceAtLeast(0)
                    val accepted = search.tracks.take(available)
                    if (accepted.isEmpty()) {
                        call.respond(HttpStatusCode.Conflict); return@post
                    }
                    manager.enqueueAll(accepted)
                    logger.info(
                        "Playlist '{}' queued for guild {} via dashboard ({} of {} tracks)",
                        playlistName, guildId, accepted.size, search.tracks.size,
                    )
                    logWebAction(
                        guildId,
                        session,
                        "Queue Playlist",
                        "$playlistName (${accepted.size} of ${search.tracks.size} tracks)",
                    )
                    call.respond(
                        QueueSongResponse(
                            playing = false,
                            track = accepted.first().toQueueTrackInfo(),
                            queuedCount = accepted.size,
                        )
                    )
                    return@post
                }

                val track = search.tracks.getOrNull(body.index) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                if (action == "QUEUE" && manager.queueSize >= settings.maxQueueSize) {
                    call.respond(HttpStatusCode.Conflict); return@post
                }
                val playing = action == "PLAY_NOW"
                if (playing) manager.play(track) else manager.enqueue(track)
                logger.info(
                    "Track '{}' {} for guild {} via dashboard search",
                    track.info.title, if (playing) "started playing" else "queued", guildId,
                )
                logWebAction(guildId, session, if (playing) "Play Track Now" else "Queue Track", track.info.title)
                call.respond(QueueSongResponse(playing = playing, track = track.toQueueTrackInfo()))
            }

            // ── Global log webhook (admin only) ───────────────────────────

            get("/api/admin/webhook") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@get }
                call.respond(WebhookResponse(bot.featureRegistry.logWebhook))
            }

            put("/api/admin/webhook") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@put }
                val body = call.receive<WebhookUpdateRequest>()
                bot.featureRegistry.setLogWebhook(body.url)
                logger.info("Global log webhook {} via dashboard", if (body.url.isNullOrBlank()) "cleared" else "updated")
                call.respond(WebhookResponse(bot.featureRegistry.logWebhook))
            }

            // ── Log category toggles (admin only) ─────────────────────────

            get("/api/admin/logs/settings") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@get }
                call.respond(
                    bot.logSettings.snapshot().map { (category, enabled) ->
                        LogCategoryInfo(category.name, category.displayName, category.description, enabled)
                    }
                )
            }

            post("/api/admin/logs/{category}/toggle") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@post }
                val categoryName = call.parameters["category"] ?: run {
                    call.respond(HttpStatusCode.BadRequest); return@post
                }
                val category = runCatching { LogCategory.valueOf(categoryName) }.getOrNull() ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                val newEnabled = !bot.logSettings.isEnabled(category)
                bot.logSettings.setEnabled(category, newEnabled)
                logger.info("Log category {} toggled {} via dashboard", category, if (newEnabled) "ON" else "OFF")
                call.respond(LogCategoryToggleResponse(category.name, newEnabled))
            }

            // ── User bans (admin only) ────────────────────────────────────

            get("/api/admin/bans") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@get }
                call.respond(BanListResponse(bot.banRegistry.getAll()))
            }

            put("/api/admin/bans/{userId}") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@put }
                val userId = call.parameters["userId"]?.trim() ?: run {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                if (userId.isEmpty() || userId.toULongOrNull() == null) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                bot.banRegistry.ban(userId)
                logger.info("User {} banned from bot via dashboard", userId)
                bot.webhookLogger.moderation("User `$userId` was **banned** from the bot")
                call.respond(BanListResponse(bot.banRegistry.getAll()))
            }

            delete("/api/admin/bans/{userId}") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@delete
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@delete }
                val userId = call.parameters["userId"] ?: run {
                    call.respond(HttpStatusCode.BadRequest); return@delete
                }
                bot.banRegistry.unban(userId)
                logger.info("User {} unbanned from bot via dashboard", userId)
                bot.webhookLogger.moderation("User `$userId` was **unbanned** from the bot")
                call.respond(BanListResponse(bot.banRegistry.getAll()))
            }

            // ── Broadcast (admin only) ─────────────────────────────────────

            post("/api/admin/broadcast") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@post }
                val body = call.receive<BroadcastRequest>()
                if (body.message.isBlank() || body.message.length > MAX_BROADCAST_LENGTH) {
                    call.respond(HttpStatusCode.BadRequest); return@post
                }

                val results = broadcastService.broadcastToAllGuilds(body.message)
                val successCount = results.count { it.success }
                logger.info("Broadcast sent to {}/{} guilds via dashboard", successCount, results.size)
                bot.webhookLogger.adminAction(
                    "Broadcast sent to **$successCount/${results.size}** servers"
                )
                call.respond(BroadcastResponse(results))
            }

            get("/api/admin/guilds/{id}/channels") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@get }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }

                val channels = broadcastService.listAnnouncementChannels(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }
                call.respond(channels)
            }

            post("/api/admin/guilds/{id}/broadcast") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                if (!session.isAdmin) { call.respond(HttpStatusCode.Forbidden); return@post }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                val body = call.receive<GuildBroadcastRequest>()
                if (body.message.isBlank() || body.message.length > MAX_BROADCAST_LENGTH) {
                    call.respond(HttpStatusCode.BadRequest); return@post
                }

                val result = broadcastService.broadcastToChannel(
                    Snowflake(guildId), Snowflake(body.channelId), body.message,
                )
                result.fold(
                    onSuccess = {
                        logger.info("Broadcast sent to channel {} in guild {} via dashboard", body.channelId, guildId)
                        bot.webhookLogger.adminAction("Broadcast sent to <#${body.channelId}> in server `$guildId`")
                        call.respond(GuildBroadcastResponse(ok = true))
                    },
                    onFailure = { e ->
                        call.respond(HttpStatusCode.BadRequest, GuildBroadcastResponse(ok = false, error = e.message))
                    },
                )
            }

            // ── Per-guild command toggle ───────────────────────────────────

            post("/api/guilds/{id}/commands/{name}/toggle") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                val name = call.parameters["name"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                val snowflake = Snowflake(guildId)
                val newEnabled = bot.guildRegistry.toggleCommandForGuild(name, snowflake)
                logger.info("Command /{} toggled {} for guild {} via dashboard", name, if (newEnabled) "ON" else "OFF", guildId)
                bot.webhookLogger.adminAction(
                    "Command `/$name` toggled **${if (newEnabled) "ON" else "OFF"}** for server `$guildId`"
                )
                logWebAction(guildId, session, "Toggle Command", "/$name ${if (newEnabled) "ON" else "OFF"}")
                call.respond(GuildCommandToggleResponse(name, newEnabled))
            }

            // ── Starboard (guild managers) ─────────────────────────────────

            get("/api/guilds/{id}/starboard") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@get }
                val snowflake = Snowflake(guildId)
                val guild = bot.bot.getGuildOrNull(snowflake) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }

                val config = bot.starboardRegistry.getConfig(snowflake)
                if (config == null) {
                    call.respond(emptyStarboardResponse())
                } else {
                    call.respond(buildStarboardResponse(guild, config))
                }
            }

            post("/api/guilds/{id}/starboard") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@post
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@post }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@post }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@post }
                val snowflake = Snowflake(guildId)
                val guild = bot.bot.getGuildOrNull(snowflake) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@post
                }
                val body = call.receive<StarboardCreateRequest>()

                // Reuse the existing channel if the guild still has it — only create fresh if
                // it's missing (never created, or was deleted since).
                val existing = bot.starboardRegistry.getConfig(snowflake)
                val existingChannel = existing?.let { guild.getChannelOfOrNull<TextChannel>(it.channelId) }
                val config = if (existingChannel != null) {
                    existing
                } else {
                    val sanitized = sanitizeChannelName(body.name)
                    if (sanitized.isBlank()) { call.respond(HttpStatusCode.BadRequest); return@post }
                    val channel = runCatching { guild.createTextChannel(sanitized) }.getOrElse {
                        logger.error("Failed to create starboard channel for guild {}", guildId, it)
                        call.respond(HttpStatusCode.InternalServerError); return@post
                    }
                    logger.info("Starboard channel #{} created for guild {} via dashboard", channel.name, guildId)
                    bot.webhookLogger.adminAction("Starboard channel <#${channel.id}> created for server `$guildId`")
                    logWebAction(guildId, session, "Create Starboard", "#${channel.name}")
                    bot.starboardRegistry.createOrReuseChannel(snowflake, channel.id)
                }
                call.respond(buildStarboardResponse(guild, config))
            }

            put("/api/guilds/{id}/starboard/settings") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@put }
                val snowflake = Snowflake(guildId)
                val guild = bot.bot.getGuildOrNull(snowflake) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@put
                }
                val body = call.receive<StarboardSettingsUpdateRequest>()
                if (body.starLimit != null && body.starLimit !in 1..25) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                var config = bot.starboardRegistry.getConfig(snowflake) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@put
                }

                if (body.starLimit != null || body.allowNsfw != null || body.showJumpLink != null ||
                    body.allowSelfStar != null || body.locked != null || body.autoStar != null
                ) {
                    config = bot.starboardRegistry.updateSettings(
                        snowflake,
                        StarboardSettingsPatch(
                            starLimit = body.starLimit,
                            allowNsfw = body.allowNsfw,
                            showJumpLink = body.showJumpLink,
                            allowSelfStar = body.allowSelfStar,
                            locked = body.locked,
                            autoStar = body.autoStar,
                        ),
                    ) ?: config
                }
                if (body.emojiUnicode != null || body.emojiCustomId != null) {
                    config = bot.starboardRegistry.updateEmoji(
                        snowflake,
                        unicode = body.emojiUnicode,
                        customId = body.emojiCustomId?.let { Snowflake(it) },
                        customName = body.emojiCustomName,
                        customAnimated = body.emojiCustomAnimated ?: false,
                    ) ?: config
                }
                if (body.ignoredChannelIds != null) {
                    bot.starboardRegistry.setIgnoredChannels(snowflake, body.ignoredChannelIds.map { Snowflake(it) }.toSet())
                }

                logger.info("Starboard settings updated for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Update Starboard Settings")
                call.respond(buildStarboardResponse(guild, config))
            }

            get("/api/guilds/{id}/channels") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@get }
                val guild = bot.bot.getGuildOrNull(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }
                call.respond(listGuildTextChannels(guild))
            }

            get("/api/guilds/{id}/emojis") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@get }
                val guild = bot.bot.getGuildOrNull(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }
                val emojis = guild.emojis.toList().map {
                    GuildEmojiInfo(
                        id = it.id.toString(),
                        name = it.name ?: "emoji",
                        animated = it.isAnimated,
                        url = "https://cdn.discordapp.com/emojis/${it.id.value}.${if (it.isAnimated) "gif" else "png"}",
                    )
                }
                call.respond(emojis)
            }

            // ── Bot nickname (guild managers) ──────────────────────────────

            get("/api/guilds/{id}/nickname") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@get }
                val guild = bot.bot.getGuildOrNull(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@get
                }
                val member = guild.getMemberOrNull(bot.bot.selfId)
                call.respond(NicknameResponse(member?.nickname))
            }

            put("/api/guilds/{id}/nickname") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                if (!bot.isKordInitialized) { call.respond(HttpStatusCode.ServiceUnavailable); return@put }
                val guild = bot.bot.getGuildOrNull(Snowflake(guildId)) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@put
                }
                val body = call.receive<NicknameUpdateRequest>()
                val trimmed = body.nickname?.trim()?.ifEmpty { null }
                if (trimmed != null && trimmed.length > 32) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                runCatching {
                    guild.editSelfNickname(trimmed, reason = "Changed via dashboard by ${session.username}")
                }.onFailure {
                    logger.error("Failed to set nickname for guild {}", guildId, it)
                    call.respond(HttpStatusCode.InternalServerError); return@put
                }
                logger.info("Nickname set to '{}' for guild {} via dashboard", trimmed, guildId)
                logWebAction(guildId, session, "Update Nickname", trimmed ?: "(cleared)")
                call.respond(NicknameResponse(trimmed))
            }

            // ── Automod (guild managers) ────────────────────────────────────

            get("/api/guilds/{id}/automod") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@get
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@get }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@get }
                call.respond(buildAutomodResponse(Snowflake(guildId)))
            }

            put("/api/guilds/{id}/automod/settings") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                val body = call.receive<AutomodSettingsUpdateRequest>()
                if (body.mentionSpamThreshold != null && body.mentionSpamThreshold !in 0..50) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                if (body.capsSpamThreshold != null && body.capsSpamThreshold !in 0..100) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                if (body.timeoutSeconds != null && body.timeoutSeconds !in 30..3600) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                val action = body.action?.let {
                    runCatching { AutomodAction.valueOf(it) }.getOrNull() ?: run {
                        call.respond(HttpStatusCode.BadRequest); return@put
                    }
                }
                val snowflake = Snowflake(guildId)
                bot.automodRegistry.updateSettings(
                    snowflake,
                    AutomodSettingsPatch(
                        enabled = body.enabled,
                        linkFilterEnabled = body.linkFilterEnabled,
                        mentionSpamThreshold = body.mentionSpamThreshold,
                        capsSpamThreshold = body.capsSpamThreshold,
                        action = action,
                        timeoutSeconds = body.timeoutSeconds,
                    ),
                )
                logger.info("Automod settings updated for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Update Automod Settings")
                call.respond(buildAutomodResponse(snowflake))
            }

            put("/api/guilds/{id}/automod/banned-words") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                val body = call.receive<AutomodBannedWordsUpdateRequest>()
                if (body.words.size > MAX_BANNED_WORDS || body.words.any { it.trim().length > 200 }) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                val snowflake = Snowflake(guildId)
                bot.automodRegistry.setBannedWords(snowflake, body.words.toSet())
                logger.info("Automod banned words updated for guild {} via dashboard ({} word(s))", guildId, body.words.size)
                logWebAction(guildId, session, "Update Banned Words", "${body.words.size} word(s)")
                call.respond(buildAutomodResponse(snowflake))
            }

            put("/api/guilds/{id}/automod/ignored-channels") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                val body = call.receive<AutomodIgnoredChannelsUpdateRequest>()
                if (body.channelIds.size > MAX_AUTOMOD_IGNORES || body.channelIds.any { it.toULongOrNull() == null }) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                val snowflake = Snowflake(guildId)
                val guild = bot.bot.getGuildOrNull(snowflake) ?: run {
                    call.respond(HttpStatusCode.NotFound); return@put
                }
                val guildChannelIds = listGuildTextChannels(guild).map { it.id }.toSet()
                if (body.channelIds.any { it !in guildChannelIds }) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                bot.automodRegistry.setIgnoredChannels(snowflake, body.channelIds.map { Snowflake(it) }.toSet())
                logger.info("Automod ignored channels updated for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Update Automod Ignored Channels")
                call.respond(buildAutomodResponse(snowflake))
            }

            put("/api/guilds/{id}/automod/ignored-users") {
                val session = call.sessions.get<UserSession>() ?: run {
                    call.respond(HttpStatusCode.Unauthorized); return@put
                }
                val guildId = call.parameters["id"] ?: run { call.respond(HttpStatusCode.BadRequest); return@put }
                if (!session.canManageGuild(guildId)) { call.respond(HttpStatusCode.Forbidden); return@put }
                val body = call.receive<AutomodIgnoredUsersUpdateRequest>()
                if (body.userIds.size > MAX_AUTOMOD_IGNORES || body.userIds.any { it.toULongOrNull() == null }) {
                    call.respond(HttpStatusCode.BadRequest); return@put
                }
                val snowflake = Snowflake(guildId)
                bot.automodRegistry.setIgnoredUsers(snowflake, body.userIds.map { Snowflake(it) }.toSet())
                logger.info("Automod ignored users updated for guild {} via dashboard", guildId)
                logWebAction(guildId, session, "Update Automod Ignored Users")
                call.respond(buildAutomodResponse(snowflake))
            }

            // ── WebSocket: live global stats ──────────────────────────────

            webSocket("/ws/stats") {
                if (call.sessions.get<UserSession>() == null) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Not authenticated"))
                    return@webSocket
                }
                try {
                    while (true) {
                        send(Frame.Text(json.encodeToString(buildGlobalStats())))
                        delay(2000)
                    }
                } catch (_: Exception) {
                    // client disconnected
                }
            }
        }
    }

    // ── Stats builders ────────────────────────────────────────────────────

    private suspend fun buildGlobalStats(): BotStats {
        val uptimeSeconds = (Clock.System.now() - bot.startTime).inWholeSeconds
        val guildCount = if (bot.isKordInitialized) {
            runCatching { bot.bot.guilds.count() }.getOrDefault(0)
        } else 0

        val musicSessions = if (bot.featureRegistry.musicEnabled) {
            bot.musicModule?.getAllSessions()?.map { (guildId, manager) ->
                val track = manager.currentTrack
                GuildMusicSessionInfo(
                    guildId = guildId.toString(),
                    currentTrack = track?.info?.title,
                    currentTrackArtwork = track?.info?.artworkUrl,
                    durationMs = track?.info?.length ?: 0L,
                    positionMs = if (track != null) manager.positionMs else 0L,
                    queueSize = manager.queueSize,
                    isPaused = manager.isPaused,
                    volume = manager.volume,
                    looping = manager.looping,
                )
            } ?: emptyList()
        } else emptyList()

        return BotStats(
            uptimeSeconds = uptimeSeconds,
            guildCount = guildCount,
            activeMusicSessions = musicSessions.size,
            musicModuleEnabled = bot.featureRegistry.musicEnabled,
            musicSessions = musicSessions,
            commands = bot.getCommands().map { cmd ->
                CommandInfo(
                    name = cmd.name,
                    description = cmd.description,
                    enabled = bot.featureRegistry.isCommandEnabled(cmd.name),
                    isMusic = cmd.module == CommandModule.MUSIC,
                    isFun = cmd.module == CommandModule.FUN,
                )
            },
        )
    }

    private fun generateState(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    // ── Automod helpers ────────────────────────────────────────────────────

    private fun buildAutomodResponse(guildId: Snowflake): AutomodConfigResponse {
        val config = bot.automodRegistry.getConfig(guildId)
        return AutomodConfigResponse(
            enabled = config.enabled,
            linkFilterEnabled = config.linkFilterEnabled,
            mentionSpamThreshold = config.mentionSpamThreshold,
            capsSpamThreshold = config.capsSpamThreshold,
            action = config.action.name,
            timeoutSeconds = config.timeoutSeconds,
            bannedWords = bot.automodRegistry.getBannedWords(guildId).sorted(),
            ignoredChannelIds = bot.automodRegistry.getIgnoredChannels(guildId)
                .map { it.toString() }
                .sorted(),
            ignoredUserIds = bot.automodRegistry.getIgnoredUsers(guildId)
                .map { it.toString() }
                .sorted(),
        )
    }

    // ── Starboard helpers ───────────────────────────────────────────────────

    private suspend fun buildStarboardResponse(guild: Guild, config: StarboardConfig): StarboardConfigResponse {
        // The stored channel may have been deleted directly in Discord since it was configured —
        // report it as unset in that case so the dashboard falls back to the create flow instead
        // of showing settings for a channel that no longer exists.
        val channel = runCatching { guild.getChannelOfOrNull<TextChannel>(config.channelId) }.getOrNull()
        return StarboardConfigResponse(
            channelId = channel?.id?.toString(),
            channelName = channel?.name,
            starLimit = config.starLimit,
            allowNsfw = config.allowNsfw,
            showJumpLink = config.showJumpLink,
            allowSelfStar = config.allowSelfStar,
            locked = config.locked,
            autoStar = config.autoStar,
            emojiUnicode = config.emojiUnicode,
            emojiCustomId = config.emojiCustomId?.toString(),
            emojiCustomName = config.emojiCustomName,
            emojiCustomAnimated = config.emojiCustomAnimated,
            ignoredChannelIds = bot.starboardRegistry.getIgnoredChannels(config.guildId).map { it.toString() },
        )
    }

    private fun emptyStarboardResponse() = StarboardConfigResponse(
        channelId = null,
        channelName = null,
        starLimit = 3,
        allowNsfw = false,
        showJumpLink = true,
        allowSelfStar = false,
        locked = false,
        autoStar = false,
        emojiUnicode = "⭐",
        emojiCustomId = null,
        emojiCustomName = null,
        emojiCustomAnimated = false,
        ignoredChannelIds = emptyList(),
    )

    // Discord channel names are lowercased and space-hyphenated server-side anyway;
    // sanitizing here just keeps what we display back to the user consistent with that.
    private fun sanitizeChannelName(raw: String): String =
        raw.trim().lowercase()
            .replace(Regex("\\s+"), "-")
            .replace(Regex("[^a-z0-9_-]"), "")
            .take(100)

    // Every text channel regardless of postability — used for the "ignore these channels"
    // starboard setting, which cares about where reactions come from, not where the bot can post.
    private suspend fun listGuildTextChannels(guild: Guild): List<GuildChannelInfo> =
        guild.channels
            .filterIsInstance<TopGuildMessageChannel>()
            .toList()
            .sortedBy { it.rawPosition }
            .map { GuildChannelInfo(it.id.toString(), it.name) }

    private suspend fun listGuildVoiceChannels(guild: Guild): List<GuildVoiceChannelInfo> =
        guild.channels
            .filterIsInstance<VoiceChannel>()
            .toList()
            .sortedBy { it.rawPosition }
            .map { channel ->
                val userCount = guild.voiceStates.filter { it.channelId == channel.id }.count()
                GuildVoiceChannelInfo(channel.id.toString(), channel.name, userCount)
            }
}
