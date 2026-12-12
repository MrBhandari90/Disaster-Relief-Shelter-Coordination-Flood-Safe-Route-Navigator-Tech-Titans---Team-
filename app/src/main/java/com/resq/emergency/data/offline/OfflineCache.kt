package com.resq.emergency.data.offline

import androidx.room.*
import com.google.gson.Gson

/** One saved server answer. Kept in the app-private database. */
@Entity(tableName = "cache")
data class CacheEntry(@PrimaryKey val key: String, val json: String, val savedAtMs: Long)

@Dao
interface CacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(entry: CacheEntry)
    @Query("SELECT * FROM cache WHERE `key` = :key") suspend fun get(key: String): CacheEntry?
    @Query("DELETE FROM cache WHERE `key` = :key") suspend fun delete(key: String)
}

data class Cached<T>(val value: T, val savedAtMs: Long)

class OfflineCache(private val dao: CacheDao) {
    private val gson = Gson()

    suspend fun <T : Any> read(key: String, type: Class<T>): Cached<T>? {
        val entry = dao.get(key) ?: return null
        return runCatching { Cached(gson.fromJson(entry.json, type)!!, entry.savedAtMs) }.getOrNull()
    }

    suspend fun write(key: String, value: Any, savedAtMs: Long = System.currentTimeMillis()) =
        dao.put(CacheEntry(key, gson.toJson(value), savedAtMs))

    suspend fun delete(key: String) = dao.delete(key)
}
