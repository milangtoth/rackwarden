package com.milangtoth.rackwarden.ui.docker

import android.content.Context
import com.milangtoth.rackwarden.R
import com.milangtoth.rackwarden.data.remote.dto.portainer.PortainerContainer
import com.milangtoth.rackwarden.data.remote.dto.portainer.PortainerStack
import com.milangtoth.rackwarden.data.repository.DockgeAction
import com.milangtoth.rackwarden.data.repository.DockgeRepository
import com.milangtoth.rackwarden.data.repository.DockgeServiceAction
import com.milangtoth.rackwarden.data.repository.DockgeStack
import com.milangtoth.rackwarden.data.repository.DockgeStatus
import com.milangtoth.rackwarden.data.repository.DockhandActionResult
import com.milangtoth.rackwarden.data.repository.DockhandContainer
import com.milangtoth.rackwarden.data.repository.DockhandContainerAction
import com.milangtoth.rackwarden.data.repository.DockhandRepository
import com.milangtoth.rackwarden.data.repository.DockhandStack
import com.milangtoth.rackwarden.data.repository.DockhandStackAction
import com.milangtoth.rackwarden.data.repository.DockmonContainer
import com.milangtoth.rackwarden.data.repository.DockmonRepository
import com.milangtoth.rackwarden.data.repository.KomodoRepository
import com.milangtoth.rackwarden.data.repository.KomodoStackAction
import com.milangtoth.rackwarden.data.repository.PortainerRepository
import com.milangtoth.rackwarden.util.ServiceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import javax.inject.Inject
import javax.inject.Singleton

// One adapter per Docker manager. Each maps its existing repository to the shared model, so the
// shared screens look and work the same for all of them.

@Singleton
class DockerManagerFactory @Inject constructor(
    private val dockge: DockgeRepository,
    private val portainer: PortainerRepository,
    private val dockhand: DockhandRepository,
    private val komodo: KomodoRepository,
    private val dockmon: DockmonRepository,
    @param:ApplicationContext private val context: Context
) {
    fun create(type: ServiceType, instanceId: String): DockerManager? = when (type) {
        ServiceType.DOCKGE -> DockgeDockerManager(dockge, instanceId, context)
        ServiceType.PORTAINER -> PortainerDockerManager(portainer, instanceId, context)
        ServiceType.DOCKHAND -> DockhandDockerManager(dockhand, instanceId, context)
        ServiceType.KOMODO -> KomodoDockerManager(komodo, instanceId, context)
        ServiceType.DOCKMON -> DockmonDockerManager(dockmon, instanceId, context)
        else -> null
    }
}

private fun composeProject(labels: Map<String, String>?): String? = labels?.get("com.docker.compose.project")

private fun DockhandActionResult.orThrow() {
    if (!success) throw IllegalStateException(message)
}

// MARK: - Dockge

