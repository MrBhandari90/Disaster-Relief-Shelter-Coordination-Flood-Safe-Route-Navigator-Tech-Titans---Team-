package com.resq.emergency.data.sos

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.resq.emergency.data.assistant.ChatDao
import com.resq.emergency.data.assistant.ChatEntity
import com.resq.emergency.data.offline.*
import kotlinx.coroutines.flow.Flow

/** Local delivery state. Rescue state (acknowledged, resolved…) comes only from the server. */
object Delivery {
    const val PENDING = "PENDING"     // saved on this phone, not confirmed by the server
    const val FAILED = "FAILED"       // the server refused it; retrying will not help unless fixed
    const val RECEIVED = "RECEIVED"   // the server confirmed it stored the alert
}

@Entity(tableName = "sos_alerts")
data class SosEntity(
    /** Also the Idempotency-Key, so every retry refers to the same alert. */
    @PrimaryKey val id: String,
    val senderId: String,
    val category: String,
    val headcount: Int,
    val notes: String?,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyM: Float?,
    val capturedAtMs: Long?,
    val createdAtMs: Long,
    val delivery: String = Delivery.PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val serverId: String? = null,
    val rescueStatus: String? = null,
)

@Dao
interface SosDao {
    @Insert suspend fun insert(entity: SosEntity)
    @Update suspend fun update(entity: SosEntity)
    @Query("SELECT * FROM sos_alerts WHERE id = :id") suspend fun get(id: String): SosEntity?
    @Query("SELECT * FROM sos_alerts WHERE senderId = :senderId ORDER BY createdAtMs DESC")
    fun observe(senderId: String): Flow<List<SosEntity>>
    @Query("SELECT * FROM sos_alerts WHERE delivery = 'PENDING' ORDER BY createdAtMs")
    suspend fun pending(): List<SosEntity>
    @Query("SELECT * FROM sos_alerts WHERE delivery = 'RECEIVED' AND serverId IS NOT NULL")
    suspend fun received(): List<SosEntity>
}

/** The app's one database. The class and file keep their names so queued alerts survive. */
@Database(entities = [SosEntity::class, CacheEntry::class, PendingHazard::class, ChatEntity::class], version = 3, exportSchema = false)
abstract class SosDatabase : RoomDatabase() {
    abstract fun dao(): SosDao
    abstract fun cache(): CacheDao
    abstract fun hazards(): PendingHazardDao
    abstract fun chat(): ChatDao
}

/** Adds tables only; existing SOS rows are untouched. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `cache` (`key` TEXT NOT NULL, `json` TEXT NOT NULL, " +
                "`savedAtMs` INTEGER NOT NULL, PRIMARY KEY(`key`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `pending_hazards` (`id` TEXT NOT NULL, `ownerId` TEXT NOT NULL, " +
                "`category` TEXT NOT NULL, `severity` TEXT NOT NULL, `description` TEXT NOT NULL, " +
                "`latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `accuracyM` INTEGER, " +
                "`observedAtMs` INTEGER NOT NULL, `createdAtMs` INTEGER NOT NULL, `delivery` TEXT NOT NULL, " +
                "`attempts` INTEGER NOT NULL, `lastError` TEXT, `serverId` TEXT, PRIMARY KEY(`id`))",
        )
    }
}
