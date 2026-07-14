package dashboard

import NadeshikoBot
import command.CommandModule
import config.NadeshikoConfig
import dev.kord.common.entity.Snowflake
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
import kotlinx.coroutines.flow.toList
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.security.SecureRandom
import java.util.Base64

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
    }
    private val httpClient = HttpClient(io.ktor.client.engine.cio.CIO) {
        install(ClientContentNegotiation) { json(json) }
    }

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
            positionMs = if (track != null) runCatching { manager.player.position }.getOrDefault(0L) else 0L,
            queueSize = manager.queueSize,
            isPaused = manager.isPaused,
        )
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
                    )
                }

                // Usage logs are an admin-only feature
                val logs = if (session.isAdmin) {
                    bot.usageLog.getForGuild(guildId).map { e ->
                        GuildLogEntry(
                            commandName = e.commandName,
                            userId = e.userId,
                            userName = e.userName,
                            timestamp = e.timestamp.epochSeconds,
                            success = e.success,
                        )
                    }
                } else emptyList()

                val queue = bot.musicModule?.getManager(snowflake)?.queue?.map { t ->
                    QueueTrackInfo(
                        title = t.info.title,
                        author = t.info.author,
                        durationMs = t.info.length,
                        artworkUrl = t.info.artworkUrl,
                    )
                } ?: emptyList()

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
                val paused = manager.togglePause()
                logger.info("Music {} for guild {} via dashboard", if (paused) "paused" else "resumed", guildId)
                call.respond(PauseResponse(paused))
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
                manager.skip()
                logger.info("Track skipped for guild {} via dashboard", guildId)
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
                call.respond(mapOf("ok" to true))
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
                call.respond(GuildCommandToggleResponse(name, newEnabled))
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
                    positionMs = if (track != null) runCatching { manager.player.position }.getOrDefault(0L) else 0L,
                    queueSize = manager.queueSize,
                    isPaused = manager.isPaused,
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
                )
            },
        )
    }

    private fun generateState(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }
}
