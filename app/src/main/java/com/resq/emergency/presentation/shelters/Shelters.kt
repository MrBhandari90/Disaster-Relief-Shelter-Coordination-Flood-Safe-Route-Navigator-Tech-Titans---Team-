package com.resq.emergency.presentation.shelters

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.resq.emergency.ResQApplication
import com.resq.emergency.core.theme.Spacing
import com.resq.emergency.core.ui.EmptyStateCard
import com.resq.emergency.core.ui.ResQSurfaceCard
import com.resq.emergency.core.ui.StateBanner
import com.resq.emergency.core.ui.StatusBadge
import com.resq.emergency.core.ui.StatusTone
import com.resq.emergency.data.Amount
import com.resq.emergency.data.Shelter
import com.resq.emergency.data.offline.SHELTER_STALE_MS
import com.resq.emergency.data.offline.isStale
import com.resq.emergency.data.userMessage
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

fun Shelter.title() = (if (isDemo) "Sample · " else "") + name

fun Shelter.details() = listOfNotNull(
    address,
    if (isOpen) "Status: Open" else "Status: Closed",
    "Beds available: ${resources.beds.label()}",
    "Food available: ${resources.food.label()}",
    "Medical supplies: ${resources.medical.label()}",
    contactPhone?.let { "Contact: $it" },
    updatedAt?.let { "Record updated: ${it.take(16).replace('T', ' ')} UTC" },
).joinToString("\n")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SheltersScreen(viewModel: SheltersViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var openOnly by rememberSaveable { mutableStateOf(false) }

    val filtered = state.items.filter { shelter ->
        (!openOnly || shelter.isOpen) &&
            (query.isBlank() ||
                shelter.name.contains(query, ignoreCase = true) ||
                shelter.address.contains(query, ignoreCase = true))
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.m),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Shelter Directory",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                state.fetchedAt?.let {
                    Text(
                        "Synced ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(
                onClick = viewModel::refresh,
                enabled = !state.loading,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh shelter directory")
            }
        }

        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        state.fetchedAt?.let { syncedMs ->
            if (isStale(syncedMs, System.currentTimeMillis(), SHELTER_STALE_MS)) {
                StateBanner(
                    tone = StatusTone.WARNING,
                    title = "Saved data may be outdated",
                    message = "Availability and supplies may have changed since the last update.",
                    actionLabel = "Refresh",
                    onAction = viewModel::refresh,
                )
            }
        }

        state.error?.let {
            StateBanner(
                tone = StatusTone.WARNING,
                title = "Could not refresh shelters",
                message = "Showing saved shelter information if available.",
                actionLabel = "Retry",
                onAction = viewModel::refresh,
            )
        }

        if (state.items.isNotEmpty()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search by name or area") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                FilterChip(
                    selected = !openOnly,
                    onClick = { openOnly = false },
                    label = { Text("All (${state.items.size})") },
                )
                FilterChip(
                    selected = openOnly,
                    onClick = { openOnly = true },
                    label = { Text("Open only (${state.items.count { it.isOpen }})") },
                )
            }
        }

        if (!state.loading && state.items.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Rounded.Home,
                title = "No shelter data available",
                description = if (state.fetchedAt == null) {
                    "Connect once to download nearby shelter details for offline use."
                } else {
                    "No shelters are currently listed in this directory."
                },
                actionLabel = "Retry",
                onAction = viewModel::refresh,
            )
        } else if (filtered.isEmpty() && state.items.isNotEmpty()) {
            EmptyStateCard(
                icon = Icons.Rounded.Search,
                title = "No matching shelters",
                description = "Adjust your search or open-only filter.",
                actionLabel = "Reset filter",
                onAction = {
                    query = ""
                    openOnly = false
                },
            )
        } else {
            filtered.forEach { shelter ->
                ResQSurfaceCard(tone = if (shelter.isOpen) StatusTone.SAFE else StatusTone.NEUTRAL) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(shelter.name, style = MaterialTheme.typography.titleMedium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    shelter.address,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        StatusBadge(
                            label = if (shelter.isOpen) "Open" else "Closed",
                            tone = if (shelter.isOpen) StatusTone.SAFE else StatusTone.NEUTRAL,
                            icon = null,
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        ResourcePill("Beds: ${shelter.resources.beds.label()}")
                        ResourcePill("Food: ${shelter.resources.food.label()}")
                        ResourcePill("Medical: ${shelter.resources.medical.label()}")
                        if (shelter.isDemo) StatusBadge("Sample", StatusTone.INFO, icon = null)
                    }

                    shelter.updatedAt?.let { updated ->
                        Text(
                            "Updated: ${updated.take(16).replace('T', ' ')} UTC",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    shelter.contactPhone?.let { phone ->
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text("  Call shelter: $phone")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourcePill(text: String) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = Spacing.s, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
