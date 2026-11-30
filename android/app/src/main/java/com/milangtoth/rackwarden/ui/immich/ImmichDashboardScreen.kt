package com.milangtoth.rackwarden.ui.immich

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.data.repository.ImmichJob
import com.milangtoth.rackwarden.data.repository.ImmichJobCommand
import com.milangtoth.rackwarden.data.repository.ImmichOverview
import com.milangtoth.rackwarden.data.repository.ImmichRepository
import com.milangtoth.rackwarden.data.repository.ImmichStorage
import com.milangtoth.rackwarden.data.repository.ServicesRepository
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import com.milangtoth.rackwarden.ui.components.DashboardScaffold
import com.milangtoth.rackwarden.ui.components.StatCard
import com.milangtoth.rackwarden.ui.theme.StatusOrange
import com.milangtoth.rackwarden.ui.theme.StatusRed
import com.milangtoth.rackwarden.ui.theme.primaryColor
import com.milangtoth.rackwarden.util.ErrorHandler
import com.milangtoth.rackwarden.util.ServiceType
import com.milangtoth.rackwarden.util.UiState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ImmichViewModel @Inject constructor(
    private val repository: ImmichRepository,
    private val servicesRepository: ServicesRepository,
    savedStateHandle: SavedStateHandle,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    val instanceId: String = checkNotNull(savedStateHandle["instanceId"])

    private val _state = MutableStateFlow<UiState<ImmichOverview>>(UiState.Loading)
    val state: StateFlow<UiState<ImmichOverview>> = _state
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages
    private var job: Job? = null

    val instances: StateFlow<List<ServiceInstance>> = servicesRepository.instancesByType
        .map { it[ServiceType.IMMICH].orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            load()
            // Keeps the counts moving while jobs run.
            while ((_state.value as? UiState.Success)?.data?.jobs?.any { it.active > 0 } == true) {
                delay(5_000)
                load()
            }
        }
    }

    private suspend fun load() {
        _isRefreshing.value = true
        try {
            _state.value = UiState.Success(repository.getOverview(instanceId))
            servicesRepository.markInstanceReachable(instanceId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_state.value !is UiState.Success) _state.value = UiState.Error(ErrorHandler.getMessage(context, e)) { refresh() }
            else _messages.tryEmit(ErrorHandler.getMessage(context, e))
        } finally {
            _isRefreshing.value = false
        }
    }

    fun send(job: ImmichJob, command: ImmichJobCommand, force: Boolean = false) {
        if (_busy.value != null) return
        _busy.value = job.id
        viewModelScope.launch {
            try {
                repository.send(instanceId, job.id, command, force)
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(ErrorHandler.getMessage(context, e))
            } finally {
                _busy.value = null
            }
        }
    }
}

@Composable
fun ImmichDashboardScreen(
    onNavigateBack: () -> Unit,
    onNavigateToInstance: (String) -> Unit,
    viewModel: ImmichViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val instances by viewModel.instances.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val accent = ServiceType.IMMICH.primaryColor
    var confirmAll by remember { mutableStateOf<ImmichJob?>(null) }

    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }
    fun bytes(value: Long) = Formatter.formatShortFileSize(context, value)

    DashboardScaffold(
        title = ServiceType.IMMICH.displayName,
        state = state,
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refresh() },
        instances = instances,
        instanceId = viewModel.instanceId,
        onNavigateBack = onNavigateBack,
        onNavigateToInstance = onNavigateToInstance,
        snackbar = snackbar
    ) { overview ->
        item {
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(
                        overview.version?.let { stringResource(R.string.immich_version, it) } ?: ServiceType.IMMICH.displayName,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (overview.updateAvailable) {
                        overview.latestVersion?.let {
                            Text(stringResource(R.string.immich_update_available, it), color = StatusOrange, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        val statistics = overview.statistics
        if (statistics != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(stringResource(R.string.immich_photos), "${statistics.photos}", accent, Modifier.weight(1f))
                    StatCard(stringResource(R.string.immich_videos), "${statistics.videos}", accent, Modifier.weight(1f))
                    StatCard(stringResource(R.string.immich_storage), bytes(statistics.usage), accent, Modifier.weight(1f))
                }
            }
        }
        overview.storage?.let { storage -> item { Disk(storage, ::bytes) } }
        if (statistics == null) {
            item { Text(stringResource(R.string.immich_needs_admin), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        } else if (statistics.users.size > 1) {
            item { Title(stringResource(R.string.immich_users), statistics.users.size) }
            items(statistics.users, key = { "user-${it.id}" }) { user ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(user.name, fontWeight = FontWeight.SemiBold)
                            Text("${user.photos} · ${user.videos}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(user.quota?.let { "${bytes(user.usage)} / ${bytes(it)}" } ?: bytes(user.usage), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        item { Title(stringResource(R.string.immich_jobs), overview.jobs.size) }
        items(overview.jobs, key = { "job-${it.id}" }) { job ->
            var menu by remember { mutableStateOf(false) }
            ElevatedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(job.title, fontWeight = FontWeight.SemiBold)
                            if (job.isPaused) Text(stringResource(R.string.immich_paused), color = StatusOrange, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(stringResource(R.string.immich_job_counts, job.active, job.waiting), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (job.failed > 0) Text(stringResource(R.string.immich_failed, job.failed), style = MaterialTheme.typography.bodySmall, color = StatusRed)
                    }
                    if (busy == job.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Box {
                        IconButton(onClick = { menu = true }, enabled = busy == null) {
                            Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.immich_jobs))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (job.isPaused) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.immich_resume)) }, onClick = { menu = false; viewModel.send(job, ImmichJobCommand.RESUME) })
                            } else {
                                DropdownMenuItem(text = { Text(stringResource(R.string.immich_pause)) }, onClick = { menu = false; viewModel.send(job, ImmichJobCommand.PAUSE) })
                            }
                            if (job.canStart) {
                                DropdownMenuItem(text = { Text(stringResource(R.string.immich_run_missing)) }, onClick = { menu = false; viewModel.send(job, ImmichJobCommand.START) })
                                DropdownMenuItem(text = { Text(stringResource(R.string.immich_run_all), color = StatusRed) }, onClick = { menu = false; confirmAll = job })
                            }
                        }
                    }
                }
            }
        }
    }

    confirmAll?.let { job ->
        AlertDialog(
            onDismissRequest = { confirmAll = null },
            title = { Text(stringResource(R.string.immich_run_all_question)) },
            text = { Text(stringResource(R.string.immich_run_all_message, job.title)) },
            confirmButton = {
                TextButton(onClick = { confirmAll = null; viewModel.send(job, ImmichJobCommand.START, force = true) }) {
                    Text(stringResource(R.string.immich_run_all), color = StatusRed)
                }
            },
            dismissButton = { TextButton(onClick = { confirmAll = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun Disk(storage: ImmichStorage, bytes: (Long) -> String) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(stringResource(R.string.immich_disk), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${bytes(storage.used)} / ${bytes(storage.size)}", style = MaterialTheme.typography.bodySmall)
            }
            LinearProgressIndicator(
                progress = { storage.fraction }, modifier = Modifier.fillMaxWidth(),
                color = if (storage.fraction > 0.9f) StatusRed else ServiceType.IMMICH.primaryColor
            )
        }
    }
}

@Composable
private fun Title(text: String, count: Int?) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        count?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
