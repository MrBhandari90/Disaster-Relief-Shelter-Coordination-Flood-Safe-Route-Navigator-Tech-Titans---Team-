package com.resq.emergency.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.data.User
import com.resq.emergency.presentation.shelters.SheltersScreen
import com.resq.emergency.presentation.assistant.AssistantScreen
import com.resq.emergency.presentation.home.HomeScreen
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.presentation.hazards.HazardReportScreen
import com.resq.emergency.presentation.hazards.HazardViewModel
import com.resq.emergency.presentation.map.MapScreen
import com.resq.emergency.presentation.profile.ProfileScreen
import com.resq.emergency.presentation.sos.SosScreen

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
        NavHost(
            nav, Destination.Home.route, Modifier.padding(insets),
            enterTransition = { fadeIn() }, exitTransition = { fadeOut() },
        ) {
            composable("home") { HomeScreen(onOpenShelters = { nav.navigate("shelters") }) }
            composable("shelters") { SheltersScreen() }
            composable("map") {
                MapScreen(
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
            composable("assistant") { AssistantScreen() }
            composable("profile") { ProfileScreen(user, onLogout) }
        }
    }
}
