import Foundation

// One adapter per Docker manager. Each maps its existing client to the shared model, so the
// shared screens look and work the same for all of them. Identifiers carry what the client
// needs later, such as the environment, joined with "|".

private func split(_ id: String) -> (String, String) {
    guard let index = id.firstIndex(of: "|") else { return ("", id) }
    return (String(id[..<index]), String(id[id.index(after: index)...]))
}

private func outcome(_ result: DockhandActionOutcome) throws {
    guard result.success else { throw APIError.custom(result.message) }
}

private func composeProject(_ labels: [String: String]?) -> String? {
    labels?["com.docker.compose.project"]
}

// MARK: - Dockge

struct DockgeDockerManager: DockerManager {
    let client: DockgeAPIClient

    let features: Set<DockerFeature> = [.containerActions, .stackActions, .stackUpdate, .stackLogs, .composeView, .composeEdit]

    func load() async throws -> DockerSnapshot {
        let overview = try await client.getOverview()
        let t = Translations.current()
        let endpoints = Set(overview.stacks.map(\.endpoint)).union(overview.offlineAgents)
        let scopes = endpoints.sorted().map { endpoint in
            DockerScope(
                id: endpoint, name: endpoint.isEmpty ? t.dockerThisServer : endpoint,
                isOnline: !overview.offlineAgents.contains(endpoint)
            )
        }
        return DockerSnapshot(
            scopes: scopes,
            stacks: overview.stacks.map(Self.item),
            notices: overview.offlineAgents.map { String(format: t.dockgeAgentOffline, $0) }
        )
    }

    private static func item(_ stack: DockgeStack) -> DockerStackItem {
        let state: DockerState = switch stack.status {
        case .running: .running
        case .exited, .created, .draft: .stopped
        case .unknown: .unknown
        }
        return DockerStackItem(
            id: stack.id, name: stack.name, state: state, scopeId: stack.endpoint,
            canManage: stack.isManaged, canEditCompose: stack.isManaged
        )
    }

    private static func native(_ item: DockerStackItem) -> DockgeStack {
        let (endpoint, name) = split(item.id)
        return DockgeStack(
            endpoint: endpoint, name: name,
            status: item.state.isRunning ? .running : .exited, isManaged: item.canManage
        )
    }

    func containers(in stack: DockerStackItem) async throws -> [DockerContainerItem] {
        try await client.getServices(Self.native(stack)).map { service in
            DockerContainerItem(
                id: "\(stack.id)|\(service.name)", name: service.name, state: DockerState(service.state),
                statusText: service.state, ports: service.ports, scopeId: stack.scopeId, stackName: stack.name
            )
        }
    }

    func perform(_ action: DockerContainerAction, on container: DockerContainerItem) async throws {
        // The identifier is the stack's, then the service.
        guard let cut = container.id.lastIndex(of: "|") else { return }
        let stackId = String(container.id[..<cut])
        let (endpoint, name) = split(stackId)
        let stack = DockgeStack(endpoint: endpoint, name: name, status: .running, isManaged: true)
        let native: DockgeServiceAction = switch action {
        case .start: .start
        case .stop: .stop
        case .restart: .restart
        }
        try await client.perform(native, service: container.name, in: stack)
    }

    func perform(_ action: DockerStackAction, on stack: DockerStackItem) async throws {
        let native: DockgeAction = switch action {
        case .start: .start
        case .stop: .stop
        case .restart: .restart
        case .update: .update
        }
        try await client.perform(native, on: Self.native(stack))
    }

    func logs(for stack: DockerStackItem) async throws -> String {
        try await client.getLogs(Self.native(stack))
    }

    func compose(for stack: DockerStackItem) async throws -> DockerCompose {
        DockerCompose(text: try await client.getCompose(Self.native(stack)).yaml, isEditable: stack.canManage)
    }

    func saveCompose(_ text: String, for stack: DockerStackItem, redeploy: Bool) async throws {
        let native = Self.native(stack)
        // The .env file is saved along with it, so keep what is there.
        let env = try await client.getCompose(native).env
        try await client.saveCompose(text, env: env, for: native, deploy: redeploy)
    }
}

// MARK: - Portainer

