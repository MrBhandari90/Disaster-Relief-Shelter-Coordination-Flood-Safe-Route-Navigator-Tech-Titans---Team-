package com.resq.emergency.presentation.community

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.NearbyEmergencyDetail
import com.resq.emergency.data.Route
import com.resq.emergency.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class NearbyEmergencyUiState(
    val detail: NearbyEmergencyDetail? = null,
    val route: Route? = null,
    val loading: Boolean = false,
    val actionBusy: Boolean = false,
    val routeLoading: Boolean = false,
    val error: String? = null,
    val routeError: String? = null,
)

class NearbyEmergencyViewModel(app: Application) : AndroidViewModel(app) {
    private val resqApp = app as ResQApplication
    private val _state = MutableStateFlow(NearbyEmergencyUiState())
    val state = _state.asStateFlow()

    fun load(sosId: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            try {
                val detail = resqApp.community.emergencyDetail(sosId)
                _state.value = _state.value.copy(detail = detail, loading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = e.userMessage())
            }
        }
    }

    fun accept(sosId: String) = performAction { resqApp.community.acceptEmergency(sosId) }

    fun updateStatus(sosId: String, status: String) =
        performAction { resqApp.community.updateResponderStatus(sosId, status) }

    fun cancelAssistance(sosId: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(actionBusy = true, error = null)
            try {
                val detail = resqApp.community.cancelAssistance(sosId)
                _state.value = _state.value.copy(detail = detail, route = null, actionBusy = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(actionBusy = false, error = e.userMessage())
            }
        }
    }

    fun requestRoute(sosId: String) {
        if (_state.value.routeLoading) return
        viewModelScope.launch {
            _state.value = _state.value.copy(routeLoading = true, routeError = null)
            try {
                val route = resqApp.community.routeToEmergency(sosId)
                _state.value = _state.value.copy(route = route, routeLoading = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    routeLoading = false,
                    routeError = e.userMessage() + " Contact 112 emergency services if no safe road path is available.",
                )
            }
        }
    }

    private fun performAction(block: suspend () -> NearbyEmergencyDetail) {
        if (_state.value.actionBusy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(actionBusy = true, error = null)
            try {
                val updated = block()
                _state.value = _state.value.copy(detail = updated, actionBusy = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(actionBusy = false, error = e.userMessage())
            }
        }
    }
}

