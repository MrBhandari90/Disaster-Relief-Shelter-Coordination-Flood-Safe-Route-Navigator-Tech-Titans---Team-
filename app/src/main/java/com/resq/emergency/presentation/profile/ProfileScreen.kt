package com.resq.emergency.presentation.profile

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import com.resq.emergency.core.ui.*
import com.resq.emergency.data.User

@Composable
fun ProfileScreen(user: User, onLogout: () -> Unit) = ScreenColumn("Profile") {
    InfoCard(user.fullName, "${user.email}\nRole: ${user.role}")
    Text("Unsent SOS alerts and reports stay on this phone after logout. They are sent only after you sign in to this account again.")
    Button(onClick = onLogout) { Text("Log out") }
}
