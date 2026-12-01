import SwiftUI

/// Builds the adapter for one instance; nil when the service is not set up.
typealias DockerManagerFactory = @MainActor (ServicesStore, UUID) async -> (any DockerManager)?

// MARK: - Dashboard

/// The screen every Docker manager shares: overview, stacks, containers and the tool's extras.
struct DockerDashboard: View {
    let serviceType: ServiceType
    let makeManager: DockerManagerFactory

    @Environment(ServicesStore.self) private var servicesStore
    @Environment(Localizer.self) private var localizer

    @State private var selectedInstanceId: UUID
    @State private var manager: (any DockerManager)?
    @State private var snapshot: DockerSnapshot?
    @State private var state: LoadableState<Void> = .idle
    @State private var scopeId: String?
    @State private var filter = ""

    init(serviceType: ServiceType, instanceId: UUID, makeManager: @escaping DockerManagerFactory) {
        self.serviceType = serviceType
        self.makeManager = makeManager
        _selectedInstanceId = State(initialValue: instanceId)
    }

    private var accent: Color { serviceType.colors.primary }

    private func inScope<T>(_ items: [T], _ scope: (T) -> String?) -> [T] {
        guard let scopeId else { return items }
        return items.filter { scope($0) == scopeId }
    }

    private var stacks: [DockerStackItem] { inScope(snapshot?.stacks ?? [], \.scopeId) }

    private var containers: [DockerContainerItem] {
        let scoped = inScope(snapshot?.containers ?? [], \.scopeId)
        let query = filter.trimmingCharacters(in: .whitespaces).lowercased()
        guard !query.isEmpty else { return scoped }
        return scoped.filter {
            $0.name.lowercased().contains(query) || ($0.image?.lowercased().contains(query) ?? false)
                || ($0.stackName?.lowercased().contains(query) ?? false)
        }
    }

    var body: some View {
        ServiceDashboardLayout(
            serviceType: serviceType,
            instanceId: selectedInstanceId,
            state: state,
            onRefresh: fetch
        ) {
            instancePicker
            if let snapshot, let manager {
                overview(snapshot)
                scopePicker(snapshot.scopes)
                ForEach(snapshot.notices, id: \.self) { notice in
                    Label(notice, systemImage: "exclamationmark.triangle.fill")
                        .font(.subheadline)
                        .foregroundStyle(AppTheme.warning)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(14)
                        .glassCard()
                }
                stackSection(manager)
                if manager.features.contains(.containerList) { containerSection(manager) }
                ForEach(snapshot.extras) { DockerExtraSectionView(section: $0) }
            }
        }
        .navigationTitle(serviceType.displayName)
        .task(id: selectedInstanceId) { await fetch() }
    }

    // MARK: Parts

