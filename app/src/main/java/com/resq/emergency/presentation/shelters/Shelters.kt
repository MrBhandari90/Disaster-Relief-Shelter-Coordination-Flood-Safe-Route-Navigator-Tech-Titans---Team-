package com.resq.emergency.presentation.shelters

import android.app.Application
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.ui.*
import com.resq.emergency.data.*
import com.resq.emergency.data.offline.SHELTER_STALE_MS
import com.resq.emergency.data.offline.isStale
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SheltersState(
    val items: List<Shelter> = emptyList(),
    /** When the shown data was downloaded; null if nothing was ever saved. */
    val fetchedAt: Long? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

class SheltersViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).shelters
    private val _state = MutableStateFlow(SheltersState())
    val state = _state.asStateFlow()

    init { refresh() }

    /** Cache first, then the server. A failed refresh keeps what is shown. */
    fun refresh() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            try {
                repository.cached()?.let { _state.value = _state.value.copy(items = it.items, fetchedAt = it.fetchedAt) }
                val fresh = repository.refreshAll()
                _state.value = SheltersState(fresh.items, fresh.fetchedAt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(loading = false, error = e.userMessage())
            }
        }
    }
}

private fun Amount?.label() = this?.let { "${it.available} of ${it.total}" } ?: "Not reported"

fun Shelter.title() = (if (isDemo) "DEMO DATA · " else "") + name

fun Shelter.details() = listOfNotNull(
    address,
    if (isOpen) "Status: Open" else "Status: Closed",
    "Beds available: ${resources.beds.label()}",
    "Food available: ${resources.food.label()}",
    "Medical supplies: ${resources.medical.label()}",
    contactPhone?.let { "Contact: $it" },
    updatedAt?.let { "Record updated: ${it.take(16).replace('T', ' ')} UTC" },
).joinToString("\n")

@Composable
fun SheltersScreen(viewModel: SheltersViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ScreenColumn("Shelters") {
        state.fetchedAt?.let {
            Text("Last synced: ${DateFormat.getDateTimeInstance().format(Date(it))}. Not a live feed.")
            if (isStale(it, System.currentTimeMillis(), SHELTER_STALE_MS)) Text(
                "This data is old. Status and supplies may have changed.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        TextButton(onClick = viewModel::refresh, enabled = !state.loading) { Text("Refresh") }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.loading) CircularProgressIndicator()
        state.items.forEach { s -> InfoCard(s.title(), s.details()) }
        if (!state.loading && state.items.isEmpty()) Text(
            if (state.fetchedAt == null) "No saved shelter data. Connect to the ResQ server once to download it."
            else "No shelters have been added yet.",
        )
    }
}
