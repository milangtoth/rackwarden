package com.milangtoth.rackwarden.ui.arr

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.ui.components.DashboardScaffold
import com.milangtoth.rackwarden.ui.theme.StatusBlue
import com.milangtoth.rackwarden.ui.theme.StatusGreen
import com.milangtoth.rackwarden.ui.theme.StatusOrange
import com.milangtoth.rackwarden.ui.theme.StatusRed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date

private sealed interface ArrPage {
    data class Item(val item: ArrItem) : ArrPage
    data class Child(val child: ArrChild) : ArrPage
    data class Releases(val target: ArrTarget, val title: String) : ArrPage
    data object Add : ArrPage
    data class AddForm(val lookup: ArrLookup) : ArrPage
}

private enum class ArrTab(val label: Int) {
    LIBRARY(R.string.arr_library), ACTIVITY(R.string.arr_activity), WANTED(R.string.arr_wanted), UPCOMING(R.string.arr_upcoming)
}

private enum class ArrSort(val label: Int) { NAME(R.string.arr_sort_name), ADDED(R.string.arr_sort_added), MISSING(R.string.arr_sort_missing) }

/** Lidarr, Sonarr and Radarr: a library to browse, what is downloading, what is missing and what is next. */
@Composable
fun ArrDashboardScreen(
    title: String,
    onNavigateBack: () -> Unit,
    onNavigateToInstance: (String) -> Unit,
    viewModel: ArrViewModel = hiltViewModel()
) {
    val library by viewModel.library.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val instances by viewModel.instances.collectAsStateWithLifecycle()
    val manager by viewModel.manager.collectAsStateWithLifecycle()
    val version by viewModel.version.collectAsStateWithLifecycle()
    val pages = remember { mutableStateListOf<ArrPage>() }
    var tab by remember { mutableStateOf(ArrTab.LIBRARY) }
    var filter by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(ArrSort.NAME) }
    var menu by remember { mutableStateOf(false) }
    val runner = rememberArrRunner(viewModel)
    val snackbar = remember { SnackbarHostState() }

    BackHandler(enabled = pages.isNotEmpty()) { pages.removeAt(pages.lastIndex) }
    val back: () -> Unit = { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) else onNavigateBack() }
    val current = manager
    val page = pages.lastOrNull()
    if (page != null && current != null) {
        when (page) {
            is ArrPage.Item -> ItemPage(current, page.item, viewModel, back) { pages += it }
            is ArrPage.Child -> ChildPage(current, page.child, viewModel, back) { pages += it }
            is ArrPage.Releases -> ReleasePage(current, page.target, viewModel, back)
            ArrPage.Add -> AddPage(current, viewModel, back) { pages += ArrPage.AddForm(it) }
            is ArrPage.AddForm -> AddFormPage(current, page.lookup, viewModel, back) {
                pages.clear()
                viewModel.refresh()
            }
        }
        return
    }

    DashboardScaffold(
        title = title,
        state = library,
        isRefreshing = isRefreshing,
        onRefresh = { viewModel.refresh() },
        instances = instances,
        instanceId = viewModel.instanceId,
        onNavigateBack = onNavigateBack,
        onNavigateToInstance = onNavigateToInstance,
        snackbar = snackbar,
        actions = {
            if (current != null) {
                IconButton(onClick = { pages += ArrPage.Add }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.arr_add))
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.arr_commands))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        ARR_COMMANDS.forEach { command ->
                            DropdownMenuItem(text = { Text(stringResource(commandLabel(command))) }, onClick = {
                                menu = false
                                runner.ask(null, command, false) {
                                    current.run(command)
                                    runner.notice = runner.text(R.string.arr_command_started)
                                }
                            })
                        }
                        version?.let { DropdownMenuItem(text = { Text(stringResource(R.string.arr_version, it)) }, onClick = {}, enabled = false) }
                    }
                }
            }
        }
    ) { items ->
        item {
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                ArrTab.entries.forEach { entry ->
                    Tab(selected = tab == entry, onClick = { tab = entry }, text = { Text(stringResource(entry.label), maxLines = 1) })
                }
            }
        }
        item { runner.Messages() }
        val manager = current ?: return@DashboardScaffold
        when (tab) {
            ArrTab.LIBRARY -> libraryTab(items, manager.app, filter, { filter = it }, sort, { sort = it }) { pages += ArrPage.Item(it) }
            ArrTab.ACTIVITY -> item { ActivityTab(manager, viewModel) }
            ArrTab.WANTED -> item { WantedTab(manager, viewModel, runner) }
            ArrTab.UPCOMING -> item { UpcomingTab(manager, viewModel) }
        }
    }
    runner.Dialogs()
}