    @ViewBuilder
    private var instancePicker: some View {
        let instances = servicesStore.instances(for: serviceType)
        if instances.count > 1 {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(instances) { instance in
                        DockerChip(title: instance.displayLabel, isSelected: instance.id == selectedInstanceId, accent: accent) {
                            snapshot = nil
                            manager = nil
                            scopeId = nil
                            selectedInstanceId = instance.id
                            servicesStore.setPreferredInstance(id: instance.id, for: serviceType)
                        }
                    }
                }
            }
        }
    }

    private func overview(_ snapshot: DockerSnapshot) -> some View {
        let shownStacks = stacks
        let shownContainers = inScope(snapshot.containers, \.scopeId)
        return LazyVGrid(columns: twoColumnGrid, spacing: AppTheme.gridSpacing) {
            if manager?.features.contains(.containerList) == true || !shownContainers.isEmpty {
                GlassStatCard(
                    title: localizer.t.dockerRunning,
                    value: "\(shownContainers.count { $0.state.isRunning })/\(shownContainers.count)",
                    icon: "shippingbox.fill",
                    iconColor: AppTheme.running
                )
            }
            GlassStatCard(
                title: localizer.t.dockerStacks,
                value: "\(shownStacks.count { $0.state.isRunning })/\(shownStacks.count)",
                icon: "square.stack.3d.up.fill",
                iconColor: accent
            )
            let stopped = shownContainers.isEmpty
                ? shownStacks.count { !$0.state.isRunning }
                : shownContainers.count { !$0.state.isRunning }
            GlassStatCard(
                title: localizer.t.dockerStopped,
                value: "\(stopped)",
                icon: "stop.circle.fill",
                iconColor: stopped > 0 ? AppTheme.danger : AppTheme.textMuted
            )
            let updates = shownContainers.count(where: \.updateAvailable) + shownStacks.count(where: \.updateAvailable)
            if updates > 0 {
                GlassStatCard(
                    title: localizer.t.dockerUpdateAvailable,
                    value: "\(updates)",
                    icon: "arrow.down.circle.fill",
                    iconColor: AppTheme.info
                )
            }
        }
    }

    @ViewBuilder
    private func scopePicker(_ scopes: [DockerScope]) -> some View {
        if scopes.count > 1 {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    DockerChip(title: localizer.t.dockerAll, isSelected: scopeId == nil, accent: accent) { scopeId = nil }
                    ForEach(scopes) { scope in
                        DockerChip(
                            title: scope.name, isSelected: scopeId == scope.id, accent: accent,
                            isDimmed: !scope.isOnline
                        ) { scopeId = scope.id }
                    }
                }
            }
        }
    }

    /// The stack's containers, from the whole list so a filter doesn't hide them here.
    private func containers(in stack: DockerStackItem) -> [DockerContainerItem] {
        inScope(snapshot?.containers ?? [], \.scopeId).filter {
            $0.scopeId == stack.scopeId && $0.stackName?.caseInsensitiveCompare(stack.name) == .orderedSame
        }
    }

    @ViewBuilder
    private func stackSection(_ manager: any DockerManager) -> some View {
        DockerSectionTitle(title: localizer.t.dockerStacks, count: stacks.count)
        if stacks.isEmpty {
            DockerEmptyRow(text: localizer.t.dockerNoStacks)
        }
        ForEach(stacks) { stack in
            NavigationLink {
                DockerStackScreen(manager: manager, stack: stack, accent: accent, onChange: fetch)
            } label: {
                DockerStackRow(stack: stack, containers: containers(in: stack))
            }
            .buttonStyle(.plain)
        }
    }

    @ViewBuilder
    private func containerSection(_ manager: any DockerManager) -> some View {
        let all = inScope(snapshot?.containers ?? [], \.scopeId)
        DockerSectionTitle(title: localizer.t.dockerContainers, count: all.count)
        if all.count > 8 {
            TextField(localizer.t.dockerFilter, text: $filter)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .padding(12)
                .glassCard(cornerRadius: AppTheme.smallRadius)
        }
        if containers.isEmpty {
            DockerEmptyRow(text: localizer.t.dockerNoContainers)
        }
        ForEach(containers) { container in
            NavigationLink {
                DockerContainerScreen(manager: manager, container: container, accent: accent, onChange: fetch)
            } label: {
                DockerRow(
                    title: container.name,
                    subtitle: [container.stackName, container.image].compactMap { $0 }.joined(separator: " · "),
                    state: container.state,
                    updateAvailable: container.updateAvailable
                )
            }
            .buttonStyle(.plain)
        }
    }

    private func fetch() async {
        let id = selectedInstanceId
        guard let built = await makeManager(servicesStore, id) else {
            state = .error(.notConfigured)
            return
        }
        manager = built
        if snapshot == nil { state = .loading }
        do {
            let loaded = try await built.load()
            guard id == selectedInstanceId else { return }
            snapshot = loaded
            if let scopeId, !loaded.scopes.contains(where: { $0.id == scopeId }) { self.scopeId = nil }
            state = .loaded(())
        } catch {
            guard !Task.isCancelled, id == selectedInstanceId else { return }
            state = .error(error as? APIError ?? .networkError(error))
        }
    }
}

// MARK: - Stack

