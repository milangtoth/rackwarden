package com.milangtoth.rackwarden.ui.docker

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.ui.components.DashboardScaffold
import com.milangtoth.rackwarden.ui.components.InfoRow
import com.milangtoth.rackwarden.ui.components.StatCard
import com.milangtoth.rackwarden.ui.theme.StatusBlue
import com.milangtoth.rackwarden.ui.theme.StatusGreen
import com.milangtoth.rackwarden.ui.theme.StatusOrange
import com.milangtoth.rackwarden.ui.theme.StatusRed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private sealed interface DockerPage {
    data class Stack(val stack: DockerStackItem) : DockerPage
    data class Container(val container: DockerContainerItem) : DockerPage
    data class Compose(val stack: DockerStackItem) : DockerPage
    data class Logs(val title: String, val load: suspend () -> String) : DockerPage
}

/** The screen every Docker manager shares: overview, stacks, containers and the tool's extras. */
@Composable
fun DockerDashboardScreen(
    title: String,
    onNavigateBack: () -> Unit,
    onNavigateToInstance: (String) -> Unit,
    viewModel: DockerViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val instances by viewModel.instances.collectAsStateWithLifecycle()
    val manager by viewModel.manager.collectAsStateWithLifecycle()
    val pages = remember { mutableStateListOf<DockerPage>() }
    var scopeId by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }
    val snackbar = remember { SnackbarHostState() }

    BackHandler(enabled = pages.isNotEmpty()) { pages.removeAt(pages.lastIndex) }
    val back: () -> Unit = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) else onNavigateBack() }
    val current = manager
    val page = pages.lastOrNull()
    if (page != null && current != null) {
        when (page) {
            is DockerPage.Stack -> StackPage(current, page.stack, viewModel, back) { pages += it }
            is DockerPage.Container -> ContainerPage(current, page.container, viewModel, back) { pages += it }
            is DockerPage.Compose -> ComposePage(current, page.stack, viewModel, back)
            is DockerPage.Logs -> LogsPage(page.title, page.load, viewModel, back)
        }
        return
    }

    DashboardScaffold(
        title = title,
        state = state,
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refresh() },
        instances = instances,
        instanceId = viewModel.instanceId,
        onNavigateBack = onNavigateBack,
        onNavigateToInstance = onNavigateToInstance,
        snackbar = snackbar
    ) { snapshot ->
        val features = current?.features.orEmpty()
        fun inScope(id: String?) = scopeId == null || id == scopeId
        val stacks = snapshot.stacks.filter { inScope(it.scopeId) }
        val scopedContainers = snapshot.containers.filter { inScope(it.scopeId) }
        val query = filter.trim().lowercase()
        val containers = if (query.isEmpty()) scopedContainers else scopedContainers.filter {
            query in it.name.lowercase() || query in it.image.orEmpty().lowercase() || query in it.stackName.orEmpty().lowercase()
        }

        item { Overview(stacks, scopedContainers, DockerFeature.CONTAINER_LIST in features) }
        if (snapshot.scopes.size > 1) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(scopeId == null, { scopeId = null }, label = { Text(stringResource(R.string.docker_all)) })
                    snapshot.scopes.forEach { scope ->
                        FilterChip(
                            scopeId == scope.id, { scopeId = scope.id }, enabled = true,
                            label = { Text(scope.name, color = if (scope.isOnline) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant) }
                        )
                    }
                }
            }
        }
        items(snapshot.notices) { notice ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = StatusOrange, modifier = Modifier.size(18.dp))
                Text(notice, color = StatusOrange, style = MaterialTheme.typography.bodyMedium)
            }
        }
        sectionTitle(R.string.docker_stacks, stacks.size)
        if (stacks.isEmpty()) item { EmptyText(R.string.docker_no_stacks) }
        items(stacks, key = { "stack-${it.id}" }) { stack ->
            val inStack = scopedContainers.filter { it.scopeId == stack.scopeId && it.stackName.equals(stack.name, ignoreCase = true) }
            StackRow(stack, inStack) { pages += DockerPage.Stack(stack) }
        }
        if (DockerFeature.CONTAINER_LIST in features) {
            sectionTitle(R.string.docker_containers, scopedContainers.size)
            if (scopedContainers.size > 8) {
                item {
                    OutlinedTextField(
                        value = filter, onValueChange = { filter = it }, singleLine = true,
                        placeholder = { Text(stringResource(R.string.docker_filter)) }, modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            if (containers.isEmpty()) item { EmptyText(R.string.docker_no_containers) }
            items(containers, key = { "container-${it.id}" }) { container ->
                DockerRow(
                    container.name, listOfNotNull(container.stackName, container.image).joinToString(" · "),
                    container.state, container.updateAvailable
                ) { pages += DockerPage.Container(container) }
            }
        }
        snapshot.extras.forEach { section ->
            item {
                Text(section.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            }
            item { ExtraSection(section) }
        }
    }
}

@Composable
private fun Overview(stacks: List<DockerStackItem>, containers: List<DockerContainerItem>, listsContainers: Boolean) {
    val stopped = if (containers.isEmpty()) stacks.count { !it.state.isRunning } else containers.count { !it.state.isRunning }
    val updates = containers.count { it.updateAvailable } + stacks.count { it.updateAvailable }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (listsContainers || containers.isNotEmpty()) {
                StatCard(
                    stringResource(R.string.docker_running), "${containers.count { it.state.isRunning }}/${containers.size}",
                    StatusGreen, Modifier.weight(1f)
                )
            }
            StatCard(
                stringResource(R.string.docker_stacks), "${stacks.count { it.state.isRunning }}/${stacks.size}",
                MaterialTheme.colorScheme.primary, Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatCard(
                stringResource(R.string.docker_stopped), "$stopped",
                if (stopped > 0) StatusRed else MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f)
            )
            if (updates > 0) {
                StatCard(stringResource(R.string.docker_update_available), "$updates", StatusBlue, Modifier.weight(1f))
            } else {
                Box(Modifier.weight(1f))
            }
        }
    }
}

