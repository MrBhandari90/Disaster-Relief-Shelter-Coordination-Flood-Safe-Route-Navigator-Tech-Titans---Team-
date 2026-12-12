package com.resq.emergency.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.data.AndroidConnectivityRepository
import com.resq.emergency.data.User
import com.resq.emergency.data.sos.Delivery
import com.resq.emergency.presentation.assistant.AssistantScreen
import com.resq.emergency.presentation.hazards.HazardReportScreen
import com.resq.emergency.presentation.hazards.HazardViewModel
import com.resq.emergency.presentation.home.HomeScreen
import com.resq.emergency.presentation.map.MapScreen
import com.resq.emergency.presentation.profile.ProfileScreen
import com.resq.emergency.presentation.shelters.SheltersScreen
import com.resq.emergency.presentation.sos.SosScreen
import kotlinx.coroutines.delay

private enum class Destination(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Filled.Home),
    Map("map", "Map", Icons.Filled.Place),
    Sos("sos", "SOS", Icons.Filled.Warning),
    Assistant("assistant", "Assistant", Icons.Filled.Face),
    Profile("profile", "Profile", Icons.Filled.Person),
}

@Composable
fun ResQApp(user: User, onLogout: () -> Unit) {
    val nav = rememberNavController()
    // Created here (not inside a destination) so the map and report screens share one instance.
    val hazards: HazardViewModel = viewModel()
    LaunchedEffect(user.id) { hazards.bind(user.id) }
    val app = LocalContext.current.applicationContext as ResQApplication
    val reachable by app.serverReachable.collectAsStateWithLifecycle()
    val health by app.backendHealth.collectAsStateWithLifecycle()
    val baseUrl by app.serverConfig.baseUrl.collectAsStateWithLifecycle()
    val alerts by remember(user.id) { app.sos.observe(user.id) }.collectAsStateWithLifecycle(emptyList())
    val reports by remember(user.id) { app.hazardOutbox.observe(user.id) }.collectAsStateWithLifecycle(emptyList())
    val online by remember { AndroidConnectivityRepository(app).isOnline }.collectAsStateWithLifecycle(true)
    val lifecycleOwner = LocalLifecycleOwner.current
    // While visible: send and refresh now, after a network or URL change, and every minute.
    // This also covers a LAN server that Android does not report as "online".
    LaunchedEffect(lifecycleOwner, online, baseUrl) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                app.sync()
                delay(60_000)
            }
        }
    }
    val waiting = alerts.count { it.delivery == Delivery.PENDING } + reports.count { it.delivery == Delivery.PENDING }
    val failed = alerts.count { it.delivery == Delivery.FAILED } + reports.count { it.delivery == Delivery.FAILED }
    val status = listOfNotNull(
        if (reachable == false) (health?.errorDetail ?: "ResQ server unreachable. Saved data may be outdated.") else null,
        if (waiting > 0) "$waiting waiting to send (not received yet)." else null,
        if (failed > 0) "$failed refused by the server. See SOS or Report." else null,
    ).joinToString(" ")
    val entry by nav.currentBackStackEntryAsState()
    Scaffold(bottomBar = {
        NavigationBar {
            Destination.entries.forEach { item ->
                NavigationBarItem(
                    selected = entry?.destination?.hierarchy?.any { it.route == item.route } == true,
                    onClick = {
                        nav.navigate(item.route) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            // Restoring Home would reopen screens pushed on top of it.
                            restoreState = item != Destination.Home
                        }
                    },
                    icon = {
                        if (item == Destination.Sos) Icon(
                            item.icon, null,
                            Modifier.background(MaterialTheme.colorScheme.primary, CircleShape).padding(Spacing.s),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        ) else Icon(item.icon, null)
                    },
                    label = { Text(item.label, maxLines = 1) },
                )
            }
        }
    }) { insets ->
        Column(Modifier.padding(insets)) {
            if (status.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Text(status, Modifier.fillMaxWidth().padding(Spacing.s), style = MaterialTheme.typography.bodySmall)
            }
            NavHost(
                nav, Destination.Home.route, Modifier.weight(1f),
                enterTransition = { fadeIn() }, exitTransition = { fadeOut() },
            ) {
                composable("home") { HomeScreen(onOpenShelters = { nav.navigate("shelters") }) }
                composable("shelters") { SheltersScreen() }
                composable("map") {
                    MapScreen(
                        userId = user.id,
                        onOpenShelters = { nav.navigate("shelters") },
                        hazards = hazards,
                        onReportHazard = { nav.navigate("report") { launchSingleTop = true } },
                        onPinFinished = { nav.navigate("report") { launchSingleTop = true } },
                    )
                }
                composable("report") {
                    HazardReportScreen(hazards, onPickOnMap = { nav.navigate("map") { launchSingleTop = true } })
                }
                composable("sos") { SosScreen(user) }
                composable("assistant") {
                    AssistantScreen(user, onOpenSos = { nav.navigate("sos") { launchSingleTop = true } })
                }
                composable("profile") { ProfileScreen(user, onLogout) }
            }
        }
    }
}
