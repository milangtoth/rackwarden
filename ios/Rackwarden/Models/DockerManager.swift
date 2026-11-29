import Foundation

/// The parts of a Docker manager that the shared screens can offer. A tool lists only what its
/// API supports, and the screens leave out the rest.
enum DockerFeature: Hashable, Sendable {
    case containerList
    case containerActions
    case containerLogs
    case stackActions
    case stackUpdate
    case stackLogs
    case composeView
    case composeEdit
}

enum DockerState: Hashable, Sendable {
    case running, partial, stopped, paused, restarting, unhealthy, unknown

    /// Reads the many ways the tools write a state.
    init(_ raw: String?) {
        let value = (raw ?? "").lowercased()
        switch true {
        case value.contains("unhealthy"): self = .unhealthy
        case value.contains("restarting"): self = .restarting
        case value.contains("paused"): self = .paused
        case value.contains("partial") || value.contains("degraded"): self = .partial
        case value.contains("running") || value.contains("healthy") || value.hasPrefix("up") || value == "active"
            || value == "deployed" || value == "online":
            self = .running
        case value.contains("exit") || value.contains("stop") || value.contains("dead") || value.contains("created")
            || value.contains("down") || value == "inactive":
            self = .stopped
        default: self = .unknown
        }
    }

    var isRunning: Bool { self == .running || self == .partial || self == .unhealthy }
}

/// Where containers run: a Portainer or Dockhand environment, a Komodo server, a DockMon host
/// or a Dockge agent.
struct DockerScope: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    var isOnline = true
}

struct DockerStackItem: Identifiable, Hashable, Sendable {
    /// Unique within one instance.
    let id: String
    let name: String
    let state: DockerState
    var statusText: String? = nil
    var scopeId: String? = nil
    /// Stacks the tool did not create, or that come from git, can only be shown.
    var canManage = true
    var canEditCompose = true
    var serviceCount: Int? = nil
    var updateAvailable = false
}

struct DockerContainerItem: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let state: DockerState
    var image: String? = nil
    var statusText: String? = nil
    var ports: [String] = []
    var scopeId: String? = nil
    var stackName: String? = nil
    var updateAvailable = false
}

struct DockerSnapshot: Sendable {
    var scopes: [DockerScope] = []
    var stacks: [DockerStackItem] = []
    var containers: [DockerContainerItem] = []
    /// Short notes for the overview, such as agents that did not answer.
    var notices: [String] = []
    /// The tool's own section at the end of the screen.
    var extras: [DockerExtraSection] = []
}

struct DockerExtraSection: Identifiable, Sendable {
    struct Row: Identifiable, Sendable {
        let id: String
        let title: String
        var subtitle: String? = nil
        var value: String? = nil
        var state: DockerState? = nil
    }

    let id: String
    let title: String
    let systemImage: String
    let rows: [Row]
}

enum DockerContainerAction: String, CaseIterable, Sendable {
    case start, stop, restart
}

enum DockerStackAction: String, CaseIterable, Sendable {
    case start, stop, restart, update
}

/// An action only one tool has, such as pausing a container in Portainer.
struct DockerExtraAction: Identifiable, Sendable {
    let id: String
    let title: String
    let systemImage: String
    var isDestructive = false
    /// Asks before running, with this message.
    var confirmation: String? = nil
    /// Asks for a text first, such as a new name, prefilled with the current value.
    var textPrompt: String? = nil
    let run: @Sendable (DockerContainerItem, String?) async throws -> Void
}

struct DockerCompose: Sendable {
    var text: String
    var isEditable: Bool
}

struct DockerStats: Sendable {
    var cpuPercent: Double?
    var memoryUsed: Int64?
    var memoryLimit: Int64?
}

/// One Docker manager, as the shared screens see it.
protocol DockerManager: Sendable {
    var features: Set<DockerFeature> { get }
    /// False where saving a compose file always redeploys the stack, as in Portainer.
    var canSaveWithoutRedeploy: Bool { get }

    func load() async throws -> DockerSnapshot
    /// The containers, or Dockge's services, of one stack.
    func containers(in stack: DockerStackItem) async throws -> [DockerContainerItem]

    func perform(_ action: DockerContainerAction, on container: DockerContainerItem) async throws
    func perform(_ action: DockerStackAction, on stack: DockerStackItem) async throws

    func logs(for container: DockerContainerItem) async throws -> String
    func logs(for stack: DockerStackItem) async throws -> String

    func compose(for stack: DockerStackItem) async throws -> DockerCompose
    func saveCompose(_ text: String, for stack: DockerStackItem, redeploy: Bool) async throws

    func stats(for container: DockerContainerItem) async -> DockerStats?
    func extraActions(for container: DockerContainerItem) -> [DockerExtraAction]
}

extension DockerManager {
    var canSaveWithoutRedeploy: Bool { true }
    func containers(in stack: DockerStackItem) async throws -> [DockerContainerItem] { [] }
    func perform(_ action: DockerContainerAction, on container: DockerContainerItem) async throws {}
    func perform(_ action: DockerStackAction, on stack: DockerStackItem) async throws {}
    func logs(for container: DockerContainerItem) async throws -> String { "" }
    func logs(for stack: DockerStackItem) async throws -> String { "" }
    func compose(for stack: DockerStackItem) async throws -> DockerCompose { DockerCompose(text: "", isEditable: false) }
    func saveCompose(_ text: String, for stack: DockerStackItem, redeploy: Bool) async throws {}
    func stats(for container: DockerContainerItem) async -> DockerStats? { nil }
    func extraActions(for container: DockerContainerItem) -> [DockerExtraAction] { [] }
}

extension DockerSnapshot {
    var runningContainers: Int { containers.count { $0.state.isRunning } }
    var stoppedContainers: Int { containers.count { !$0.state.isRunning } }
    var runningStacks: Int { stacks.count { $0.state.isRunning } }
}
