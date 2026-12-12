package com.resq.emergency.presentation.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.data.Route
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private fun distance(metres: Double) =
    if (metres < 1000) "${metres.roundToInt()} m" else String.format(Locale.US, "%.1f km", metres / 1000)

private fun utc(value: String) = value.take(16).replace('T', ' ') + " UTC"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteSummary(
    route: Route,
    lastHazardSyncAtMs: Long? = null,
    hazardOutdated: Boolean = false,
) {
    ResQSurfaceCard(tone = StatusTone.INFO) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(route.shelterName, style = MaterialTheme.typography.titleMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        route.shelterAddress,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (route.isDemo) {
                StatusBadge("Sample", StatusTone.INFO, icon = null)
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            MetricChip(Icons.AutoMirrored.Rounded.ArrowForward, distance(route.distanceM))
            route.durationS?.let { secs ->
                val basis = route.durationBasis?.let { " ($it)" } ?: ""
                MetricChip(Icons.Rounded.DateRange, "~${ceil(secs / 60.0).toInt()} min$basis")
            }
            MetricChip(Icons.Rounded.Home, "Beds: ${route.availableBeds ?: "Unreported"}")
        }

        StateBanner(
            tone = StatusTone.WARNING,
            title = "Route safety advisory",
            message = listOfNotNull(
                "Avoids known verified hazards, but road conditions change rapidly and this route is not guaranteed safe.",
                route.safety.warning.takeIf { it.isNotBlank() },
            ).joinToString(" "),
        )

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (route.safety.summary.isNotBlank()) {
                Text(route.safety.summary, style = MaterialTheme.typography.bodySmall)
            }
            if (route.originSnapM > 20) {
                Text(
                    "Starts on nearest road about ${distance(route.originSnapM)} from your location.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (route.destinationSnapM > 20) {
                Text(
                    "Ends about ${distance(route.destinationSnapM)} from the shelter entrance.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            HorizontalDivider(Modifier.padding(vertical = Spacing.xs), color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                listOfNotNull(
                    "Calculated: ${utc(route.calculatedAt)}",
                    lastHazardSyncAtMs?.let {
                        "Last hazard sync: ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it))}" +
                            if (hazardOutdated) " (outdated)" else ""
                    } ?: route.safety.hazardDataUpdatedAt?.let { "Hazards updated: ${utc(it)}" },
                    route.graph.attribution,
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricChip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.s, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}
