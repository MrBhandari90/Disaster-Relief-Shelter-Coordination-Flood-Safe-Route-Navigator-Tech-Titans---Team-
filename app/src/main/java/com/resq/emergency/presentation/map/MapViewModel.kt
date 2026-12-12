package com.resq.emergency.presentation.map

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.resq.emergency.ResQApplication
import com.resq.emergency.data.CachedShelters
import com.resq.emergency.data.Shelter
import com.resq.emergency.data.userMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition

data class MapState(
    val shelters: List<Shelter> = emptyList(),
    val fetchedAt: Long? = null,
    val fromCache: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null,
    val selectedIds: List<String> = emptyList(),
)

val Shelter.hasValidLocation: Boolean
    get() = latitude != null && longitude != null &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0

class MapViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).shelters
    private val _state = MutableStateFlow(MapState())
    val state = _state.asStateFlow()

    /** Kept so the view returns to the same place after switching tabs. */
    var camera: CameraPosition? = null

    fun refresh() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            if (_state.value.fetchedAt == null) repository.cached()?.let { show(it, fromCache = true) }
            try {
                show(repository.refreshAll(), fromCache = false)
                _state.update { it.copy(loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, fromCache = it.fetchedAt != null, error = e.userMessage())
                }
            }
        }
    }

    fun select(ids: List<String>) = _state.update { it.copy(selectedIds = ids) }

    private fun show(data: CachedShelters, fromCache: Boolean) = _state.update {
        it.copy(shelters = data.items, fetchedAt = data.fetchedAt, fromCache = fromCache)
    }
}
