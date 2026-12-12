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
    @SerializedName("hazard_penalties_applied") val hazardPenaltiesApplied: Boolean = false,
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
    @SerializedName("segment_ids") val segmentIds: List<String> = emptyList(),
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

data class AvailabilityUpdateRequest(
    @SerializedName("alerts_enabled") val alertsEnabled: Boolean,
    @SerializedName("available_to_assist") val availableToAssist: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("accuracy_m") val accuracyM: Double? = null,
    @SerializedName("location_captured_at") val locationCapturedAt: String? = null,
)
data class TokenRegistrationRequest(@SerializedName("fcm_token") val fcmToken: String?)
data class AvailabilityOut(
    @SerializedName("alerts_enabled") val alertsEnabled: Boolean,
    @SerializedName("available_to_assist") val availableToAssist: Boolean,
    @SerializedName("has_location") val hasLocation: Boolean,
    @SerializedName("has_fcm_token") val hasFcmToken: Boolean,
    @SerializedName("location_updated_at") val locationUpdatedAt: String?,
    @SerializedName("accuracy_m") val accuracyM: Double?,
)
data class NotificationConfirmIn(
    @SerializedName("notification_id") val notificationId: String? = null,
    @SerializedName("sos_id") val sosId: String? = null,
)
data class VerifiedHazardBrief(
    val id: String,
    val category: String,
    val severity: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    @SerializedName("distance_km") val distanceKm: Double,
)
data class NearbyEmergencySummary(
    @SerializedName("sos_id") val sosId: String,
    @SerializedName("event_id") val eventId: String,
    val category: String,
    val headcount: Int,
    @SerializedName("distance_km") val distanceKm: Double,
    @SerializedName("lifecycle_status") val lifecycleStatus: String,
    @SerializedName("my_responder_status") val myResponderStatus: String?,
    @SerializedName("responders_count") val respondersCount: Int,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("expires_at") val expiresAt: String,
)
data class NearbyEmergencyDetail(
    @SerializedName("sos_id") val sosId: String,
    @SerializedName("event_id") val eventId: String,
    val category: String,
    val headcount: Int,
    val notes: String?,
    @SerializedName("distance_km") val distanceKm: Double,
    @SerializedName("location_freshness_s") val locationFreshnessS: Int?,
    @SerializedName("location_stale") val locationStale: Boolean,
    @SerializedName("location_is_last_known") val locationIsLastKnown: Boolean,
    @SerializedName("approx_latitude") val approxLatitude: Double?,
    @SerializedName("approx_longitude") val approxLongitude: Double?,
    val latitude: Double?,
    val longitude: Double?,
    @SerializedName("responders_count") val respondersCount: Int,
    @SerializedName("max_responders") val maxResponders: Int,
    @SerializedName("lifecycle_status") val lifecycleStatus: String,
    @SerializedName("my_responder_status") val myResponderStatus: String?,
    @SerializedName("accepted_at") val acceptedAt: String?,
    @SerializedName("created_at") val createdAt: String,
    @SerializedName("expires_at") val expiresAt: String,
    @SerializedName("safety_warning") val safetyWarning: String,
    @SerializedName("nearby_verified_hazards") val nearbyVerifiedHazards: List<VerifiedHazardBrief>,
)
data class ResponderStatusUpdate(val status: String)
data class CreatorResponderBrief(
    @SerializedName("responder_name") val responderName: String,
    val status: String,
    @SerializedName("accepted_at") val acceptedAt: String,
    @SerializedName("updated_at") val updatedAt: String,
    @SerializedName("verification_note") val verificationNote: String,
)
data class CommunityStatusEventOut(
    @SerializedName("from_status") val fromStatus: String?,
    @SerializedName("to_status") val toStatus: String,
    val note: String?,
    @SerializedName("created_at") val createdAt: String,
)
data class SosCreatorProgressOut(
    @SerializedName("sos_id") val sosId: String,
    @SerializedName("event_id") val eventId: String,
    @SerializedName("lifecycle_status") val lifecycleStatus: String,
    @SerializedName("eligible_count") val eligibleCount: Int,
    @SerializedName("notification_attempts") val notificationAttempts: Int,
    @SerializedName("sent_count") val sentCount: Int,
    @SerializedName("confirmed_delivery_count") val confirmedDeliveryCount: Int,
    @SerializedName("failed_count") val failedCount: Int,
    @SerializedName("accepted_responders_count") val acceptedRespondersCount: Int,
    val responders: List<CreatorResponderBrief>,
    @SerializedName("status_history") val statusHistory: List<CommunityStatusEventOut>,
    @SerializedName("expires_at") val expiresAt: String,
)
data class SafeZone(
    val id: String,
    val name: String,
    val description: String,
    val latitude: Double,
    val longitude: Double,
    @SerializedName("radius_m") val radiusM: Double,
    val accessibility: String,
    @SerializedName("is_verified") val isVerified: Boolean,
    @SerializedName("is_active") val isActive: Boolean,
    @SerializedName("is_demo") val isDemo: Boolean,
    @SerializedName("verified_at") val verifiedAt: String,
    @SerializedName("updated_at") val updatedAt: String,
)
data class SafeZonePage(val items: List<SafeZone>, val total: Int)
data class BlockedRoad(
    @SerializedName("hazard_id") val hazardId: String,
    @SerializedName("segment_id") val segmentId: String,
    val category: String,
    val severity: String,
    val reason: String,
    @SerializedName("verification_status") val verificationStatus: String,
    @SerializedName("is_blocked") val isBlocked: Boolean,
    val coordinates: List<List<Double>>,
    @SerializedName("updated_at") val updatedAt: String,
)
data class BlockedRoadPage(
    val items: List<BlockedRoad>,
    val total: Int,
    @SerializedName("graph_available") val graphAvailable: Boolean,
)
data class AdminSosItem(
    val id: String,
    val category: String,
    val headcount: Int,
    val notes: String?,
    val latitude: Double?,
    val longitude: Double?,
    @SerializedName("accuracy_m") val accuracyM: Double?,
    @SerializedName("location_captured_at") val locationCapturedAt: String?,
    @SerializedName("location_is_last_known") val locationIsLastKnown: Boolean,
    @SerializedName("created_at") val createdAt: String,
    val status: String,
    @SerializedName("sender_id") val senderId: String,
    @SerializedName("sender_name") val senderName: String?,
    @SerializedName("location_age_s") val locationAgeS: Int?,
    @SerializedName("location_stale") val locationStale: Boolean,
)
data class AdminSosPage(val items: List<AdminSosItem>, val total: Int)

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
    @GET("api/v1/community/availability") suspend fun communityAvailability(): AvailabilityOut
    @PUT("api/v1/community/availability") suspend fun updateCommunityAvailability(@Body body: AvailabilityUpdateRequest): AvailabilityOut
    @PUT("api/v1/community/fcm-token") suspend fun registerFcmToken(@Body body: TokenRegistrationRequest): AvailabilityOut
    @DELETE("api/v1/community/fcm-token") suspend fun revokeFcmToken(): AvailabilityOut
    @POST("api/v1/community/notifications/confirm") suspend fun confirmCommunityNotification(@Body body: NotificationConfirmIn): Map<String, String>
    @GET("api/v1/community/emergencies") suspend fun myNearbyEmergencies(): List<NearbyEmergencySummary>
    @GET("api/v1/community/emergencies/{sosId}") suspend fun nearbyEmergencyDetail(@Path("sosId") sosId: String): NearbyEmergencyDetail
    @POST("api/v1/community/emergencies/{sosId}/accept") suspend fun acceptNearbyEmergency(@Path("sosId") sosId: String): NearbyEmergencyDetail
    @POST("api/v1/community/emergencies/{sosId}/status") suspend fun updateResponderStatus(
        @Path("sosId") sosId: String,
        @Body body: ResponderStatusUpdate,
    ): NearbyEmergencyDetail
    @POST("api/v1/community/emergencies/{sosId}/cancel") suspend fun cancelResponderAssistance(@Path("sosId") sosId: String): NearbyEmergencyDetail
    @POST("api/v1/community/emergencies/{sosId}/route") suspend fun routeToNearbyEmergency(
        @Path("sosId") sosId: String,
        @Body body: RouteRequest,
    ): Route
    @GET("api/v1/community/sos/{sosId}/progress") suspend fun sosCreatorProgress(@Path("sosId") sosId: String): SosCreatorProgressOut
    @POST("api/v1/community/sos/{sosId}/resolve") suspend fun resolveCommunitySos(@Path("sosId") sosId: String): SosCreatorProgressOut
    @GET("api/v1/safe-zones") suspend fun safeZones(
        @Query("min_lat") minLat: Double = -90.0,
        @Query("max_lat") maxLat: Double = 90.0,
        @Query("min_lon") minLon: Double = -180.0,
        @Query("max_lon") maxLon: Double = 180.0,
    ): SafeZonePage
    @GET("api/v1/roads/blocked") suspend fun blockedRoads(
        @Query("min_lat") minLat: Double = -90.0,
        @Query("max_lat") maxLat: Double = 90.0,
        @Query("min_lon") minLon: Double = -180.0,
        @Query("max_lon") maxLon: Double = 180.0,
    ): BlockedRoadPage
    @GET("api/v1/sos") suspend fun adminSosList(@Query("limit") limit: Int = 100): AdminSosPage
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
                val path = original.url.encodedPath
                val isRoutingOrStreamPoll = path.contains("/api/v1/routes/") || path.endsWith("/api/v1/hazards/revision")
                if (!chain.call().isCanceled() && !isRoutingOrStreamPoll) {
                    onHealthSignal(false, BackendErrorFormatter.formatThrowable(e))
                }
                throw e
            }
            if (response.code in TRANSIENT_TUNNEL_OR_SERVER_CODES) {
                onHealthSignal(false, BackendErrorFormatter.formatHttpError(response.code))
            } else {
                ServerClock.recordServerTime(
                    response.header("X-ResQ-Server-Date"),
                    response.header("Date"),
                )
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