private fun commandLabel(command: String) = when (command) {
    "searchMissing" -> R.string.media_action_short_search_missing
    "rssSync" -> R.string.media_action_short_rss_sync
    "refresh" -> R.string.media_action_short_refresh_index
    "rescan" -> R.string.media_action_short_rescan
    "downloadedScan" -> R.string.media_action_short_downloaded_scan
    else -> R.string.media_action_short_health_check
}

private fun LazyListScope.libraryTab(
    all: List<ArrItem>, app: ArrApp, filter: String, onFilter: (String) -> Unit, sort: ArrSort, onSort: (ArrSort) -> Unit,
    open: (ArrItem) -> Unit
) {
    val query = filter.trim().lowercase()
    val items = all.filter { query.isEmpty() || query in it.title.lowercase() || it.genres.any { genre -> query in genre.lowercase() } }
        .let { list ->
            when (sort) {
                ArrSort.NAME -> list.sortedBy { it.sortTitle.lowercase() }
                ArrSort.ADDED -> list.sortedByDescending { it.added ?: Instant.MIN }
                ArrSort.MISSING -> list.sortedWith(compareByDescending<ArrItem> { it.missing }.thenBy { it.sortTitle.lowercase() })
            }
        }
    item {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = filter, onValueChange = onFilter, singleLine = true, modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.arr_filter)) }
            )
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { open = true }) { Icon(Icons.Default.Sort, contentDescription = stringResource(sort.label)) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    ArrSort.entries.forEach { entry ->
                        DropdownMenuItem(text = { Text(stringResource(entry.label)) }, onClick = { onSort(entry); open = false })
                    }
                }
            }
        }
    }
    if (items.isEmpty()) item { Muted(if (query.isEmpty()) R.string.arr_empty_library else R.string.no_data) }
    // Three tiles a row, in a list so it scrolls with the rest of the screen.
    items(items.chunked(3), key = { row -> row.first().id }) { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { item ->
                Column(Modifier.weight(1f).clickable { open(item) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box {
                        Artwork(item.posters, app, Modifier.fillMaxWidth())
                        if (!item.monitored) {
                            Icon(
                                Icons.Default.BookmarkBorder, contentDescription = stringResource(R.string.arr_unmonitored),
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), RoundedCornerShape(50)).padding(3.dp).size(14.dp)
                            )
                        }
                    }
                    Text(item.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Progress(item.have, item.total, isMovie = app == ArrApp.RADARR)
                }
            }
            repeat(3 - row.size) { Box(Modifier.weight(1f)) }
        }
    }
}

