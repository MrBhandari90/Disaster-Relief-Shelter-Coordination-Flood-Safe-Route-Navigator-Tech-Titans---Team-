package com.resq.emergency.presentation.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import com.resq.emergency.data.Hazard
import com.resq.emergency.data.Route
import com.resq.emergency.data.Shelter
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

const val SHELTER_LAYER = "resq-shelters"
private const val SHELTERS = "resq-shelter-source"
private const val SELECTED_SHELTERS = "resq-selected-shelter-source"
private const val USER = "resq-user-source"
private const val SOS_MARKER = "resq-sos-source"
private const val ROUTE = "resq-route-source"
private const val DESTINATION = "resq-destination-source"
private const val HAZARDS = "resq-hazard-source"
private const val PIN = "resq-pin-source"
const val HAZARD_LAYER = "resq-hazards"

/** Symbols differ in shape as well as color. */
enum class Marker { OPEN, CLOSED, USER, HAZARD_VERIFIED, HAZARD_PENDING, PIN, SOS }

fun markerBitmap(marker: Marker, density: Float): Bitmap {
    val size = (32 * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val c = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun circle(radius: Float, color: Long) {
        paint.style = Paint.Style.FILL
        paint.color = color.toInt()
        canvas.drawCircle(c, c, radius, paint)
    }
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Long) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size * 0.1f
        paint.color = color.toInt()
        canvas.drawLine(x1 * size, y1 * size, x2 * size, y2 * size, paint)
    }
    fun triangle(inset: Float): Path = Path().apply {
        moveTo(c, size * inset)
        lineTo(size * (1 - inset * 0.6f), size * 0.9f)
        lineTo(size * inset * 0.6f, size * 0.9f)
        close()
    }
    when (marker) {
        // Verified: solid emergency red triangle with "!". Pending: amber dashed triangle.
        Marker.HAZARD_VERIFIED -> {
            paint.style = Paint.Style.FILL; paint.color = 0xFFFFFFFF.toInt(); canvas.drawPath(triangle(0.02f), paint)
            paint.color = 0xFFD32F2F.toInt(); canvas.drawPath(triangle(0.16f), paint)
            line(0.5f, 0.42f, 0.5f, 0.64f, 0xFFFFFFFF)
            paint.style = Paint.Style.FILL; paint.color = 0xFFFFFFFF.toInt(); canvas.drawCircle(c, size * 0.75f, size * 0.05f, paint)
        }
        Marker.HAZARD_PENDING -> {
            paint.style = Paint.Style.FILL; paint.color = 0xE6FFFFFF.toInt(); canvas.drawPath(triangle(0.1f), paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = size * 0.08f
            paint.color = 0xFFD97706.toInt(); paint.pathEffect = DashPathEffect(floatArrayOf(size * 0.12f, size * 0.07f), 0f)
            canvas.drawPath(triangle(0.1f), paint)
            paint.pathEffect = null
            paint.style = Paint.Style.FILL; canvas.drawCircle(c, size * 0.6f, size * 0.05f, paint)
        }
        Marker.PIN -> {
            circle(c * 0.8f, 0xFF15171A); circle(c * 0.62f, 0xFFFFB300); circle(c * 0.22f, 0xFF15171A)
        }
        Marker.OPEN -> {
            circle(c, 0xFFFFFFFF); circle(c * 0.85f, 0xFF2E7D32)
            line(0.28f, 0.52f, 0.44f, 0.68f, 0xFFFFFFFF)
            line(0.42f, 0.68f, 0.73f, 0.35f, 0xFFFFFFFF)
        }
        Marker.CLOSED -> {
            circle(c, 0xFF626B78); circle(c * 0.8f, 0xFFFFFFFF)
            line(0.33f, 0.33f, 0.67f, 0.67f, 0xFF626B78)
            line(0.33f, 0.67f, 0.67f, 0.33f, 0xFF626B78)
        }
        Marker.USER -> { circle(c * 0.75f, 0xFF15171A); circle(c * 0.62f, 0xFFFFFFFF); circle(c * 0.38f, 0xFF1565C0) }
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

private fun symbols(layerId: String, sourceId: String) = SymbolLayer(layerId, sourceId).withProperties(
    PropertyFactory.iconImage(Expression.get("icon")),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true),
)


fun Style.addResQLayers(density: Float) {
    Marker.entries.forEach { addImage(it.name, markerBitmap(it, density)) }
    addSource(GeoJsonSource(SHELTERS))
    addSource(GeoJsonSource(SELECTED_SHELTERS))
    addSource(GeoJsonSource(USER))
    addSource(GeoJsonSource(SOS_MARKER))
    addSource(GeoJsonSource(ROUTE))
    addSource(GeoJsonSource(DESTINATION))
    addSource(GeoJsonSource(HAZARDS))
    addSource(GeoJsonSource(PIN))
    // Added first so that shelter and user markers stay on top.
    addLayer(LineLayer("resq-route-casing", ROUTE).withProperties(
        PropertyFactory.lineColor("#0D47A1"),
        PropertyFactory.lineWidth(8.5f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    ))
    addLayer(LineLayer("resq-route", ROUTE).withProperties(
        PropertyFactory.lineColor("#42A5F5"),
        PropertyFactory.lineWidth(5f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    ))
    addLayer(CircleLayer("resq-destination", DESTINATION).withProperties(
        PropertyFactory.circleRadius(24f),
        PropertyFactory.circleColor("#FFB300"),
        PropertyFactory.circleOpacity(0.6f),
        PropertyFactory.circleStrokeWidth(3f),
        PropertyFactory.circleStrokeColor("#111111"),
    ))
    addLayer(CircleLayer("resq-selected", SELECTED_SHELTERS).withProperties(
        PropertyFactory.circleRadius(22f),
        PropertyFactory.circleColor("#1565C0"),
        PropertyFactory.circleOpacity(0.25f),
        PropertyFactory.circleStrokeWidth(2.5f),
        PropertyFactory.circleStrokeColor("#1565C0"),
    ))
    addLayer(symbols(HAZARD_LAYER, HAZARDS))
    addLayer(symbols(SHELTER_LAYER, SHELTERS))
    addLayer(symbols("resq-pin", PIN))
    addLayer(symbols("resq-sos", SOS_MARKER))
    addLayer(symbols("resq-user", USER))
}

private fun feature(longitude: Double, latitude: Double, marker: Marker) =
    Feature.fromGeometry(Point.fromLngLat(longitude, latitude)).apply {
        addStringProperty("icon", marker.name)
    }

fun Style.showShelters(shelters: List<Shelter>) {
    val features = shelters.filter { it.hasValidLocation }.map {
        feature(it.longitude!!, it.latitude!!, if (it.isOpen) Marker.OPEN else Marker.CLOSED)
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

fun Style.showUser(latitude: Double?, longitude: Double?) {
    val features = if (latitude != null && longitude != null) {
        listOf(feature(longitude, latitude, Marker.USER))
    } else emptyList()
    getSourceAs<GeoJsonSource>(USER)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

fun Style.showEmergencySos(latitude: Double?, longitude: Double?) {
    val features = if (latitude != null && longitude != null) {
        listOf(feature(longitude, latitude, Marker.SOS))
    } else emptyList()
    getSourceAs<GeoJsonSource>(SOS_MARKER)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

/** Draws the server's road geometry and highlights the destination; null removes both. */
fun Style.showRoute(route: Route?) {
    val line = route?.let {
        Feature.fromGeometry(LineString.fromLngLats(
            it.geometry.coordinates.map { c -> Point.fromLngLat(c[0], c[1]) },
        ))
    }
    val destination = route?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) }
    getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(line)))
    getSourceAs<GeoJsonSource>(DESTINATION)
        ?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(destination)))
}

/** Verified hazards and, visibly different, pending reports. Rejected or expired are never drawn. */
fun Style.showHazards(hazards: List<Hazard>) {
    val features = hazards.filter { it.status == "VERIFIED" || it.status == "PENDING" }.map {
        feature(it.longitude, it.latitude,
            if (it.status == "VERIFIED") Marker.HAZARD_VERIFIED else Marker.HAZARD_PENDING)
            .apply { addStringProperty("hazard_id", it.id) }
    }
    getSourceAs<GeoJsonSource>(HAZARDS)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

fun Style.showPin(latitude: Double?, longitude: Double?) {
    val features = if (latitude != null && longitude != null) listOf(feature(longitude, latitude, Marker.PIN))
    else emptyList()
    getSourceAs<GeoJsonSource>(PIN)?.setGeoJson(FeatureCollection.fromFeatures(features))
}
