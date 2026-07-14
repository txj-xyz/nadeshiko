package config

/**
 * Represents the root yaml structure of the config file
 */
data class RawConfig(
    val nadeshiko: NadeshikoConfig
)

data class NadeshikoConfig(
    val enabled: Boolean,
    val devMode: Boolean = false,
    val token: String,
    /**
     * Permissions flags from Discord we need to operate the bot
     */
    val permissions: Long,
    val clientId: String,
    val clientSecret: String,
    val music: MusicConfig,
    val dashboard: DashboardConfig = DashboardConfig(),
    val database: DatabaseConfig = DatabaseConfig(),
) {
    fun censored(): NadeshikoConfig {
        return this.copy(
            token = "XXXXX",
            clientSecret = "XXXXX"
        )
    }
}

/**
 * Music module configuration
 */
data class MusicConfig(
    val enabled: Boolean,
    val lavalink: LavalinkConfig,
)

data class LavalinkConfig(
    val host: String = "ws://localhost:2333",
    val password: String = "youshallnotpass"
)

data class DashboardConfig(
    val enabled: Boolean = false,
    val port: Int = 8080,
    val sessionSecret: String = "change-me-to-something-random-32ch",
    val redirectUri: String = "http://localhost:8080/auth/callback",
    val authorizedUserIds: List<String> = emptyList(),
)

/**
 * SQLite persistence configuration for dashboard-configurable settings
 * (feature toggles, guild overrides, bans, log category switches).
 */
data class DatabaseConfig(
    val path: String = "nadeshiko.db",
)