package com.milangtoth.rackwarden.ui.jellyfin

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.data.repository.JellyfinOverview
import com.milangtoth.rackwarden.data.repository.JellyfinRepository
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

/** The overview and where its artwork comes from. */
data class JellyfinScreenData(val overview: JellyfinOverview, val imageBase: String, val apiKey: String) {
    fun image(itemId: String?) = itemId?.let { "$imageBase$it/Images/Primary?maxHeight=300&api_key=$apiKey" }
}

@HiltViewModel
class JellyfinViewModel @Inject constructor(
    private val repository: JellyfinRepository,
    private val servicesRepository: ServicesRepository,
    savedStateHandle: SavedStateHandle,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    val instanceId: String = checkNotNull(savedStateHandle["instanceId"])

    private val _state = MutableStateFlow<UiState<JellyfinScreenData>>(UiState.Loading)
    val state: StateFlow<UiState<JellyfinScreenData>> = _state
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages
    private var job: Job? = null

    val instances: StateFlow<List<ServiceInstance>> = servicesRepository.instancesByType
        .map { it[ServiceType.JELLYFIN].orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = viewModelScope.launch {
            load()
            // Follows a running task until it is done.
            while ((_state.value as? UiState.Success)?.data?.overview?.tasks?.any { it.isRunning } == true) {
                delay(4_000)
                load()
            }
        }
    }

    private suspend fun load() {
        _isRefreshing.value = true
        try {
            val overview = repository.getOverview(instanceId)
            val (base, key) = repository.imageBase(instanceId)
            _state.value = UiState.Success(JellyfinScreenData(overview, base, key))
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

    fun runTask(taskId: String) = act(taskId, R.string.jellyfin_task_started) { repository.runTask(instanceId, taskId) }

    fun scanLibraries() = act("scan", R.string.jellyfin_scan_started) { repository.scanLibraries(instanceId) }

    private fun act(id: String, started: Int, work: suspend () -> Unit) {
        if (_busy.value != null) return
        _busy.value = id
        viewModelScope.launch {
            try {
                work()
                _messages.tryEmit(context.getString(started))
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
fun JellyfinDashboardScreen(
    onNavigateBack: () -> Unit,
    onNavigateToInstance: (String) -> Unit,
    viewModel: JellyfinViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val instances by viewModel.instances.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val accent = ServiceType.JELLYFIN.primaryColor

    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    DashboardScaffold(
        title = ServiceType.JELLYFIN.displayName,
        state = state,
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refresh() },
        instances = instances,
        instanceId = viewModel.instanceId,
        onNavigateBack = onNavigateBack,
        onNavigateToInstance = onNavigateToInstance,
        snackbar = snackbar
    ) { data ->
        val overview = data.overview
        val counts = overview.counts
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(stringResource(R.string.jellyfin_movies), "${counts.movies}", accent, Modifier.weight(1f))
                StatCard(stringResource(R.string.jellyfin_series), "${counts.series}", accent, Modifier.weight(1f))
                if (counts.albums > 0) StatCard(stringResource(R.string.jellyfin_albums), "${counts.albums}", accent, Modifier.weight(1f))
            }
        }
        overview.version?.let { version ->
            item { Text(stringResource(R.string.jellyfin_version, version), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }

        item { Title(stringResource(R.string.jellyfin_now_playing), overview.sessions.size) }
        if (overview.sessions.isEmpty()) item { Muted(stringResource(R.string.jellyfin_nothing_playing)) }
        items(overview.sessions, key = { "session-${it.id}" }) { session ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Poster(data.image(session.itemId), 44.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(session.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        session.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Text(
                            "${session.user} · ${session.device}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1
                        )
                        session.progress?.let { progress ->
                            LinearProgressIndicator(
                                progress = { progress }, modifier = Modifier.fillMaxWidth(),
                                color = if (session.isPaused) MaterialTheme.colorScheme.onSurfaceVariant else accent
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (session.isPaused) Tag(stringResource(R.string.jellyfin_paused), MaterialTheme.colorScheme.onSurfaceVariant)
                            if (session.isTranscoding) Tag(stringResource(R.string.jellyfin_transcoding), StatusOrange)
                        }
                    }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Title(stringResource(R.string.jellyfin_libraries), overview.libraries.size) }
                TextButton(onClick = { viewModel.scanLibraries() }, enabled = busy == null) {
                    if (busy == "scan") CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(" " + stringResource(R.string.jellyfin_scan_all))
                }
            }
        }
        items(overview.libraries, key = { "library-${it.id}" }) { library ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Text(library.name, modifier = Modifier.padding(14.dp))
            }
        }

        if (overview.recent.isNotEmpty()) {
            item { Title(stringResource(R.string.jellyfin_recently_added), null) }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(overview.recent, key = { it.id }) { entry ->
                        Column(Modifier.width(96.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Poster(data.image(entry.id), 96.dp)
                            Text(entry.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            entry.subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                        }
                    }
                }
            }
        }

        item { Title(stringResource(R.string.jellyfin_tasks), overview.tasks.size) }
        items(overview.tasks, key = { "task-${it.id}" }) { task ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(task.name, fontWeight = FontWeight.SemiBold)
                        if (task.isRunning) {
                            LinearProgressIndicator(progress = { task.progress ?: 0f }, modifier = Modifier.fillMaxWidth(), color = accent)
                        } else {
                            task.lastRun?.let { lastRun ->
                                Text(
                                    stringResource(R.string.jellyfin_last_run, DateUtils.getRelativeTimeSpanString(lastRun.toEpochMilli()).toString()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (task.lastFailed) StatusRed else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (task.isRunning) {
                        Text(stringResource(R.string.jellyfin_running), color = accent, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 10.dp))
                    } else {
                        IconButton(onClick = { viewModel.runTask(task.id) }, enabled = busy == null) {
                            if (busy == task.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.jellyfin_run), tint = accent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Poster(url: String?, width: Dp) {
    Box(
        Modifier.width(width).height(width * 1.5f).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.width(width).height(width * 1.5f))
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

@Composable
private fun Muted(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = color,
        modifier = Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp)
    )
}