struct DockerStackScreen: View {
    let manager: any DockerManager
    let stack: DockerStackItem
    let accent: Color
    let onChange: () async -> Void

    @Environment(Localizer.self) private var localizer
    @State private var containers: [DockerContainerItem]?
    @State private var runner = DockerActionRunner()

    private var actions: [DockerStackAction] {
        guard stack.canManage, manager.features.contains(.stackActions) else {
            return stack.canManage && manager.features.contains(.stackUpdate) ? [.update] : []
        }
        var list: [DockerStackAction] = stack.state.isRunning ? [.restart, .stop] : [.start]
        if manager.features.contains(.stackUpdate) { list.insert(.update, at: 1) }
        return list
    }

    var body: some View {
        List {
            Section {
                LabeledContent(localizer.t.dockerState) { DockerStateLabel(state: stack.state) }
                if let status = stack.statusText { LabeledContent(localizer.t.dockerStatus, value: status) }
                if !stack.canManage { Text(localizer.t.dockerReadOnly).foregroundStyle(AppTheme.textSecondary) }
            }
            runner.messageSection
            if !actions.isEmpty {
                Section {
                    ForEach(actions, id: \.self) { action in
                        DockerActionButton(
                            title: action.title(localizer.t), systemImage: action.systemImage,
                            isRunning: runner.running == action.rawValue, isDisabled: runner.running != nil,
                            role: action == .stop ? .destructive : nil
                        ) {
                            runner.ask(
                                action.confirmation(stack.name, localizer.t), id: action.rawValue,
                                destructive: action == .stop
                            ) {
                                try await manager.perform(action, on: stack)
                                await onChange()
                                await reload()
                            }
                        }
                    }
                } footer: {
                    if runner.running != nil { Text(localizer.t.dockerWorking) }
                }
            }
            let features = manager.features
            if features.contains(.composeView) || features.contains(.stackLogs) {
                Section {
                    if features.contains(.composeView) {
                        NavigationLink {
                            DockerComposeScreen(manager: manager, stack: stack, onChange: onChange)
                        } label: { Label(localizer.t.dockerCompose, systemImage: "doc.text") }
                    }
                    if features.contains(.stackLogs) {
                        NavigationLink {
                            DockerLogScreen(title: stack.name) { try await manager.logs(for: stack) }
                        } label: { Label(localizer.t.dockerLogs, systemImage: "text.alignleft") }
                    }
                }
            }
            Section(localizer.t.dockerContainers) {
                if let containers {
                    if containers.isEmpty { Text(localizer.t.dockerNoContainers).foregroundStyle(AppTheme.textMuted) }
                    ForEach(containers) { container in
                        if manager.features.contains(.containerLogs) {
                            NavigationLink {
                                DockerContainerScreen(manager: manager, container: container, accent: accent, onChange: {
                                    await onChange()
                                    await reload()
                                })
                            } label: { DockerListRow(container: container) }
                        } else {
                            DockerListRow(container: container)
                                .contextMenu { containerMenu(container) }
                                .swipeActions { containerMenu(container) }
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
        }
        .navigationTitle(stack.name)
        .navigationBarTitleDisplayMode(.inline)
        .runnerAlerts(runner, localizer.t)
        .refreshable { await reload() }
        .task { await reload() }
    }

    @ViewBuilder
    private func containerMenu(_ container: DockerContainerItem) -> some View {
        if stack.canManage, manager.features.contains(.containerActions) {
            ForEach(DockerContainerAction.available(for: container.state), id: \.self) { action in
                Button(role: action == .stop ? .destructive : nil) {
                    runner.ask(
                        action.confirmation(container.name, localizer.t), id: "\(container.id)-\(action.rawValue)",
                        destructive: action == .stop
                    ) {
                        try await manager.perform(action, on: container)
                        await reload()
                    }
                } label: {
                    Label(action.title(localizer.t), systemImage: action.systemImage)
                }
            }
        }
    }

    private func reload() async {
        do {
            containers = try await manager.containers(in: stack)
        } catch {
            guard !Task.isCancelled else { return }
            if containers == nil { containers = [] }
            runner.show(error)
        }
    }
}

// MARK: - Container

struct DockerContainerScreen: View {
    let manager: any DockerManager
    let container: DockerContainerItem
    let accent: Color
    let onChange: () async -> Void

    @Environment(Localizer.self) private var localizer
    @State private var stats: DockerStats?
    @State private var runner = DockerActionRunner()

    var body: some View {
        List {
            Section {
                LabeledContent(localizer.t.dockerState) { DockerStateLabel(state: container.state) }
                if let status = container.statusText { LabeledContent(localizer.t.dockerStatus, value: status) }
                if let image = container.image { LabeledContent(localizer.t.dockerImage, value: image) }
                if let stack = container.stackName { LabeledContent(localizer.t.dockerStack, value: stack) }
                if !container.ports.isEmpty {
                    LabeledContent(localizer.t.dockerPorts, value: container.ports.joined(separator: ", "))
                }
                if container.updateAvailable {
                    Label(localizer.t.dockerUpdateAvailable, systemImage: "arrow.down.circle.fill")
                        .foregroundStyle(AppTheme.info)
                }
            }
            if let stats {
                Section {
                    if let cpu = stats.cpuPercent {
                        LabeledContent(localizer.t.dockerCPU, value: String(format: "%.1f %%", cpu))
                    }
                    if let used = stats.memoryUsed {
                        let limit = stats.memoryLimit.map { " / " + ByteCountFormatter.string(fromByteCount: $0, countStyle: .memory) } ?? ""
                        LabeledContent(
                            localizer.t.dockerMemory,
                            value: ByteCountFormatter.string(fromByteCount: used, countStyle: .memory) + limit
                        )
                    }
                }
            }
            runner.messageSection
            if manager.features.contains(.containerActions) {
                Section {
                    ForEach(DockerContainerAction.available(for: container.state), id: \.self) { action in
                        DockerActionButton(
                            title: action.title(localizer.t), systemImage: action.systemImage,
                            isRunning: runner.running == action.rawValue, isDisabled: runner.running != nil,
                            role: action == .stop ? .destructive : nil
                        ) {
                            runner.ask(
                                action.confirmation(container.name, localizer.t), id: action.rawValue,
                                destructive: action == .stop
                            ) {
                                try await manager.perform(action, on: container)
                                await onChange()
                            }
                        }
                    }
                }
            }
            let extras = manager.extraActions(for: container)
            if !extras.isEmpty {
                Section {
                    ForEach(extras) { extra in
                        DockerActionButton(
                            title: extra.title, systemImage: extra.systemImage,
                            isRunning: runner.running == extra.id, isDisabled: runner.running != nil,
                            role: extra.isDestructive ? .destructive : nil
                        ) {
                            runner.ask(
                                extra.confirmation.map { DockerConfirmation(title: $0, message: "", button: extra.title) },
                                id: extra.id, destructive: extra.isDestructive,
                                textPrompt: extra.textPrompt.map { ($0, container.name) }
                            ) { text in
                                try await extra.run(container, text)
                                await onChange()
                            }
                        }
                    }
                }
            }
            if manager.features.contains(.containerLogs) {
                Section {
                    NavigationLink {
                        DockerLogScreen(title: container.name) { try await manager.logs(for: container) }
                    } label: { Label(localizer.t.dockerLogs, systemImage: "text.alignleft") }
                }
            }
        }
        .navigationTitle(container.name)
        .navigationBarTitleDisplayMode(.inline)
        .runnerAlerts(runner, localizer.t)
        .task { stats = await manager.stats(for: container) }
    }
}

// MARK: - Compose and logs

struct DockerComposeScreen: View {
    let manager: any DockerManager
    let stack: DockerStackItem
    let onChange: () async -> Void

    @Environment(Localizer.self) private var localizer
    @State private var compose: DockerCompose?
    @State private var text = ""
    @State private var runner = DockerActionRunner()

    private var canEdit: Bool {
        compose?.isEditable == true && stack.canManage && stack.canEditCompose && manager.features.contains(.composeEdit)
    }

    var body: some View {
        Group {
            if compose != nil {
                VStack(spacing: 0) {
                    runner.messageBanner
                    TextEditor(text: $text)
                        .font(.system(.footnote, design: .monospaced))
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .disabled(!canEdit || runner.running != nil)
                        .scrollContentBackground(.hidden)
                        .padding(.horizontal, 12)
                }
            } else if runner.hasMessage {
                runner.messageBanner
                Spacer()
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .background(AppTheme.background)
        .navigationTitle(localizer.t.dockerCompose)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if canEdit {
                ToolbarItem(placement: .primaryAction) {
                    Menu {
                        if manager.canSaveWithoutRedeploy {
                            Button(localizer.t.dockerSave) { save(redeploy: false) }
                        }
                        Button(localizer.t.dockerSaveRedeploy) { save(redeploy: true) }
                    } label: {
                        if runner.running != nil { ProgressView() } else { Text(localizer.t.dockerSave).bold() }
                    }
                    .disabled(runner.running != nil || text == compose?.text)
                }
            }
        }
        .runnerAlerts(runner, localizer.t)
        .task {
            do {
                let loaded = try await manager.compose(for: stack)
                compose = loaded
                text = loaded.text
            } catch {
                runner.show(error)
            }
        }
    }

    private func save(redeploy: Bool) {
        let confirmation = redeploy
            ? DockerConfirmation(
                title: String(format: localizer.t.dockerConfirmRedeploy, stack.name),
                message: localizer.t.dockerConfirmRedeployBody,
                button: localizer.t.dockerSaveRedeploy
            )
            : nil
        runner.ask(confirmation, id: "save", destructive: false) {
            try await manager.saveCompose(text, for: stack, redeploy: redeploy)
            compose?.text = text
            runner.notice = localizer.t.dockerSaved
            await onChange()
        }
    }
}

struct DockerLogScreen: View {
    let title: String
    let load: @Sendable () async throws -> String

    @Environment(Localizer.self) private var localizer
    @State private var log: String?
    @State private var runner = DockerActionRunner()

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                runner.messageBanner
                if let log {
                    Text(log.isEmpty ? localizer.t.dockerNoLogs : log)
                        .font(.system(.caption, design: .monospaced))
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                    Color.clear.frame(height: 1).id("end")
                } else if !runner.hasMessage {
                    ProgressView().frame(maxWidth: .infinity).padding(.top, 40)
                }
            }
            .onChange(of: log) { _, _ in proxy.scrollTo("end", anchor: .bottom) }
        }
        .background(AppTheme.background)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button { Task { await reload() } } label: { Image(systemName: "arrow.clockwise") }
                    .accessibilityLabel(localizer.t.refresh)
            }
        }
        .refreshable { await reload() }
        .task { await reload() }
    }

