package command

import dev.kord.common.entity.Snowflake
import dev.kord.core.Kord

interface ISlashCommandProvider {
    suspend fun registerForGuild(guildId: Snowflake)
    suspend fun registerAllGlobal()
    suspend fun clearAllGlobal()
    suspend fun clearForGuild(guildId: Snowflake)
}