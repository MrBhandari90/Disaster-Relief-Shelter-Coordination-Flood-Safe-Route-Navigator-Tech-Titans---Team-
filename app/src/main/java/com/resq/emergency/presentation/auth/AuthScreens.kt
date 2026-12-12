package com.resq.emergency.presentation.auth

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.resq.emergency.core.ui.ScreenColumn

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = { TextButton(onClick = { visible = !visible }) { Text(if (visible) "Hide" else "Show") } },
    )
}

@Composable
private fun FormFooter(state: FormState, action: String, onSubmit: () -> Unit, other: String, onOther: () -> Unit) {
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(onClick = onSubmit, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (state.busy) "Please wait…" else action)
    }
    TextButton(onClick = onOther, enabled = !state.busy) { Text(other) }
    Text("In an emergency, call 112 (India). No sign-in needed.", style = MaterialTheme.typography.bodyMedium)
}

@Composable
fun LoginScreen(state: FormState, onLogin: (String, String) -> Unit, onRegister: () -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    ScreenColumn("Log in to ResQ") {
        Field(email, { email = it }, "Email", KeyboardType.Email)
        PasswordField(password, { password = it }, "Password")
        FormFooter(state, "Log in", { onLogin(email, password) }, "Create an account", onRegister)
    }
}

@Composable
fun RegisterScreen(state: FormState, onRegister: (String, String, String, String, String) -> Unit, onBack: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    ScreenColumn("Create account") {
        Field(name, { name = it }, "Full name")
        Field(email, { email = it }, "Email", KeyboardType.Email)
        Field(phone, { phone = it }, "Phone (optional)", KeyboardType.Phone)
        PasswordField(password, { password = it }, "Password (8+ characters)")
        PasswordField(confirm, { confirm = it }, "Confirm password")
        FormFooter(state, "Register", { onRegister(name, email, phone, password, confirm) }, "Back to login", onBack)
    }
}