    private func reload() async {
        do {
            log = try await load()
            runner.clear()
        } catch {
            guard !Task.isCancelled else { return }
            runner.show(error)
        }
    }
}

// MARK: - Running actions

struct DockerConfirmation: Equatable {
    let title: String
    let message: String
    let button: String
}

/// Runs one action at a time, asks first where needed, and shows what happened.
@Observable
@MainActor
final class DockerActionRunner {
    var running: String?
    var error: String?
    var notice: String?
    var pending: Pending?

    struct Pending: Identifiable {
        let id: String
        let confirmation: DockerConfirmation?
        let destructive: Bool
        let textPrompt: (label: String, initial: String)?
        var text = ""
        let work: (String?) async throws -> Void
    }

    var hasMessage: Bool { error != nil || notice != nil }

    func ask(
        _ confirmation: DockerConfirmation?, id: String, destructive: Bool,
        textPrompt: (String, String)? = nil, work: @escaping (String?) async throws -> Void
    ) {
        guard running == nil else { return }
        if confirmation == nil, textPrompt == nil {
            run(id: id, text: nil, work: work)
        } else {
            pending = Pending(
                id: id, confirmation: confirmation, destructive: destructive,
                textPrompt: textPrompt.map { (label: $0.0, initial: $0.1) }, text: textPrompt?.1 ?? "", work: work
            )
        }
    }