/** Artwork from the first address that loads, in a square for music and a poster shape otherwise. */
@Composable
private fun Artwork(posters: List<String>, app: ArrApp, modifier: Modifier = Modifier, width: Dp? = null) {
    var index by remember(posters) { mutableStateOf(0) }
    val ratio = if (app == ArrApp.LIDARR) 1f else 2f / 3f
    val shape = RoundedCornerShape(10.dp)
    val sized = (if (width != null) Modifier.width(width) else modifier).aspectRatio(ratio).clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
    Box(sized, contentAlignment = Alignment.Center) {
        val url = posters.getOrNull(index)
        if (url != null) {
            AsyncImage(
                model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onError = { if (index < posters.lastIndex) index++ else index = posters.size }
            )
        } else {
            Icon(
                if (app == ArrApp.LIDARR) Icons.Default.MusicNote else Icons.Default.Movie, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun Progress(have: Int, total: Int, isMovie: Boolean = false) {
    val complete = total > 0 && have >= total
    Text(
        if (isMovie) stringResource(if (complete) R.string.arr_downloaded else R.string.arr_missing) else "$have/$total",
        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
        color = when {
            complete -> StatusGreen
            have == 0 -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> StatusOrange
        }
    )
}

@Composable
private fun Muted(text: Int) {
    Text(stringResource(text), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

// MARK: - Pages

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArrPageScaffold(title: String, onBack: () -> Unit, content: LazyListScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content
        )
    }
}

@Composable
private fun MonitorRow(monitored: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.arr_monitored), modifier = Modifier.weight(1f))
        Switch(checked = monitored, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun Action(title: String, running: Boolean, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        if (running) CircularProgressIndicator(Modifier.size(18.dp).padding(end = 8.dp), strokeWidth = 2.dp)
        Text(title)
    }
}

@Composable
private fun ItemPage(manager: ArrManager, start: ArrItem, viewModel: ArrViewModel, onBack: () -> Unit, open: (ArrPage) -> Unit) {
    val runner = rememberArrRunner(viewModel)
    val context = LocalContext.current
    var item by remember(start.id) { mutableStateOf(start) }
    var sections by remember(start.id) { mutableStateOf<List<ArrSection>?>(null) }
    var showsOverview by remember { mutableStateOf(false) }
    val reload: suspend () -> Unit = {
        try {
            sections = manager.sections(item)
            item = runCatching { manager.item(item.id) }.getOrDefault(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (sections == null) sections = emptyList()
            runner.error = viewModel.message(e)
        }
    }
    LaunchedEffect(start.id) { reload() }

    ArrPageScaffold(item.title, onBack) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Artwork(item.posters, manager.app, width = 96.dp)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    val line = listOfNotNull(item.year?.toString(), item.detail, item.statusText?.replaceFirstChar { it.uppercase() })
                    if (line.isNotEmpty()) Text(line.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    if (item.genres.isNotEmpty()) {
                        Text(item.genres.take(3).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Progress(item.have, item.total, isMovie = manager.app == ArrApp.RADARR)
                    item.quality?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    if (item.sizeOnDisk > 0) Text(Formatter.formatShortFileSize(context, item.sizeOnDisk), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item.overview?.let { overview ->
            item {
                Text(
                    overview, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (showsOverview) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { showsOverview = !showsOverview }
                )
            }
        }
        item { runner.Messages() }
        item {
            MonitorRow(item.monitored, runner.running == null) { value ->
                runner.ask(null, "monitor", false) {
                    manager.setMonitored(ArrTarget.Item(item), value)
                    item = item.copy(monitored = value)
                    viewModel.refresh()
                }
            }
        }
        item {
            Action(
                stringResource(if (manager.app == ArrApp.RADARR) R.string.arr_search else R.string.arr_search_missing),
                runner.running == "search", runner.running == null
            ) {
                runner.ask(null, "search", false) {
                    manager.search(ArrTarget.Item(item))
                    runner.notice = runner.text(R.string.arr_search_started)
                }
            }
        }
        if (manager.canPickRelease(ArrTarget.Item(item))) {
            item { Action(stringResource(R.string.arr_pick_release), false, true) { open(ArrPage.Releases(ArrTarget.Item(item), item.title)) } }
        }
        val loaded = sections
        if (loaded == null && manager.app != ArrApp.RADARR) {
            item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        }
        loaded?.forEach { section ->
            item {
                Text(stringResource(sectionLabel(section.id)), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            }
            items(section.children, key = { "${section.id}-${it.id}" }) { child ->
                ChildRow(child, manager.app, onClick = { open(ArrPage.Child(child)) }) {
                    ChildMenu(child, runner, manager) { runner.launch { reload() } }
                }
            }
        }
    }
    runner.Dialogs()
}

private fun sectionLabel(id: String) = when (id) {
    "album" -> R.string.arr_albums
    "ep" -> R.string.arr_eps
    "single" -> R.string.arr_singles
    "seasons" -> R.string.arr_seasons
    else -> R.string.arr_other
}

@Composable
private fun childTitle(child: ArrChild, app: ArrApp): String = when {
    app != ArrApp.SONARR -> child.title
    child.id == 0 -> stringResource(R.string.arr_specials)
    else -> stringResource(R.string.arr_season, child.id)
}

@Composable
private fun ChildRow(child: ArrChild, app: ArrApp, onClick: () -> Unit, menu: @Composable () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (app == ArrApp.LIDARR) Artwork(child.posters, app, width = 48.dp)
            Column(Modifier.weight(1f)) {
                Text(childTitle(child, app), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                child.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Progress(child.have, child.total)
            Icon(
                if (child.monitored) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                contentDescription = stringResource(if (child.monitored) R.string.arr_monitored else R.string.arr_unmonitored),
                tint = if (child.monitored) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            menu()
        }
    }
}

@Composable
private fun ChildMenu(child: ArrChild, runner: ArrRunner, manager: ArrManager, reload: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.arr_commands)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.arr_search)) }, onClick = {
                open = false
                runner.ask(null, "search-${child.id}", false) {
                    manager.search(ArrTarget.Child(child))
                    runner.notice = runner.text(R.string.arr_search_started)
                }
            })
            DropdownMenuItem(text = { Text(stringResource(if (child.monitored) R.string.arr_unmonitor else R.string.arr_monitor)) }, onClick = {
                open = false
                runner.ask(null, "monitor-${child.id}", false) {
                    manager.setMonitored(ArrTarget.Child(child), !child.monitored)
                    reload()
                }
            })
        }
    }
}

@Composable
private fun ChildPage(manager: ArrManager, start: ArrChild, viewModel: ArrViewModel, onBack: () -> Unit, open: (ArrPage) -> Unit) {
    val runner = rememberArrRunner(viewModel)
    var child by remember(start.id) { mutableStateOf(start) }
    var leaves by remember(start.id) { mutableStateOf<List<ArrLeaf>?>(null) }
    val reload: suspend () -> Unit = {
        try {
            leaves = manager.leaves(child)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (leaves == null) leaves = emptyList()
            runner.error = viewModel.message(e)
        }
    }
    LaunchedEffect(start.id) { reload() }
    val title = childTitle(child, manager.app)

    ArrPageScaffold(title, onBack) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (manager.app == ArrApp.LIDARR) Artwork(child.posters, manager.app, width = 88.dp)
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    child.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Progress(child.have, child.total)
                }
            }
        }
        item { runner.Messages() }
        item {
            MonitorRow(child.monitored, runner.running == null) { value ->
                runner.ask(null, "monitor", false) {
                    manager.setMonitored(ArrTarget.Child(child), value)
                    child = child.copy(monitored = value)
                    viewModel.refresh()
                }
            }
        }
        item {
            Action(stringResource(R.string.arr_search), runner.running == "search", runner.running == null) {
                runner.ask(null, "search", false) {
                    manager.search(ArrTarget.Child(child))
                    runner.notice = runner.text(R.string.arr_search_started)
                }
            }
        }
        if (manager.canPickRelease(ArrTarget.Child(child))) {
            item { Action(stringResource(R.string.arr_pick_release), false, true) { open(ArrPage.Releases(ArrTarget.Child(child), title)) } }
        }
        val list = leaves
        when {
            list == null -> item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            list.isEmpty() -> item { Muted(R.string.no_data) }
            else -> items(list, key = { it.id }) { leaf -> LeafRow(leaf, child, manager, runner, open) { runner.launch { reload() } } }
        }
    }
    runner.Dialogs()
}

