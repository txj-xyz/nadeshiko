package dashboard

import dev.kord.common.entity.Snowflake
import java.util.concurrent.ConcurrentHashMap

class GuildRegistry {
    private val disabledGuilds: MutableSet<Snowflake> = ConcurrentHashMap.newKeySet()
    private val guildCommandDisabled: ConcurrentHashMap<Snowflake, MutableSet<String>> = ConcurrentHashMap()

    fun isGuildEnabled(guildId: Snowflake): Boolean = guildId !in disabledGuilds

    fun setGuildEnabled(guildId: Snowflake, enabled: Boolean) {
        if (enabled) disabledGuilds.remove(guildId) else disabledGuilds.add(guildId)
    }

    fun isCommandEnabledForGuild(name: String, guildId: Snowflake): Boolean =
        name !in (guildCommandDisabled[guildId] ?: emptySet<String>())

    fun toggleCommandForGuild(name: String, guildId: Snowflake): Boolean {
        val set = guildCommandDisabled.getOrPut(guildId) { ConcurrentHashMap.newKeySet() }
        return if (name in set) { set.remove(name); true } else { set.add(name); false }
    }

    fun getDisabledCommandsForGuild(guildId: Snowflake): Set<String> =
        guildCommandDisabled[guildId]?.toSet() ?: emptySet()
}