    func ask(_ confirmation: DockerConfirmation?, id: String, destructive: Bool, work: @escaping () async throws -> Void) {
        ask(confirmation, id: id, destructive: destructive, textPrompt: nil) { _ in try await work() }
    }

    func confirm() {
        guard let pending else { return }
        self.pending = nil
        run(id: pending.id, text: pending.textPrompt == nil ? nil : pending.text, work: pending.work)
    }

    func show(_ error: Error) {
        self.error = error.localizedDescription
        notice = nil
    }

    func clear() {
        error = nil
        notice = nil
    }

    private func run(id: String, text: String?, work: @escaping (String?) async throws -> Void) {
        running = id
        clear()
        HapticManager.medium()
        Task {
            defer { running = nil }
            do {
                try await work(text)
                HapticManager.success()
            } catch {
                show(error)
                HapticManager.error()
            }
        }
    }

    @ViewBuilder
    var messageSection: some View {
        if let error {
            Section { Text(error).foregroundStyle(AppTheme.danger) }
        } else if let notice {
            Section { Label(notice, systemImage: "checkmark.circle.fill").foregroundStyle(AppTheme.running) }
        }
    }

    @ViewBuilder
    var messageBanner: some View {
        if let error {
            Text(error)
                .font(.subheadline)
                .foregroundStyle(AppTheme.danger)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
        } else if let notice {
            Label(notice, systemImage: "checkmark.circle.fill")
                .font(.subheadline)
                .foregroundStyle(AppTheme.running)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
        }
    }
}

