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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SheltersState(
    val items: List<Shelter> = emptyList(),
    val total: Int = 0,
    val nextPage: Int = 1,
    val loading: Boolean = false,
    val error: String? = null,
)

class SheltersViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as ResQApplication).shelters
    private val _state = MutableStateFlow(SheltersState())
    val state = _state.asStateFlow()

    init { load() }

    fun refresh() = load(reset = true)

    fun load(reset: Boolean = false) {
        if (_state.value.loading) return
        val base = if (reset) SheltersState() else _state.value
        _state.value = base.copy(loading = true, error = null)
        viewModelScope.launch {
            _state.value = try {
                val page = repository.page(base.nextPage)
                SheltersState((base.items + page.items).distinctBy { it.id }, page.total, base.nextPage + 1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                base.copy(loading = false, error = e.userMessage())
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
        Text("Loaded on opening or refresh. Not a live feed.")
        TextButton(onClick = viewModel::refresh, enabled = !state.loading) { Text("Refresh") }
        state.items.forEach { s ->
            InfoCard(s.title(), s.details())
        }
        when {
            state.loading -> CircularProgressIndicator()
            state.error != null -> {
                Text(state.error!!, color = MaterialTheme.colorScheme.error)
                Button(onClick = { viewModel.load() }) { Text("Retry") }
            }
            state.items.isEmpty() -> Text("No shelters have been added yet.")
            state.items.size < state.total -> Button(onClick = { viewModel.load() }) { Text("Load more") }
        }
    }
}
