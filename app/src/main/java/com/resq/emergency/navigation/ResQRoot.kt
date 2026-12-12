package com.resq.emergency.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.core.ui.Call112Button
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.presentation.auth.*

/** The main app is composed only for a verified session, so it cannot be navigated around. */
@Composable
fun ResQRoot(auth: AuthViewModel = viewModel()) {
    val session by auth.session.collectAsStateWithLifecycle()
    val form by auth.form.collectAsStateWithLifecycle()
    var registering by rememberSaveable { mutableStateOf(false) }
    val show = { register: Boolean -> auth.clearError(); registering = register }

    when (val current = session) {
        is Session.SignedIn -> ResQApp(current.user, onLogout = { registering = false; auth.logout() })
        else -> Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding()) {
                when (current) {
                    is Session.Unverified -> ScreenColumn("Cannot verify session") {
                        Text(current.message)
                        Text("In an emergency, call 112 (India).")
                        Button(onClick = auth::restore) { Text("Retry") }
                        TextButton(onClick = auth::logout) { Text("Log out") }
                    }
                    Session.SignedOut -> Column {
                        Box(Modifier.weight(1f)) {
                            if (registering) {
                                BackHandler { show(false) }
                                RegisterScreen(form, auth::register) { show(false) }
                            } else LoginScreen(form, auth::login) { show(true) }
                        }
                        Call112Button()
                    }
                    else -> ScreenColumn("ResQ") { CircularProgressIndicator() }
                }
            }
        }
    }
}
