package com.resq.emergency.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.BuildConfig
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.theme.Motion
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.AppIntroOverlay
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.ResQBrandMark
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.core.ui.ServerConfigCard
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.data.community.NotificationDestination
import com.resq.emergency.presentation.auth.AuthViewModel
import com.resq.emergency.presentation.auth.LoginScreen
import com.resq.emergency.presentation.auth.RegisterScreen
import com.resq.emergency.presentation.auth.Session
import kotlinx.coroutines.flow.MutableStateFlow

/** The main app is composed only for a verified session, so it cannot be navigated around. */
@Composable
fun ResQRoot(auth: AuthViewModel = viewModel()) {
    val session by auth.session.collectAsStateWithLifecycle()
    val form by auth.form.collectAsStateWithLifecycle()
    var registering by rememberSaveable { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }
    val show = { register: Boolean -> auth.clearError(); registering = register }
    val reducedMotion = Motion.reducedMotion()
    val context = LocalContext.current
    val app = context.applicationContext as? ResQApplication
    val pendingNotificationFlow = remember(app) {
        app?.community?.pendingDestination ?: MutableStateFlow<NotificationDestination?>(null)
    }
    val pendingNotification by pendingNotificationFlow.collectAsStateWithLifecycle()
    var showIntro by rememberSaveable {
        mutableStateOf(!reducedMotion && pendingNotification == null)
    }
    LaunchedEffect(reducedMotion, pendingNotification) {
        if (reducedMotion || pendingNotification != null) {
            showIntro = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        Crossfade(
            targetState = session,
            animationSpec = tween(durationMillis = if (reducedMotion) 0 else Motion.NORMAL_MS),
            label = "root_session_transition",
        ) { current ->
            when (current) {
                is Session.SignedIn -> ResQApp(current.user, onLogout = { registering = false; auth.logout() })
                else -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.safeDrawingPadding().fillMaxSize()) {
                        when (current) {
                            is Session.Unverified -> ScreenColumn("Session verification") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                                ) {
                                    ResQBrandMark(40.dp)
                                    Text("Could not confirm your account", style = MaterialTheme.typography.titleLarge)
                                }
                                StateBanner(
                                    tone = StatusTone.WARNING,
                                    title = "Unable to verify session",
                                    message = current.message,
                                )
                                ResQSurfaceCard {
                                    Text(
                                        "Your unsent alerts stay stored on this device. Retry when your connection is stable.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Button(
                                        onClick = auth::restore,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) { Text("Retry verification") }
                                    OutlinedButton(
                                        onClick = auth::logout,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) { Text("Sign out") }
                                }
                                Call112Button()
                                if (BuildConfig.DEBUG) {
                                    TextButton(
                                        onClick = { showServerDialog = true },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Build, contentDescription = null)
                                        Text("  Developer Settings")
                                    }
                                }
                            }

                            Session.SignedOut -> Column(Modifier.fillMaxSize()) {
                                Box(Modifier.weight(1f)) {
                                    if (registering) {
                                        BackHandler { show(false) }
                                        RegisterScreen(form, auth::register) { show(false) }
                                    } else {
                                        LoginScreen(form, auth::login) { show(true) }
                                    }
                                }
                                Column(
                                    Modifier.padding(horizontal = Spacing.m, vertical = Spacing.s),
                                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                                ) {
                                    Call112Button()
                                    if (BuildConfig.DEBUG) {
                                        TextButton(
                                            onClick = { showServerDialog = true },
                                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        ) {
                                            Icon(Icons.Rounded.Build, contentDescription = null)
                                            Text("  Developer Settings")
                                        }
                                    }
                                }
                            }

                            else -> Column(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                ResQBrandMark(64.dp)
                                Text(
                                    "ResQ",
                                    style = MaterialTheme.typography.headlineMedium,
                                    modifier = Modifier.padding(top = Spacing.m, bottom = Spacing.s),
                                )
                                Text(
                                    "Checking session…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = Spacing.m),
                                )
                                CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }

        AppIntroOverlay(
            visible = showIntro,
            onFinished = { showIntro = false },
        )
    }

    if (showServerDialog && BuildConfig.DEBUG) {
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text("Developer Settings") },
            text = { ServerConfigCard() },
            confirmButton = {
                TextButton(onClick = {
                    showServerDialog = false
                    if (session is Session.Unverified) auth.restore()
                }) { Text("Done") }
            },
        )
    }
}
