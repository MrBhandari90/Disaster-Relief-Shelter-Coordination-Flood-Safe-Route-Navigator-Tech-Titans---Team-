package com.resq.emergency.data

import com.google.gson.Gson
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import retrofit2.HttpException

class AuthRepository(private val api: ResQApi, private val session: SessionStore) {
    val hasToken = session.hasToken

    suspend fun login(email: String, password: String): User {
        val response = api.login(LoginRequest(email.trim(), password))
        session.save(response.accessToken)
        return response.user
    }

    suspend fun register(request: RegisterRequest): User {
        api.register(request)
        return login(request.email, request.password)
    }

    suspend fun currentUser(): User = api.me()

    suspend fun logout() = session.clear()
}

data class CachedShelters(val fetchedAt: Long, val items: List<Shelter>)

class ShelterRepository(private val api: ResQApi, private val cacheFile: File) {
    private val gson = Gson()

    suspend fun page(number: Int) = api.shelters(number)

    /** Last complete download, or null if there is none or it cannot be read. */
    suspend fun cached(): CachedShelters? = withContext(Dispatchers.IO) {
        runCatching { gson.fromJson(cacheFile.readText(), CachedShelters::class.java) }.getOrNull()
    }

    /** Downloads every page (up to 1000 shelters) and saves the public data. */
    suspend fun refreshAll(): CachedShelters {
        val items = mutableListOf<Shelter>()
        var number = 1
        do {
            val page = api.shelters(number++, 100)
            items += page.items
        } while (page.items.isNotEmpty() && items.size < page.total && number <= 10)
        val result = CachedShelters(System.currentTimeMillis(), items.distinctBy { it.id })
        withContext(Dispatchers.IO) { runCatching { cacheFile.writeText(gson.toJson(result)) } }
        return result
    }
}

class RouteRepository(private val api: ResQApi) {
    suspend fun nearestShelter(latitude: Double, longitude: Double, headcount: Int?): Route =
        api.nearestShelterRoute(RouteRequest(latitude, longitude, headcount))
}

class HazardRepository(private val api: ResQApi) {
    suspend fun inViewport(minLat: Double, maxLat: Double, minLon: Double, maxLon: Double) =
        api.hazards(minLat, maxLat, minLon, maxLon)

    suspend fun revision() = api.hazardRevision().revision
    suspend fun mine() = api.myHazards()
    suspend fun submit(request: HazardRequest) = api.submitHazard(request)
}

fun Throwable.userMessage(): String = when (this) {
    is HttpException -> runCatching {
        val detail = JSONObject(response()!!.errorBody()!!.string()).get("detail")
        if (detail is String) detail else "Please check the details you entered."
    }.getOrDefault("Server error (${code()}).")
    is IOException -> "Cannot reach the server. Check your connection and try again."
    else -> "Something went wrong. Please try again."
}