@Composable
private fun LeafRow(leaf: ArrLeaf, child: ArrChild, manager: ArrManager, runner: ArrRunner, open: (ArrPage) -> Unit, reload: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        leaf.number?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(24.dp)) }
        Column(Modifier.weight(1f)) {
            Text(leaf.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            leaf.date?.let { Text(formatDate(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (leaf.isActionable && leaf.monitored != null) {
            Icon(
                if (leaf.monitored) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, contentDescription = null,
                tint = if (leaf.monitored) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        Icon(
            if (leaf.hasFile) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
            contentDescription = stringResource(if (leaf.hasFile) R.string.arr_downloaded else R.string.arr_missing),
            tint = if (leaf.hasFile) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)
        )
        if (leaf.isActionable) {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.arr_commands)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.arr_search)) }, onClick = {
                        menu = false
                        runner.ask(null, "search-${leaf.id}", false) {
                            manager.search(ArrTarget.Leaf(leaf, child))
                            runner.notice = runner.text(R.string.arr_search_started)
                        }
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.arr_pick_release)) }, onClick = {
                        menu = false
                        open(ArrPage.Releases(ArrTarget.Leaf(leaf, child), leaf.title))
                    })
                    DropdownMenuItem(text = { Text(stringResource(if (leaf.monitored == true) R.string.arr_unmonitor else R.string.arr_monitor)) }, onClick = {
                        menu = false
                        runner.ask(null, "monitor-${leaf.id}", false) {
                            manager.setMonitored(ArrTarget.Leaf(leaf, child), leaf.monitored != true)
                            reload()
                        }
                    })
                }
            }
        }
    }
}

