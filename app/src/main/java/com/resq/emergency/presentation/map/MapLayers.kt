package com.resq.emergency.presentation.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.resq.emergency.data.BlockedRoad
import com.resq.emergency.data.Hazard
import com.resq.emergency.data.Route
import com.resq.emergency.data.SafeZone
import com.resq.emergency.data.Shelter
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon

const val SHELTER_LAYER = "resq-shelters"
const val SAFE_ZONE_LAYER = "resq-safe-zones"
const val SAFE_ZONE_POLYGON_LAYER = "resq-safe-zone-polygons"
const val HAZARD_LAYER = "resq-hazards"
const val BLOCKED_ROAD_LAYER = "resq-blocked-roads"
const val HAZARD_ROAD_LAYER = "resq-hazard-roads"
const val SOS_LAYER = "resq-sos"

private const val SHELTERS = "resq-shelter-source"
private const val SELECTED_SHELTERS = "resq-selected-shelter-source"
private const val SAFE_ZONES = "resq-safe-zone-source"
private const val SAFE_ZONE_POLYGONS = "resq-safe-zone-polygon-source"
private const val USER = "resq-user-source"
private const val USER_ACCURACY = "resq-user-accuracy-source"
private const val SOS_MARKER = "resq-sos-source"
private const val ROUTE = "resq-route-source"
private const val DESTINATION = "resq-destination-source"
private const val HAZARDS = "resq-hazard-source"
private const val BLOCKED_ROADS = "resq-blocked-road-source"
private const val HAZARD_ROADS = "resq-hazard-road-source"
private const val PIN = "resq-pin-source"
private const val PREVIOUS_ROUTE = "resq-previous-route-source"

/** Core map marker symbols (distinct shapes + colors). */
enum class Marker {
    SHELTER_AVAILABLE,
    SHELTER_LIMITED,
    SHELTER_FULL,
    SHELTER_CLOSED,
    SAFE_ZONE,
    USER,
    PIN,
    SOS,
}

data class MapLayerFilters(
    val showShelters: Boolean = true,
    val showSafeZones: Boolean = true,
    val showHazards: Boolean = true,
    val showBlockedRoads: Boolean = true,
    val verifiedOnly: Boolean = false,
    val showSos: Boolean = true,
)

fun shelterMarker(shelter: Shelter): Marker {
    if (!shelter.isOpen) return Marker.SHELTER_CLOSED
    val beds = shelter.resources.beds
    return when {
        beds == null -> Marker.SHELTER_AVAILABLE
        beds.available <= 0 -> Marker.SHELTER_FULL
        beds.available <= 5 || (beds.total > 0 && beds.available * 5 <= beds.total) -> Marker.SHELTER_LIMITED
        else -> Marker.SHELTER_AVAILABLE
    }
}

private fun severityColor(severity: String): Int = when (severity.uppercase()) {
    "LOW" -> 0xFFFBC02D.toInt()       // Yellow
    "MODERATE" -> 0xFFF57C00.toInt()  // Orange
    "HIGH" -> 0xFFD32F2F.toInt()      // Red
    "CRITICAL" -> 0xFF8E0000.toInt()  // Dark Red
    else -> 0xFFF57C00.toInt()
}

private fun categoryGlyph(category: String): String = when (category.uppercase()) {
    "FLOOD" -> "F"
    "ROAD_BLOCKAGE" -> "X"
    "DAMAGED_BUILDING" -> "B"
    "FALLEN_TREE" -> "T"
    "BRIDGE_DAMAGE" -> "R"
    "ELECTRICAL_HAZARD" -> "E"
    "LANDSLIDE" -> "L"
    "DEBRIS" -> "D"
    else -> "!"
}

