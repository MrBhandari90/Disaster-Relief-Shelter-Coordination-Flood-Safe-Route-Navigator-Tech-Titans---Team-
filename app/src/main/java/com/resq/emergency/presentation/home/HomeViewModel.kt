package com.resq.emergency.presentation.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.AndroidConnectivityRepository
import com.resq.emergency.domain.ConnectivityRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val resqApp = app as ResQApplication
    private val connectivity: ConnectivityRepository = AndroidConnectivityRepository(app)
    val isOnline = connectivity.isOnline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as Boolean?)
    val backendHealth = resqApp.backendHealth
    val serverBaseUrl = resqApp.serverConfig.baseUrl

    private val _isChecking = MutableStateFlow(false)
    val isChecking = _isChecking.asStateFlow()

    fun retryConnection() {
        if (_isChecking.value) return
        viewModelScope.launch {
            _isChecking.value = true
            try {
                val health = resqApp.checkBackendHealth()
                if (health.connected) {
                    resqApp.sync()
                }
            } finally {
                _isChecking.value = false
            }
        }
    }
}
