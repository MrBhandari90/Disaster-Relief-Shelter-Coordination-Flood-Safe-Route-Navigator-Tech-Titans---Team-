package com.resq.emergency.data.assistant

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object ChatRole {
    const val USER = "USER"
    const val ASSISTANT = "ASSISTANT"
}

/** One saved chat line, on this phone only. Rows are always read and cleared per account. */
@Entity(tableName = "chat_messages")
data class ChatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ownerId: String,
    val role: String,
    val text: String,
    val urgent: Boolean,
    val call112: Boolean,
    val createdAtMs: Long,
)

@Dao
interface ChatDao {
    @Insert suspend fun insert(entity: ChatEntity): Long
    @Query("SELECT * FROM chat_messages WHERE ownerId = :ownerId ORDER BY createdAtMs, id")
    fun observe(ownerId: String): Flow<List<ChatEntity>>
    @Query("DELETE FROM chat_messages WHERE ownerId = :ownerId")
    suspend fun clear(ownerId: String)
    @Query("DELETE FROM chat_messages WHERE ownerId = :ownerId AND id NOT IN (SELECT id FROM chat_messages WHERE ownerId = :ownerId ORDER BY id DESC LIMIT :keep)")
    suspend fun trim(ownerId: String, keep: Int)
}

const val MAX_CHAT_MESSAGES = 200

class ChatHistory(private val dao: ChatDao) {
    fun observe(ownerId: String): Flow<List<ChatEntity>> = dao.observe(ownerId)

    suspend fun add(ownerId: String, role: String, text: String, urgent: Boolean = false, call112: Boolean = false) {
        dao.insert(ChatEntity(ownerId = ownerId, role = role, text = text, urgent = urgent, call112 = call112, createdAtMs = System.currentTimeMillis()))
        dao.trim(ownerId, MAX_CHAT_MESSAGES)
    }

    suspend fun clear(ownerId: String) = dao.clear(ownerId)
}

/** Adds one table only; SOS rows, caches and pending hazards are untouched. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`ownerId` TEXT NOT NULL, `role` TEXT NOT NULL, `text` TEXT NOT NULL, `urgent` INTEGER NOT NULL, " +
                "`call112` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL)",
        )
    }
}
