package dashboard

import dev.kord.common.entity.Snowflake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import storage.StarboardEntriesTable
import storage.StarboardIgnoredChannelsTable
import storage.StarboardSettingsTable
import java.util.concurrent.ConcurrentHashMap

data class StarboardConfig(
    val guildId: Snowflake,
    val channelId: Snowflake,
    val starLimit: Int = 3,
    val allowNsfw: Boolean = false,
    val showJumpLink: Boolean = true,
    val allowSelfStar: Boolean = false,
    val locked: Boolean = false,
    val autoStar: Boolean = false,
    val emojiUnicode: String? = "⭐",
    val emojiCustomId: Snowflake? = null,
    val emojiCustomName: String? = null,
    val emojiCustomAnimated: Boolean = false,
)

data class StarboardEntry(
    val originalMessageId: Snowflake,
    val guildId: Snowflake,
    val originalChannelId: Snowflake,
    val starboardMessageId: Snowflake,
)

/** Nullable fields mean "leave unchanged" — used for the independent toggle/int settings only. */
data class StarboardSettingsPatch(
    val starLimit: Int? = null,
    val allowNsfw: Boolean? = null,
    val showJumpLink: Boolean? = null,
    val allowSelfStar: Boolean? = null,
    val locked: Boolean? = null,
    val autoStar: Boolean? = null,
)

class StarboardRegistry(private val db: Database) {
    private val configs = ConcurrentHashMap<Snowflake, StarboardConfig>()
    private val ignoredChannels = ConcurrentHashMap<Snowflake, MutableSet<Snowflake>>()
    private val entries = ConcurrentHashMap<Snowflake, StarboardEntry>()

    init {
        transaction(db) {
            StarboardSettingsTable.selectAll().forEach { row -> configs[Snowflake(row[StarboardSettingsTable.guildId])] = row.toConfig() }
            StarboardIgnoredChannelsTable.selectAll().forEach { row ->
                val guildId = Snowflake(row[StarboardIgnoredChannelsTable.guildId])
                ignoredChannels.getOrPut(guildId) { ConcurrentHashMap.newKeySet() }
                    .add(Snowflake(row[StarboardIgnoredChannelsTable.channelId]))
            }
            StarboardEntriesTable.selectAll().forEach { row ->
                val messageId = Snowflake(row[StarboardEntriesTable.originalMessageId])
                entries[messageId] = row.toEntry()
            }
        }
    }

    private fun ResultRow.toConfig() = StarboardConfig(
        guildId = Snowflake(this[StarboardSettingsTable.guildId]),
        channelId = Snowflake(this[StarboardSettingsTable.channelId]),
        starLimit = this[StarboardSettingsTable.starLimit],
        allowNsfw = this[StarboardSettingsTable.allowNsfw],
        showJumpLink = this[StarboardSettingsTable.showJumpLink],
        allowSelfStar = this[StarboardSettingsTable.allowSelfStar],
        locked = this[StarboardSettingsTable.locked],
        autoStar = this[StarboardSettingsTable.autoStar],
        emojiUnicode = this[StarboardSettingsTable.emojiUnicode],
        emojiCustomId = this[StarboardSettingsTable.emojiCustomId]?.let { Snowflake(it) },
        emojiCustomName = this[StarboardSettingsTable.emojiCustomName],
        emojiCustomAnimated = this[StarboardSettingsTable.emojiCustomAnimated],
    )

    private fun ResultRow.toEntry() = StarboardEntry(
        originalMessageId = Snowflake(this[StarboardEntriesTable.originalMessageId]),
        guildId = Snowflake(this[StarboardEntriesTable.guildId]),
        originalChannelId = Snowflake(this[StarboardEntriesTable.originalChannelId]),
        starboardMessageId = Snowflake(this[StarboardEntriesTable.starboardMessageId]),
    )

    fun getConfig(guildId: Snowflake): StarboardConfig? = configs[guildId]

    fun getIgnoredChannels(guildId: Snowflake): Set<Snowflake> = ignoredChannels[guildId]?.toSet() ?: emptySet()

