package dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.*
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import storage.BotSettingsTable
import storage.DisabledCommandsTable
import java.util.concurrent.ConcurrentHashMap

class FeatureRegistry(private val db: Database) {
    // Not persisted — rebuilt from the live command list every startup.
    private var allCommands: Set<String> = emptySet()
    private val disabledCommands: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    var musicEnabled: Boolean = true
        private set

    @Volatile
    var logWebhook: String? = null
        private set

    init {
        transaction(db) {
            BotSettingsTable.selectAll().singleOrNull()?.let { row ->
                musicEnabled = row[BotSettingsTable.musicEnabled]
                logWebhook = row[BotSettingsTable.logWebhook]
            }
            disabledCommands += DisabledCommandsTable.selectAll().map { it[DisabledCommandsTable.name] }
        }
    }

    suspend fun setLogWebhook(url: String?) {
        val normalized = url?.takeUnless { it.isBlank() }
        withContext(Dispatchers.IO) {
            transaction(db) { BotSettingsTable.update { it[logWebhook] = normalized } }
        }
        logWebhook = normalized
    }

    fun initCommands(names: Set<String>) {
        allCommands = names
    }

    fun isCommandEnabled(name: String): Boolean = name !in disabledCommands

    suspend fun toggleCommand(name: String): Boolean? {
        if (name !in allCommands) return null
        val willEnable = name in disabledCommands
        withContext(Dispatchers.IO) {
            transaction(db) {
                if (willEnable) {
                    DisabledCommandsTable.deleteWhere { DisabledCommandsTable.name eq name }
                } else {
                    DisabledCommandsTable.insert { it[DisabledCommandsTable.name] = name }
                }
            }
        }
        if (willEnable) disabledCommands.remove(name) else disabledCommands.add(name)
        return willEnable
    }

    suspend fun setMusicEnabled(enabled: Boolean) {
        withContext(Dispatchers.IO) {
            transaction(db) { BotSettingsTable.update { it[musicEnabled] = enabled } }
        }
        musicEnabled = enabled
    }

    fun getCommandNames(): Set<String> = allCommands
}