private struct RunnerAlerts: ViewModifier {
    @Bindable var runner: DockerActionRunner
    let t: TranslationCatalog

    func body(content: Content) -> some View {
        content
            .alert(
                runner.pending?.confirmation?.title ?? runner.pending?.textPrompt?.label ?? "",
                isPresented: Binding(get: { runner.pending != nil }, set: { if !$0 { runner.pending = nil } }),
                presenting: runner.pending
            ) { pending in
                if pending.textPrompt != nil {
                    TextField(pending.textPrompt?.label ?? "", text: Binding(
                        get: { runner.pending?.text ?? "" },
                        set: { runner.pending?.text = $0 }
                    ))
                }
                Button(pending.confirmation?.button ?? t.dockerSave, role: pending.destructive ? .destructive : nil) {
                    runner.confirm()
                }
                Button(t.cancel, role: .cancel) { runner.pending = nil }
            } message: { pending in
                if let message = pending.confirmation?.message { Text(message) }
            }
    }
}

extension View {
    func runnerAlerts(_ runner: DockerActionRunner, _ t: TranslationCatalog) -> some View {
        modifier(RunnerAlerts(runner: runner, t: t))
    }
}

// MARK: - Small parts

struct DockerChip: View {
    let title: String
    let isSelected: Bool
    let accent: Color
    var isDimmed = false
    let action: () -> Void

    var body: some View {
        Button {
            HapticManager.light()
            action()
        } label: {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(isSelected ? .white : .primary)
                .opacity(isDimmed ? 0.5 : 1)
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(isSelected ? accent : Color.secondary.opacity(0.12), in: Capsule())
        }
        .buttonStyle(.plain)
    }
}

struct DockerSectionTitle: View {
    let title: String
    let count: Int

    var body: some View {
        HStack {
            Text(title).font(.headline)
            Spacer()
            Text("\(count)").font(.subheadline.weight(.semibold)).foregroundStyle(AppTheme.textMuted)
        }
        .padding(.top, 8)
    }
}

struct DockerEmptyRow: View {
    let text: String

    var body: some View {
        Text(text)
            .font(.subheadline)
            .foregroundStyle(AppTheme.textSecondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .glassCard()
    }
}

struct DockerRow: View {
    let title: String
    let subtitle: String?
    let state: DockerState
    var updateAvailable = false

    @Environment(Localizer.self) private var localizer

