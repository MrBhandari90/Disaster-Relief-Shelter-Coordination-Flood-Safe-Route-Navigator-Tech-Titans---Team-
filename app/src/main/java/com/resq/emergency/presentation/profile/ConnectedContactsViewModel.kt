package com.resq.emergency.presentation.profile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.contacts.ConnectedContactEntity
import com.resq.emergency.data.contacts.SaveContactResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectedContactsViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).contacts
    private val owner = MutableStateFlow<String?>(null)

    val contacts: StateFlow<List<ConnectedContactEntity>> = owner
        .filterNotNull()
        .flatMapLatest { repository.observe(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun bind(userId: String) {
        if (owner.value != userId) {
            owner.value = userId
            _error.value = null
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun save(existingId: String?, name: String, phone: String, relationship: String?, onSuccess: () -> Unit) {
        val userId = owner.value ?: return
        viewModelScope.launch {
            when (val res = repository.save(userId, existingId, name, phone, relationship)) {
                SaveContactResult.Saved -> {
                    _error.value = null
                    onSuccess()
                }
                is SaveContactResult.Error -> _error.value = res.message
            }
        }
    }

    fun remove(id: String) {
        val userId = owner.value ?: return
        viewModelScope.launch { repository.remove(userId, id) }
    }
}