private fun formatDate(instant: Instant): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date.from(instant))

@Composable
private fun ReleasePage(manager: ArrManager, target: ArrTarget, viewModel: ArrViewModel, onBack: () -> Unit) {
    val runner = rememberArrRunner(viewModel)
    val context = LocalContext.current
    var releases by remember { mutableStateOf<List<ArrRelease>?>(null) }
    val grabbed = remember { mutableStateListOf<String>() }
    LaunchedEffect(target) {
        try {
            releases = manager.releases(target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            releases = emptyList()
            runner.error = viewModel.message(e)
        }
    }
    val grab = stringResource(R.string.arr_grab)
    val question = stringResource(R.string.arr_grab_question)
    val rejected = stringResource(R.string.arr_grab_rejected)

    ArrPageScaffold(stringResource(R.string.arr_pick_release), onBack) {
        item { runner.Messages() }
        val list = releases
        when {
            list == null -> item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Muted(R.string.arr_asking_indexers)
                }
            }
            list.isEmpty() -> item { Muted(R.string.arr_no_releases) }
            else -> items(list, key = { it.id }) { release ->
                ElevatedCard(
                    onClick = {
                        runner.ask(ArrConfirmation(if (release.isApproved) question else rejected, release.title, grab), release.id, !release.isApproved) {
                            manager.grab(release)
                            grabbed += release.id
                            runner.notice = runner.text(R.string.arr_grabbed)
                        }
                    },
                    enabled = runner.running == null && release.id !in grabbed,
                    modifier = Modifier.fillMaxWidth().alpha(if (release.isApproved) 1f else 0.6f)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(release.title, style = MaterialTheme.typography.bodyMedium, maxLines = 3, modifier = Modifier.weight(1f))
                            if (runner.running == release.id) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            if (release.id in grabbed) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusGreen)
                        }
                        val facts = listOfNotNull(
                            release.quality,
                            release.size.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) },
                            release.ageHours?.let { if (it < 48) "${it.toInt()} h" else "${(it / 24).toInt()} d" },
                            release.indexer,
                            if (release.isTorrent) release.seeders?.let { "▲$it ▼${release.leechers ?: 0}" } else "Usenet"
                        )
                        Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        release.rejections.forEach { Text("⚠ $it", style = MaterialTheme.typography.labelSmall, color = StatusRed) }
                    }
                }
            }
        }
    }
    runner.Dialogs()
}

