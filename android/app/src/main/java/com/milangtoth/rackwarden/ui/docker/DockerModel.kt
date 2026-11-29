package com.milangtoth.rackwarden.ui.docker

/**
 * The parts of a Docker manager that the shared screens can offer. A tool lists only what its
 * API supports, and the screens leave out the rest.
 */
enum class DockerFeature {
    CONTAINER_LIST,
    CONTAINER_ACTIONS,
    CONTAINER_LOGS,
    STACK_ACTIONS,
    STACK_UPDATE,
    STACK_LOGS,
    COMPOSE_VIEW,
    COMPOSE_EDIT
}

enum class DockerState {
    RUNNING, PARTIAL, STOPPED, PAUSED, RESTARTING, UNHEALTHY, UNKNOWN;

    val isRunning: Boolean get() = this == RUNNING || this == PARTIAL || this == UNHEALTHY

    companion object {
        /** Reads the many ways the tools write a state. */
        fun from(raw: String?): DockerState {
            val value = raw.orEmpty().lowercase()
            return when {
                "unhealthy" in value -> UNHEALTHY
                "restarting" in value -> RESTARTING
                "paused" in value -> PAUSED
                "partial" in value || "degraded" in value -> PARTIAL
                "running" in value || "healthy" in value || value.startsWith("up") || value == "active" ||
                    value == "deployed" || value == "online" -> RUNNING
                "exit" in value || "stop" in value || "dead" in value || "created" in value || "down" in value ||
                    value == "inactive" -> STOPPED
                else -> UNKNOWN
            }
        }
    }
}

/** Where containers run: an environment, a server, a host or a Dockge agent. */
data class DockerScope(val id: String, val name: String, val isOnline: Boolean = true)

data class DockerStackItem(
    /** Unique within one instance; carries what the client needs, joined with "|". */
    val id: String,
    val name: String,
    val state: DockerState,
    val statusText: String? = null,
    val scopeId: String? = null,
    /** Stacks the tool did not create, or that come from git, can only be shown. */
    val canManage: Boolean = true,
    val canEditCompose: Boolean = true,
    val updateAvailable: Boolean = false
)

data class DockerContainerItem(
    val id: String,
    val name: String,
    val state: DockerState,
    val image: String? = null,
    val statusText: String? = null,
    val ports: List<String> = emptyList(),
    val scopeId: String? = null,
    val stackName: String? = null,
    val updateAvailable: Boolean = false
)

data class DockerExtraSection(val id: String, val title: String, val rows: List<Row>) {
    data class Row(
        val id: String,
        val title: String,
        val subtitle: String? = null,
        val value: String? = null,
        val state: DockerState? = null
    )
}

data class DockerSnapshot(
    val scopes: List<DockerScope> = emptyList(),
    val stacks: List<DockerStackItem> = emptyList(),
    val containers: List<DockerContainerItem> = emptyList(),
    /** Short notes for the overview, such as agents that did not answer. */
    val notices: List<String> = emptyList(),
    /** The tool's own sections at the end of the screen. */
    val extras: List<DockerExtraSection> = emptyList()
)

enum class DockerContainerAction(val key: String) { START("start"), STOP("stop"), RESTART("restart") }

enum class DockerStackAction(val key: String) { START("start"), STOP("stop"), RESTART("restart"), UPDATE("update") }

/** An action only one tool has, such as pausing a container in Portainer. */
data class DockerExtraAction(
    val id: String,
    val title: String,
    val isDestructive: Boolean = false,
    /** Asks before running, with this question. */
    val confirmation: String? = null,
    /** Asks for a text first, such as a new name, prefilled with the container's name. */
    val textPrompt: String? = null,
    val run: suspend (DockerContainerItem, String?) -> Unit
)

data class DockerCompose(val text: String, val isEditable: Boolean)

data class DockerStats(val cpuPercent: Double?, val memoryUsed: Long?, val memoryLimit: Long?)

/** One Docker manager, as the shared screens see it. */
interface DockerManager {
    val features: Set<DockerFeature>
    /** False where saving a compose file always redeploys the stack, as in Portainer. */
    val canSaveWithoutRedeploy: Boolean get() = true

    suspend fun load(): DockerSnapshot
    /** The containers, or Dockge's services, of one stack. */
    suspend fun containers(stack: DockerStackItem): List<DockerContainerItem> = emptyList()

    suspend fun perform(action: DockerContainerAction, container: DockerContainerItem) {}
    suspend fun perform(action: DockerStackAction, stack: DockerStackItem) {}

    suspend fun logs(container: DockerContainerItem): String = ""
    suspend fun logs(stack: DockerStackItem): String = ""

    suspend fun compose(stack: DockerStackItem): DockerCompose = DockerCompose("", false)
    suspend fun saveCompose(text: String, stack: DockerStackItem, redeploy: Boolean) {}

    suspend fun stats(container: DockerContainerItem): DockerStats? = null
    fun extraActions(container: DockerContainerItem): List<DockerExtraAction> = emptyList()
}

/** Splits an identifier at its first "|". */
internal fun splitId(id: String): Pair<String, String> {
    val index = id.indexOf('|')
    return if (index < 0) "" to id else id.substring(0, index) to id.substring(index + 1)
}
