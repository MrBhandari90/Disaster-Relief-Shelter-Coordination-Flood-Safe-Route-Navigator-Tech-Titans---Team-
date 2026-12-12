package com.resq.emergency.data

import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

data class GeocodedPlace(
    val displayName: String,
    val latitude: Double,
    val longitude: Double,
)

/**
 * Free OpenStreetMap Nominatim place search. Called strictly on explicit user search actions.
 */
object NominatimSearch {
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    suspend fun search(query: String): List<GeocodedPlace> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=5&q=$encoded"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "ResQ-Emergency-Companion/1.0")
            .get()
            .build()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use emptyList()
                val arr = JSONArray(response.body?.string().orEmpty())
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                        val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                        val name = obj.optString("display_name")
                        if (name.isBlank()) continue
                        add(GeocodedPlace(name, lat, lon))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }
}