// MARK: - Activity, wanted, upcoming

@Composable
private fun ActivityTab(manager: ArrManager, viewModel: ArrViewModel) {
    var queue by remember { mutableStateOf<List<ArrQueueEntry>?>(null) }
    var history by remember { mutableStateOf<List<ArrHistoryEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(manager) {
        try {
            queue = manager.queue()
            history = manager.history()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = viewModel.message(e)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        error?.let { Text(it, color = StatusRed) }
        Title(R.string.arr_queue, queue?.size)
        if (queue?.isEmpty() == true) Muted(R.string.arr_empty_queue)
        queue?.forEach { entry ->
            ElevatedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    entry.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                    LinearProgressIndicator(progress = { entry.progress }, modifier = Modifier.fillMaxWidth(), color = if (entry.isWarning) StatusOrange else MaterialTheme.colorScheme.primary)
                    Row {
                        Text(entry.status.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = if (entry.isWarning) StatusOrange else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        entry.timeLeft?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                    entry.message?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = StatusOrange) }
                }
            }
        }
        Title(R.string.arr_history, history?.size)
        history?.forEach { entry ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(entry.title, maxLines = 2, color = if (entry.isFailure) StatusRed else MaterialTheme.colorScheme.onSurface)
                    Text(
                        listOfNotNull(entry.event, entry.subtitle).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                entry.date?.let { Text(formatDate(it), style = MaterialTheme.typography.labelSmall) }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Title(text: Int, count: Int?) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(stringResource(text), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        count?.let { Text("$it", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun WantedTab(manager: ArrManager, viewModel: ArrViewModel, runner: ArrRunner) {
    var cutoff by remember { mutableStateOf(false) }
    var entries by remember { mutableStateOf<List<ArrEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(manager, cutoff) {
        entries = null
        try {
            entries = manager.wanted(cutoff)
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            entries = emptyList()
            error = viewModel.message(e)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!cutoff, { cutoff = false }, label = { Text(stringResource(R.string.arr_missing)) })
            FilterChip(cutoff, { cutoff = true }, label = { Text(stringResource(R.string.arr_cutoff)) })
        }
        error?.let { Text(it, color = StatusRed) }
        val list = entries
        when {
            list == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            list.isEmpty() -> Muted(R.string.arr_nothing_wanted)
            else -> {
                Action(stringResource(R.string.arr_search_all, list.size), runner.running == "all", runner.running == null) {
                    runner.ask(null, "all", false) {
                        manager.search(list)
                        runner.notice = runner.text(R.string.arr_search_started)
                    }
                }
                list.forEach { entry ->
                    ElevatedCard(Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                val line = listOfNotNull(entry.subtitle, entry.date?.let(::formatDate))
                                if (line.isNotEmpty()) Text(line.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                            IconButton(enabled = runner.running == null, onClick = {
                                runner.ask(null, "search-${entry.id}", false) {
                                    manager.search(listOf(entry))
                                    runner.notice = runner.text(R.string.arr_search_started)
                                }
                            }) { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.arr_search)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpcomingTab(manager: ArrManager, viewModel: ArrViewModel) {
    var entries by remember { mutableStateOf<List<ArrEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(manager) {
        try {
            entries = manager.upcoming()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            entries = emptyList()
            error = viewModel.message(e)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        error?.let { Text(it, color = StatusRed) }
        val list = entries ?: return@Column CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
        if (list.isEmpty()) Muted(R.string.arr_nothing_upcoming)
        list.groupBy { it.date?.atZone(ZoneId.systemDefault())?.toLocalDate() }.forEach { (day, dayEntries) ->
            Text(
                day?.let { DateFormat.getDateInstance(DateFormat.FULL).format(Date.from(it.atStartOfDay(ZoneId.systemDefault()).toInstant())) } ?: "–",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp)
            )
            dayEntries.forEach { entry ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            entry.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                        }
                        if (entry.hasFile) Icon(Icons.Default.CheckCircle, contentDescription = stringResource(R.string.arr_downloaded), tint = StatusGreen)
                    }
                }
            }
        }
    }
}

// MARK: - Adding

@Composable
private fun AddPage(manager: ArrManager, viewModel: ArrViewModel, onBack: () -> Unit, open: (ArrLookup) -> Unit) {
    var term by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ArrLookup>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun search() {
        if (term.isBlank()) return
        searching = true
        scope.launch {
            try {
                results = manager.lookup(term.trim())
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = viewModel.message(e)
            } finally {
                searching = false
            }
        }
    }
    ArrPageScaffold(stringResource(R.string.arr_add), onBack) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = term, onValueChange = { term = it }, singleLine = true, modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.arr_search_to_add)) },
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search() }),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search)
                )
                IconButton(onClick = { search() }) { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.arr_search)) }
            }
        }
        error?.let { item { Text(it, color = StatusRed) } }
        if (searching) item { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        if (results?.isEmpty() == true) item { Muted(R.string.no_data) }
        items(results.orEmpty(), key = { it.id }) { result ->
            val inLibrary = result.existingId != null && !result.isAlbum
            ElevatedCard(onClick = { open(result) }, enabled = !inLibrary, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(result.posters, manager.app, width = 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(result.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        val line = listOfNotNull(result.year?.toString(), result.subtitle?.takeIf { it.isNotBlank() })
                        if (line.isNotEmpty()) Text(line.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        if (result.isAlbum) Text(stringResource(R.string.arr_just_this_release), style = MaterialTheme.typography.labelSmall, color = StatusBlue)
                    }
                    if (inLibrary) Text(stringResource(R.string.arr_in_library), style = MaterialTheme.typography.labelSmall, color = StatusGreen)
                }
            }
        }
    }
}

@Composable
private fun AddFormPage(manager: ArrManager, lookup: ArrLookup, viewModel: ArrViewModel, onBack: () -> Unit, onAdded: () -> Unit) {
    val runner = rememberArrRunner(viewModel)
    val options = manager.monitorOptions(lookup)
    // Nothing is monitored or searched unless asked for, so adding can't start big downloads by
    // accident. A single album is the exception: getting it is the point of adding it.
    var monitor by remember { mutableStateOf("none") }
    var searchNow by remember { mutableStateOf(lookup.isAlbum) }
    var configuration by remember { mutableStateOf<ArrAddConfiguration?>(null) }
    var quality by remember { mutableStateOf<ArrOption?>(null) }
    var root by remember { mutableStateOf<ArrOption?>(null) }
    var language by remember { mutableStateOf<ArrOption?>(null) }
    var metadata by remember { mutableStateOf<ArrOption?>(null) }
    LaunchedEffect(lookup.id) {
        try {
            val loaded = manager.addConfiguration()
            configuration = loaded
            quality = loaded.qualityProfiles.firstOrNull()
            root = loaded.rootFolders.firstOrNull()
            language = loaded.languageProfiles.firstOrNull()
            metadata = loaded.metadataProfiles.firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runner.error = viewModel.message(e)
        }
    }
    ArrPageScaffold(lookup.title, onBack) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Artwork(lookup.posters, manager.app, width = 72.dp)
                Column {
                    Text(lookup.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    lookup.subtitle?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    lookup.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        if (lookup.isAlbum) item { Text(stringResource(R.string.arr_just_this_release_hint), style = MaterialTheme.typography.bodySmall) }
        item { runner.Messages() }
        if (options.isNotEmpty()) {
            item { Text(stringResource(R.string.arr_monitor), style = MaterialTheme.typography.titleSmall) }
            item {
                Column {
                    options.forEach { option ->
                        Row(Modifier.fillMaxWidth().clickable { monitor = option }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = monitor == option, onClick = { monitor = option })
                            Text(stringResource(monitorLabel(option)))
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.arr_start_search), modifier = Modifier.weight(1f))
                Switch(checked = searchNow, onCheckedChange = { searchNow = it })
            }
        }
        configuration?.let { loaded ->
            item { OptionPicker(R.string.media_request_quality_profile, loaded.qualityProfiles, quality) { quality = it } }
            item { OptionPicker(R.string.media_request_root_folder, loaded.rootFolders, root) { root = it } }
            item { OptionPicker(R.string.media_request_language_profile, loaded.languageProfiles, language) { language = it } }
            item { OptionPicker(R.string.media_request_metadata_profile, loaded.metadataProfiles, metadata) { metadata = it } }
        }
        item {
            Action(stringResource(R.string.arr_add), runner.running == "add", runner.running == null && configuration != null) {
                runner.ask(null, "add", false) {
                    manager.add(lookup, ArrAddChoice(monitor, searchNow, quality, root, language, metadata))
                    onAdded()
                }
            }
        }
    }
    runner.Dialogs()
}

/** A choice between profiles or folders, shown only when there is more than one. */
@Composable
private fun OptionPicker(title: Int, options: List<ArrOption>, selected: ArrOption?, onSelect: (ArrOption) -> Unit) {
    if (options.size < 2) return
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), modifier = Modifier.weight(1f))
        Box {
            Text(selected?.label.orEmpty(), color = MaterialTheme.colorScheme.primary)
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = { onSelect(option); open = false })
                }
            }
        }
    }
}

