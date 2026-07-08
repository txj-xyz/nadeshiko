package dashboard

import java.util.concurrent.ConcurrentHashMap

class BanRegistry {
    private val bannedUsers: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isBanned(userId: String): Boolean = userId in bannedUsers

    fun ban(userId: String) {
        bannedUsers.add(userId)
    }

    fun unban(userId: String) {
        bannedUsers.remove(userId)
    }

    fun getAll(): List<String> = bannedUsers.toList()
}