fun markerBitmap(marker: Marker, density: Float): Bitmap {
    val size = (34 * density).toInt().coerceAtLeast(32)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val c = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun circle(radius: Float, color: Long) {
        paint.style = Paint.Style.FILL
        paint.color = color.toInt()
        canvas.drawCircle(c, c, radius, paint)
    }

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Long, widthFactor: Float = 0.1f) {
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = size * widthFactor
        paint.color = color.toInt()
        canvas.drawLine(x1 * size, y1 * size, x2 * size, y2 * size, paint)
    }

    when (marker) {
        Marker.SHELTER_AVAILABLE -> {
            circle(c * 0.94f, 0xFFFFFFFF)
            circle(c * 0.80f, 0xFF2E7D32)
            line(0.30f, 0.52f, 0.45f, 0.67f, 0xFFFFFFFF)
            line(0.45f, 0.67f, 0.72f, 0.36f, 0xFFFFFFFF)
        }
        Marker.SHELTER_LIMITED -> {
            circle(c * 0.94f, 0xFFFFFFFF)
            circle(c * 0.80f, 0xFFED6C02)
            line(0.50f, 0.30f, 0.50f, 0.54f, 0xFFFFFFFF)
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(c, size * 0.68f, size * 0.06f, paint)
        }
        Marker.SHELTER_FULL -> {
            circle(c * 0.94f, 0xFFFFFFFF)
            circle(c * 0.80f, 0xFFD32F2F)
            line(0.30f, 0.50f, 0.70f, 0.50f, 0xFFFFFFFF)
        }
        Marker.SHELTER_CLOSED -> {
            circle(c * 0.94f, 0xFF626B78)
            circle(c * 0.78f, 0xFFFFFFFF)
            line(0.34f, 0.34f, 0.66f, 0.66f, 0xFF626B78)
            line(0.34f, 0.66f, 0.66f, 0.34f, 0xFF626B78)
        }
        Marker.SAFE_ZONE -> {
            val shield = Path().apply {
                moveTo(c, size * 0.10f)
                lineTo(size * 0.86f, size * 0.28f)
                lineTo(size * 0.80f, size * 0.68f)
                lineTo(c, size * 0.90f)
                lineTo(size * 0.20f, size * 0.68f)
                lineTo(size * 0.14f, size * 0.28f)
                close()
            }
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawPath(shield, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = size * 0.08f
            paint.color = 0xFF1B5E20.toInt()
            canvas.drawPath(shield, paint)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF1B5E20.toInt()
                textAlign = Paint.Align.CENTER
                textSize = size * 0.38f
                typeface = Typeface.DEFAULT_BOLD
            }
            canvas.drawText("S", c, size * 0.63f, textPaint)
        }
        Marker.PIN -> {
            circle(c * 0.8f, 0xFF15171A)
            circle(c * 0.62f, 0xFFFFB300)
            circle(c * 0.22f, 0xFF15171A)
        }
        Marker.USER -> {
            circle(c * 0.75f, 0xFF15171A)
            circle(c * 0.62f, 0xFFFFFFFF)
            circle(c * 0.38f, 0xFF1565C0)
        }
        Marker.SOS -> {
            circle(c * 0.96f, 0x33D32F2F)
            circle(c * 0.72f, 0xFFFFFFFF)
            circle(c * 0.58f, 0xFFD32F2F)
            line(0.5f, 0.34f, 0.5f, 0.54f, 0xFFFFFFFF)
            paint.style = Paint.Style.FILL
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(c, size * 0.65f, size * 0.06f, paint)
        }
    }
    return bitmap
}

fun hazardMarkerBitmap(status: String, severity: String, category: String, density: Float): Bitmap {
    val size = (34 * density).toInt().coerceAtLeast(32)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val c = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val fill = severityColor(severity)
    val isVerified = status == "VERIFIED"

    fun triangle(inset: Float): Path = Path().apply {
        moveTo(c, size * inset)
        lineTo(size * (1 - inset * 0.6f), size * 0.90f)
        lineTo(size * inset * 0.6f, size * 0.90f)
        close()
    }

    if (isVerified) {
        paint.style = Paint.Style.FILL
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawPath(triangle(0.03f), paint)
        paint.color = fill
        canvas.drawPath(triangle(0.14f), paint)
    } else {
        paint.style = Paint.Style.FILL
        paint.color = 0xEBFFFFFF.toInt()
        canvas.drawPath(triangle(0.08f), paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.08f
        paint.color = fill
        paint.pathEffect = DashPathEffect(floatArrayOf(size * 0.12f, size * 0.07f), 0f)
        canvas.drawPath(triangle(0.08f), paint)
        paint.pathEffect = null
    }

    val glyphColor = when {
        !isVerified -> fill
        severity.uppercase() == "LOW" -> 0xFF15171A.toInt()
        else -> 0xFFFFFFFF.toInt()
    }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = glyphColor
        textAlign = Paint.Align.CENTER
        textSize = size * 0.34f
        typeface = Typeface.DEFAULT_BOLD
    }
    canvas.drawText(categoryGlyph(category), c, size * 0.78f, textPaint)
    return bitmap
}