private fun monitorLabel(option: String) = when (option) {
    "all" -> R.string.arr_monitor_all
    "future" -> R.string.arr_monitor_future
    "missing" -> R.string.arr_monitor_missing
    "existing" -> R.string.arr_monitor_existing
    "latest" -> R.string.arr_monitor_latest
    "first" -> R.string.arr_monitor_first
    "pilot" -> R.string.arr_monitor_pilot
    "firstSeason" -> R.string.arr_monitor_first_season
    "lastSeason" -> R.string.arr_monitor_last_season
    "movieOnly" -> R.string.arr_monitor_movie
    else -> R.string.arr_monitor_none
}

// MARK: - Running actions

data class ArrConfirmation(val title: String, val message: String, val button: String)

/** Runs one action at a time, asks first where needed, and shows what happened. */
private class ArrRunner(
    private val viewModel: ArrViewModel,
    private val context: android.content.Context,
    val launch: (suspend () -> Unit) -> Unit
) {
    var running by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var pending by mutableStateOf<Triple<ArrConfirmation, Boolean, Pair<String, suspend () -> Unit>>?>(null)

    fun text(id: Int): String = context.getString(id)

    fun ask(confirmation: ArrConfirmation?, id: String, destructive: Boolean, work: suspend () -> Unit) {
        if (running != null) return
        if (confirmation == null) run(id, work) else pending = Triple(confirmation, destructive, id to work)
    }

    private fun run(id: String, work: suspend () -> Unit) {
        running = id
        error = null
        notice = null
        launch {
            try {
                work()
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
        error?.let { Text(it, color = StatusRed) }
        notice?.let { Text(it, color = StatusGreen) }
    }

    @Composable
    fun Dialogs() {
        val (confirmation, destructive, action) = pending ?: return
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(confirmation.title) },
            text = { Text(confirmation.message) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    run(action.first, action.second)
                }) { Text(confirmation.button, color = if (destructive) StatusRed else MaterialTheme.colorScheme.primary) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
private fun rememberArrRunner(viewModel: ArrViewModel): ArrRunner {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember { ArrRunner(viewModel, context) { work -> scope.launch { work() } } }
}
