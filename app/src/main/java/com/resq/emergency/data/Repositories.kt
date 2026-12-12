package com.resq.emergency.data

import com.google.gson.Gson
import com.resq.emergency.data.offline.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import retrofit2.HttpException

class AuthRepository(private val api: ResQApi, private val session: SessionStore, private val cache: OfflineCache) {
    val hasToken = session.hasToken

    suspend fun login(email: String, password: String): User {
        val response = api.login(LoginRequest(email.trim(), password))
        session.save(response.accessToken)
        cache.write("user", response.user)
        return response.user
    }

    suspend fun register(request: RegisterRequest): User {
        api.register(request)
        return login(request.email, request.password)
    }

    suspend fun currentUser(): User = api.me().also { cache.write("user", it) }

    /** Profile of the signed-in account, for opening the app without a server. */
    suspend fun cachedUser(): User? = cache.read("user", User::class.java)?.value

    /** Removes the token and personal cache. Unsent SOS and reports stay in the outbox. */
    suspend fun logout() {
        cachedUser()?.let { cache.delete("route:${it.id}") }
        cache.delete("user")
        session.clear()
    }
}

data class CachedShelters(val fetchedAt: Long, val items: List<Shelter>)
data class CachedHazards(val items: List<Hazard>)
data class CachedSafeZones(val items: List<SafeZone>)
data class CachedBlockedRoads(val items: List<BlockedRoad>)
data class SavedRoute(val route: Route, val latitude: Double, val longitude: Double)

class ShelterRepository(private val api: ResQApi, private val cache: OfflineCache, private val legacyFile: File) {
    /** Last complete download, or null if there is none or it cannot be read. */
    suspend fun cached(): CachedShelters? {
        cache.read("shelters", CachedShelters::class.java)?.let { return it.value }
        // One-time import of the file cache written by earlier versions.
        val old = withContext(Dispatchers.IO) {
            runCatching { Gson().fromJson(legacyFile.readText(), CachedShelters::class.java) }.getOrNull()
        } ?: return null
        cache.write("shelters", old, old.fetchedAt)
        return old
    }

    /** Downloads every page (up to 1000 shelters). A partial download never replaces the cache. */
    suspend fun refreshAll(): CachedShelters {
        val items = mutableListOf<Shelter>()
        var number = 1
        var total: Int
        do {
            val page = api.shelters(number++, 100)
            items += page.items
            total = page.total
        } while (page.items.isNotEmpty() && items.size < total && number <= 10)
        if (!isCompleteDownload(items.size, minOf(total, 1000))) throw IOException("Incomplete shelter download")
        val result = CachedShelters(System.currentTimeMillis(), items.distinctBy { it.id })
        cache.write("shelters", result, result.fetchedAt)
        return result
    }
}

class RouteRepository(private val api: ResQApi, private val cache: OfflineCache) {
    suspend fun nearestShelter(latitude: Double, longitude: Double, headcount: Int?): Route =
        api.nearestShelterRoute(RouteRequest(latitude, longitude, headcount))

    suspend fun toShelter(shelterId: String, latitude: Double, longitude: Double, headcount: Int?): Route =
        api.toShelterRoute(shelterId, RouteRequest(latitude, longitude, headcount))

    suspend fun save(userId: String, saved: SavedRoute) = cache.write("route:$userId", saved)
    suspend fun saved(userId: String) = cache.read("route:$userId", SavedRoute::class.java)
    suspend fun forget(userId: String) = cache.delete("route:$userId")
}

class HazardRepository(private val api: ResQApi, private val cache: OfflineCache) {
    suspend fun inViewport(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double) =
        api.hazards(minLat, maxLat, minLon, maxLon)

    suspend fun revision() = api.hazardRevision().revision
    suspend fun mine() = api.myHazards()

    /** Replaces the saved verified hazards only with a complete answer. */
    suspend fun refreshVerified() {
        val page = api.verifiedHazards()
        if (!page.truncated) cache.write("hazards", CachedHazards(page.items.filter { it.status == "VERIFIED" }))
    }

    /** Saved verified hazards that have not reached their expiry time. */
    suspend fun cachedVerified(): Cached<List<Hazard>>? {
        val saved = cache.read("hazards", CachedHazards::class.java) ?: return null
        val now = System.currentTimeMillis()
        return Cached(saved.value.items.filterNot { isExpired(it.expiresAt, now) }, saved.savedAtMs)
    }
}

class SafeZoneRepository(private val api: ResQApi, private val cache: OfflineCache) {
    suspend fun inViewport(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): SafeZonePage =
        api.safeZones(minLat, maxLat, minLon, maxLon)

    suspend fun refreshAll(): List<SafeZone> = api.safeZones().items.also {
        cache.write("safe_zones", CachedSafeZones(it))
    }

    suspend fun cached(): Cached<List<SafeZone>>? =
        cache.read("safe_zones", CachedSafeZones::class.java)?.let { Cached(it.value.items, it.savedAtMs) }
}

class BlockedRoadRepository(private val api: ResQApi, private val cache: OfflineCache) {
    suspend fun inViewport(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double): BlockedRoadPage =
        api.blockedRoads(minLat, maxLat, minLon, maxLon)

    suspend fun refreshAll(): List<BlockedRoad> = api.blockedRoads().items.also {
        cache.write("blocked_roads", CachedBlockedRoads(it))
    }

    suspend fun cached(): Cached<List<BlockedRoad>>? =
        cache.read("blocked_roads", CachedBlockedRoads::class.java)?.let { Cached(it.value.items, it.savedAtMs) }
}

fun Throwable.userMessage(): String = when (this) {
    is HttpException -> runCatching {
        val detail = JSONObject(response()!!.errorBody()!!.string()).get("detail")
        if (detail is String) detail else "Please check the details you entered."
    }.getOrDefault("Server error (${code()}).")
    is IOException -> "Cannot reach the server. Check your connection and try again."
    else -> "Something went wrong. Please try again."
}
