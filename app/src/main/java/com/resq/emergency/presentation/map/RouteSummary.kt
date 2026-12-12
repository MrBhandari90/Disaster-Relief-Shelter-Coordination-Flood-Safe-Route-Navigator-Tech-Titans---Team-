package com.resq.emergency.presentation.map

import androidx.compose.runtime.Composable
import com.resq.emergency.core.ui.InfoCard
import com.resq.emergency.data.Route
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private fun distance(metres: Double) =
    if (metres < 1000) "${metres.roundToInt()} m" else String.format(Locale.US, "%.1f km", metres / 1000)

private fun utc(value: String) = value.take(16).replace('T', ' ') + " UTC"

@Composable
fun RouteSummary(route: Route) {
    InfoCard(
        (if (route.isDemo) "DEMO DATA · " else "") + route.shelterName,
        listOfNotNull(
            "This route is not guaranteed to be safe.",
            route.safety.warning,
            route.safety.summary,
            "Route distance: ${distance(route.distanceM)}",
            route.durationS?.let {
                "Estimated time: about ${ceil(it / 60.0).toInt()} min" +
                    (route.durationBasis?.let { basis -> " ($basis)" } ?: "")
            },
            if (route.originSnapM > 20) "The route starts at a road about ${distance(route.originSnapM)} from you." else null,
            if (route.destinationSnapM > 20) "The route ends about ${distance(route.destinationSnapM)} from the shelter." else null,
            route.shelterAddress,
            "Beds available: ${route.availableBeds ?: "Not reported"}",
            "Calculated: ${utc(route.calculatedAt)}",
            route.safety.hazardDataUpdatedAt?.let { "Hazard data updated: ${utc(it)}" },
            route.graph.sourceDate?.let { "Road data date: $it" },
            route.graph.attribution,
        ).joinToString("\n"),
    )
}
