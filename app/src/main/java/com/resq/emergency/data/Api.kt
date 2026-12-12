package com.resq.emergency.data

import com.google.gson.annotations.SerializedName
import com.resq.emergency.BuildConfig
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*

data class LoginRequest(val email: String, val password: String)
data class RegisterRequest(
    @SerializedName("full_name") val fullName: String,
    val email: String,
    val password: String,
    @SerializedName("phone_number") val phoneNumber: String?,
)
data class User(
    val id: String,
    @SerializedName("full_name") val fullName: String,
    val email: String,
    val role: String,
)
data class TokenResponse(@SerializedName("access_token") val accessToken: String, val user: User)
data class Amount(val available: Int, val total: Int)
data class Resources(val beds: Amount?, val food: Amount?, val medical: Amount?)
data class Shelter(
    val id: String,
    val name: String,
    val address: String,
    val latitude: Double?,
    val longitude: Double?,
    @SerializedName("updated_at") val updatedAt: String?,
    @SerializedName("contact_phone") val contactPhone: String?,
    @SerializedName("is_open") val isOpen: Boolean,
    @SerializedName("is_demo") val isDemo: Boolean,
    val resources: Resources,
)
data class ShelterPage(val items: List<Shelter>, val total: Int)

data class RouteRequest(val latitude: Double, val longitude: Double, val headcount: Int?)
/** GeoJSON order: each position is [longitude, latitude]. */
data class LineGeometry(val coordinates: List<List<Double>>)
data class RouteSafety(
    val summary: String,
    val warning: String,
    @SerializedName("hazard_data_updated_at") val hazardDataUpdatedAt: String?,
    /** Fingerprint of the verified hazards this route was checked against. */
    @SerializedName("hazard_revision") val hazardRevision: String? = null,
    @SerializedName("unmatched_hazards") val unmatchedHazards: Int = 0,
)
data class GraphInfo(@SerializedName("source_date") val sourceDate: String?, val attribution: String)
data class Route(
    @SerializedName("shelter_id") val shelterId: String,
    @SerializedName("shelter_name") val shelterName: String,
    @SerializedName("shelter_address") val shelterAddress: String,
    @SerializedName("is_demo") val isDemo: Boolean,
    @SerializedName("available_beds") val availableBeds: Int?,
    val latitude: Double,
    val longitude: Double,
    @SerializedName("distance_m") val distanceM: Double,
    @SerializedName("estimated_duration_s") val durationS: Int?,
    @SerializedName("duration_basis") val durationBasis: String?,
    val geometry: LineGeometry,
    @SerializedName("origin_snap_m") val originSnapM: Double,
    @SerializedName("destination_snap_m") val destinationSnapM: Double,
    @SerializedName("calculated_at") val calculatedAt: String,
    val safety: RouteSafety,
    val graph: GraphInfo,
)

/** Public view of a report. The server never includes who reported it. */
data class Hazard(
    val id: String,
    val category: String,
    val severity: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    /** PENDING, VERIFIED, REJECTED or EXPIRED, as confirmed by the server. */
    val status: String,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("expires_at") val expiresAt: String?,
    @SerializedName("review_reason") val reviewReason: String? = null,
)
data class HazardPage(val items: List<Hazard>, val total: Int, val truncated: Boolean, val revision: String)
data class MyHazardPage(val items: List<Hazard>, val total: Int)
data class HazardRevision(val revision: String)
data class HazardRequest(
    val category: String,
    val severity: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    /** ISO-8601 UTC device time of the observation. */
    @SerializedName("observed_at") val observedAt: String? = null,
)

data class SosRequest(
    val category: String,
    val headcount: Int,
    val notes: String?,
    val latitude: Double?,
    val longitude: Double?,
    @SerializedName("accuracy_m") val accuracyM: Double?,
    /** ISO-8601 UTC time the position was captured; null when there is no position. */
    @SerializedName("location_captured_at") val locationCapturedAt: String?,
    @SerializedName("location_is_last_known") val locationIsLastKnown: Boolean = false,
    @SerializedName("client_created_at") val clientCreatedAt: String? = null,
)
data class SosReceipt(val id: String, val status: String)

