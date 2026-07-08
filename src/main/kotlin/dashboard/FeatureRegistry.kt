package dashboard

import java.util.concurrent.ConcurrentHashMap

class FeatureRegistry {
    private var allCommands: Set<String> = emptySet()
    private val disabledCommands: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile
    var musicEnabled: Boolean = true
        private set

    /** Global Discord webhook URL that receives command-usage logs for the whole bot. */
    @Volatile
    var logWebhook: String? = null
        private set

    fun setLogWebhook(url: String?) {
        logWebhook = url?.takeUnless { it.isBlank() }
    }

    fun initCommands(names: Set<String>) {
        allCommands = names
    }

    fun isCommandEnabled(name: String): Boolean = name !in disabledCommands

    fun toggleCommand(name: String): Boolean? {
        if (name !in allCommands) return null
        return if (name in disabledCommands) {
            disabledCommands.remove(name)
            true
        } else {
            disabledCommands.add(name)
            false
        }
    }

    fun setMusicEnabled(enabled: Boolean) {
        musicEnabled = enabled
    }

    fun getCommandNames(): Set<String> = allCommands
}
