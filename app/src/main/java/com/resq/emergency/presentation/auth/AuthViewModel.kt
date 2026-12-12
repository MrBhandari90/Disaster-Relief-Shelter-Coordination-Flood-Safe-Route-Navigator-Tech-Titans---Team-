package com.resq.emergency.presentation.auth

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import retrofit2.HttpException

sealed interface Session {
    data object Loading : Session
    data object SignedOut : Session
    data class Unverified(val message: String) : Session
    data class SignedIn(val user: User) : Session
}

data class FormState(val busy: Boolean = false, val error: String? = null)

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).auth
    private val _session = MutableStateFlow<Session>(Session.Loading)
    val session = _session.asStateFlow()
    private val _form = MutableStateFlow(FormState())
    val form = _form.asStateFlow()

    init {
        restore()
        // The interceptor clears an expired token; follow it to the login screen.
        viewModelScope.launch {
            repository.hasToken.collect { present ->
                if (!present && _session.value is Session.SignedIn) _session.value = Session.SignedOut
            }
        }
    }

    fun restore() {
        viewModelScope.launch {
            _session.value = Session.Loading
            _session.value = try {
                if (!repository.hasToken.first()) Session.SignedOut
                else Session.SignedIn(repository.currentUser())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is HttpException && (e.code() == 401 || e.code() == 403)) {
                    repository.logout()
                    Session.SignedOut
                } else {
                    // Server unreachable: open with the saved profile so offline data and SOS work.
                    repository.cachedUser()?.let { Session.SignedIn(it) }
                        ?: Session.Unverified(e.userMessage())
                }
            }
        }
    }

    fun login(email: String, password: String) {
        if (!email.contains("@") || password.isEmpty()) return fail("Enter your email and password.")
        submit { repository.login(email, password) }
    }

    fun register(name: String, email: String, phone: String, password: String, confirm: String) {
        when {
            name.isBlank() -> fail("Enter your full name.")
            !email.contains("@") -> fail("Enter a valid email address.")
            password.length < 8 -> fail("Password needs at least 8 characters.")
            password != confirm -> fail("Passwords do not match.")
            else -> submit {
                repository.register(
                    RegisterRequest(name.trim(), email.trim(), password, phone.trim().ifEmpty { null }),
                )
            }
        }
    }

    fun clearError() { _form.value = _form.value.copy(error = null) }

    fun logout() {
        viewModelScope.launch {
            repository.logout()
            _form.value = FormState()
            _session.value = Session.SignedOut
        }
    }

    private fun fail(message: String) { _form.value = FormState(error = message) }

    private fun submit(action: suspend () -> User) {
        if (_form.value.busy) return
        _form.value = FormState(busy = true)
        viewModelScope.launch {
            try {
                _session.value = Session.SignedIn(action())
                _form.value = FormState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e.userMessage())
            }
        }
    }
}