class DockgeDockerManager(
    private val repository: DockgeRepository,
    private val instanceId: String,
    private val context: Context
) : DockerManager {
    override val features = setOf(
        DockerFeature.CONTAINER_ACTIONS, DockerFeature.STACK_ACTIONS, DockerFeature.STACK_UPDATE,
        DockerFeature.STACK_LOGS, DockerFeature.COMPOSE_VIEW, DockerFeature.COMPOSE_EDIT
    )

    override suspend fun load(): DockerSnapshot {
        val overview = repository.getOverview(instanceId)
        val endpoints = (overview.stacks.map { it.endpoint } + overview.offlineAgents).distinct().sorted()
        return DockerSnapshot(
            scopes = endpoints.map {
                DockerScope(it, it.ifEmpty { context.getString(R.string.docker_this_server) }, it !in overview.offlineAgents)
            },
            stacks = overview.stacks.map(::item),
            notices = overview.offlineAgents.map { context.getString(R.string.dockge_agent_offline, it) }
        )
    }

    private fun item(stack: DockgeStack) = DockerStackItem(
        id = stack.id,
        name = stack.name,
        state = when (stack.status) {
            DockgeStatus.RUNNING -> DockerState.RUNNING
            DockgeStatus.EXITED, DockgeStatus.CREATED, DockgeStatus.DRAFT -> DockerState.STOPPED
            DockgeStatus.UNKNOWN -> DockerState.UNKNOWN
        },
        scopeId = stack.endpoint,
        canManage = stack.isManaged,
        canEditCompose = stack.isManaged
    )

    private fun native(stack: DockerStackItem): DockgeStack {
        val (endpoint, name) = splitId(stack.id)
        return DockgeStack(
            endpoint, name, if (stack.state.isRunning) DockgeStatus.RUNNING else DockgeStatus.EXITED, stack.canManage
        )
    }

    override suspend fun containers(stack: DockerStackItem) = repository.getServices(instanceId, native(stack)).map {
        DockerContainerItem(
            id = "${stack.id}|${it.name}", name = it.name, state = DockerState.from(it.state), statusText = it.state,
            ports = it.ports, scopeId = stack.scopeId, stackName = stack.name
        )
    }

    override suspend fun perform(action: DockerContainerAction, container: DockerContainerItem) {
        // The identifier is the stack's, then the service.
        val stackId = container.id.substringBeforeLast('|')
        val (endpoint, name) = splitId(stackId)
        val native = when (action) {
            DockerContainerAction.START -> DockgeServiceAction.START
            DockerContainerAction.STOP -> DockgeServiceAction.STOP
            DockerContainerAction.RESTART -> DockgeServiceAction.RESTART
        }
        repository.perform(instanceId, native, container.name, DockgeStack(endpoint, name, DockgeStatus.RUNNING, true))
    }

    override suspend fun perform(action: DockerStackAction, stack: DockerStackItem) {
        val native = when (action) {
            DockerStackAction.START -> DockgeAction.START
            DockerStackAction.STOP -> DockgeAction.STOP
            DockerStackAction.RESTART -> DockgeAction.RESTART
            DockerStackAction.UPDATE -> DockgeAction.UPDATE
        }
        repository.perform(instanceId, native, native(stack))
    }

    override suspend fun logs(stack: DockerStackItem) = repository.getLogs(instanceId, native(stack))

    override suspend fun compose(stack: DockerStackItem) =
        DockerCompose(repository.getCompose(instanceId, native(stack)).first, stack.canManage)

    override suspend fun saveCompose(text: String, stack: DockerStackItem, redeploy: Boolean) {
        val native = native(stack)
        // The .env file is saved along with it, so keep what is there.
        val env = repository.getCompose(instanceId, native).second
        repository.saveCompose(instanceId, native, text, env, redeploy)
    }
}

// MARK: - Portainer