private fun LazyListScope.sectionTitle(title: Int, count: Int) {
    item {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("$count", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun EmptyText(text: Int) {
    Text(stringResource(text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun DockerRow(title: String, subtitle: String?, state: DockerState, updateAvailable: Boolean, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Default.Circle, contentDescription = null, tint = state.color, modifier = Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (updateAvailable) {
                Icon(
                    Icons.Default.SystemUpdateAlt, contentDescription = stringResource(R.string.docker_update_available),
                    tint = StatusBlue, modifier = Modifier.size(18.dp)
                )
            }
            Text(stringResource(state.label), color = state.color, style = MaterialTheme.typography.labelLarge)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A stack with how many of its containers run, each container, and whether it can be managed. */
@Composable
private fun StackRow(stack: DockerStackItem, containers: List<DockerContainerItem>, onClick: () -> Unit) {
    val running = containers.count { it.state == DockerState.RUNNING }
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Circle, contentDescription = null, tint = stack.state.color, modifier = Modifier.size(10.dp))
                Text(stack.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (stack.updateAvailable) {
                    Icon(
                        Icons.Default.SystemUpdateAlt, contentDescription = stringResource(R.string.docker_update_available),
                        tint = StatusBlue, modifier = Modifier.size(18.dp)
                    )
                }
                Text(stringResource(stack.state.label), color = stack.state.color, style = MaterialTheme.typography.labelLarge)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (containers.isNotEmpty()) {
                Text(
                    stringResource(R.string.docker_containers_running, running, containers.size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(Modifier.padding(start = 22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    containers.take(6).forEach { container ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Circle, contentDescription = null, tint = container.state.color, modifier = Modifier.size(6.dp))
                            Text(container.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            (container.ports.firstOrNull() ?: container.image?.substringAfterLast('/'))?.let {
                                Text(
                                    it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                            if (container.updateAvailable) {
                                Icon(Icons.Default.SystemUpdateAlt, contentDescription = null, tint = StatusBlue, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                    if (containers.size > 6) {
                        Text(
                            stringResource(R.string.docker_more_containers, containers.size - 6),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (!stack.canManage) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                    Text(stringResource(R.string.docker_read_only), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ExtraSection(section: DockerExtraSection) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column {
            section.rows.forEachIndexed { index, row ->
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.state?.let { Icon(Icons.Default.Circle, contentDescription = null, tint = it.color, modifier = Modifier.size(8.dp)) }
                    Column(Modifier.weight(1f)) {
                        Text(row.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2)
                        row.subtitle?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                    }
                    row.value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                }
                if (index < section.rows.lastIndex) HorizontalDivider(Modifier.padding(start = 16.dp))
            }
        }
    }
}

// MARK: - Pages

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DockerPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { actions() }
            )
        },
        content = content
    )
}

@Composable
private fun StackPage(
    manager: DockerManager,
    stack: DockerStackItem,
    viewModel: DockerViewModel,
    onBack: () -> Unit,
    open: (DockerPage) -> Unit
) {
    val runner = rememberRunner(viewModel)
    var containers by remember { mutableStateOf<List<DockerContainerItem>?>(null) }
    val scope = rememberCoroutineScope()
    val reload: suspend () -> Unit = {
        try {
            containers = manager.containers(stack)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (containers == null) containers = emptyList()
            runner.error = viewModel.message(e)
        }
    }
    LaunchedEffect(stack.id) { reload() }

    val actions = buildList {
        if (stack.canManage && DockerFeature.STACK_ACTIONS in manager.features) {
            addAll(if (stack.state.isRunning) listOf(DockerStackAction.RESTART, DockerStackAction.STOP) else listOf(DockerStackAction.START))
        }
        if (stack.canManage && DockerFeature.STACK_UPDATE in manager.features) add(if (isEmpty()) 0 else 1, DockerStackAction.UPDATE)
    }

    DockerPageScaffold(stack.name, onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoRow(stringResource(R.string.docker_state), stringResource(stack.state.label), stack.state.color)
                        InfoRow(stringResource(R.string.docker_status), stack.statusText)
                        if (!stack.canManage) {
                            Text(stringResource(R.string.docker_read_only), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item { runner.Messages() }
            items(actions) { action ->
                ActionButton(stringResource(action.label), runner.running == action.key, runner.running != null) {
                    runner.ask(action.confirmation(stack.name, viewModel), action.key, action == DockerStackAction.STOP) {
                        manager.perform(action, stack)
                        viewModel.refresh()
                        reload()
                    }
                }
            }
            if (runner.running != null) item { Text(stringResource(R.string.docker_working), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (DockerFeature.COMPOSE_VIEW in manager.features) {
                item { ActionButton(stringResource(R.string.docker_compose), false, false) { open(DockerPage.Compose(stack)) } }
            }
            if (DockerFeature.STACK_LOGS in manager.features) {
                item {
                    ActionButton(stringResource(R.string.docker_logs), false, false) {
                        open(DockerPage.Logs(stack.name) { manager.logs(stack) })
                    }
                }
            }
            item { Text(stringResource(R.string.docker_containers), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            val list = containers
            when {
                list == null -> item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
                list.isEmpty() -> item { EmptyText(R.string.docker_no_containers) }
                else -> items(list, key = { it.id }) { container ->
                    if (DockerFeature.CONTAINER_LOGS in manager.features) {
                        DockerRow(container.name, container.ports.joinToString(", ").ifBlank { container.image }, container.state, container.updateAvailable) {
                            open(DockerPage.Container(container))
                        }
                    } else {
                        ServiceRow(container, stack.canManage && DockerFeature.CONTAINER_ACTIONS in manager.features) { action ->
                            runner.ask(action.confirmation(container.name, viewModel), "${container.id}-${action.key}", action == DockerContainerAction.STOP) {
                                manager.perform(action, container)
                                scope.launch { reload() }
                            }
                        }
                    }
                }
            }
        }
    }
    runner.Dialogs()
}

/** A service without its own page, such as in Dockge, with its actions in a menu. */
@Composable
private fun ServiceRow(container: DockerContainerItem, canAct: Boolean, onAction: (DockerContainerAction) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Circle, contentDescription = null, tint = container.state.color, modifier = Modifier.size(10.dp))
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(container.name, fontWeight = FontWeight.SemiBold)
                val detail = container.ports.joinToString(", ").ifBlank { container.statusText.orEmpty() }
                if (detail.isNotBlank()) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(stringResource(container.state.label), color = container.state.color, style = MaterialTheme.typography.labelLarge)
            if (canAct) {
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.more)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        availableActions(container.state).forEach { action ->
                            DropdownMenuItem(text = { Text(stringResource(action.label)) }, onClick = {
                                menu = false
                                onAction(action)
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContainerPage(
    manager: DockerManager,
    container: DockerContainerItem,
    viewModel: DockerViewModel,
    onBack: () -> Unit,
    open: (DockerPage) -> Unit
) {
    val runner = rememberRunner(viewModel)
    val context = LocalContext.current
    var stats by remember { mutableStateOf<DockerStats?>(null) }
    LaunchedEffect(container.id) { stats = manager.stats(container) }

    DockerPageScaffold(container.name, onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoRow(stringResource(R.string.docker_state), stringResource(container.state.label), container.state.color)
                        InfoRow(stringResource(R.string.docker_status), container.statusText)
                        InfoRow(stringResource(R.string.docker_image), container.image)
                        InfoRow(stringResource(R.string.docker_stack), container.stackName)
                        InfoRow(stringResource(R.string.docker_ports), container.ports.joinToString(", "))
                        if (container.updateAvailable) Text(stringResource(R.string.docker_update_available), color = StatusBlue)
                        stats?.let { current ->
                            current.cpuPercent?.let { InfoRow(stringResource(R.string.docker_cpu), "%.1f %%".format(it)) }
                            current.memoryUsed?.let { used ->
                                val limit = current.memoryLimit?.let { " / " + Formatter.formatShortFileSize(context, it) }.orEmpty()
                                InfoRow(stringResource(R.string.docker_memory), Formatter.formatShortFileSize(context, used) + limit)
                            }
                        }
                    }
                }
            }
            item { runner.Messages() }
            if (DockerFeature.CONTAINER_ACTIONS in manager.features) {
                items(availableActions(container.state)) { action ->
                    ActionButton(stringResource(action.label), runner.running == action.key, runner.running != null) {
                        runner.ask(action.confirmation(container.name, viewModel), action.key, action == DockerContainerAction.STOP) {
                            manager.perform(action, container)
                            viewModel.refresh()
                        }
                    }
                }
            }
            items(manager.extraActions(container), key = { it.id }) { extra ->
                ActionButton(extra.title, runner.running == extra.id, runner.running != null) {
                    runner.askForText(
                        extra.confirmation?.let { DockerConfirmation(it, "", extra.title) }, extra.id, extra.isDestructive,
                        textPrompt = extra.textPrompt?.let { it to container.name }
                    ) { text ->
                        extra.run(container, text)
                        viewModel.refresh()
                    }
                }
            }
            if (DockerFeature.CONTAINER_LOGS in manager.features) {
                item {
                    ActionButton(stringResource(R.string.docker_logs), false, false) {
                        open(DockerPage.Logs(container.name) { manager.logs(container) })
                    }
                }
            }
        }
    }
    runner.Dialogs()
}

@Composable
private fun ComposePage(manager: DockerManager, stack: DockerStackItem, viewModel: DockerViewModel, onBack: () -> Unit) {
    val runner = rememberRunner(viewModel)
    var compose by remember { mutableStateOf<DockerCompose?>(null) }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(stack.id) {
        try {
            compose = manager.compose(stack).also { text = it.text }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runner.error = viewModel.message(e)
        }
    }
    val canEdit = compose?.isEditable == true && stack.canManage && stack.canEditCompose && DockerFeature.COMPOSE_EDIT in manager.features
    val changed = compose != null && text != compose?.text
    val saved = stringResource(R.string.docker_saved)
    val redeployQuestion = stringResource(R.string.docker_confirm_redeploy, stack.name)
    val redeployBody = stringResource(R.string.docker_confirm_redeploy_body)
    val redeployButton = stringResource(R.string.docker_save_redeploy)
    fun save(redeploy: Boolean) {
        runner.ask(if (redeploy) DockerConfirmation(redeployQuestion, redeployBody, redeployButton) else null, "save", false) {
            manager.saveCompose(text, stack, redeploy)
            compose = compose?.copy(text = text)
            runner.notice = saved
            viewModel.refresh()
        }
    }

    DockerPageScaffold(stringResource(R.string.docker_compose), onBack, actions = {
        if (canEdit) {
            if (runner.running != null) {
                CircularProgressIndicator(Modifier.size(24.dp).padding(end = 8.dp))
            } else {
                if (manager.canSaveWithoutRedeploy) {
                    TextButton(onClick = { save(false) }, enabled = changed) { Text(stringResource(R.string.docker_save)) }
                }
                TextButton(onClick = { save(true) }, enabled = changed) { Text(redeployButton) }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            runner.Messages()
            if (compose == null && runner.error == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (compose != null) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, readOnly = !canEdit || runner.running != null,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxSize().padding(bottom = 16.dp)
                )
            }
        }
    }
    runner.Dialogs()
}

@Composable
private fun LogsPage(title: String, load: suspend () -> String, viewModel: DockerViewModel, onBack: () -> Unit) {
    var log by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableStateOf(0) }
    LaunchedEffect(reloadKey) {
        loading = true
        try {
            log = load()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = viewModel.message(e)
        } finally {
            loading = false
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(log) { scroll.scrollTo(scroll.maxValue) }

    DockerPageScaffold(title, onBack, actions = {
        IconButton(onClick = { reloadKey++ }) { Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh)) }
    }) { padding ->
        PullToRefreshBox(isRefreshing = loading, onRefresh = { reloadKey++ }, modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp)) {
                error?.let { Text(it, color = StatusRed) }
                log?.let {
                    SelectionContainer {
                        Text(
                            it.ifBlank { stringResource(R.string.docker_no_logs) },
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(title: String, isRunning: Boolean, disabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = !disabled, modifier = Modifier.fillMaxWidth()) {
        if (isRunning) CircularProgressIndicator(Modifier.size(18.dp).padding(end = 8.dp), strokeWidth = 2.dp)
        Text(title)
    }
}

// MARK: - Running actions

data class DockerConfirmation(val title: String, val message: String, val button: String)

/** Runs one action at a time, asks first where needed, and shows what happened. */
private class DockerRunner(private val viewModel: DockerViewModel, private val launch: (suspend () -> Unit) -> Unit) {
    var running by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var pending by mutableStateOf<Pending?>(null)

    class Pending(
        val id: String,
        val confirmation: DockerConfirmation?,
        val destructive: Boolean,
        val textPrompt: Pair<String, String>?,
        val work: suspend (String?) -> Unit
    )

    /** Like [ask], but can first ask for a line of text, which [work] receives. */
    fun askForText(
        confirmation: DockerConfirmation?, id: String, destructive: Boolean,
        textPrompt: Pair<String, String>? = null, work: suspend (String?) -> Unit
    ) {
        if (running != null) return
        if (confirmation == null && textPrompt == null) run(id, null, work)
        else pending = Pending(id, confirmation, destructive, textPrompt, work)
    }

    fun ask(confirmation: DockerConfirmation?, id: String, destructive: Boolean, work: suspend () -> Unit) =
        askForText(confirmation, id, destructive, null) { work() }

    fun run(id: String, text: String?, work: suspend (String?) -> Unit) {
        running = id
        error = null
        notice = null
        launch {
            try {
                work(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = viewModel.message(e)
            } finally {
                running = null
            }
        }
    }

    @Composable
    fun Messages() {
        error?.let { Text(it, color = StatusRed, modifier = Modifier.padding(vertical = 4.dp)) }
        notice?.let { Text(it, color = StatusGreen, modifier = Modifier.padding(vertical = 4.dp)) }
    }

    @Composable
    fun Dialogs() {
        val current = pending ?: return
        var text by remember(current) { mutableStateOf(current.textPrompt?.second.orEmpty()) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(current.confirmation?.title ?: current.textPrompt?.first.orEmpty()) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    current.confirmation?.message?.takeIf { it.isNotBlank() }?.let { Text(it) }
                    if (current.textPrompt != null) {
                        OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true, label = { Text(current.textPrompt.first) })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    run(current.id, if (current.textPrompt != null) text else null, current.work)
                }) {
                    Text(
                        current.confirmation?.button ?: stringResource(R.string.docker_save),
                        color = if (current.destructive) StatusRed else Color.Unspecified
                    )
                }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun rememberRunner(viewModel: DockerViewModel): DockerRunner {
    val scope = rememberCoroutineScope()
    return remember { DockerRunner(viewModel) { work -> scope.launch { work() } } }
}

// MARK: - Presentation

private val DockerState.color: Color
    @Composable get() = when (this) {
        DockerState.RUNNING -> StatusGreen
        DockerState.PARTIAL, DockerState.RESTARTING, DockerState.UNHEALTHY, DockerState.PAUSED -> StatusOrange
        DockerState.STOPPED -> StatusRed
        DockerState.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }

private val DockerState.label: Int
    get() = when (this) {
        DockerState.RUNNING -> R.string.docker_state_running
        DockerState.PARTIAL -> R.string.docker_state_partial
        DockerState.STOPPED -> R.string.docker_state_stopped
        DockerState.PAUSED -> R.string.docker_state_paused
        DockerState.RESTARTING -> R.string.docker_state_restarting
        DockerState.UNHEALTHY -> R.string.docker_state_unhealthy
        DockerState.UNKNOWN -> R.string.docker_state_unknown
    }

private fun availableActions(state: DockerState) =
    if (state.isRunning || state == DockerState.RESTARTING) listOf(DockerContainerAction.RESTART, DockerContainerAction.STOP)
    else listOf(DockerContainerAction.START)

private val DockerContainerAction.label: Int
    get() = when (this) {
        DockerContainerAction.START -> R.string.docker_start
        DockerContainerAction.STOP -> R.string.docker_stop
        DockerContainerAction.RESTART -> R.string.docker_restart
    }

private val DockerStackAction.label: Int
    get() = when (this) {
        DockerStackAction.START -> R.string.docker_start
        DockerStackAction.STOP -> R.string.docker_stop
        DockerStackAction.RESTART -> R.string.docker_restart
        DockerStackAction.UPDATE -> R.string.docker_update
    }

private fun DockerContainerAction.confirmation(name: String, viewModel: DockerViewModel): DockerConfirmation? =
    if (this == DockerContainerAction.STOP) viewModel.confirmation(R.string.docker_confirm_stop, name, R.string.docker_confirm_stop_body, R.string.docker_stop) else null

private fun DockerStackAction.confirmation(name: String, viewModel: DockerViewModel): DockerConfirmation? = when (this) {
    DockerStackAction.STOP -> viewModel.confirmation(R.string.docker_confirm_stop, name, R.string.docker_confirm_stop_body, R.string.docker_stop)
    DockerStackAction.UPDATE -> viewModel.confirmation(R.string.docker_confirm_update, name, R.string.docker_confirm_update_body, R.string.docker_update)
    DockerStackAction.START, DockerStackAction.RESTART -> null
}
