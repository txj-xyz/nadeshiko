package dashboard

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insertIgnore
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import storage.BannedUsersTable
import java.util.concurrent.ConcurrentHashMap

class BanRegistry(private val db: Database) {
    private val bannedUsers: MutableSet<String> = ConcurrentHashMap.newKeySet()

    init {
        transaction(db) {
            bannedUsers += BannedUsersTable.selectAll().map { it[BannedUsersTable.userId] }
        }
    }

    fun isBanned(userId: String): Boolean = userId in bannedUsers

    suspend fun ban(userId: String) {
        withContext(Dispatchers.IO) {
            transaction(db) { BannedUsersTable.insertIgnore { it[BannedUsersTable.userId] = userId } }
        }
        bannedUsers.add(userId)
    }

    suspend fun unban(userId: String) {
        withContext(Dispatchers.IO) {
            transaction(db) { BannedUsersTable.deleteWhere { BannedUsersTable.userId eq userId } }
        }
        bannedUsers.remove(userId)
    }

    fun getAll(): List<String> = bannedUsers.toList()
}