class PortainerDockerManager(
    private val repository: PortainerRepository,
    private val instanceId: String,
    private val context: Context
) : DockerManager {
    override val features = setOf(
        DockerFeature.CONTAINER_LIST, DockerFeature.CONTAINER_ACTIONS, DockerFeature.CONTAINER_LOGS,
        DockerFeature.STACK_ACTIONS, DockerFeature.STACK_UPDATE, DockerFeature.COMPOSE_VIEW, DockerFeature.COMPOSE_EDIT
    )
    override val canSaveWithoutRedeploy = false

    override suspend fun load(): DockerSnapshot = coroutineScope {
        val endpoints = repository.getEndpoints(instanceId)
        val loaded = endpoints.filter { it.isOnline }.map { endpoint ->
            async {
                val containers = repository.getContainers(instanceId, endpoint.id).map { item(it, endpoint.id) }
                val stacks = runCatching { repository.getStacks(instanceId, endpoint.id) }.getOrDefault(emptyList()).map(::item)
                containers to stacks
            }
        }.awaitAll()
        DockerSnapshot(
            scopes = endpoints.map { DockerScope("${it.id}", it.name, it.isOnline) },
            containers = loaded.flatMap { it.first }.sortedBy { it.name.lowercase() },
            stacks = loaded.flatMap { it.second }.sortedBy { it.name.lowercase() }
        )
    }

    private fun item(container: PortainerContainer, endpoint: Int) = DockerContainerItem(
        id = "$endpoint|${container.id}",
        name = container.displayName,
        state = DockerState.from(container.state),
        image = container.image.ifBlank { null },
        statusText = container.status.ifBlank { null },
        ports = container.ports.mapNotNull { port -> port.publicPort?.let { "$it:${port.privatePort}/${port.type}" } }.distinct(),
        scopeId = "$endpoint",
        stackName = composeProject(container.labels)
    )

    private fun item(stack: PortainerStack) = DockerStackItem(
        id = "${stack.endpointId}|${stack.id}", name = stack.name,
        state = if (stack.isActive) DockerState.RUNNING else DockerState.STOPPED, scopeId = "${stack.endpointId}"
    )

    private fun ids(id: String): Pair<Int, String> = splitId(id).let { (endpoint, item) -> (endpoint.toIntOrNull() ?: 0) to item }

    override suspend fun containers(stack: DockerStackItem): List<DockerContainerItem> {
        val (endpoint, _) = ids(stack.id)
        return repository.getContainers(instanceId, endpoint).map { item(it, endpoint) }
            .filter { it.stackName.equals(stack.name, ignoreCase = true) }
    }

    override suspend fun perform(action: DockerContainerAction, container: DockerContainerItem) {
        val (endpoint, id) = ids(container.id)
        when (action) {
            DockerContainerAction.START -> repository.startContainer(instanceId, endpoint, id)
            DockerContainerAction.STOP -> repository.stopContainer(instanceId, endpoint, id)
            DockerContainerAction.RESTART -> repository.restartContainer(instanceId, endpoint, id)
        }
    }

    override suspend fun perform(action: DockerStackAction, stack: DockerStackItem) {
        val (endpoint, raw) = ids(stack.id)
        val id = raw.toIntOrNull() ?: 0
        when (action) {
            DockerStackAction.START -> repository.stackAction(instanceId, id, endpoint, start = true)
            DockerStackAction.STOP -> repository.stackAction(instanceId, id, endpoint, start = false)
            DockerStackAction.RESTART -> {
                repository.stackAction(instanceId, id, endpoint, start = false)
                repository.stackAction(instanceId, id, endpoint, start = true)
            }
            DockerStackAction.UPDATE -> repository.redeployStack(instanceId, id, endpoint)
        }
    }

    override suspend fun logs(container: DockerContainerItem): String {
        val (endpoint, id) = ids(container.id)
        return repository.getContainerLogs(instanceId, endpoint, id, tail = 300)
    }

    override suspend fun compose(stack: DockerStackItem): DockerCompose {
        val id = ids(stack.id).second.toIntOrNull() ?: 0
        val fromGit = runCatching { repository.getStack(instanceId, id).isFromGit }.getOrDefault(false)
        return DockerCompose(repository.getStackFile(instanceId, id), isEditable = !fromGit)
    }

    override suspend fun saveCompose(text: String, stack: DockerStackItem, redeploy: Boolean) {
        val (endpoint, raw) = ids(stack.id)
        repository.updateStackFile(instanceId, raw.toIntOrNull() ?: 0, endpoint, text)
    }

    override suspend fun stats(container: DockerContainerItem): DockerStats? {
        if (!container.state.isRunning) return null
        val (endpoint, id) = ids(container.id)
        val stats = runCatching { repository.getContainerStats(instanceId, endpoint, id) }.getOrNull() ?: return null
        val cpuDelta = (stats.cpu_stats.cpu_usage.total_usage - stats.precpu_stats.cpu_usage.total_usage).toDouble()
        val systemDelta = ((stats.cpu_stats.system_cpu_usage ?: 0) - (stats.precpu_stats.system_cpu_usage ?: 0)).toDouble()
        val cpus = (stats.cpu_stats.online_cpus ?: stats.cpu_stats.cpu_usage.percpu_usage?.size ?: 1).toDouble()
        return DockerStats(
            cpuPercent = if (cpuDelta >= 0 && systemDelta > 0) cpuDelta / systemDelta * cpus * 100 else null,
            memoryUsed = stats.memory_stats.usage.takeIf { it > 0 },
            memoryLimit = stats.memory_stats.limit.takeIf { it > 0 }
        )
    }

    override fun extraActions(container: DockerContainerItem): List<DockerExtraAction> {
        val (endpoint, id) = ids(container.id)
        val actions = mutableListOf<DockerExtraAction>()
        if (container.state == DockerState.PAUSED) {
            actions += DockerExtraAction("unpause", context.getString(R.string.docker_resume)) { _, _ ->
                repository.unpauseContainer(instanceId, endpoint, id)
            }
        } else if (container.state.isRunning) {
            actions += DockerExtraAction("pause", context.getString(R.string.docker_pause)) { _, _ ->
                repository.pauseContainer(instanceId, endpoint, id)
            }
            actions += DockerExtraAction(
                "kill", context.getString(R.string.docker_kill), isDestructive = true,
                confirmation = context.getString(R.string.docker_confirm_kill, container.name)
            ) { _, _ -> repository.killContainer(instanceId, endpoint, id) }
        }
        actions += DockerExtraAction(
            "rename", context.getString(R.string.docker_rename), textPrompt = context.getString(R.string.docker_new_name)
        ) { _, name ->
            val newName = name?.trim().orEmpty()
            if (newName.isNotEmpty()) repository.renameContainer(instanceId, endpoint, id, newName)
        }
        actions += DockerExtraAction(
            "remove", context.getString(R.string.docker_remove), isDestructive = true,
            confirmation = context.getString(R.string.docker_confirm_remove, container.name)
        ) { _, _ -> repository.removeContainer(instanceId, endpoint, id, force = true) }
        return actions
    }
}

