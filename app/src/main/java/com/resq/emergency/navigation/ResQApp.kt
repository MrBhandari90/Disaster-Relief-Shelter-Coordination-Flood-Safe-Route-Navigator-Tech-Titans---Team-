package com.resq.emergency.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.theme.Motion
import com.resq.emergency.core.theme.ResQTheme
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.UserFriendlyStatus
import com.resq.emergency.data.AndroidConnectivityRepository
import com.resq.emergency.data.User
import com.resq.emergency.data.community.NotificationDestination
import com.resq.emergency.data.sos.Delivery
import com.resq.emergency.presentation.assistant.AssistantScreen
import com.resq.emergency.presentation.community.NearbyEmergencyScreen
import com.resq.emergency.presentation.hazards.HazardReportScreen
import com.resq.emergency.presentation.hazards.HazardViewModel
import com.resq.emergency.presentation.home.HomeScreen
import com.resq.emergency.presentation.map.MapScreen
import com.resq.emergency.presentation.profile.ProfileScreen
import com.resq.emergency.presentation.shelters.SheltersScreen
import com.resq.emergency.presentation.sos.SosScreen
import kotlinx.coroutines.delay

private enum class Destination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    Home("home", "Home", Icons.Filled.Home, Icons.Outlined.Home),
    Map("map", "Map", Icons.Filled.Place, Icons.Outlined.Place),
    Sos("sos", "SOS", Icons.Filled.Warning, Icons.Outlined.Warning),
    Assistant("assistant", "Assistant", Icons.Filled.Face, Icons.Outlined.Face),
    Profile("profile", "Profile", Icons.Filled.Person, Icons.Outlined.Person),
}