    var body: some View {
        HStack(spacing: 12) {
            Circle().fill(state.color).frame(width: 10, height: 10)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.subheadline.weight(.semibold)).lineLimit(1)
                if let subtitle, !subtitle.isEmpty {
                    Text(subtitle).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(1)
                }
            }
            Spacer(minLength: 0)
            if updateAvailable {
                Image(systemName: "arrow.down.circle.fill")
                    .foregroundStyle(AppTheme.info)
                    .accessibilityLabel(localizer.t.dockerUpdateAvailable)
            }
            Text(state.title(localizer.t))
                .font(.caption.weight(.semibold))
                .foregroundStyle(state.color)
            Image(systemName: "chevron.right")
                .font(.caption.bold())
                .foregroundStyle(AppTheme.textMuted)
                .accessibilityHidden(true)
        }
        .padding(14)
        .glassCard()
        .contentShape(Rectangle())
    }
}

/// A stack with how many of its containers run, each container, and whether it can be managed.
struct DockerStackRow: View {
    let stack: DockerStackItem
    let containers: [DockerContainerItem]

    @Environment(Localizer.self) private var localizer

    private var running: Int { containers.filter { $0.state == .running }.count }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                Circle().fill(stack.state.color).frame(width: 10, height: 10)
                Text(stack.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                Spacer(minLength: 0)
                if stack.updateAvailable {
                    Image(systemName: "arrow.down.circle.fill")
                        .foregroundStyle(AppTheme.info)
                        .accessibilityLabel(localizer.t.dockerUpdateAvailable)
                }
                Text(stack.state.title(localizer.t))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(stack.state.color)
                Image(systemName: "chevron.right")
                    .font(.caption.bold())
                    .foregroundStyle(AppTheme.textMuted)
                    .accessibilityHidden(true)
            }

            let count = containers.isEmpty ? stack.serviceCount : containers.count
            if let count, count > 0 {
                Text(containers.isEmpty
                     ? String(format: localizer.t.dockerServiceCount, count)
                     : String(format: localizer.t.dockerContainersRunning, running, count))
                    .font(.caption)
                    .foregroundStyle(AppTheme.textSecondary)
            }

            if !containers.isEmpty {
                VStack(alignment: .leading, spacing: 5) {
                    ForEach(containers.prefix(6)) { container in
                        HStack(spacing: 8) {
                            Circle().fill(container.state.color).frame(width: 6, height: 6)
                            Text(container.name).font(.caption.weight(.medium)).lineLimit(1)
                            if let detail = container.ports.first ?? container.image.map(Self.shortImage) {
                                Text(detail).font(.caption2).foregroundStyle(AppTheme.textMuted).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                            if container.updateAvailable {
                                Image(systemName: "arrow.down.circle")
                                    .font(.caption2)
                                    .foregroundStyle(AppTheme.info)
                            }
                        }
                    }
                    if containers.count > 6 {
                        Text(String(format: localizer.t.dockerMoreContainers, containers.count - 6))
                            .font(.caption2)
                            .foregroundStyle(AppTheme.textMuted)
                    }
                }
                .padding(.leading, 22)
            }

            if !stack.canManage {
                Label(localizer.t.dockerReadOnly, systemImage: "lock.fill")
                    .font(.caption2)
                    .foregroundStyle(AppTheme.textMuted)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(14)
        .glassCard()
        .contentShape(Rectangle())
    }

    /// `ghcr.io/org/app:1.2` becomes `app:1.2`.
    static func shortImage(_ image: String) -> String {
        String(image.split(separator: "/").last ?? Substring(image))
    }
}

struct DockerListRow: View {
    let container: DockerContainerItem
    @Environment(Localizer.self) private var localizer

    var body: some View {
        LabeledContent {
            DockerStateLabel(state: container.state)
        } label: {
            Text(container.name)
            let detail = container.ports.isEmpty ? container.image : container.ports.joined(separator: ", ")
            if let detail, !detail.isEmpty { Text(detail) }
        }
    }
}

struct DockerStateLabel: View {
    let state: DockerState
    @Environment(Localizer.self) private var localizer