    /** Reuses the existing settings row if one exists (only the channel changes); otherwise inserts fresh defaults. */
    suspend fun createOrReuseChannel(guildId: Snowflake, channelId: Snowflake): StarboardConfig {
        val existing = configs[guildId]
        val updated = existing?.copy(channelId = channelId) ?: StarboardConfig(guildId = guildId, channelId = channelId)
        withContext(Dispatchers.IO) {
            transaction(db) {
                if (existing != null) {
                    StarboardSettingsTable.update({ StarboardSettingsTable.guildId eq guildId.toString() }) {
                        it[StarboardSettingsTable.channelId] = channelId.toString()
                    }
                } else {
                    StarboardSettingsTable.insert {
                        it[StarboardSettingsTable.guildId] = guildId.toString()
                        it[StarboardSettingsTable.channelId] = channelId.toString()
                    }
                }
            }
        }
        configs[guildId] = updated
        return updated
    }

    suspend fun updateSettings(guildId: Snowflake, patch: StarboardSettingsPatch): StarboardConfig? {
        val current = configs[guildId] ?: return null
        val updated = current.copy(
            starLimit = patch.starLimit?.coerceIn(1, 25) ?: current.starLimit,
            allowNsfw = patch.allowNsfw ?: current.allowNsfw,
            showJumpLink = patch.showJumpLink ?: current.showJumpLink,
            allowSelfStar = patch.allowSelfStar ?: current.allowSelfStar,
            locked = patch.locked ?: current.locked,
            autoStar = patch.autoStar ?: current.autoStar,
        )
        withContext(Dispatchers.IO) {
            transaction(db) {
                StarboardSettingsTable.update({ StarboardSettingsTable.guildId eq guildId.toString() }) {
                    it[starLimit] = updated.starLimit
                    it[allowNsfw] = updated.allowNsfw
                    it[showJumpLink] = updated.showJumpLink
                    it[allowSelfStar] = updated.allowSelfStar
                    it[locked] = updated.locked
                    it[autoStar] = updated.autoStar
                }
            }
        }
        configs[guildId] = updated
        return updated
    }

    /** Emoji is always replaced wholesale — exactly one of [unicode] / [customId]+[customName] is set. */
    suspend fun updateEmoji(
        guildId: Snowflake,
        unicode: String?,
        customId: Snowflake?,
        customName: String?,
        customAnimated: Boolean,
    ): StarboardConfig? {
        val current = configs[guildId] ?: return null
        val updated = current.copy(
            emojiUnicode = unicode,
            emojiCustomId = customId,
            emojiCustomName = customName,
            emojiCustomAnimated = customAnimated,
        )
        withContext(Dispatchers.IO) {
            transaction(db) {
                StarboardSettingsTable.update({ StarboardSettingsTable.guildId eq guildId.toString() }) {
                    it[emojiUnicode] = unicode
                    it[emojiCustomId] = customId?.toString()
                    it[emojiCustomName] = customName
                    it[emojiCustomAnimated] = customAnimated
                }
            }
        }
        configs[guildId] = updated
        return updated
    }

    suspend fun setIgnoredChannels(guildId: Snowflake, channelIds: Set<Snowflake>) {
        withContext(Dispatchers.IO) {
            transaction(db) {
                StarboardIgnoredChannelsTable.deleteWhere { StarboardIgnoredChannelsTable.guildId eq guildId.toString() }
                channelIds.forEach { channelId ->
                    StarboardIgnoredChannelsTable.insert {
                        it[StarboardIgnoredChannelsTable.guildId] = guildId.toString()
                        it[StarboardIgnoredChannelsTable.channelId] = channelId.toString()
                    }
                }
            }
        }
        ignoredChannels[guildId] = ConcurrentHashMap.newKeySet<Snowflake>().apply { addAll(channelIds) }
    }

    fun getEntry(messageId: Snowflake): StarboardEntry? = entries[messageId]

    suspend fun upsertEntry(entry: StarboardEntry) {
        withContext(Dispatchers.IO) {
            transaction(db) {
                StarboardEntriesTable.deleteWhere { StarboardEntriesTable.originalMessageId eq entry.originalMessageId.toString() }
                StarboardEntriesTable.insert {
                    it[originalMessageId] = entry.originalMessageId.toString()
                    it[guildId] = entry.guildId.toString()
                    it[originalChannelId] = entry.originalChannelId.toString()
                    it[starboardMessageId] = entry.starboardMessageId.toString()
                }
            }
        }
        entries[entry.originalMessageId] = entry
    }

    suspend fun removeEntry(messageId: Snowflake) {
        withContext(Dispatchers.IO) {
            transaction(db) {
                StarboardEntriesTable.deleteWhere { StarboardEntriesTable.originalMessageId eq messageId.toString() }
            }
        }
        entries.remove(messageId)
    }
}
