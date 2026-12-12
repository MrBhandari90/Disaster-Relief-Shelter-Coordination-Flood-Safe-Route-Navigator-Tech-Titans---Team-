package com.resq.emergency.presentation.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.ResQBrandMark
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.ScreenColumn
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusTone

@Composable
private fun AuthField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    type: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
        singleLine = true,
        shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = type),
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(20.dp)) },
        singleLine = true,
        shape = MaterialTheme.shapes.small,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            TextButton(
                onClick = { visible = !visible },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(if (visible) "Hide" else "Show")
            }
        },
    )
}

@Composable
private fun AuthHeader(title: String, subtitle: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        modifier = Modifier.fillMaxWidth().padding(bottom = Spacing.xs),
    ) {
        ResQBrandMark(size = 44.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FormFooter(
    state: FormState,
    action: String,
    onSubmit: () -> Unit,
    other: String,
    onOther: () -> Unit,
) {
    AnimatedVisibility(visible = state.error != null) {
        state.error?.let {
            StateBanner(
                tone = StatusTone.DANGER,
                title = "Unable to continue",
                message = it,
            )
        }
    }
    Button(
        onClick = onSubmit,
        enabled = !state.busy,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
    ) {
        if (state.busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp).padding(end = Spacing.xs),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
            )
            Text("Please wait…")
        } else {
            Text(action)
        }
    }
    OutlinedButton(
        onClick = onOther,
        enabled = !state.busy,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) { Text(other) }
}

@Composable
fun LoginScreen(state: FormState, onLogin: (String, String) -> Unit, onRegister: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    ScreenColumn("ResQ") {
        AuthHeader(
            title = "Sign in to ResQ",
            subtitle = "Disaster navigation, shelter updates, and SOS alerts",
        )
        ResQSurfaceCard {
            AuthField(email, { email = it }, "Email address", Icons.Rounded.Email, KeyboardType.Email)
            PasswordField(password, { password = it }, "Password")
            FormFooter(state, "Sign in", { onLogin(email, password) }, "Create a new account", onRegister)
        }
        Text(
            "For urgent life-threatening emergencies, call 112 without signing in.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun RegisterScreen(
    state: FormState,
    onRegister: (String, String, String, String, String) -> Unit,
    onBack: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    ScreenColumn("ResQ") {
        AuthHeader(
            title = "Create account",
            subtitle = "Save emergency contacts and coordinate alerts",
        )
        ResQSurfaceCard {
            AuthField(name, { name = it }, "Full name", Icons.Rounded.Person)
            AuthField(email, { email = it }, "Email address", Icons.Rounded.Email, KeyboardType.Email)
            AuthField(phone, { phone = it }, "Phone number (optional)", Icons.Rounded.Phone, KeyboardType.Phone)
            PasswordField(password, { password = it }, "Password (8+ characters)")
            PasswordField(confirm, { confirm = it }, "Confirm password")
            FormFooter(
                state,
                "Create account",
                { onRegister(name, email, phone, password, confirm) },
                "Back to sign in",
                onBack,
            )
        }
        Text(
            "For urgent life-threatening emergencies, call 112 without signing in.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
