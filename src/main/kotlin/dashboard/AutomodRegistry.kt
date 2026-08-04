package dashboard

import dev.kord.common.entity.Snowflake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import storage.AutomodBannedWordsTable
import storage.AutomodIgnoredChannelsTable
import storage.AutomodIgnoredUsersTable
import storage.AutomodSettingsTable
import java.util.concurrent.ConcurrentHashMap

enum class AutomodAction { WARN, DELETE, TIMEOUT }

data class AutomodConfig(
    val guildId: Snowflake,
    val enabled: Boolean = false,
    val linkFilterEnabled: Boolean = false,
    // 0 disables the check.
    val mentionSpamThreshold: Int = 5,
    val capsSpamThreshold: Int = 0,
    val action: AutomodAction = AutomodAction.DELETE,
    val timeoutSeconds: Int = 60,
)

/** Nullable fields mean "leave unchanged". */
data class AutomodSettingsPatch(
    val enabled: Boolean? = null,
    val linkFilterEnabled: Boolean? = null,
    val mentionSpamThreshold: Int? = null,
    val capsSpamThreshold: Int? = null,
    val action: AutomodAction? = null,
    val timeoutSeconds: Int? = null,
)

/**
 * Per-guild spam/content filter: banned words, link filtering, mention- and
 * caps-spam thresholds, plus channel/user exemptions. See [dashboard.AutomodModule]
 * for the message-scanning side.
 */
class AutomodRegistry(private val db: Database) {
    private val configs = ConcurrentHashMap<Snowflake, AutomodConfig>()
    private val bannedWords = ConcurrentHashMap<Snowflake, MutableSet<String>>()
    private val ignoredChannels = ConcurrentHashMap<Snowflake, MutableSet<Snowflake>>()
    private val ignoredUsers = ConcurrentHashMap<Snowflake, MutableSet<Snowflake>>()

    init {
        transaction(db) {
            AutomodSettingsTable.selectAll().forEach { row ->
                val guildId = Snowflake(row[AutomodSettingsTable.guildId])
                configs[guildId] = row.toConfig(guildId)
            }
            AutomodBannedWordsTable.selectAll().forEach { row ->
                val guildId = Snowflake(row[AutomodBannedWordsTable.guildId])
                bannedWords.getOrPut(guildId) { ConcurrentHashMap.newKeySet() }.add(row[AutomodBannedWordsTable.word])
            }
            AutomodIgnoredChannelsTable.selectAll().forEach { row ->
                val guildId = Snowflake(row[AutomodIgnoredChannelsTable.guildId])
                ignoredChannels.getOrPut(guildId) { ConcurrentHashMap.newKeySet() }
                    .add(Snowflake(row[AutomodIgnoredChannelsTable.channelId]))
            }
            AutomodIgnoredUsersTable.selectAll().forEach { row ->
                val guildId = Snowflake(row[AutomodIgnoredUsersTable.guildId])
                ignoredUsers.getOrPut(guildId) { ConcurrentHashMap.newKeySet() }
                    .add(Snowflake(row[AutomodIgnoredUsersTable.userId]))
            }
        }
    }

    private fun ResultRow.toConfig(guildId: Snowflake) = AutomodConfig(
        guildId = guildId,
        enabled = this[AutomodSettingsTable.enabled],
        linkFilterEnabled = this[AutomodSettingsTable.linkFilterEnabled],
        mentionSpamThreshold = this[AutomodSettingsTable.mentionSpamThreshold],
        capsSpamThreshold = this[AutomodSettingsTable.capsSpamThreshold],
        action = runCatching { AutomodAction.valueOf(this[AutomodSettingsTable.action]) }.getOrDefault(AutomodAction.DELETE),
        timeoutSeconds = this[AutomodSettingsTable.timeoutSeconds],
    )

    fun getConfig(guildId: Snowflake): AutomodConfig = configs[guildId] ?: AutomodConfig(guildId)

    fun getBannedWords(guildId: Snowflake): Set<String> = bannedWords[guildId]?.toSet() ?: emptySet()

    fun getIgnoredChannels(guildId: Snowflake): Set<Snowflake> = ignoredChannels[guildId]?.toSet() ?: emptySet()