struct PortainerDockerManager: DockerManager {
    let client: PortainerAPIClient

    let features: Set<DockerFeature> = [
        .containerList, .containerActions, .containerLogs, .stackActions, .stackUpdate, .composeView, .composeEdit
    ]
    var canSaveWithoutRedeploy: Bool { false }

    func load() async throws -> DockerSnapshot {
        let endpoints = try await client.getEndpoints()
        var snapshot = DockerSnapshot(
            scopes: endpoints.map { DockerScope(id: "\($0.Id)", name: $0.Name, isOnline: $0.isOnline) }
        )
        try await withThrowingTaskGroup(of: ([DockerContainerItem], [DockerStackItem]).self) { group in
            for endpoint in endpoints where endpoint.isOnline {
                group.addTask {
                    let containers = try await client.getContainers(endpointId: endpoint.Id)
                    let stacks = (try? await client.getStacks(endpointId: endpoint.Id)) ?? []
                    return (containers.map { Self.item($0, endpoint: endpoint.Id) }, stacks.map(Self.item))
                }
            }
            for try await (containers, stacks) in group {
                snapshot.containers += containers
                snapshot.stacks += stacks
            }
        }
        snapshot.containers.sort { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        snapshot.stacks.sort { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        return snapshot
    }

    private static func item(_ container: PortainerContainer, endpoint: Int) -> DockerContainerItem {
        DockerContainerItem(
            id: "\(endpoint)|\(container.Id)",
            name: container.displayName,
            state: DockerState(container.State),
            image: container.Image,
            statusText: container.Status,
            ports: (container.Ports ?? []).compactMap { port in
                port.PublicPort.map { "\($0):\(port.PrivatePort)/\(port.portType)" }
            },
            scopeId: "\(endpoint)",
            stackName: composeProject(container.Labels)
        )
    }

    private static func item(_ stack: PortainerStack) -> DockerStackItem {
        DockerStackItem(
            id: "\(stack.EndpointId)|\(stack.Id)", name: stack.Name,
            state: stack.isActive ? .running : .stopped, scopeId: "\(stack.EndpointId)"
        )
    }

    private static func ids(_ id: String) -> (endpoint: Int, item: String) {
        let (endpoint, item) = split(id)
        return (Int(endpoint) ?? 0, item)
    }

    func containers(in stack: DockerStackItem) async throws -> [DockerContainerItem] {
        let (endpoint, _) = Self.ids(stack.id)
        return try await client.getContainers(endpointId: endpoint)
            .map { Self.item($0, endpoint: endpoint) }
            .filter { $0.stackName?.caseInsensitiveCompare(stack.name) == .orderedSame }
    }

    func perform(_ action: DockerContainerAction, on container: DockerContainerItem) async throws {
        let (endpoint, id) = Self.ids(container.id)
        let native: ContainerAction = switch action {
        case .start: .start
        case .stop: .stop
        case .restart: .restart
        }
        try await client.containerAction(endpointId: endpoint, containerId: id, action: native)
    }

    func perform(_ action: DockerStackAction, on stack: DockerStackItem) async throws {
        let (endpoint, raw) = Self.ids(stack.id)
        let id = Int(raw) ?? 0
        switch action {
        case .start: try await client.stackAction(stackId: id, endpointId: endpoint, start: true)
        case .stop: try await client.stackAction(stackId: id, endpointId: endpoint, start: false)
        case .restart:
            try await client.stackAction(stackId: id, endpointId: endpoint, start: false)
            try await client.stackAction(stackId: id, endpointId: endpoint, start: true)
        case .update: try await client.redeployStack(stackId: id, endpointId: endpoint)
        }
    }

    func logs(for container: DockerContainerItem) async throws -> String {
        let (endpoint, id) = Self.ids(container.id)
        return try await client.getContainerLogs(endpointId: endpoint, containerId: id, tail: 300)
    }

    func compose(for stack: DockerStackItem) async throws -> DockerCompose {
        let id = Int(Self.ids(stack.id).item) ?? 0
        let isFromGit = (try? await client.getStack(stackId: id).isFromGit) ?? false
        return DockerCompose(text: try await client.getStackFile(stackId: id), isEditable: !isFromGit)
    }

    func saveCompose(_ text: String, for stack: DockerStackItem, redeploy: Bool) async throws {
        let (endpoint, raw) = Self.ids(stack.id)
        try await client.updateStackFile(stackId: Int(raw) ?? 0, endpointId: endpoint, stackFileContent: text)
    }

    func stats(for container: DockerContainerItem) async -> DockerStats? {
        let (endpoint, id) = Self.ids(container.id)
        guard container.state.isRunning,
              let stats = try? await client.getContainerStats(endpointId: endpoint, containerId: id) else { return nil }
        let memory = stats.memory_stats
        return DockerStats(
            cpuPercent: stats.cpuPercent,
            memoryUsed: memory?.usage.map { Int64($0) },
            memoryLimit: memory?.limit.map { Int64($0) }
        )
    }

    func extraActions(for container: DockerContainerItem) -> [DockerExtraAction] {
        let (endpoint, id) = Self.ids(container.id)
        let client = client
        let t = Translations.current()
        var actions: [DockerExtraAction] = []
        if container.state == .paused {
            actions.append(DockerExtraAction(id: "unpause", title: t.dockerResume, systemImage: "play.circle") { _, _ in
                try await client.containerAction(endpointId: endpoint, containerId: id, action: .unpause)
            })
        } else if container.state.isRunning {
            actions.append(DockerExtraAction(id: "pause", title: t.dockerPause, systemImage: "pause.circle") { _, _ in
                try await client.containerAction(endpointId: endpoint, containerId: id, action: .pause)
            })
            actions.append(DockerExtraAction(
                id: "kill", title: t.dockerKill, systemImage: "bolt.circle", isDestructive: true,
                confirmation: String(format: t.dockerConfirmKill, container.name)
            ) { _, _ in
                try await client.containerAction(endpointId: endpoint, containerId: id, action: .kill)
            })
        }
        actions.append(DockerExtraAction(
            id: "rename", title: t.dockerRename, systemImage: "pencil", textPrompt: t.dockerNewName
        ) { _, name in
            guard let name = name?.trimmingCharacters(in: .whitespaces), !name.isEmpty else { return }
            try await client.renameContainer(endpointId: endpoint, containerId: id, newName: name)
        })
        actions.append(DockerExtraAction(
            id: "remove", title: t.dockerRemove, systemImage: "trash", isDestructive: true,
            confirmation: String(format: t.dockerConfirmRemove, container.name)
        ) { _, _ in
            try await client.removeContainer(endpointId: endpoint, containerId: id, force: true)
        })
        return actions
    }
}

// MARK: - Dockhand

struct DockhandDockerManager: DockerManager {
    let client: DockhandAPIClient

    let features: Set<DockerFeature> = [
        .containerList, .containerActions, .containerLogs, .stackActions, .stackUpdate, .composeView, .composeEdit
    ]

    func load() async throws -> DockerSnapshot {
        let first = try await client.getDashboard(environmentId: nil)
        var dashboards = [first]
        let defaultId = first.environments.first(where: \.isDefault)?.id ?? first.environments.first?.id
        for environment in first.environments where environment.id != defaultId {
            if let other = try? await client.getDashboard(environmentId: environment.id) { dashboards.append(other) }
        }
        let t = Translations.current()
        var snapshot = DockerSnapshot(scopes: first.environments.map { DockerScope(id: $0.id, name: $0.name) })
        for dashboard in dashboards {
            snapshot.containers += dashboard.containers.map(Self.item)
            snapshot.stacks += dashboard.stacks.map(Self.item)
        }
        if !first.schedules.isEmpty {
            snapshot.extras.append(DockerExtraSection(
                id: "schedules", title: t.dockerSchedules, systemImage: "calendar.badge.clock",
                rows: first.schedules.map {
                    .init(id: $0.id, title: $0.name, subtitle: $0.schedule, value: $0.nextRun,
                          state: $0.enabled ? .running : .stopped)
                }
            ))
        }
        if !first.activity.isEmpty {
            snapshot.extras.append(DockerExtraSection(
                id: "activity", title: t.dockerActivity, systemImage: "clock.arrow.circlepath",
                rows: first.activity.prefix(10).map {
                    .init(id: $0.id, title: "\($0.action) \($0.target)", subtitle: $0.createdAt, state: DockerState($0.status))
                }
            ))
        }
        return snapshot
    }

    private static func item(_ container: DockhandContainerInfo) -> DockerContainerItem {
        DockerContainerItem(
            id: "\(container.environmentId ?? "")|\(container.id)",
            name: container.name,
            state: DockerState(container.health == "unhealthy" ? "unhealthy" : container.state),
            image: container.image == "-" ? nil : container.image,
            statusText: container.status,
            ports: container.portsSummary.isEmpty ? [] : [container.portsSummary],
            scopeId: container.environmentId,
            stackName: container.stack
        )
    }

    private static func item(_ stack: DockhandStackInfo) -> DockerStackItem {
        DockerStackItem(
            id: "\(stack.environmentId ?? "")|\(stack.name)", name: stack.name, state: DockerState(stack.status),
            statusText: stack.status, scopeId: stack.environmentId, serviceCount: stack.services
        )
    }

    private static func ids(_ id: String) -> (env: String?, item: String) {
        let (env, item) = split(id)
        return (env.isEmpty ? nil : env, item)
    }

    func containers(in stack: DockerStackItem) async throws -> [DockerContainerItem] {
        let (env, name) = Self.ids(stack.id)
        return try await client.getDashboard(environmentId: env).containers
            .map(Self.item)
            .filter { $0.stackName?.caseInsensitiveCompare(name) == .orderedSame }
    }

    func perform(_ action: DockerContainerAction, on container: DockerContainerItem) async throws {
        let (env, id) = Self.ids(container.id)
        let native: DockhandContainerActionKind = switch action {
        case .start: .start
        case .stop: .stop
        case .restart: .restart
        }
        try outcome(try await client.runContainerAction(id: id, action: native, environmentId: env))
    }

    func perform(_ action: DockerStackAction, on stack: DockerStackItem) async throws {
        let (env, name) = Self.ids(stack.id)
        switch action {
        case .start: try outcome(try await client.runStackAction(name: name, action: .start, environmentId: env))
        case .stop: try outcome(try await client.runStackAction(name: name, action: .stop, environmentId: env))
        case .restart: try outcome(try await client.runStackAction(name: name, action: .restart, environmentId: env))
        case .update: try outcome(try await client.redeployStack(name: name, environmentId: env))
        }
    }

    func logs(for container: DockerContainerItem) async throws -> String {
        let (env, id) = Self.ids(container.id)
        return try await client.getContainerDetail(id: id, environmentId: env).logs
    }

    func compose(for stack: DockerStackItem) async throws -> DockerCompose {
        let (env, name) = Self.ids(stack.id)
        return DockerCompose(text: try await client.getStackDetail(name: name, environmentId: env).compose, isEditable: true)
    }

    func saveCompose(_ text: String, for stack: DockerStackItem, redeploy: Bool) async throws {
        let (env, name) = Self.ids(stack.id)
        try outcome(try await client.updateStackCompose(name: name, compose: text, environmentId: env))
        if redeploy { try outcome(try await client.redeployStack(name: name, environmentId: env, pull: false)) }
    }
}

// MARK: - Komodo

struct KomodoDockerManager: DockerManager {
    let client: KomodoAPIClient

    let features: Set<DockerFeature> = [
        .containerList, .containerActions, .containerLogs, .stackActions, .stackUpdate, .stackLogs,
        .composeView, .composeEdit
    ]

    func load() async throws -> DockerSnapshot {
        async let stacksTask = client.getStacks()
        async let serversTask = client.getServers()
        async let dashboardTask = client.getDashboard()
        let stacks = try await stacksTask
        let servers = (try? await serversTask) ?? []
        let t = Translations.current()
        var snapshot = DockerSnapshot(
            scopes: servers.map { DockerScope(id: $0.id, name: $0.name, isOnline: $0.isOnline) },
            stacks: stacks.map { stack in
                DockerStackItem(
                    id: stack.id, name: stack.name, state: DockerState(stack.status), statusText: stack.status,
                    scopeId: stack.server, updateAvailable: stack.updateAvailable
                )
            }
        )
        for server in servers where server.isOnline {
            let data = (try? await client.getContainers(server: server.id)) ?? Data()
            let items = ((try? JSONSerialization.jsonObject(with: data)) as? [[String: Any]]) ?? []
            snapshot.containers += items.compactMap { Self.container($0, server: server.id) }
        }
        if let dashboard = try? await dashboardTask {
            snapshot.extras.append(DockerExtraSection(
                id: "resources", title: t.dockerResources, systemImage: "square.grid.2x2.fill",
                rows: [
                    .init(id: "servers", title: t.komodoServers, value: "\(dashboard.servers.running)/\(dashboard.servers.total)"),
                    .init(id: "deployments", title: t.komodoDeployments, value: "\(dashboard.deployments.running)/\(dashboard.deployments.total)"),
                    .init(id: "stacks", title: t.komodoStacks, value: "\(dashboard.stacks.running)/\(dashboard.stacks.total)")
                ]
            ))
        }
        return snapshot
    }

    private static func container(_ item: [String: Any], server: String) -> DockerContainerItem? {
        guard let name = item["name"] as? String, !name.isEmpty else { return nil }
        let labels = item["labels"] as? [String: String]
        return DockerContainerItem(
            id: "\(server)|\(name)", name: name, state: DockerState(item["state"] as? String),
            image: item["image"] as? String, statusText: item["status"] as? String,
            scopeId: server, stackName: composeProject(labels)
        )
    }

    func containers(in stack: DockerStackItem) async throws -> [DockerContainerItem] {
        let detail = try await client.getStackDetail(stackId: stack.id)
        let server = detail.stack.server ?? stack.scopeId ?? ""
        return detail.services.map { service in
            let name = service.containerName ?? service.name
            return DockerContainerItem(
                id: "\(server)|\(name)", name: name, state: DockerState(service.status), image: service.image,
                statusText: service.status, scopeId: server, stackName: stack.name, updateAvailable: service.updateAvailable
            )
        }
    }

    func perform(_ action: DockerContainerAction, on container: DockerContainerItem) async throws {
        let (server, name) = split(container.id)
        let native = switch action {
        case .start: "Start"
        case .stop: "Stop"
        case .restart: "Restart"
        }
        try await client.containerAction(server: server, container: name, action: native)
    }

    func perform(_ action: DockerStackAction, on stack: DockerStackItem) async throws {
        switch action {
        case .start: try await client.executeStackAction(stackId: stack.id, action: .start)
        case .stop: try await client.executeStackAction(stackId: stack.id, action: .stop)
        case .restart: try await client.executeStackAction(stackId: stack.id, action: .restart)
        case .update:
            try await client.pullStack(stackId: stack.id)
            try await client.executeStackAction(stackId: stack.id, action: .deploy)
        }
    }

    func logs(for container: DockerContainerItem) async throws -> String {
        let (server, name) = split(container.id)
        return try await client.getContainerLog(server: server, container: name)
    }

    func logs(for stack: DockerStackItem) async throws -> String {
        try await client.getStackLog(stackId: stack.id)
    }

    func compose(for stack: DockerStackItem) async throws -> DockerCompose {
        let file = try await client.getStackFile(stackId: stack.id)
        return DockerCompose(text: file.text, isEditable: file.isEditable)
    }

    func saveCompose(_ text: String, for stack: DockerStackItem, redeploy: Bool) async throws {
        try await client.saveStackFile(stackId: stack.id, contents: text)
        if redeploy { try await client.executeStackAction(stackId: stack.id, action: .deploy) }
    }
}

// MARK: - DockMon

struct DockmonDockerManager: DockerManager {
    let client: DockmonAPIClient

    let features: Set<DockerFeature> = [
        .containerList, .containerActions, .containerLogs, .stackActions, .stackUpdate, .composeView, .composeEdit
    ]

    func load() async throws -> DockerSnapshot {
        let dashboard = try await client.getDashboard()
        // Stacks came with DockMon 2.2.7; older versions simply have none.
        let stacks = (try? await client.getStacks()) ?? []
        var snapshot = DockerSnapshot(
            scopes: dashboard.hosts.map { DockerScope(id: $0.id, name: $0.name, isOnline: $0.isOnline) }
        )
        snapshot.containers = dashboard.containersByHost.flatMap { host, containers in
            containers.map { Self.item($0, host: host == "__all__" ? nil : host) }
        }
        .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        for stack in stacks {
            let hosts = stack.hostIds.isEmpty ? [""] : stack.hostIds
            for host in hosts {
                let members = snapshot.containers.filter { $0.scopeId == host && Self.belongs($0.name, to: stack.name) }
                let state: DockerState = members.isEmpty
                    ? DockerState(stack.status)
                    : members.allSatisfy(\.state.isRunning) ? .running
                    : members.contains(where: \.state.isRunning) ? .partial : .stopped
                snapshot.stacks.append(DockerStackItem(
                    id: "\(host)|\(stack.name)", name: stack.name, state: state, scopeId: host.isEmpty ? nil : host,
                    canManage: !host.isEmpty
                ))
            }
        }
        return snapshot
    }

    private static func item(_ container: DockmonContainer, host: String?) -> DockerContainerItem {
        DockerContainerItem(
            id: "\(host ?? container.hostId ?? "")|\(container.id)",
            name: container.name, state: DockerState(container.state), image: container.image,
            statusText: container.status, ports: container.ports, scopeId: host ?? container.hostId,
            updateAvailable: container.updateAvailable
        )
    }

    /// DockMon lists no compose labels, so containers are matched by Compose's naming.
    private static func belongs(_ container: String, to stack: String) -> Bool {
        let name = container.lowercased(), prefix = stack.lowercased()
        return name.hasPrefix("\(prefix)-") || name.hasPrefix("\(prefix)_")
    }

    func containers(in stack: DockerStackItem) async throws -> [DockerContainerItem] {
        let (host, name) = split(stack.id)
        return try await client.getContainers(hostId: host.isEmpty ? nil : host)
            .map { Self.item($0, host: host.isEmpty ? nil : host) }
            .filter { Self.belongs($0.name, to: name) }
            .map { item in var item = item; item.stackName = name; return item }
    }

    func perform(_ action: DockerContainerAction, on container: DockerContainerItem) async throws {
        let (host, id) = split(container.id)
        let response = try await client.containerAction(id: id, hostId: host, action: action.rawValue)
        if !response.success, let message = response.message { throw APIError.custom(message) }
    }

    func perform(_ action: DockerStackAction, on stack: DockerStackItem) async throws {
        let (host, name) = split(stack.id)
        switch action {
        case .start: try await client.deployStack(name: name, hostId: host, action: "up", pullImages: false)
        case .stop: try await client.deployStack(name: name, hostId: host, action: "down", pullImages: false)
        case .restart: try await client.deployStack(name: name, hostId: host, action: "restart", pullImages: false)
        case .update: try await client.deployStack(name: name, hostId: host, action: "up", pullImages: true)
        }
    }

    func logs(for container: DockerContainerItem) async throws -> String {
        try await client.getContainerLogs(id: split(container.id).1, tail: 300)
    }

    func compose(for stack: DockerStackItem) async throws -> DockerCompose {
        DockerCompose(text: try await client.getStackCompose(name: split(stack.id).1), isEditable: true)
    }

    func saveCompose(_ text: String, for stack: DockerStackItem, redeploy: Bool) async throws {
        let (host, name) = split(stack.id)
        try await client.saveStackCompose(name: name, yaml: text)
        if redeploy, !host.isEmpty {
            try await client.deployStack(name: name, hostId: host, action: "up", pullImages: false)
        }
    }

    func extraActions(for container: DockerContainerItem) -> [DockerExtraAction] {
        guard container.updateAvailable else { return [] }
        let client = client
        let t = Translations.current()
        return [DockerExtraAction(
            id: "update", title: t.dockerUpdateImage, systemImage: "arrow.down.circle",
            confirmation: String(format: t.dockerConfirmUpdate, container.name)
        ) { item, _ in
            let response = try await client.updateContainer(id: split(item.id).1, image: nil)
            if !response.success, let message = response.message { throw APIError.custom(message) }
        }]
    }
}
