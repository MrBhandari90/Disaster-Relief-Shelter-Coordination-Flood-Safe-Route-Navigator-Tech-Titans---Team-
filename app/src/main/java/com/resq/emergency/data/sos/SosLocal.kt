package com.resq.emergency.data.sos

import androidx.room.*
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

@Database(entities = [SosEntity::class], version = 1, exportSchema = false)
abstract class SosDatabase : RoomDatabase() {
    abstract fun dao(): SosDao
}
