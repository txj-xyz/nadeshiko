package dashboard

import dev.kord.common.entity.Snowflake
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import storage.DisabledGuildsTable
import storage.GuildDisabledCommandsTable
import java.util.concurrent.ConcurrentHashMap

class GuildRegistry(private val db: Database) {
    private val disabledGuilds: MutableSet<Snowflake> = ConcurrentHashMap.newKeySet()
    private val guildCommandDisabled: ConcurrentHashMap<Snowflake, MutableSet<String>> = ConcurrentHashMap()

    init {
        transaction(db) {
            DisabledGuildsTable.selectAll().forEach {
                disabledGuilds += Snowflake(it[DisabledGuildsTable.guildId])
            }
            GuildDisabledCommandsTable.selectAll().forEach { row ->
                val guildId = Snowflake(row[GuildDisabledCommandsTable.guildId])
                guildCommandDisabled.getOrPut(guildId) { ConcurrentHashMap.newKeySet() }
                    .add(row[GuildDisabledCommandsTable.commandName])
            }
        }
    }

    fun isGuildEnabled(guildId: Snowflake): Boolean = guildId !in disabledGuilds

    suspend fun setGuildEnabled(guildId: Snowflake, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            transaction(db) {
                if (enabled) {
                    DisabledGuildsTable.deleteWhere { DisabledGuildsTable.guildId eq guildId.toString() }
                } else {
                    DisabledGuildsTable.insert { it[DisabledGuildsTable.guildId] = guildId.toString() }
                }
            }
        }
        if (enabled) disabledGuilds.remove(guildId) else disabledGuilds.add(guildId)
    }

    fun isCommandEnabledForGuild(name: String, guildId: Snowflake): Boolean =
        name !in (guildCommandDisabled[guildId] ?: emptySet<String>())

    suspend fun toggleCommandForGuild(name: String, guildId: Snowflake): Boolean {
        val set = guildCommandDisabled.getOrPut(guildId) { ConcurrentHashMap.newKeySet() }
        val willEnable = name in set
        withContext(Dispatchers.IO) {
            transaction(db) {
                if (willEnable) {
                    GuildDisabledCommandsTable.deleteWhere {
                        (GuildDisabledCommandsTable.guildId eq guildId.toString()) and
                                (GuildDisabledCommandsTable.commandName eq name)
                    }
                } else {
                    GuildDisabledCommandsTable.insert {
                        it[GuildDisabledCommandsTable.guildId] = guildId.toString()
                        it[GuildDisabledCommandsTable.commandName] = name
                    }
                }
            }
        }
        if (willEnable) set.remove(name) else set.add(name)
        return willEnable
    }

    fun getDisabledCommandsForGuild(guildId: Snowflake): Set<String> =
        guildCommandDisabled[guildId]?.toSet() ?: emptySet()
}
