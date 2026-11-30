package com.milangtoth.rackwarden.ui.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.milangtoth.rackwarden.data.repository.BeszelRepository
import com.milangtoth.rackwarden.data.repository.DockhandRepository
import com.milangtoth.rackwarden.data.repository.DockmonRepository
import com.milangtoth.rackwarden.data.repository.GiteaRepository
import com.milangtoth.rackwarden.data.repository.LinuxUpdateRepository
import com.milangtoth.rackwarden.data.repository.CraftyRepository
import com.milangtoth.rackwarden.data.repository.JellystatRepository
import com.milangtoth.rackwarden.data.repository.KomodoRepository
import com.milangtoth.rackwarden.data.repository.LocalPreferencesRepository
import com.milangtoth.rackwarden.data.repository.WidgetLayoutRepository
import com.milangtoth.rackwarden.domain.model.WidgetLayout
import com.milangtoth.rackwarden.domain.model.WidgetTab
import com.milangtoth.rackwarden.data.repository.MaltrailRepository
import com.milangtoth.rackwarden.data.repository.NginxProxyManagerRepository
import com.milangtoth.rackwarden.data.repository.HealthchecksRepository
import com.milangtoth.rackwarden.data.repository.PatchmonRepository
import com.milangtoth.rackwarden.data.repository.PangolinRepository
import com.milangtoth.rackwarden.data.repository.PlexRepository
import com.milangtoth.rackwarden.data.repository.ProxmoxRepository
import com.milangtoth.rackwarden.data.repository.PterodactylRepository
import com.milangtoth.rackwarden.data.repository.CalagopusRepository
import com.milangtoth.rackwarden.data.repository.DockgeRepository
import com.milangtoth.rackwarden.data.repository.ScrutinyRepository
import com.milangtoth.rackwarden.data.repository.AdGuardHomeRepository
import com.milangtoth.rackwarden.data.repository.PiholeRepository
import com.milangtoth.rackwarden.data.repository.PortainerRepository
import com.milangtoth.rackwarden.data.repository.ServicesRepository
import com.milangtoth.rackwarden.data.repository.TechnitiumRepository
import com.milangtoth.rackwarden.data.repository.TrueNasRepository
import com.milangtoth.rackwarden.data.repository.UptimeKumaRepository
import com.milangtoth.rackwarden.domain.model.OriginAccess
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import com.milangtoth.rackwarden.util.ServiceType
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.floor

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val servicesRepository: ServicesRepository,
    private val portainerRepository: PortainerRepository,
    private val piholeRepository: PiholeRepository,
    private val adGuardHomeRepository: AdGuardHomeRepository,
    private val jellystatRepository: JellystatRepository,
    private val beszelRepository: BeszelRepository,
    private val giteaRepository: GiteaRepository,
    private val linuxUpdateRepository: LinuxUpdateRepository,
    private val technitiumRepository: TechnitiumRepository,
    private val dockhandRepository: DockhandRepository,
    private val dockmonRepository: DockmonRepository,
    private val komodoRepository: KomodoRepository,
    private val maltrailRepository: MaltrailRepository,
    private val uptimeKumaRepository: UptimeKumaRepository,
    private val craftyRepository: CraftyRepository,
    private val nginxProxyManagerRepository: NginxProxyManagerRepository,
    private val healthchecksRepository: HealthchecksRepository,
    private val patchmonRepository: PatchmonRepository,
    private val plexRepository: PlexRepository,
    private val proxmoxRepository: ProxmoxRepository,
    private val trueNasRepository: TrueNasRepository,
    private val pangolinRepository: PangolinRepository,
    private val wakapiRepository: com.milangtoth.rackwarden.data.repository.WakapiRepository,
    private val pterodactylRepository: PterodactylRepository,
    private val calagopusRepository: CalagopusRepository,
    private val scrutinyRepository: ScrutinyRepository,
    private val jellyfinRepository: com.milangtoth.rackwarden.data.repository.JellyfinRepository,
    private val immichRepository: com.milangtoth.rackwarden.data.repository.ImmichRepository,
    private val dockgeRepository: DockgeRepository,
    private val localPreferencesRepository: LocalPreferencesRepository,
    private val widgetLayoutRepository: WidgetLayoutRepository
) : ViewModel() {

    /** Summary info for a single instance card. */
    data class InstanceSummary(val value: String, val subValue: String?, val label: String)

    val reachability: StateFlow<Map<String, Boolean?>> = servicesRepository.reachability
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val signInNeeds: StateFlow<Map<String, ServicesRepository.SignInNeed>> = servicesRepository.signInNeeds
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun renewProxySession(instanceId: String, access: OriginAccess?) {
        viewModelScope.launch { servicesRepository.renewProxySession(instanceId, access) }
    }

    val pinging: StateFlow<Map<String, Boolean>> = servicesRepository.pinging
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val instancesByType: StateFlow<Map<ServiceType, List<ServiceInstance>>> = servicesRepository.instancesByType
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val preferredInstancesByType: StateFlow<Map<ServiceType, ServiceInstance?>> = servicesRepository.preferredInstancesByType
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val preferredInstanceIdByType: StateFlow<Map<ServiceType, String?>> = servicesRepository.preferredInstanceIdByType
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val connectionStatus: StateFlow<Map<ServiceType, Boolean>> = instancesByType
        .map { grouped -> grouped.mapValues { it.value.isNotEmpty() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /** The widgets on Home and Servarr. */
    val widgets: StateFlow<WidgetLayout> = widgetLayoutRepository.layout
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WidgetLayout())

    val isTailscaleConnected: StateFlow<Boolean> = servicesRepository.isTailscaleConnected
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** Per-instance summary data, keyed by instance ID. */
    private val _instanceSummaries = MutableStateFlow<Map<String, InstanceSummary>>(emptyMap())
    val instanceSummaries: StateFlow<Map<String, InstanceSummary>> = _instanceSummaries

    private val _summaryLoadingIds = MutableStateFlow<Set<String>>(emptySet())
    val summaryLoadingIds: StateFlow<Set<String>> = _summaryLoadingIds

    private val _refreshingInstanceIds = MutableStateFlow<Set<String>>(emptySet())
    val refreshingInstanceIds: StateFlow<Set<String>> = _refreshingInstanceIds

    private var summaryJob: Job? = null
    private var homeRefreshJob: Job? = null

    fun checkReachability(instanceId: String, force: Boolean = false) {
        viewModelScope.launch {
            servicesRepository.checkReachability(instanceId, force = force)
        }
    }

    fun checkAllReachability() {
        viewModelScope.launch {
            servicesRepository.checkAllReachability()
        }
    }

    fun fetchSummaryData() {
        if (summaryJob?.isActive == true) return
        Log.d("HomeViewModel", "Fetching summary data...")
        summaryJob = viewModelScope.launch {
            try {
                fetchSummaryDataInternal(instancesByType.value)
            } finally {
                summaryJob = null
            }
        }
    }

    fun refreshHome() {
        if (homeRefreshJob?.isActive == true) return

        homeRefreshJob = viewModelScope.launch {
            val instancesList: List<ServiceInstance> = servicesRepository.allInstances.firstOrNull().orEmpty()
            val instancesMap: Map<ServiceType, List<ServiceInstance>> = ServiceType.homeTypes.associateWith { type ->
                instancesList.filter { instance -> instance.type == type }
            }

            val targetIds = ServiceType.homeTypes
                .flatMap { type -> instancesMap[type].orEmpty() }
                .filter { it.id !in reachability.value } // Only show spinner for truly unknown statuses
                .map { it.id }
                .toSet()

            if (targetIds.isNotEmpty()) {
                _refreshingInstanceIds.value = _refreshingInstanceIds.value + targetIds
            }

            try {
                coroutineScope {
                    launch { servicesRepository.checkAllReachability() }
                    launch {
                        val currentSummaryJob = summaryJob
                        if (currentSummaryJob?.isActive == true) {
                            currentSummaryJob.join()
                        } else {
                            fetchSummaryDataInternal(instancesMap)
                        }
                    }
                }
            } finally {
                _refreshingInstanceIds.value = _refreshingInstanceIds.value - targetIds
                homeRefreshJob = null
            }
        }
    }

    private suspend fun fetchSummaryDataInternal(instancesMap: Map<ServiceType, List<ServiceInstance>>) {
        // Only services that are on Home need their summary.
        val onHome = widgetLayoutRepository.current()[WidgetTab.HOME].map { it.instanceId }.toSet()
        val targetInstances = ServiceType.homeTypes
            .flatMap { type -> instancesMap[type].orEmpty().map { instance -> type to instance } }
            .filter { (_, instance) -> instance.id in onHome }
        val targetIds = targetInstances.map { (_, instance) -> instance.id }.toSet()
        val coldStartIds = targetInstances
            .mapNotNull { (_, instance) ->
                instance.id.takeIf { id -> _instanceSummaries.value[id] == null }
            }
            .toSet()
        if (coldStartIds.isNotEmpty()) {
            _summaryLoadingIds.value = _summaryLoadingIds.value + coldStartIds
        }

        try {
            val summaryResults = coroutineScope {
                targetInstances.map { (type, instance) ->
                    async {
                        try {
                            withTimeoutOrNull(10_000L) {
                                runCatching {
                                    fetchInstanceSummary(type, instance)?.also {
                                        servicesRepository.markInstanceReachable(instance.id)
                                    }
                                }.onFailure { error ->
                                    Log.e("HomeViewModel", "${type.name} summary error for ${instance.id}: ${error.message}")
                                }.getOrNull()?.let { instance.id to it }
                            }
                        } finally {
                            _summaryLoadingIds.value = _summaryLoadingIds.value - instance.id
                        }
                    }
                }
                    .awaitAll()
                    .filterNotNull()
            }

            val newSummaries = summaryResults.toMap()
            _instanceSummaries.value = newSummaries
        } finally {
            _summaryLoadingIds.value = _summaryLoadingIds.value - targetIds
        }
    }

    private suspend fun fetchInstanceSummary(type: ServiceType, instance: ServiceInstance): InstanceSummary? {
        val instanceId = instance.id
        return when (type) {
            ServiceType.PORTAINER -> {
                val endpoints = portainerRepository.getEndpoints(instanceId)
                if (endpoints.isEmpty()) return InstanceSummary("0", "/ 0", "containers")
                var running = 0
                var total = 0
                endpoints.forEach { endpoint ->
                    val containers = runCatching { portainerRepository.getContainers(instanceId, endpoint.id) }
                        .getOrDefault(emptyList())
                    total += containers.size
                    running += containers.count { it.state == "running" || it.status.contains("Up") }
                }
                InstanceSummary("$running", "/ $total", "containers")
            }
            ServiceType.PIHOLE -> {
                val stats = piholeRepository.getStats(instanceId)
                val formatted = java.text.NumberFormat.getInstance().format(stats.queries.total)
                InstanceSummary(formatted, null, "total_queries")
            }
            ServiceType.ADGUARD_HOME -> {
                val stats = adGuardHomeRepository.getStats(instanceId)
                val formatted = java.text.NumberFormat.getInstance().format(stats.numDnsQueries)
                InstanceSummary(formatted, null, "adguard_total_queries")
            }
            ServiceType.JELLYSTAT -> {
                val summary = jellystatRepository.getWatchSummary(instanceId, 7)
                InstanceSummary(formatHours(summary.totalHours), null, "jellystat_watch_time")
            }
            ServiceType.BESZEL -> {
                val systems = beszelRepository.getSystems(instanceId)
                val online = systems.count { it.isOnline }
                InstanceSummary("$online", "/ ${systems.size}", "systems_online")
            }
            ServiceType.GITEA -> {
                val pageSize = 100
                var page = 1
                var total = 0
                while (true) {
                    val repos = giteaRepository.getUserRepos(instanceId, page, pageSize)
                    total += repos.size
                    if (repos.size < pageSize) break
                    page += 1
                }
                InstanceSummary("$total", null, "repos")
            }
            ServiceType.LINUX_UPDATE -> {
                val stats = linuxUpdateRepository.getDashboardStats(instanceId)
                InstanceSummary("${stats.upToDate}", "/ ${stats.total}", "linux_update_systems_up_to_date")
            }
            ServiceType.TECHNITIUM -> {
                val overview = technitiumRepository.getOverview(instanceId)
                val formattedBlocked = java.text.NumberFormat.getInstance().format(overview.totalBlocked)
                val formattedTotal = java.text.NumberFormat.getInstance().format(overview.totalQueries)
                InstanceSummary(formattedBlocked, "/ $formattedTotal", "technitium_blocked_queries")
            }
            ServiceType.DOCKHAND -> {
                val data = dockhandRepository.getDashboard(instanceId = instanceId, env = null)
                InstanceSummary("${data.stats.runningContainers}", "/ ${data.stats.totalContainers}", "dockhand_containers")
            }
            ServiceType.DOCKMON -> {
                val data = dockmonRepository.getSummary(instanceId)
                InstanceSummary("${data.runningContainers}", "/ ${data.containers.size}", "dockmon_containers")
            }
            ServiceType.KOMODO -> {
                val summary = komodoRepository.getSummary(instanceId)
                InstanceSummary("${summary.runningContainers}", "/ ${summary.totalContainers}", "komodo_containers")
            }
            ServiceType.MALTRAIL -> {
                val summary = maltrailRepository.getSummary(instanceId)
                val latest = java.text.NumberFormat.getInstance().format(summary.latestCount)
                val day = summary.latestDayLabel.takeIf { it.isNotBlank() }
                InstanceSummary(latest, day, "maltrail_findings")
            }
            ServiceType.UPTIME_KUMA -> {
                val summary = uptimeKumaRepository.getSummary(instanceId)
                InstanceSummary("${summary.upCount}", "/ ${summary.totalCount}", "uptime_kuma_monitors")
            }
            ServiceType.CRAFTY_CONTROLLER -> {
                val servers = craftyRepository.getServers(instanceId)
                val stats = servers.mapNotNull { server ->
                    runCatching { craftyRepository.getServerStats(instanceId, server.serverId) }.getOrNull()
                }
                val running = stats.count { it.running }
                InstanceSummary("$running", "/ ${servers.size}", "crafty_running_servers")
            }
            ServiceType.NGINX_PROXY_MANAGER -> {
                val report = nginxProxyManagerRepository.getHostReport(instanceId)
                InstanceSummary("${report.proxy}", "/ ${report.total}", "proxy_hosts")
            }
            ServiceType.PANGOLIN -> {
                val scopedOrgId = instance.username?.takeIf { it.isNotBlank() }
                val (sites, resources, clients) = pangolinRepository.getAggregateSummary(instanceId, scopedOrgId)
                InstanceSummary("$sites", "/ $clients", "pangolin_sites_clients")
            }
            ServiceType.HEALTHCHECKS -> {
                val checks = healthchecksRepository.listChecks(instanceId)
                val up = checks.count { it.status == "up" || it.status == "grace" }
                InstanceSummary("$up", "/ ${checks.size}", "checks")
            }
            ServiceType.PATCHMON -> {
                val hosts = patchmonRepository.getHosts(instanceId).hosts
                val active = hosts.count { it.status.equals("active", ignoreCase = true) }
                InstanceSummary("$active", "/ ${hosts.size}", "hosts")
            }
            ServiceType.WAKAPI -> {
                val summary = try {
                    wakapiRepository.getSummary(instanceId)
                } catch (e: Exception) {
                    null
                } ?: return null
                val grandTotal = summary.effectiveGrandTotal()
                val totalSeconds = grandTotal.totalSeconds ?: summary.inferredTotalSeconds()
                val totalHours = totalSeconds / 3600.0
                val time = formatHours(totalHours)
                InstanceSummary(time, null, "coded_today")
            }
            ServiceType.PLEX -> {
                val dashboard = plexRepository.getDashboard(instanceId)
                val formattedItems = java.text.NumberFormat.getInstance().format(dashboard.stats.totalItems)
                InstanceSummary(formattedItems, null, "plex_total_items")
            }
            ServiceType.PROXMOX -> {
                val nodes = proxmoxRepository.getNodes(instanceId)
                val onlineNodes = nodes.filter { it.isOnline }
                var totalRunning = 0
                var totalGuests = 0
                for (node in onlineNodes) {
                    val vms = runCatching { proxmoxRepository.getVMs(instanceId, node.node) }.getOrDefault(emptyList())
                    val lxcs = runCatching { proxmoxRepository.getLXCs(instanceId, node.node) }.getOrDefault(emptyList())
                    totalGuests += vms.size + lxcs.size
                    totalRunning += vms.count { it.isRunning } + lxcs.count { it.isRunning }
                }
                InstanceSummary("$totalRunning", "/ $totalGuests", "proxmox_guests_running")
            }
            ServiceType.TRUENAS -> {
                val dashboard = trueNasRepository.getSummary(instanceId)
                InstanceSummary("${dashboard.healthyPoolCount}", "/ ${dashboard.pools.size}", "truenas_healthy_pools")
            }
            ServiceType.PTERODACTYL -> {
                val servers = pterodactylRepository.getServers(instanceId)
                val running = countRunningPterodactylServers(instanceId, servers)
                InstanceSummary("$running", "/ ${servers.size}", "pterodactyl_running_servers")
            }
            ServiceType.CALAGOPUS -> {
                val servers = calagopusRepository.getServers(instanceId)
                val running = countRunningCalagopusServers(instanceId, servers)
                InstanceSummary("$running", "/ ${servers.size}", "calagopus_running_servers")
            }
            ServiceType.SCRUTINY -> {
                val overview = scrutinyRepository.getOverview(instanceId)
                InstanceSummary("${overview.healthyCount}", "/ ${overview.active.size}", "scrutiny_healthy_drives")
            }
            ServiceType.DOCKGE -> {
                val overview = dockgeRepository.getOverview(instanceId)
                InstanceSummary("${overview.runningCount}", "/ ${overview.stacks.size}", "dockge_running_stacks")
            }
            ServiceType.JELLYFIN -> {
                val (playing, counts) = jellyfinRepository.getSummary(instanceId)
                if (playing > 0) InstanceSummary("$playing", null, "jellyfin_playing")
                else InstanceSummary("${counts.movies}", "· ${counts.series}", "jellyfin_movies_series")
            }
            ServiceType.IMMICH -> {
                val (statistics, activeJobs) = immichRepository.getSummary(instanceId)
                if (statistics == null || activeJobs > 0) InstanceSummary("$activeJobs", null, "immich_active_jobs")
                else InstanceSummary("${statistics.photos + statistics.videos}", null, "immich_photos_videos")
            }
            else -> null
        }
    }

    private fun formatHours(value: Double): String {
        val locale = Locale.getDefault()
        if (value in 0.000001..0.999999) {
            val minutes = floor(value * 60.0).toInt()
            if (minutes <= 0) return "<1m"
            return "${minutes}m"
        }
        return when {
            value >= 100.0 -> String.format(locale, "%.0fh", value)
            value >= 10.0 -> String.format(locale, "%.1fh", value)
            else -> String.format(locale, "%.2fh", value)
        }
    }

    private suspend fun countRunningPterodactylServers(
        instanceId: String,
        servers: List<com.milangtoth.rackwarden.data.remote.dto.pterodactyl.PterodactylServer>
    ): Int = countRunningServers(servers.chunked(4)) { server ->
        if (server.isSuspended || server.isInstalling) {
            return@countRunningServers false
        }
        val currentState = runCatching {
            pterodactylRepository.getServerResources(instanceId, server.identifier).currentState
        }.getOrNull()
        (currentState ?: server.status) == "running"
    }

    private suspend fun countRunningCalagopusServers(
        instanceId: String,
        servers: List<com.milangtoth.rackwarden.data.remote.dto.calagopus.CalagopusServer>
    ): Int = countRunningServers(servers.chunked(4)) { server ->
        if (server.isSuspended) {
            return@countRunningServers false
        }
        val currentState = runCatching {
            calagopusRepository.getServerResources(instanceId, server.uuidShort).state
        }.getOrNull()
        (currentState ?: server.status) == "running"
    }

    private suspend fun <T> countRunningServers(
        chunks: List<List<T>>,
        isRunning: suspend (T) -> Boolean
    ): Int {
        var total = 0
        for (chunk in chunks) {
            total += coroutineScope {
                chunk.map { item -> async { isRunning(item) } }
                    .awaitAll()
                    .count { it }
            }
        }
        return total
    }

    fun addWidget(instanceId: String, tab: WidgetTab) {
        viewModelScope.launch { widgetLayoutRepository.addWidget(instanceId, tab) }
    }

    fun removeWidget(widgetId: String, tab: WidgetTab) {
        viewModelScope.launch { widgetLayoutRepository.removeWidget(widgetId, tab) }
    }

    fun moveWidget(widgetId: String, toIndex: Int, tab: WidgetTab) {
        viewModelScope.launch { widgetLayoutRepository.moveWidget(widgetId, toIndex, tab) }
    }

    fun moveWidgetBy(widgetId: String, offset: Int, tab: WidgetTab) {
        viewModelScope.launch { widgetLayoutRepository.moveWidgetBy(widgetId, offset, tab) }
    }
}
