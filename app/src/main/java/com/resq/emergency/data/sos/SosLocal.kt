package com.resq.emergency.data.sos

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.resq.emergency.data.assistant.ChatDao
import com.resq.emergency.data.assistant.ChatEntity
import com.resq.emergency.data.contacts.ConnectedContactDao
import com.resq.emergency.data.contacts.ConnectedContactEntity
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
    val userName: String = "",
    val category: String,
    val headcount: Int,
    val notes: String?,
    val latitude: Double?,
    val longitude: Double?,
    val accuracyM: Float?,
    val capturedAtMs: Long?,
    val locationIsLastKnown: Boolean = false,
    val createdAtMs: Long,
    val delivery: String = Delivery.PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val serverId: String? = null,
    val rescueStatus: String? = null,
)

@Entity(tableName = "sos_transmissions")
data class SosTransmissionEntity(
    @PrimaryKey val id: String,
    val sosId: String,
    val channel: String,
    val recipientName: String,
    val recipientPhone: String? = null,
    val status: String = TransmissionStatus.PENDING,
    val attempts: Int = 0,
    val lastError: String? = null,
    val updatedAtMs: Long,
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
    @Query("SELECT * FROM sos_alerts WHERE delivery = 'FAILED' AND lastError LIKE '%future%'")
    suspend fun clockSkewFailed(): List<SosEntity>
    @Query("SELECT * FROM sos_alerts WHERE delivery = 'RECEIVED' AND serverId IS NOT NULL")
    suspend fun received(): List<SosEntity>

    @Insert suspend fun insertTransmissions(items: List<SosTransmissionEntity>)
    @Update suspend fun updateTransmission(item: SosTransmissionEntity)
    @Query("SELECT * FROM sos_transmissions WHERE id = :id") suspend fun getTransmission(id: String): SosTransmissionEntity?
    @Query("SELECT * FROM sos_transmissions WHERE sosId = :sosId ORDER BY CASE channel WHEN 'SMS_HELPLINE' THEN 0 WHEN 'SMS_CONTACT' THEN 1 ELSE 2 END, recipientName ASC")
    suspend fun transmissionsForSos(sosId: String): List<SosTransmissionEntity>
    @Query("SELECT * FROM sos_transmissions WHERE sosId IN (SELECT id FROM sos_alerts WHERE senderId = :senderId) ORDER BY CASE channel WHEN 'SMS_HELPLINE' THEN 0 WHEN 'SMS_CONTACT' THEN 1 ELSE 2 END, recipientName ASC")
    fun observeTransmissions(senderId: String): Flow<List<SosTransmissionEntity>>
    @Query("SELECT * FROM sos_transmissions WHERE sosId = :sosId AND channel = 'SERVER' LIMIT 1")
    suspend fun serverTransmission(sosId: String): SosTransmissionEntity?
    @Query("SELECT * FROM sos_transmissions WHERE channel IN ('SMS_HELPLINE', 'SMS_CONTACT') AND status IN ('PENDING', 'FAILED') ORDER BY updatedAtMs ASC")
    suspend fun smsRetryCandidates(): List<SosTransmissionEntity>
}

/** The app's one database. The class and file keep their names so queued alerts survive. */
@Database(
    entities = [
        SosEntity::class,
        SosTransmissionEntity::class,
        CacheEntry::class,
        PendingHazard::class,
        ChatEntity::class,
        ConnectedContactEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class SosDatabase : RoomDatabase() {
    abstract fun dao(): SosDao
    abstract fun cache(): CacheDao
    abstract fun hazards(): PendingHazardDao
    abstract fun chat(): ChatDao
    abstract fun contacts(): ConnectedContactDao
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

/** Adds hybrid SOS columns and per-recipient transmission table without losing existing alerts. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `userName` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `sos_alerts` ADD COLUMN `locationIsLastKnown` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sos_transmissions` (`id` TEXT NOT NULL, `sosId` TEXT NOT NULL, " +
                "`channel` TEXT NOT NULL, `recipientName` TEXT NOT NULL, `recipientPhone` TEXT, " +
                "`status` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `lastError` TEXT, " +
                "`updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
    }
}