// MARK: - Dockhand

class DockhandDockerManager(
    private val repository: DockhandRepository,
    private val instanceId: String,
    private val context: Context
) : DockerManager {
    override val features = setOf(
        DockerFeature.CONTAINER_LIST, DockerFeature.CONTAINER_ACTIONS, DockerFeature.CONTAINER_LOGS,
        DockerFeature.STACK_ACTIONS, DockerFeature.STACK_UPDATE, DockerFeature.COMPOSE_VIEW, DockerFeature.COMPOSE_EDIT
    )

    override suspend fun load(): DockerSnapshot {
        val first = repository.getDashboard(instanceId, null)
        val defaultId = first.environments.firstOrNull { it.isDefault }?.id ?: first.environments.firstOrNull()?.id
        val dashboards = listOf(first) + first.environments.filter { it.id != defaultId }.mapNotNull {
            runCatching { repository.getDashboard(instanceId, it.id) }.getOrNull()
        }
        val extras = mutableListOf<DockerExtraSection>()
        if (first.schedules.isNotEmpty()) {
            extras += DockerExtraSection("schedules", context.getString(R.string.docker_schedules), first.schedules.map {
                DockerExtraSection.Row(
                    it.id, it.name, it.schedule, it.nextRun, if (it.enabled) DockerState.RUNNING else DockerState.STOPPED
                )
            })
        }
        if (first.activity.isNotEmpty()) {
            extras += DockerExtraSection("activity", context.getString(R.string.docker_activity), first.activity.take(10).map {
                DockerExtraSection.Row(it.id, "${it.action} ${it.target}", it.createdAt, state = DockerState.from(it.status))
            })
        }
        return DockerSnapshot(
            scopes = first.environments.map { DockerScope(it.id, it.name) },
            containers = dashboards.flatMap { it.containers }.map(::item),
            stacks = dashboards.flatMap { it.stacks }.map(::item),
            extras = extras
        )
    }

    private fun item(container: DockhandContainer) = DockerContainerItem(
        id = "${container.environmentId.orEmpty()}|${container.id}",
        name = container.name,
        state = DockerState.from(if (container.health == "unhealthy") "unhealthy" else container.state),
        image = container.image.takeIf { it != "-" },
        statusText = container.status,
        ports = listOf(container.portsSummary).filter { it.isNotBlank() },
        scopeId = container.environmentId,
        stackName = container.stack
    )

    private fun item(stack: DockhandStack) = DockerStackItem(
        id = "${stack.environmentId.orEmpty()}|${stack.name}", name = stack.name, state = DockerState.from(stack.status),
        statusText = stack.status, scopeId = stack.environmentId
    )

    private fun ids(id: String): Pair<String?, String> = splitId(id).let { (env, item) -> env.ifEmpty { null } to item }

    override suspend fun containers(stack: DockerStackItem): List<DockerContainerItem> {
        val (env, name) = ids(stack.id)
        return repository.getDashboard(instanceId, env).containers.map(::item)
            .filter { it.stackName.equals(name, ignoreCase = true) }
    }

    override suspend fun perform(action: DockerContainerAction, container: DockerContainerItem) {
        val (env, id) = ids(container.id)
        val native = when (action) {
            DockerContainerAction.START -> DockhandContainerAction.START
            DockerContainerAction.STOP -> DockhandContainerAction.STOP
            DockerContainerAction.RESTART -> DockhandContainerAction.RESTART
        }
        repository.runContainerAction(instanceId, env, id, native).orThrow()
    }

    override suspend fun perform(action: DockerStackAction, stack: DockerStackItem) {
        val (env, name) = ids(stack.id)
        when (action) {
            DockerStackAction.START -> repository.runStackAction(instanceId, env, name, DockhandStackAction.START)
            DockerStackAction.STOP -> repository.runStackAction(instanceId, env, name, DockhandStackAction.STOP)
            DockerStackAction.RESTART -> repository.runStackAction(instanceId, env, name, DockhandStackAction.RESTART)
            DockerStackAction.UPDATE -> repository.redeployStack(instanceId, env, name)
        }.orThrow()
    }

    override suspend fun logs(container: DockerContainerItem): String {
        val (env, id) = ids(container.id)
        return repository.getContainerDetail(instanceId, env, id).logs
    }

    override suspend fun compose(stack: DockerStackItem): DockerCompose {
        val (env, name) = ids(stack.id)
        return DockerCompose(repository.getStackDetail(instanceId, env, name).compose, isEditable = true)
    }

    override suspend fun saveCompose(text: String, stack: DockerStackItem, redeploy: Boolean) {
        val (env, name) = ids(stack.id)
        repository.updateStackCompose(instanceId, env, name, text).orThrow()
        if (redeploy) repository.redeployStack(instanceId, env, name, pull = false).orThrow()
    }
}

