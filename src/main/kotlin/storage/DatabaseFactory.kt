package storage

import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * Bootstraps the local SQLite database used to persist dashboard-configurable
 * settings. Called exactly once at startup, before any registry is constructed.
 */
object DatabaseFactory {
    fun init(path: String): Database {
        val database = Database.connect(
            url = "jdbc:sqlite:$path",
            driver = "org.sqlite.JDBC",
            setupConnection = { connection ->
                // SQLite allows only one writer at a time; WAL + a busy timeout
                // avoids "database is locked" errors if two admin actions land
                // concurrently. Reads never hit this connection (see registries).
                connection.createStatement().use { statement ->
                    statement.execute("PRAGMA journal_mode=WAL")
                    statement.execute("PRAGMA busy_timeout=5000")
                }
            },
        )

        transaction(database) {
            SchemaUtils.createMissingTablesAndColumns(
                BotSettingsTable,
                DisabledCommandsTable,
                DisabledGuildsTable,
                GuildDisabledCommandsTable,
                BannedUsersTable,
                DisabledLogCategoriesTable,
                StarboardSettingsTable,
                StarboardIgnoredChannelsTable,
                StarboardEntriesTable,
                MusicSettingsTable,
                AutomodSettingsTable,
                AutomodBannedWordsTable,
                AutomodIgnoredChannelsTable,
                AutomodIgnoredUsersTable,
            )

            // First-run seed: exactly one settings row, matching today's
            // in-memory defaults (musicEnabled = true, logWebhook = null).
            if (BotSettingsTable.selectAll().empty()) {
                BotSettingsTable.insert {
                    it[id] = 1
                    it[musicEnabled] = true
                    it[logWebhook] = null
                }
            }
        }

        return database
    }
}
