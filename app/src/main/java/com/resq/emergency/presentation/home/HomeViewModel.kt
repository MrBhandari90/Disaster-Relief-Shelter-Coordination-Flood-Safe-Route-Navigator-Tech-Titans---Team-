package com.resq.emergency.presentation.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.data.AndroidConnectivityRepository
import com.resq.emergency.domain.ConnectivityRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val connectivity: ConnectivityRepository = AndroidConnectivityRepository(app)
    val isOnline = connectivity.isOnline
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null as Boolean?)
}