// MARK: - Komodo

class KomodoDockerManager(
    private val repository: KomodoRepository,
    private val instanceId: String,
    private val context: Context
) : DockerManager {
    override val features = setOf(
        DockerFeature.CONTAINER_LIST, DockerFeature.CONTAINER_ACTIONS, DockerFeature.CONTAINER_LOGS,
        DockerFeature.STACK_ACTIONS, DockerFeature.STACK_UPDATE, DockerFeature.STACK_LOGS,
        DockerFeature.COMPOSE_VIEW, DockerFeature.COMPOSE_EDIT
    )

    override suspend fun load(): DockerSnapshot = coroutineScope {
        val stacks = async { repository.getStacks(instanceId) }
        val servers = async { runCatching { repository.getServers(instanceId) }.getOrDefault(emptyList()) }
        val dashboard = async { runCatching { repository.getDashboard(instanceId) }.getOrNull() }
        val serverList = servers.await()
        val containers = serverList.filter { it.isOnline }.map { server ->
            async {
                runCatching { repository.getContainers(instanceId, server.id) }.getOrDefault(emptyList())
                    .mapNotNull { container(it, server.id) }
            }
        }.awaitAll().flatten()
        val resources = dashboard.await()?.let {
            DockerExtraSection("resources", context.getString(R.string.docker_resources), listOf(
                DockerExtraSection.Row("servers", context.getString(R.string.docker_servers), value = "${it.servers.running}/${it.servers.total}"),
                DockerExtraSection.Row("deployments", context.getString(R.string.docker_deployments), value = "${it.deployments.running}/${it.deployments.total}"),
                DockerExtraSection.Row("stacks", context.getString(R.string.docker_stacks), value = "${it.stacks.running}/${it.stacks.total}")
            ))
        }
        DockerSnapshot(
            scopes = serverList.map { DockerScope(it.id, it.name, it.isOnline) },
            stacks = stacks.await().map {
                DockerStackItem(
                    id = it.id, name = it.name, state = DockerState.from(it.status), statusText = it.status,
                    scopeId = it.server, updateAvailable = it.updateAvailable
                )
            },
            containers = containers,
            extras = listOfNotNull(resources)
        )
    }

    private fun container(item: JsonObject, server: String): DockerContainerItem? {
        fun text(key: String) = (item[key] as? JsonPrimitive)?.contentOrNull
        val name = text("name")?.takeIf { it.isNotBlank() } ?: return null
        val labels = (item["labels"] as? JsonObject)?.mapValues { (it.value as? JsonPrimitive)?.contentOrNull.orEmpty() }
        return DockerContainerItem(
            id = "$server|$name", name = name, state = DockerState.from(text("state")), image = text("image"),
            statusText = text("status"), scopeId = server, stackName = composeProject(labels)
        )
    }

    override suspend fun containers(stack: DockerStackItem): List<DockerContainerItem> {
        val detail = repository.getStackDetail(instanceId, stack.id)
        val server = detail.stack.server ?: stack.scopeId.orEmpty()
        return detail.services.map {
            val name = it.containerName ?: it.name
            DockerContainerItem(
                id = "$server|$name", name = name, state = DockerState.from(it.status), image = it.image,
                statusText = it.status, scopeId = server, stackName = stack.name, updateAvailable = it.updateAvailable
            )
        }
    }

    override suspend fun perform(action: DockerContainerAction, container: DockerContainerItem) {
        val (server, name) = splitId(container.id)
        val native = when (action) {
            DockerContainerAction.START -> "Start"
            DockerContainerAction.STOP -> "Stop"
            DockerContainerAction.RESTART -> "Restart"
        }
        repository.containerAction(instanceId, server, name, native)
    }

    override suspend fun perform(action: DockerStackAction, stack: DockerStackItem) {
        when (action) {
            DockerStackAction.START -> repository.executeStackAction(instanceId, stack.id, KomodoStackAction.START)
            DockerStackAction.STOP -> repository.executeStackAction(instanceId, stack.id, KomodoStackAction.STOP)
            DockerStackAction.RESTART -> repository.executeStackAction(instanceId, stack.id, KomodoStackAction.RESTART)
            DockerStackAction.UPDATE -> {
                repository.pullStack(instanceId, stack.id)
                repository.executeStackAction(instanceId, stack.id, KomodoStackAction.DEPLOY)
            }
        }
    }

    override suspend fun logs(container: DockerContainerItem): String {
        val (server, name) = splitId(container.id)
        return repository.getContainerLog(instanceId, server, name)
    }

    override suspend fun logs(stack: DockerStackItem) = repository.getStackLog(instanceId, stack.id)

    override suspend fun compose(stack: DockerStackItem): DockerCompose {
        val (text, editable) = repository.getStackFile(instanceId, stack.id)
        return DockerCompose(text, editable)
    }

    override suspend fun saveCompose(text: String, stack: DockerStackItem, redeploy: Boolean) {
        repository.saveStackFile(instanceId, stack.id, text)
        if (redeploy) repository.executeStackAction(instanceId, stack.id, KomodoStackAction.DEPLOY)
    }
}

