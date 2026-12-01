package com.milangtoth.rackwarden.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.milangtoth.rackwarden.domain.model.WidgetTab
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.net.toUri
import androidx.lifecycle.repeatOnLifecycle
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import com.milangtoth.rackwarden.data.repository.ServicesRepository
import com.milangtoth.rackwarden.ui.forwardauth.ForwardAuthDialog
import com.milangtoth.rackwarden.ui.forwardauth.ForwardAuthTarget
import com.milangtoth.rackwarden.ui.theme.StatusGreen
import com.milangtoth.rackwarden.ui.theme.StatusOrange
import com.milangtoth.rackwarden.ui.components.ServiceIcon
import com.milangtoth.rackwarden.ui.theme.primaryColor
import com.milangtoth.rackwarden.util.ServiceType
import coil3.compose.SubcomposeAsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive

@OptIn(ExperimentalMaterial3Api::class, kotlinx.coroutines.FlowPreview::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel = hiltViewModel(),
    onNavigateToService: (ServiceType, String) -> Unit,
    onNavigateToLogin: (ServiceType, String?) -> Unit
) {
    val reachability by viewModel.reachability.collectAsStateWithLifecycle()
    val pinging by viewModel.pinging.collectAsStateWithLifecycle()
    val widgets by viewModel.widgets.collectAsStateWithLifecycle()
    val isTailscaleConnected by viewModel.isTailscaleConnected.collectAsStateWithLifecycle()
    val instancesByType by viewModel.instancesByType.collectAsStateWithLifecycle()
    val preferredInstanceIds by viewModel.preferredInstanceIdByType.collectAsStateWithLifecycle()
    val instanceSummaries by viewModel.instanceSummaries.collectAsStateWithLifecycle()
    val summaryLoadingIds by viewModel.summaryLoadingIds.collectAsStateWithLifecycle()
    val refreshingInstanceIds by viewModel.refreshingInstanceIds.collectAsStateWithLifecycle()

    val signInNeeds by viewModel.signInNeeds.collectAsStateWithLifecycle()
    var proxySignIn by remember { mutableStateOf<ForwardAuthTarget?>(null) }
    var isEditing by rememberSaveable { mutableStateOf(false) }
    var showAddWidget by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = isEditing) { isEditing = false }

    val instancesById = instancesByType.values.flatten().associateBy { it.id }
    // Kept here while dragging, so the cards move at once and the saved order follows.
    var homeWidgets by remember { mutableStateOf(widgets[WidgetTab.HOME]) }
    LaunchedEffect(widgets) { homeWidgets = widgets[WidgetTab.HOME] }
    val entries = homeWidgets.mapNotNull { widget -> instancesById[widget.instanceId]?.let { widget to it } }
    val connectedCount = entries.size
    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
        val fromIndex = homeWidgets.indexOfFirst { it.id == from.key }
        val toIndex = homeWidgets.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            homeWidgets = homeWidgets.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
            viewModel.moveWidget(from.key as String, toIndex, WidgetTab.HOME)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                viewModel.refreshHome()
                delay(300_000L)
            }
        }
    }


    LaunchedEffect(Unit) {
        snapshotFlow {
            // Construct refresh key INSIDE snapshotFlow so Compose tracks all dependencies
            entries.map { (_, instance) ->
                "${instance.id}:${preferredInstanceIds[instance.type]}"
            }.sorted().joinToString("|")
        }
        .distinctUntilChanged()
        .debounce(1500L)
        .drop(1)
        .collect {
            viewModel.fetchSummaryData()
        }
    }

    val hasConfiguredPangolin = instancesByType[ServiceType.PANGOLIN].orEmpty().isNotEmpty()
    val hasUnreachableInstance = entries
        .map { it.second }
        .any { instance ->
            val r = reachability[instance.id]
            val s = instanceSummaries[instance.id]
            val isPinging = pinging[instance.id] == true
            val isSumLoading = summaryLoadingIds.contains(instance.id)
            val isRefreshing = refreshingInstanceIds.contains(instance.id)
            val resolvedReachable = when {
                s != null -> true
                r == true -> true
                r == false -> false
                isSumLoading || isPinging || isRefreshing -> null
                else -> null
            }
            resolvedReachable == false
        }
    val showVpnShortcut = (isTailscaleConnected || hasUnreachableInstance) &&
        !(hasConfiguredPangolin && isTailscaleConnected)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.systemBars
    ) { paddingValues ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(bottom = 24.dp, top = 16.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                LauncherHeader(
                    title = stringResource(R.string.app_name),
                    count = connectedCount,
                    isEditing = isEditing,
                    onEdit = { isEditing = true },
                    onAdd = { showAddWidget = true },
                    onDone = { isEditing = false }
                )
            }

            if (showVpnShortcut) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    TailscaleCard(isConnected = isTailscaleConnected)
                }
            }

            if (entries.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    WidgetEmptyState(onAdd = { showAddWidget = true })
                }
            }

            items(entries, key = { it.first.id }) { (widget, instance) ->
                val type = instance.type
                ReorderableItem(reorderState, key = widget.id) { isDragging ->
                    WidgetFrame(
                        isEditing = isEditing,
                        isDragging = isDragging,
                        onEnterEditing = { isEditing = true },
                        onRemove = { viewModel.removeWidget(widget.id, WidgetTab.HOME) },
                        onMoveEarlier = { viewModel.moveWidgetBy(widget.id, -1, WidgetTab.HOME) },
                        onMoveLater = { viewModel.moveWidgetBy(widget.id, 1, WidgetTab.HOME) },
                        dragHandle = Modifier.longPressDraggableHandle(enabled = isEditing)
                    ) {
                        InstanceCard(
                            type = type,
                            instance = instance,
                            isReachable = reachability[instance.id],
                            isPinging = pinging[instance.id] == true,
                            summary = instanceSummaries[instance.id],
                            isSummaryLoading = summaryLoadingIds.contains(instance.id),
                            isRefreshing = refreshingInstanceIds.contains(instance.id),
                            onOpen = {
                                // In edit mode a tap opens the service's settings.
                                if (isEditing) {
                                    onNavigateToLogin(type, instance.id)
                                    return@InstanceCard
                                }
                                when (val need = signInNeeds[instance.id]) {
                                    is ServicesRepository.SignInNeed.Proxy -> proxySignIn = need.target
                                    ServicesRepository.SignInNeed.Service -> onNavigateToLogin(type, instance.id)
                                    null -> onNavigateToService(type, instance.id)
                                }
                            },
                            needsSignIn = instance.id in signInNeeds,
                            onRefresh = { if (!isEditing) viewModel.checkReachability(instance.id, force = true) }
                        )
                    }
                }
            }

            if (entries.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = stringResource(R.string.home_summary_count).format(connectedCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    proxySignIn?.let { target ->
        ForwardAuthDialog(
            target = target,
            onFinish = {
                proxySignIn = null
                viewModel.renewProxySession(target.instanceId, it)
            },
            onDismiss = { proxySignIn = null }
        )
    }

    if (showAddWidget) {
        AddWidgetSheet(
            available = instancesByType.filterKeys { it.isHomeService }.values.flatten()
                .filterNot { widgets.contains(it.id, WidgetTab.HOME) },
            serviceTypes = WidgetTab.HOME.serviceTypes,
            onAddExisting = { instance ->
                viewModel.addWidget(instance.id, WidgetTab.HOME)
                showAddWidget = false
            },
            onAddNew = { type ->
                showAddWidget = false
                onNavigateToLogin(type, null)
            },
            onDismiss = { showAddWidget = false }
        )
    }
}



internal val LauncherCardHeight = 168.dp

@Composable
internal fun InstanceCard(
    type: ServiceType,
    instance: ServiceInstance,
    isReachable: Boolean?,
    isPinging: Boolean,
    summary: HomeViewModel.InstanceSummary?,
    isSummaryLoading: Boolean,
    isRefreshing: Boolean,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
    needsSignIn: Boolean = false,
    /** A short second line under the name. */
    detail: String? = null
) {
    val resolvedReachable = when {
        summary != null -> true
        isReachable == true -> true
        isReachable == false -> false
        isSummaryLoading || isPinging || isRefreshing -> null
        else -> null
    }
    val statusAccent = if (needsSignIn) StatusOrange else when (resolvedReachable) {
        true -> StatusGreen
        false -> Color(0xFFEF5350)
        null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusBackground = if (needsSignIn) StatusOrange.copy(alpha = 0.15f) else when (resolvedReachable) {
        true -> StatusGreen.copy(alpha = 0.15f)
        false -> Color(0xFFEF5350).copy(alpha = 0.15f)
        null -> MaterialTheme.colorScheme.surfaceVariant
    }
    val statusLabel = if (needsSignIn) stringResource(R.string.status_needs_sign_in) else when (resolvedReachable) {
        true -> stringResource(R.string.home_status_online)
        false -> stringResource(R.string.home_status_offline)
        null -> stringResource(R.string.home_verifying)
    }
    val cardShape = RoundedCornerShape(18.dp)

    // Resolve label key to localized string
    val summaryLabel = summary?.let { s ->
        when (s.label) {
            "containers" -> stringResource(R.string.portainer_containers)
            "total_queries" -> stringResource(R.string.pihole_total_queries)
            "adguard_total_queries" -> stringResource(R.string.adguard_total_queries)
            "systems_online" -> stringResource(R.string.beszel_systems_online)
            "repos" -> stringResource(R.string.gitea_repos)
            "linux_update_systems_up_to_date" -> stringResource(R.string.linux_update_widget_label)
            "technitium_blocked_queries" -> stringResource(R.string.technitium_blocked_queries)
            "dockhand_running_containers" -> stringResource(R.string.dockhand_running_containers)
            "dockhand_containers" -> stringResource(R.string.dockhand_containers)
            "dockmon_containers" -> stringResource(R.string.dockmon_containers)
            "komodo_containers" -> stringResource(R.string.komodo_containers)
            "maltrail_findings" -> stringResource(R.string.maltrail_findings)
            "uptime_kuma_monitors" -> stringResource(R.string.uptime_kuma_monitors)
            "crafty_running_servers" -> stringResource(R.string.crafty_running_servers)
            "proxy_hosts" -> stringResource(R.string.npm_proxy_hosts)
            "pangolin_sites_clients" -> stringResource(R.string.pangolin_sites_clients)
            "checks" -> stringResource(R.string.healthchecks_checks)
            "jellystat_watch_time" -> stringResource(R.string.jellystat_watch_time)
            "hosts" -> stringResource(R.string.patchmon_hosts)
            "plex_total_items" -> stringResource(R.string.plex_total_items)
            "coded_today" -> stringResource(R.string.wakapi_coded_today)
            "proxmox_guests_running" -> stringResource(R.string.proxmox_guests_running)
            "truenas_healthy_pools" -> stringResource(R.string.truenas_healthy_pools)
            "scrutiny_healthy_drives" -> stringResource(R.string.scrutiny_healthy_drives)
            "dockge_running_stacks" -> stringResource(R.string.dockge_running_stacks)
            "jellyfin_playing" -> stringResource(R.string.jellyfin_playing_now)
            "jellyfin_movies_series" -> stringResource(R.string.jellyfin_movies_series)
            "immich_active_jobs" -> stringResource(R.string.immich_active_jobs)
            "immich_photos_videos" -> stringResource(R.string.immich_photos_videos)
            else -> s.label.lowercase()
        }
    }

    Surface(
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Box {
            Column(
                modifier = Modifier
                    .clickable(onClick = onOpen)
                    .heightIn(min = LauncherCardHeight)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top
                ) {
                    ServiceIcon(
                        type = type,
                        size = 52.dp,
                        iconSize = 32.dp,
                        cornerRadius = 13.dp
                    )

                    Spacer(modifier = Modifier.weight(1f))

                    if (resolvedReachable == true && summary != null) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.widthIn(max = 108.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = summary.value,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = type.primaryColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    softWrap = false,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (summary.subValue != null) {
                                    Text(
                                        text = summary.subValue,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        softWrap = false,
                                        modifier = Modifier.padding(bottom = 1.dp)
                                    )
                                }
                            }
                            Text(
                                text = summaryLabel ?: "",
                                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 12.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End,
                                softWrap = false
                            )
                        }
                    } else if (resolvedReachable == true && isSummaryLoading) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(width = 52.dp, height = 14.dp)
                        ) {}
                    } else if (resolvedReachable == false) {
                        Surface(
                            shape = CircleShape,
                            color = type.primaryColor.copy(alpha = 0.1f),
                            modifier = Modifier.size(36.dp)
                        ) {
                            IconButton(onClick = onRefresh) {
                                val rotation by animateFloatAsState(
                                    targetValue = if (isPinging) 360f else 0f,
                                    animationSpec = if (isPinging) infiniteRepeatable(tween(1000, easing = LinearEasing)) else tween(300),
                                    label = "refresh_rotation"
                                )
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.refresh),
                                    tint = type.primaryColor,
                                    modifier = Modifier.graphicsLayer(rotationZ = rotation)
                                )
                            }
                        }
                    } else if (resolvedReachable == null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = type.primaryColor
                        )
                    }
                }

                Text(
                    text = instance.label.ifBlank { type.displayName },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = detail.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = statusBackground
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(statusAccent, CircleShape)
                            )
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusAccent,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }


                }
            }
        }
    }
}

@Composable
fun TailscaleCard(isConnected: Boolean) {
    val context = LocalContext.current

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(24.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    TailscaleLogo(Modifier.size(24.dp))
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable {
                        val launchIntent =
                            context.packageManager.getLaunchIntentForPackage("com.tailscale.ipn")
                                ?: context.packageManager.getLaunchIntentForPackage("com.tailscale.ipn.beta")
                        if (launchIntent != null) {
                            context.startActivity(launchIntent.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                        } else {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, "tailscale://app".toUri()))
                            } catch (_: ActivityNotFoundException) {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=com.tailscale.ipn".toUri()))
                                } catch (_: ActivityNotFoundException) {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            "https://play.google.com/store/apps/details?id=com.tailscale.ipn".toUri()
                                        )
                                    )
                                }
                            }
                        }
                    }
            ) {
                Text(
                    text = stringResource(R.string.tailscale_open),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(R.string.tailscale_tap_to_open),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            val statusColor = if (isConnected) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = stringResource(if (isConnected) R.string.tailscale_connected else R.string.tailscale_not_connected),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor
                    )
                }
            }
        }
    }
}