    var body: some View {
        Text(state.title(localizer.t)).foregroundStyle(state.color)
    }
}

struct DockerActionButton: View {
    let title: String
    let systemImage: String
    let isRunning: Bool
    let isDisabled: Bool
    var role: ButtonRole?
    let action: () -> Void

    var body: some View {
        Button(role: role, action: action) {
            HStack {
                Label(title, systemImage: systemImage)
                Spacer()
                if isRunning { ProgressView() }
            }
        }
        .disabled(isDisabled)
    }
}

struct DockerExtraSectionView: View {
    let section: DockerExtraSection

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(section.title, systemImage: section.systemImage)
                .font(.headline)
                .padding(.top, 8)
            VStack(spacing: 0) {
                ForEach(section.rows) { row in
                    HStack(spacing: 12) {
                        if let state = row.state {
                            Circle().fill(state.color).frame(width: 8, height: 8)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text(row.title).font(.subheadline.weight(.medium)).lineLimit(2)
                            if let subtitle = row.subtitle {
                                Text(subtitle).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(2)
                            }
                        }
                        Spacer(minLength: 0)
                        if let value = row.value {
                            Text(value).font(.subheadline.weight(.semibold)).foregroundStyle(AppTheme.textSecondary)
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    if row.id != section.rows.last?.id { Divider().padding(.leading, 14) }
                }
            }
            .glassCard()
        }
    }
}

// MARK: - Presentation

extension DockerState {
    var color: Color {
        switch self {
        case .running: AppTheme.running
        case .partial, .restarting, .unhealthy: AppTheme.warning
        case .paused: AppTheme.paused
        case .stopped: AppTheme.danger
        case .unknown: AppTheme.textMuted
        }
    }

    @MainActor func title(_ t: TranslationCatalog) -> String {
        switch self {
        case .running: t.dockerStateRunning
        case .partial: t.dockerStatePartial
        case .stopped: t.dockerStateStopped
        case .paused: t.dockerStatePaused
        case .restarting: t.dockerStateRestarting
        case .unhealthy: t.dockerStateUnhealthy
        case .unknown: t.dockerStateUnknown
        }
    }
}

extension DockerContainerAction {
    static func available(for state: DockerState) -> [DockerContainerAction] {
        state.isRunning || state == .restarting ? [.restart, .stop] : [.start]
    }

    var systemImage: String {
        switch self {
        case .start: "play.fill"
        case .stop: "stop.fill"
        case .restart: "arrow.clockwise"
        }
    }

    @MainActor func title(_ t: TranslationCatalog) -> String {
        switch self {
        case .start: t.dockerStart
        case .stop: t.dockerStop
        case .restart: t.dockerRestart
        }
    }

    @MainActor func confirmation(_ name: String, _ t: TranslationCatalog) -> DockerConfirmation? {
        self == .stop
            ? DockerConfirmation(title: String(format: t.dockerConfirmStop, name), message: t.dockerConfirmStopBody, button: t.dockerStop)
            : nil
    }
}

extension DockerStackAction {
    var systemImage: String {
        switch self {
        case .start: "play.fill"
        case .stop: "stop.fill"
        case .restart: "arrow.clockwise"
        case .update: "arrow.down.circle"
        }
    }

    @MainActor func title(_ t: TranslationCatalog) -> String {
        switch self {
        case .start: t.dockerStart
        case .stop: t.dockerStop
        case .restart: t.dockerRestart
        case .update: t.dockerUpdate
        }
    }

    @MainActor func confirmation(_ name: String, _ t: TranslationCatalog) -> DockerConfirmation? {
        switch self {
        case .stop:
            DockerConfirmation(title: String(format: t.dockerConfirmStop, name), message: t.dockerConfirmStopBody, button: t.dockerStop)
        case .update:
            DockerConfirmation(title: String(format: t.dockerConfirmUpdate, name), message: t.dockerConfirmUpdateBody, button: t.dockerUpdate)
        case .start, .restart:
            nil
        }
    }
}