// MARK: - DockMon

class DockmonDockerManager(
    private val repository: DockmonRepository,
    private val instanceId: String,
    private val context: Context
) : DockerManager {
    override val features = setOf(
        DockerFeature.CONTAINER_LIST, DockerFeature.CONTAINER_ACTIONS, DockerFeature.CONTAINER_LOGS,
        DockerFeature.STACK_ACTIONS, DockerFeature.STACK_UPDATE, DockerFeature.COMPOSE_VIEW, DockerFeature.COMPOSE_EDIT
    )

    override suspend fun load(): DockerSnapshot {
        val dashboard = repository.getDashboard(instanceId)
        val containers = dashboard.containers.map(::item).sortedBy { it.name.lowercase() }
        // Stacks came with DockMon 2.2.7; older versions simply have none.
        val stacks = repository.getStacks(instanceId).flatMap { stack ->
            stack.hostIds.ifEmpty { listOf("") }.map { host ->
                val members = containers.filter { it.scopeId.orEmpty() == host && belongs(it.name, stack.name) }
                val state = when {
                    members.isEmpty() -> DockerState.from(stack.status)
                    members.all { it.state.isRunning } -> DockerState.RUNNING
                    members.any { it.state.isRunning } -> DockerState.PARTIAL
                    else -> DockerState.STOPPED
                }
                DockerStackItem(
                    id = "$host|${stack.name}", name = stack.name, state = state,
                    scopeId = host.ifEmpty { null }, canManage = host.isNotEmpty()
                )
            }
        }
        return DockerSnapshot(
            scopes = dashboard.hosts.map { DockerScope(it.id, it.name, it.isOnline) },
            containers = containers,
            stacks = stacks
        )
    }

    private fun item(container: DockmonContainer) = DockerContainerItem(
        id = "${container.hostId.orEmpty()}|${container.id}",
        name = container.name, state = DockerState.from(container.state), image = container.image.takeIf { it.isNotBlank() && it != "-" },
        statusText = container.status, ports = listOfNotNull(container.portsSummary?.takeIf { it.isNotBlank() }),
        scopeId = container.hostId, updateAvailable = container.updateAvailable
    )

    /** DockMon lists no compose labels, so containers are matched by Compose's naming. */
    private fun belongs(container: String, stack: String): Boolean {
        val name = container.lowercase()
        val prefix = stack.lowercase()
        return name.startsWith("$prefix-") || name.startsWith("${prefix}_")
    }

    override suspend fun containers(stack: DockerStackItem): List<DockerContainerItem> {
        val (host, name) = splitId(stack.id)
        return repository.getContainers(instanceId, host.ifEmpty { null }).map(::item)
            .filter { belongs(it.name, name) }
            .map { it.copy(stackName = name) }
    }

    override suspend fun perform(action: DockerContainerAction, container: DockerContainerItem) {
        val (host, id) = splitId(container.id)
        val result = repository.containerAction(instanceId, id, host, action.key)
        if (!result.success) throw IllegalStateException(result.message)
    }

    override suspend fun perform(action: DockerStackAction, stack: DockerStackItem) {
        val (host, name) = splitId(stack.id)
        when (action) {
            DockerStackAction.START -> repository.deployStack(instanceId, name, host, "up", pullImages = false)
            DockerStackAction.STOP -> repository.deployStack(instanceId, name, host, "down", pullImages = false)
            DockerStackAction.RESTART -> repository.deployStack(instanceId, name, host, "restart", pullImages = false)
            DockerStackAction.UPDATE -> repository.deployStack(instanceId, name, host, "up", pullImages = true)
        }
    }

    override suspend fun logs(container: DockerContainerItem) =
        repository.getContainerLogs(instanceId, splitId(container.id).second, tail = 300)

    override suspend fun compose(stack: DockerStackItem) =
        DockerCompose(repository.getStackCompose(instanceId, splitId(stack.id).second), isEditable = true)

    override suspend fun saveCompose(text: String, stack: DockerStackItem, redeploy: Boolean) {
        val (host, name) = splitId(stack.id)
        repository.saveStackCompose(instanceId, name, text)
        if (redeploy && host.isNotEmpty()) repository.deployStack(instanceId, name, host, "up", pullImages = false)
    }

    override fun extraActions(container: DockerContainerItem): List<DockerExtraAction> {
        if (!container.updateAvailable) return emptyList()
        return listOf(DockerExtraAction(
            "update", context.getString(R.string.docker_update_image),
            confirmation = context.getString(R.string.docker_confirm_update, container.name)
        ) { item, _ ->
            val result = repository.updateContainer(instanceId, splitId(item.id).second, null)
            if (!result.success) throw IllegalStateException(result.message)
        })
    }
}