    fun getIgnoredUsers(guildId: Snowflake): Set<Snowflake> = ignoredUsers[guildId]?.toSet() ?: emptySet()

    suspend fun updateSettings(guildId: Snowflake, patch: AutomodSettingsPatch): AutomodConfig {
        val current = getConfig(guildId)
        val updated = current.copy(
            enabled = patch.enabled ?: current.enabled,
            linkFilterEnabled = patch.linkFilterEnabled ?: current.linkFilterEnabled,
            mentionSpamThreshold = patch.mentionSpamThreshold?.coerceIn(0, 50) ?: current.mentionSpamThreshold,
            capsSpamThreshold = patch.capsSpamThreshold?.coerceIn(0, 100) ?: current.capsSpamThreshold,
            action = patch.action ?: current.action,
            timeoutSeconds = patch.timeoutSeconds?.coerceIn(30, 3600) ?: current.timeoutSeconds,
        )
        val existed = configs.containsKey(guildId)
        withContext(Dispatchers.IO) {
            transaction(db) {
                if (existed) {
                    AutomodSettingsTable.update({ AutomodSettingsTable.guildId eq guildId.toString() }) {
                        it[enabled] = updated.enabled
                        it[linkFilterEnabled] = updated.linkFilterEnabled
                        it[mentionSpamThreshold] = updated.mentionSpamThreshold
                        it[capsSpamThreshold] = updated.capsSpamThreshold
                        it[action] = updated.action.name
                        it[timeoutSeconds] = updated.timeoutSeconds
                    }
                } else {
                    AutomodSettingsTable.insert {
                        it[AutomodSettingsTable.guildId] = guildId.toString()
                        it[enabled] = updated.enabled
                        it[linkFilterEnabled] = updated.linkFilterEnabled
                        it[mentionSpamThreshold] = updated.mentionSpamThreshold
                        it[capsSpamThreshold] = updated.capsSpamThreshold
                        it[action] = updated.action.name
                        it[timeoutSeconds] = updated.timeoutSeconds
                    }
                }
            }
        }
        configs[guildId] = updated
        return updated
    }

    suspend fun setBannedWords(guildId: Snowflake, words: Set<String>) {
        val normalized = words.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        withContext(Dispatchers.IO) {
            transaction(db) {
                AutomodBannedWordsTable.deleteWhere { AutomodBannedWordsTable.guildId eq guildId.toString() }
                normalized.forEach { word ->
                    AutomodBannedWordsTable.insert {
                        it[AutomodBannedWordsTable.guildId] = guildId.toString()
                        it[AutomodBannedWordsTable.word] = word
                    }
                }
            }
        }
        bannedWords[guildId] = ConcurrentHashMap.newKeySet<String>().apply { addAll(normalized) }
    }

    suspend fun setIgnoredChannels(guildId: Snowflake, channelIds: Set<Snowflake>) {
        withContext(Dispatchers.IO) {
            transaction(db) {
                AutomodIgnoredChannelsTable.deleteWhere { AutomodIgnoredChannelsTable.guildId eq guildId.toString() }
                channelIds.forEach { channelId ->
                    AutomodIgnoredChannelsTable.insert {
                        it[AutomodIgnoredChannelsTable.guildId] = guildId.toString()
                        it[AutomodIgnoredChannelsTable.channelId] = channelId.toString()
                    }
                }
            }
        }
        ignoredChannels[guildId] = ConcurrentHashMap.newKeySet<Snowflake>().apply { addAll(channelIds) }
    }

    suspend fun setIgnoredUsers(guildId: Snowflake, userIds: Set<Snowflake>) {
        withContext(Dispatchers.IO) {
            transaction(db) {
                AutomodIgnoredUsersTable.deleteWhere { AutomodIgnoredUsersTable.guildId eq guildId.toString() }
                userIds.forEach { userId ->
                    AutomodIgnoredUsersTable.insert {
                        it[AutomodIgnoredUsersTable.guildId] = guildId.toString()
                        it[AutomodIgnoredUsersTable.userId] = userId.toString()
                    }
                }
            }
        }
        ignoredUsers[guildId] = ConcurrentHashMap.newKeySet<Snowflake>().apply { addAll(userIds) }
    }
}