@Composable
fun ResQApp(user: User, onLogout: () -> Unit) {
    val nav = rememberNavController()
    // Created here (not inside a destination) so the map and report screens share one instance.
    val hazards: HazardViewModel = viewModel()
    LaunchedEffect(user.id) { hazards.bind(user.id) }
    val app = LocalContext.current.applicationContext as ResQApplication
    val reachable by app.serverReachable.collectAsStateWithLifecycle()
    val baseUrl by app.serverConfig.baseUrl.collectAsStateWithLifecycle()
    val alerts by remember(user.id) { app.sos.observe(user.id) }.collectAsStateWithLifecycle(emptyList())
    val reports by remember(user.id) { app.hazardOutbox.observe(user.id) }.collectAsStateWithLifecycle(emptyList())
    val hazardMap by hazards.map.collectAsStateWithLifecycle()
    val online by remember { AndroidConnectivityRepository(app).isOnline }.collectAsStateWithLifecycle(true)
    val nearbyEmergencies by app.community.activeEmergencies.collectAsStateWithLifecycle()
    val pendingDest by app.community.pendingDestination.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val reducedMotion = Motion.reducedMotion()
    var profileInitialTab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(user.id) { app.community.bindUser(user.id) }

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
    val verifiedHazardCount = hazardMap.items.count { it.status == "VERIFIED" }
    val statusBanner = UserFriendlyStatus.bannerMessage(reachable, online, waiting, failed)

    val entry by nav.currentBackStackEntryAsState()
    val transitionDuration = if (reducedMotion) 0 else Motion.FAST_MS

    fun navigateTopLevel(route: String) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = route != Destination.Home.route && route != Destination.Profile.route
        }
    }

    LaunchedEffect(pendingDest) {
        when (val dest = pendingDest) {
            is NotificationDestination.NearbyEmergency -> {
                nav.navigate("community/${dest.sosId}") { launchSingleTop = true }
                app.community.consumePendingDestination()
            }
            is NotificationDestination.CreatorSos -> {
                navigateTopLevel("sos")
                app.community.consumePendingDestination()
            }
            null -> Unit
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    Destination.entries.forEach { item ->
                        val isSelected = entry?.destination?.hierarchy?.any { it.route == item.route } == true
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = {
                                if (item == Destination.Profile) profileInitialTab = 0
                                navigateTopLevel(item.route)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = if (item == Destination.Sos) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = if (item == Destination.Sos) {
                                    ResQTheme.semantic.danger
                                } else {
                                    MaterialTheme.colorScheme.primaryContainer
                                },
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            icon = {
                                if (item == Destination.Sos && !isSelected) {
                                    Surface(
                                        shape = CircleShape,
                                        color = ResQTheme.semantic.danger,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        border = BorderStroke(1.dp, ResQTheme.semantic.danger),
                                    ) {
                                        Icon(
                                            item.selectedIcon,
                                            contentDescription = item.label,
                                            modifier = Modifier.padding(6.dp).size(20.dp),
                                        )
                                    }
                                } else {
                                    Icon(
                                        if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label,
                                    )
                                }
                            },
                            label = {
                                Text(
                                    item.label,
                                    maxLines = 1,
                                    fontWeight = if (item == Destination.Sos || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { insets ->
        Column(Modifier.padding(insets)) {
            AnimatedVisibility(
                visible = statusBanner.isNotEmpty(),
                enter = fadeIn(tween(transitionDuration)) + expandVertically(tween(transitionDuration)),
                exit = fadeOut(tween(transitionDuration)) + shrinkVertically(tween(transitionDuration)),
            ) {
                val isCritical = failed > 0
                Surface(
                    color = if (isCritical) ResQTheme.semantic.dangerContainer else ResQTheme.semantic.warningContainer,
                    contentColor = if (isCritical) ResQTheme.semantic.onDangerContainer else ResQTheme.semantic.onWarningContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                    ) {
                        Icon(
                            Icons.Rounded.Info,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(statusBanner, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            NavHost(
                navController = nav,
                startDestination = Destination.Home.route,
                modifier = Modifier.weight(1f),
                enterTransition = { fadeIn(tween(transitionDuration)) },
                exitTransition = { fadeOut(tween(transitionDuration)) },
            ) {
                composable("home") {
                    HomeScreen(
                        onOpenShelters = { nav.navigate("shelters") },
                        onOpenMap = { navigateTopLevel("map") },
                        onOpenSos = { navigateTopLevel("sos") },
                        onOpenAssistant = { navigateTopLevel("assistant") },
                        onOpenReport = { nav.navigate("report") { launchSingleTop = true } },
                        onOpenContacts = {
                            profileInitialTab = 1
                            navigateTopLevel("profile")
                        },
                        onOpenNearbyEmergency = { sosId ->
                            nav.navigate("community/$sosId") { launchSingleTop = true }
                        },
                        nearbyEmergencies = nearbyEmergencies,
                        verifiedHazardCount = verifiedHazardCount,
                        pendingAlertsCount = waiting,
                        failedAlertsCount = failed,
                    )
                }
                composable("shelters") { SheltersScreen() }
                composable("map") {
                    MapScreen(
                        userId = user.id,
                        onOpenShelters = { nav.navigate("shelters") },
                        hazards = hazards,
                        onReportHazard = { nav.navigate("report") { launchSingleTop = true } },
                        onPinFinished = { nav.navigate("report") { launchSingleTop = true } },
                        onOpenNearbyEmergency = { sosId ->
                            nav.navigate("community/$sosId") { launchSingleTop = true }
                        },
                        isAdmin = user.role.equals("ADMIN", ignoreCase = true),
                    )
                }
                composable("report") {
                    HazardReportScreen(hazards, onPickOnMap = { nav.navigate("map") { launchSingleTop = true } })
                }
                composable("sos") { SosScreen(user) }
                composable("assistant") {
                    AssistantScreen(user, onOpenSos = { navigateTopLevel("sos") })
                }
                composable("profile") {
                    ProfileScreen(
                        user = user,
                        onLogout = {
                            app.community.onSignOut()
                            onLogout()
                        },
                        initialTab = profileInitialTab,
                        onOpenNearbyEmergency = { sosId ->
                            nav.navigate("community/$sosId") { launchSingleTop = true }
                        },
                    )
                }
                composable("community/{sosId}") { backStackEntry ->
                    val sosId = backStackEntry.arguments?.getString("sosId") ?: return@composable
                    NearbyEmergencyScreen(
                        sosId = sosId,
                        onBack = { nav.popBackStack() },
                    )
                }
            }
        }
    }
}