private fun symbols(layerId: String, sourceId: String) = SymbolLayer(layerId, sourceId).withProperties(
    PropertyFactory.iconImage(Expression.get("icon")),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true),
)

fun Style.addResQLayers(density: Float) {
    Marker.entries.forEach { addImage(it.name, markerBitmap(it, density)) }
    addSource(GeoJsonSource(SAFE_ZONE_POLYGONS))
    addSource(GeoJsonSource(USER_ACCURACY))
    addSource(GeoJsonSource(HAZARD_ROADS))
    addSource(GeoJsonSource(BLOCKED_ROADS))
    addSource(GeoJsonSource(PREVIOUS_ROUTE))
    addSource(GeoJsonSource(ROUTE))
    addSource(GeoJsonSource(DESTINATION))
    addSource(GeoJsonSource(SELECTED_SHELTERS))
    addSource(GeoJsonSource(SAFE_ZONES))
    addSource(GeoJsonSource(HAZARDS))
    addSource(GeoJsonSource(SHELTERS))
    addSource(GeoJsonSource(PIN))
    addSource(GeoJsonSource(SOS_MARKER))
    addSource(GeoJsonSource(USER))

    // Polygons (Safe zones & user accuracy ring)
    addLayer(
        FillLayer(SAFE_ZONE_POLYGON_LAYER, SAFE_ZONE_POLYGONS).withProperties(
            PropertyFactory.fillColor("#2E7D32"),
            PropertyFactory.fillOpacity(0.18f),
            PropertyFactory.fillOutlineColor("#1B5E20"),
        ),
    )
    addLayer(
        FillLayer("resq-user-accuracy-fill", USER_ACCURACY).withProperties(
            PropertyFactory.fillColor("#1565C0"),
            PropertyFactory.fillOpacity(0.16f),
        ),
    )
    addLayer(
        LineLayer("resq-user-accuracy-stroke", USER_ACCURACY).withProperties(
            PropertyFactory.lineColor("#1565C0"),
            PropertyFactory.lineOpacity(0.45f),
            PropertyFactory.lineWidth(1.5f),
        ),
    )

    // Road overlays (hazardous/blocked OSM segments + recommended route)
    addLayer(
        LineLayer(HAZARD_ROAD_LAYER, HAZARD_ROADS).withProperties(
            PropertyFactory.lineColor("#F57C00"),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineDasharray(arrayOf(2.0f, 1.5f)),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    addLayer(
        LineLayer("resq-blocked-roads-casing", BLOCKED_ROADS).withProperties(
            PropertyFactory.lineColor("#7F0000"),
            PropertyFactory.lineWidth(9.5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    addLayer(
        LineLayer(BLOCKED_ROAD_LAYER, BLOCKED_ROADS).withProperties(
            PropertyFactory.lineColor("#D32F2F"),
            PropertyFactory.lineWidth(6.5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    addLayer(
        LineLayer("resq-previous-route", PREVIOUS_ROUTE).withProperties(
            PropertyFactory.lineColor("#757575"),
            PropertyFactory.lineWidth(4.5f),
            PropertyFactory.lineDasharray(arrayOf(2.0f, 1.8f)),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    addLayer(
        LineLayer("resq-route-casing", ROUTE).withProperties(
            PropertyFactory.lineColor("#0D47A1"),
            PropertyFactory.lineWidth(8.5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    addLayer(
        LineLayer("resq-route", ROUTE).withProperties(
            PropertyFactory.lineColor("#42A5F5"),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        ),
    )
    addLayer(
        CircleLayer("resq-destination", DESTINATION).withProperties(
            PropertyFactory.circleRadius(24f),
            PropertyFactory.circleColor("#FFB300"),
            PropertyFactory.circleOpacity(0.55f),
            PropertyFactory.circleStrokeWidth(3f),
            PropertyFactory.circleStrokeColor("#111111"),
        ),
    )
    addLayer(
        CircleLayer("resq-selected", SELECTED_SHELTERS).withProperties(
            PropertyFactory.circleRadius(22f),
            PropertyFactory.circleColor("#1565C0"),
            PropertyFactory.circleOpacity(0.25f),
            PropertyFactory.circleStrokeWidth(2.5f),
            PropertyFactory.circleStrokeColor("#1565C0"),
        ),
    )

    // Interactive symbol markers rendered on top
    addLayer(symbols(SAFE_ZONE_LAYER, SAFE_ZONES))
    addLayer(symbols(HAZARD_LAYER, HAZARDS))
    addLayer(symbols(SHELTER_LAYER, SHELTERS))
    addLayer(symbols("resq-pin", PIN))
    addLayer(symbols(SOS_LAYER, SOS_MARKER))
    addLayer(symbols("resq-user", USER))
}

private fun feature(longitude: Double, latitude: Double, iconKey: String) =
    Feature.fromGeometry(Point.fromLngLat(longitude, latitude)).apply {
        addStringProperty("icon", iconKey)
    }

private fun circlePolygon(lat: Double, lon: Double, radiusMetres: Double, steps: Int = 36): Polygon {
    val earthR = 6_371_000.0
    val d = radiusMetres / earthR
    val latRad = Math.toRadians(lat)
    val lonRad = Math.toRadians(lon)
    val ring = ArrayList<Point>(steps + 1)
    for (i in 0..steps) {
        val bearing = 2.0 * Math.PI * (i % steps) / steps
        val pLat = asin(sin(latRad) * cos(d) + cos(latRad) * sin(d) * cos(bearing))
        val pLon = lonRad + atan2(
            sin(bearing) * sin(d) * cos(latRad),
            cos(d) - sin(latRad) * sin(pLat),
        )
        ring += Point.fromLngLat(Math.toDegrees(pLon), Math.toDegrees(pLat))
    }
    return Polygon.fromLngLats(listOf(ring))
}

fun Style.applyLayerFilters(filters: MapLayerFilters) {
    fun setVis(id: String, visible: Boolean) {
        getLayer(id)?.setProperties(PropertyFactory.visibility(if (visible) Property.VISIBLE else Property.NONE))
    }
    setVis(SHELTER_LAYER, filters.showShelters)
    setVis(SAFE_ZONE_LAYER, filters.showSafeZones)
    setVis(SAFE_ZONE_POLYGON_LAYER, filters.showSafeZones)
    setVis(HAZARD_LAYER, filters.showHazards)
    setVis(BLOCKED_ROAD_LAYER, filters.showBlockedRoads)
    setVis("resq-blocked-roads-casing", filters.showBlockedRoads)
    setVis(HAZARD_ROAD_LAYER, filters.showBlockedRoads)
    setVis(SOS_LAYER, filters.showSos)
}

fun Style.showShelters(shelters: List<Shelter>) {
    val features = shelters.filter { it.hasValidLocation }.map {
        feature(it.longitude!!, it.latitude!!, shelterMarker(it).name)
            .apply { addStringProperty("id", it.id) }
    }
    getSourceAs<GeoJsonSource>(SHELTERS)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

fun Style.showSelectedShelters(shelters: List<Shelter>) {
    val features = shelters.filter { it.hasValidLocation }.map {
        Feature.fromGeometry(Point.fromLngLat(it.longitude!!, it.latitude!!))
    }
    getSourceAs<GeoJsonSource>(SELECTED_SHELTERS)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

fun Style.showSafeZones(zones: List<SafeZone>) {
    val markers = zones.filter { it.isActive && it.isVerified }.map {
        feature(it.longitude, it.latitude, Marker.SAFE_ZONE.name).apply {
            addStringProperty("zone_id", it.id)
        }
    }
    val polygons = zones.filter { it.isActive && it.isVerified }.map {
        Feature.fromGeometry(circlePolygon(it.latitude, it.longitude, it.radiusM))
    }
    getSourceAs<GeoJsonSource>(SAFE_ZONES)?.setGeoJson(FeatureCollection.fromFeatures(markers))
    getSourceAs<GeoJsonSource>(SAFE_ZONE_POLYGONS)?.setGeoJson(FeatureCollection.fromFeatures(polygons))
}

fun Style.showBlockedRoads(roads: List<BlockedRoad>) {
    val blocked = mutableListOf<Feature>()
    val hazardSegs = mutableListOf<Feature>()
    roads.forEach { road ->
        if (road.coordinates.size < 2) return@forEach
        val line = LineString.fromLngLats(road.coordinates.map { Point.fromLngLat(it[0], it[1]) })
        val feat = Feature.fromGeometry(line).apply {
            addStringProperty("segment_id", road.segmentId)
            addStringProperty("hazard_id", road.hazardId)
        }
        if (road.isBlocked) blocked += feat else hazardSegs += feat
    }
    getSourceAs<GeoJsonSource>(BLOCKED_ROADS)?.setGeoJson(FeatureCollection.fromFeatures(blocked))
    getSourceAs<GeoJsonSource>(HAZARD_ROADS)?.setGeoJson(FeatureCollection.fromFeatures(hazardSegs))
}

fun Style.showUser(latitude: Double?, longitude: Double?, accuracyM: Float? = null) {
    val features = if (latitude != null && longitude != null) {
        listOf(feature(longitude, latitude, Marker.USER.name))
    } else emptyList()
    val accuracyFeatures = if (latitude != null && longitude != null && accuracyM != null && accuracyM > 0f) {
        listOf(Feature.fromGeometry(circlePolygon(latitude, longitude, accuracyM.toDouble().coerceIn(10.0, 1500.0))))
    } else emptyList()
    getSourceAs<GeoJsonSource>(USER)?.setGeoJson(FeatureCollection.fromFeatures(features))
    getSourceAs<GeoJsonSource>(USER_ACCURACY)?.setGeoJson(FeatureCollection.fromFeatures(accuracyFeatures))
}

fun Style.showEmergencySos(latitude: Double?, longitude: Double?, sosId: String = "active") {
    val items = if (latitude != null && longitude != null) {
        listOf(Triple(sosId, latitude, longitude))
    } else emptyList()
    showSosMarkers(items)
}

fun Style.showSosMarkers(points: List<Triple<String, Double, Double>>) {
    val features = points.map { (id, lat, lon) ->
        feature(lon, lat, Marker.SOS.name).apply { addStringProperty("sos_id", id) }
    }
    getSourceAs<GeoJsonSource>(SOS_MARKER)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

/** Draws the previous unsuitable route as a gray dashed line during hazard recalculation. */
fun Style.showPreviousRoute(route: Route?) {
    val line = route?.let {
        Feature.fromGeometry(
            LineString.fromLngLats(it.geometry.coordinates.map { c -> Point.fromLngLat(c[0], c[1]) }),
        )
    }
    getSourceAs<GeoJsonSource>(PREVIOUS_ROUTE)?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(line)))
}

/** Draws the server's road geometry and highlights the destination; null removes both. */
fun Style.showRoute(route: Route?) {
    val line = route?.let {
        Feature.fromGeometry(
            LineString.fromLngLats(it.geometry.coordinates.map { c -> Point.fromLngLat(c[0], c[1]) }),
        )
    }
    val destination = route?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }
    getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(line)))
    getSourceAs<GeoJsonSource>(DESTINATION)
        ?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(destination)))
}

/** Verified hazards and, visibly different, pending reports. Rejected or expired are never drawn. */
fun Style.showHazards(hazards: List<Hazard>, density: Float = 2.5f, verifiedOnly: Boolean = false) {
    val visible = hazards.filter {
        it.status == "VERIFIED" || (!verifiedOnly && it.status == "PENDING")
    }
    val features = visible.map { h ->
        val key = "HZ_${h.status}_${h.severity}_${h.category}"
        if (getImage(key) == null) {
            addImage(key, hazardMarkerBitmap(h.status, h.severity, h.category, density))
        }
        feature(h.longitude, h.latitude, key).apply { addStringProperty("hazard_id", h.id) }
    }
    getSourceAs<GeoJsonSource>(HAZARDS)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

fun Style.showPin(latitude: Double?, longitude: Double?) {
    val features = if (latitude != null && longitude != null) listOf(feature(longitude, latitude, Marker.PIN.name))
    else emptyList()
    getSourceAs<GeoJsonSource>(PIN)?.setGeoJson(FeatureCollection.fromFeatures(features))
}
