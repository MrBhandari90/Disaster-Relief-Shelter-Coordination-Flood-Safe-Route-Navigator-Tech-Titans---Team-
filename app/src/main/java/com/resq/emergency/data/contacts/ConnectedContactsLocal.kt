package com.resq.emergency.data.contacts

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "connected_contacts")
data class ConnectedContactEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val name: String,
    val phoneNumber: String,
    val relationship: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Dao
interface ConnectedContactDao {
    @Query("SELECT * FROM connected_contacts WHERE ownerId = :ownerId ORDER BY createdAtMs ASC, name ASC")
    fun observe(ownerId: String): Flow<List<ConnectedContactEntity>>

    @Query("SELECT * FROM connected_contacts WHERE ownerId = :ownerId ORDER BY createdAtMs ASC, name ASC")
    suspend fun list(ownerId: String): List<ConnectedContactEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(contact: ConnectedContactEntity)

    @Update
    suspend fun update(contact: ConnectedContactEntity)

    @Query("DELETE FROM connected_contacts WHERE id = :id AND ownerId = :ownerId")
    suspend fun delete(id: String, ownerId: String)
}

/** Non-destructive migration adding connected_contacts while keeping all SOS/cache/chat rows. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `connected_contacts` (`id` TEXT NOT NULL, `ownerId` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, `phoneNumber` TEXT NOT NULL, `relationship` TEXT, " +
                "`createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
    }
}

sealed interface SaveContactResult {
    data object Saved : SaveContactResult
    data class Error(val message: String) : SaveContactResult
}

class ConnectedContactsRepository(private val dao: ConnectedContactDao) {
    fun observe(ownerId: String): Flow<List<ConnectedContactEntity>> = dao.observe(ownerId)

    suspend fun list(ownerId: String): List<ConnectedContactEntity> = dao.list(ownerId)

    suspend fun save(
        ownerId: String,
        existingId: String?,
        name: String,
        rawPhone: String,
        relationship: String?,
    ): SaveContactResult {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return SaveContactResult.Error("Enter a contact name.")
        if (!ContactPhoneValidator.isValid(rawPhone)) {
            return SaveContactResult.Error("Enter a valid phone number (include country code like +91 if needed).")
        }
        val normalized = ContactPhoneValidator.normalize(rawPhone)
        val key = ContactPhoneValidator.duplicateKey(normalized)
        val existing = dao.list(ownerId)
        val duplicate = existing.any {
            it.id != existingId && ContactPhoneValidator.duplicateKey(it.phoneNumber) == key
        }
        if (duplicate) {
            return SaveContactResult.Error("A contact with this phone number is already connected.")
        }
        val cleanRel = relationship?.trim()?.ifEmpty { null }
        val now = System.currentTimeMillis()
        if (existingId == null) {
            dao.insert(
                ConnectedContactEntity(
                    id = UUID.randomUUID().toString(),
                    ownerId = ownerId,
                    name = cleanName,
                    phoneNumber = normalized,
                    relationship = cleanRel,
                    createdAtMs = now,
                    updatedAtMs = now,
                ),
            )
        } else {
            val current = existing.firstOrNull { it.id == existingId }
                ?: return SaveContactResult.Error("Contact not found.")
            dao.update(
                current.copy(
                    name = cleanName,
                    phoneNumber = normalized,
                    relationship = cleanRel,
                    updatedAtMs = now,
                ),
            )
        }
        return SaveContactResult.Saved
    }

    suspend fun remove(ownerId: String, id: String) = dao.delete(id, ownerId)
}

