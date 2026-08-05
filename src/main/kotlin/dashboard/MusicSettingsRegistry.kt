package dashboard

import dev.kord.common.entity.Snowflake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import storage.MusicSettingsTable
import java.util.concurrent.ConcurrentHashMap

private const val MIN_AUTO_DISCONNECT_MINUTES = 1
private const val MAX_AUTO_DISCONNECT_MINUTES = 60
private const val MIN_VOLUME = 1
private const val MAX_VOLUME = 200
private const val MIN_QUEUE_SIZE = 10
private const val MAX_QUEUE_SIZE = 5000
const val DEFAULT_AUTO_DISCONNECT_MINUTES = 5

data class MusicGuildSettings(
    val guildId: Snowflake,
    val autoDisconnectMinutes: Int = DEFAULT_AUTO_DISCONNECT_MINUTES,
    // 24/7 mode — the bot stays connected indefinitely and ignores an empty channel.
    val alwaysOn: Boolean = false,
    val defaultVolume: Int = 100,
    val maxQueueSize: Int = 5000,
    val allowPlaylists: Boolean = true,
)

/**
 * Per-guild music behavior (auto-disconnect timeout, 24/7 mode). Guilds that never
 * touch these defaults have no row at all — [getSettings] falls back to the
 * class defaults rather than requiring every guild to be seeded up front.
 */
class MusicSettingsRegistry(private val db: Database) {
    private val settings = ConcurrentHashMap<Snowflake, MusicGuildSettings>()

    init {
        transaction(db) {
            MusicSettingsTable.selectAll().forEach { row ->
                val guildId = Snowflake(row[MusicSettingsTable.guildId])
                settings[guildId] = row.toSettings(guildId)
            }
        }
    }

    private fun ResultRow.toSettings(guildId: Snowflake) = MusicGuildSettings(
        guildId = guildId,
        autoDisconnectMinutes = this[MusicSettingsTable.autoDisconnectMinutes],
        alwaysOn = this[MusicSettingsTable.alwaysOn],
        defaultVolume = this[MusicSettingsTable.defaultVolume],
        maxQueueSize = this[MusicSettingsTable.maxQueueSize],
        allowPlaylists = this[MusicSettingsTable.allowPlaylists],
    )

    fun getSettings(guildId: Snowflake): MusicGuildSettings = settings[guildId] ?: MusicGuildSettings(guildId)

    suspend fun updateSettings(
        guildId: Snowflake,
        autoDisconnectMinutes: Int?,
        alwaysOn: Boolean?,
        defaultVolume: Int?,
        maxQueueSize: Int?,
        allowPlaylists: Boolean?,
    ): MusicGuildSettings {
        val current = getSettings(guildId)
        val updated = current.copy(
            autoDisconnectMinutes = autoDisconnectMinutes
                ?.coerceIn(MIN_AUTO_DISCONNECT_MINUTES, MAX_AUTO_DISCONNECT_MINUTES)
                ?: current.autoDisconnectMinutes,
            alwaysOn = alwaysOn ?: current.alwaysOn,
            defaultVolume = defaultVolume?.coerceIn(MIN_VOLUME, MAX_VOLUME) ?: current.defaultVolume,
            maxQueueSize = maxQueueSize?.coerceIn(MIN_QUEUE_SIZE, MAX_QUEUE_SIZE) ?: current.maxQueueSize,
            allowPlaylists = allowPlaylists ?: current.allowPlaylists,
        )
        val existed = settings.containsKey(guildId)
        withContext(Dispatchers.IO) {
            transaction(db) {
                if (existed) {
                    MusicSettingsTable.update({ MusicSettingsTable.guildId eq guildId.toString() }) {
                        it[MusicSettingsTable.autoDisconnectMinutes] = updated.autoDisconnectMinutes
                        it[MusicSettingsTable.alwaysOn] = updated.alwaysOn
                        it[MusicSettingsTable.defaultVolume] = updated.defaultVolume
                        it[MusicSettingsTable.maxQueueSize] = updated.maxQueueSize
                        it[MusicSettingsTable.allowPlaylists] = updated.allowPlaylists
                    }
                } else {
                    MusicSettingsTable.insert {
                        it[MusicSettingsTable.guildId] = guildId.toString()
                        it[MusicSettingsTable.autoDisconnectMinutes] = updated.autoDisconnectMinutes
                        it[MusicSettingsTable.alwaysOn] = updated.alwaysOn
                        it[MusicSettingsTable.defaultVolume] = updated.defaultVolume
                        it[MusicSettingsTable.maxQueueSize] = updated.maxQueueSize
                        it[MusicSettingsTable.allowPlaylists] = updated.allowPlaylists
                    }
                }
            }
        }
        settings[guildId] = updated
        return updated
    }
}