interface ResQApi {
    @POST("api/v1/auth/register") suspend fun register(@Body body: RegisterRequest): User
    @POST("api/v1/auth/login") suspend fun login(@Body body: LoginRequest): TokenResponse
    @GET("api/v1/auth/me") suspend fun me(): User
    @GET("api/v1/shelters") suspend fun shelters(@Query("page") page: Int, @Query("page_size") pageSize: Int = 20): ShelterPage
    @GET("api/v1/hazards") suspend fun hazards(
        @Query("min_lat") minLat: Double,
        @Query("max_lat") maxLat: Double,
        @Query("min_lon") minLon: Double,
        @Query("max_lon") maxLon: Double,
        @Query("limit") limit: Int = 300,
    ): HazardPage
    @GET("api/v1/hazards/revision") suspend fun hazardRevision(): HazardRevision
    @GET("api/v1/hazards/mine") suspend fun myHazards(): MyHazardPage
    @POST("api/v1/hazards") suspend fun submitHazard(
        @Header("Authorization") auth: String,
        @Header("Idempotency-Key") key: String,
        @Body body: HazardRequest,
    ): Hazard
    /** Used by the outbox, which pins one token for the account check and the send. */
    @GET("api/v1/auth/me") suspend fun meAs(@Header("Authorization") auth: String): User
    @GET("api/v1/hazards?min_lat=-90&max_lat=90&min_lon=-180&max_lon=180&status=VERIFIED&limit=500")
    suspend fun verifiedHazards(): HazardPage
    @POST("api/v1/sos") suspend fun sendSos(
        @Header("Authorization") auth: String,
        @Header("Idempotency-Key") key: String,
        @Body body: SosRequest,
    ): SosReceipt
    @GET("api/v1/sos/mine") suspend fun mySos(): List<SosReceipt>
    @POST("api/v1/routes/nearest-shelter") suspend fun nearestShelterRoute(@Body body: RouteRequest): Route
    @POST("api/v1/routes/to-shelter/{shelterId}") suspend fun toShelterRoute(
        @Path("shelterId") shelterId: String,
        @Body body: RouteRequest,
    ): Route
}

fun createApi(
    serverConfig: ServerConfigStore,
    session: SessionStore,
    onHealthSignal: (Boolean, String?) -> Unit = { _, _ -> },
): ResQApi {
    val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val original = chain.request()
            val target = serverConfig.currentBaseUrl().toHttpUrlOrNull()
            val rewrittenUrl = if (target != null) {
                original.url.newBuilder()
                    .scheme(target.scheme)
                    .host(target.host)
                    .port(target.port)
                    .build()
            } else {
                original.url
            }
            val pinned = original.header("Authorization")?.removePrefix("Bearer ")
            val token = pinned ?: runBlocking { session.token() }
            val request = original.newBuilder()
                .url(rewrittenUrl)
                .apply { if (token != null) header("Authorization", "Bearer $token") }
                .build()
            val response = try {
                chain.proceed(request)
            } catch (e: java.io.IOException) {
                if (!chain.call().isCanceled()) {
                    onHealthSignal(false, BackendErrorFormatter.formatThrowable(e))
                }
                throw e
            }
            if (response.code in TRANSIENT_TUNNEL_OR_SERVER_CODES) {
                onHealthSignal(false, BackendErrorFormatter.formatHttpError(response.code))
            } else {
                onHealthSignal(true, null)
            }
            // Clear only if the rejected token is still the stored one.
            if (response.code == 401 && token != null) runBlocking { session.clearIf(token) }
            response
        }.build()
    serverConfig.registerConnectionPool(client.connectionPool)
    return Retrofit.Builder().baseUrl(BuildConfig.BASE_URL).client(client)
        .addConverterFactory(GsonConverterFactory.create()).build()
        .create(ResQApi::class.java)
}

private val TRANSIENT_TUNNEL_OR_SERVER_CODES = setOf(502, 503, 504, 530)
