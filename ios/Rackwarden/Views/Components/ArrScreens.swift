import SwiftUI

/// Builds the adapter for one instance; nil when the service is not set up.
typealias ArrManagerFactory = @MainActor (ServicesStore, UUID) async -> (any ArrManager)?

private enum ArrTab: Hashable { case library, activity, wanted, upcoming }

private enum ArrSort: Hashable { case name, added, missing }

// MARK: - Dashboard

/// Lidarr, Sonarr and Radarr: a library to browse, what is downloading, what is missing and what is next.
struct ArrDashboard: View {
    let serviceType: ServiceType
    let makeManager: ArrManagerFactory

    @Environment(ServicesStore.self) private var servicesStore
    @Environment(Localizer.self) private var localizer

    @State private var selectedInstanceId: UUID
    @State private var manager: (any ArrManager)?
    @State private var tab = ArrTab.library
    @State private var library: [ArrItem]?
    @State private var state: LoadableState<Void> = .idle
    @State private var filter = ""
    @State private var sort = ArrSort.name
    @State private var showsAdd = false
    @State private var version: String?
    @State private var runner = DockerActionRunner()

    init(serviceType: ServiceType, instanceId: UUID, makeManager: @escaping ArrManagerFactory) {
        self.serviceType = serviceType
        self.makeManager = makeManager
        _selectedInstanceId = State(initialValue: instanceId)
    }

    private var accent: Color { serviceType.colors.primary }
    private var instance: ServiceInstance? { servicesStore.instance(id: selectedInstanceId) }

    var body: some View {
        ServiceDashboardLayout(serviceType: serviceType, instanceId: selectedInstanceId, state: state, onRefresh: refresh) {
            instancePicker
            Picker("", selection: $tab) {
                Text(localizer.t.arrLibrary).tag(ArrTab.library)
                Text(localizer.t.arrActivity).tag(ArrTab.activity)
                Text(localizer.t.arrWanted).tag(ArrTab.wanted)
                Text(localizer.t.arrUpcoming).tag(ArrTab.upcoming)
            }
            .pickerStyle(.segmented)
            runner.messageBanner
            if let manager {
                switch tab {
                case .library: libraryTab(manager)
                case .activity: ArrActivityTab(manager: manager, accent: accent)
                case .wanted: ArrWantedTab(manager: manager, runner: runner)
                case .upcoming: ArrUpcomingTab(manager: manager)
                }
            }
        }
        .navigationTitle(serviceType.displayName)
        .toolbar {
            ToolbarItemGroup(placement: .primaryAction) {
                if let manager {
                    Button { showsAdd = true } label: { Image(systemName: "plus") }
                        .accessibilityLabel(localizer.t.arrAdd)
                    Menu {
                        ForEach(manager.commands) { command in
                            Button {
                                runner.ask(nil, id: command.id, destructive: false) {
                                    try await manager.run(command)
                                    runner.notice = localizer.t.arrCommandStarted
                                }
                            } label: {
                                Label(commandTitle(command), systemImage: command.systemImage)
                            }
                        }
                        if let version { Text(String(format: localizer.t.arrVersion, version)) }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                    .accessibilityLabel(localizer.t.arrCommands)
                }
            }
        }
        .sheet(isPresented: $showsAdd) {
            if let manager {
                ArrAddSheet(manager: manager, instance: instance) { await refresh() }
            }
        }
        .runnerAlerts(runner, localizer.t)
        .task(id: selectedInstanceId) { await refresh() }
    }

    private func commandTitle(_ command: ArrCommand) -> String {
        let arr = localizer.arr
        switch command.id {
        case "searchMissing": return arr.searchMissing
        case "rssSync": return arr.rssSync
        case "refresh": return arr.refreshIndex
        case "rescan": return arr.rescan
        case "downloadedScan": return arr.downloadedScan
        case "healthCheck": return arr.healthCheck
        default: return command.title
        }
    }

    @ViewBuilder
    private var instancePicker: some View {
        let instances = servicesStore.instances(for: serviceType)
        if instances.count > 1 {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(instances) { instance in
                        DockerChip(title: instance.displayLabel, isSelected: instance.id == selectedInstanceId, accent: accent) {
                            library = nil
                            manager = nil
                            selectedInstanceId = instance.id
                            servicesStore.setPreferredInstance(id: instance.id, for: serviceType)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func libraryTab(_ manager: any ArrManager) -> some View {
        let query = filter.trimmingCharacters(in: .whitespaces).lowercased()
        let items = (library ?? [])
            .filter { query.isEmpty || $0.title.lowercased().contains(query) || $0.genres.contains { $0.lowercased().contains(query) } }
            .sorted { lhs, rhs in
                switch sort {
                case .name: return lhs.sortTitle.localizedCaseInsensitiveCompare(rhs.sortTitle) == .orderedAscending
                case .added: return (lhs.added ?? .distantPast) > (rhs.added ?? .distantPast)
                case .missing: return lhs.missing == rhs.missing ? lhs.sortTitle < rhs.sortTitle : lhs.missing > rhs.missing
                }
            }
        HStack(spacing: 10) {
            TextField(localizer.t.arrFilter, text: $filter)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .padding(12)
                .glassCard(cornerRadius: AppTheme.smallRadius)
            Menu {
                Picker("", selection: $sort) {
                    Text(localizer.t.arrSortName).tag(ArrSort.name)
                    Text(localizer.t.arrSortAdded).tag(ArrSort.added)
                    Text(localizer.t.arrSortMissing).tag(ArrSort.missing)
                }
            } label: {
                Image(systemName: "arrow.up.arrow.down")
                    .font(.subheadline.bold())
                    .frame(width: 44, height: 44)
                    .glassCard(cornerRadius: AppTheme.smallRadius)
            }
        }
        if library != nil, items.isEmpty {
            DockerEmptyRow(text: query.isEmpty ? localizer.t.arrEmptyLibrary : localizer.t.dockerNoContainers)
        }
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 104), spacing: 12)], spacing: 16) {
            ForEach(items) { item in
                NavigationLink {
                    ArrItemScreen(manager: manager, item: item, instance: instance, accent: accent) { await refresh() }
                } label: {
                    ArrPosterTile(item: item, app: manager.app, instance: instance, accent: accent)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func refresh() async {
        let id = selectedInstanceId
        guard let built = await makeManager(servicesStore, id) else {
            state = .error(.notConfigured)
            return
        }
        manager = built
        if library == nil { state = .loading }
        do {
            let loaded = try await built.library()
            guard id == selectedInstanceId else { return }
            library = loaded
            state = .loaded(())
            version = await built.version()
        } catch {
            guard !Task.isCancelled, id == selectedInstanceId else { return }
            state = .error(error as? APIError ?? .networkError(error))
        }
    }
}

// MARK: - Library

private struct ArrPosterTile: View {
    let item: ArrItem
    let app: ArrApp
    let instance: ServiceInstance?
    let accent: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            ArrArtwork(url: item.posterURL, instance: instance, ratio: app == .lidarr ? 1 : 1.5, accent: accent)
                .overlay(alignment: .topTrailing) {
                    if !item.monitored {
                        Image(systemName: "bookmark.slash.fill")
                            .font(.caption)
                            .padding(5)
                            .background(.ultraThinMaterial, in: Circle())
                            .padding(5)
                    }
                }
            Text(item.title).font(.caption.weight(.semibold)).lineLimit(2)
            ArrProgressLabel(have: item.have, total: item.total, app: app, isMovie: app == .radarr)
        }
    }
}

/// Artwork with a plain placeholder, in a fixed aspect ratio (1 for album covers, 1.5 for posters).
struct ArrArtwork: View {
    let url: String?
    let instance: ServiceInstance?
    let ratio: CGFloat
    let accent: Color
    var width: CGFloat? = nil

    var body: some View {
        GeometryReader { geometry in
            let size = CGSize(width: geometry.size.width, height: geometry.size.width * ratio)
            ServiceArtworkView(
                url: url.flatMap(URL.init(string:)),
                headers: serviceArtworkHeaders(for: url, instance: instance),
                instance: instance,
                width: size.width,
                height: size.height
            ) {
                ZStack {
                    accent.opacity(0.15)
                    Image(systemName: ratio == 1 ? "music.note" : "film")
                        .font(.title2)
                        .foregroundStyle(accent.opacity(0.6))
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .aspectRatio(1 / ratio, contentMode: .fit)
        .frame(width: width)
    }
}

private struct ArrProgressLabel: View {
    let have: Int
    let total: Int
    let app: ArrApp
    var isMovie = false

    @Environment(Localizer.self) private var localizer

    var body: some View {
        let complete = total > 0 && have >= total
        Text(isMovie
             ? (complete ? localizer.t.arrDownloaded : localizer.t.arrMissing)
             : "\(have)/\(total)")
            .font(.caption2.weight(.semibold))
            .foregroundStyle(complete ? AppTheme.running : (have == 0 ? AppTheme.textMuted : AppTheme.warning))
    }
}

// MARK: - Artist, series or movie

struct ArrItemScreen: View {
    let manager: any ArrManager
    @State var item: ArrItem
    let instance: ServiceInstance?
    let accent: Color
    let onChange: () async -> Void

    @Environment(Localizer.self) private var localizer
    @State private var sections: [ArrSection]?
    @State private var showsOverview = false
    @State private var runner = DockerActionRunner()

    var body: some View {
        List {
            Section {
                HStack(alignment: .top, spacing: 14) {
                    ArrArtwork(url: item.posterURL, instance: instance, ratio: manager.app == .lidarr ? 1 : 1.5, accent: accent, width: 96)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(item.title).font(.headline)
                        let line = [item.year.map(String.init), item.detail, item.statusText?.capitalized].compactMap { $0 }
                        if !line.isEmpty { Text(line.joined(separator: " · ")).font(.caption).foregroundStyle(AppTheme.textSecondary) }
                        if !item.genres.isEmpty {
                            Text(item.genres.prefix(3).joined(separator: ", ")).font(.caption).foregroundStyle(AppTheme.textMuted)
                        }
                        ArrProgressLabel(have: item.have, total: item.total, app: manager.app, isMovie: manager.app == .radarr)
                        if let quality = item.quality { Text(quality).font(.caption).foregroundStyle(AppTheme.textSecondary) }
                        if item.sizeOnDisk > 0 {
                            Text(ByteCountFormatter.string(fromByteCount: item.sizeOnDisk, countStyle: .file))
                                .font(.caption).foregroundStyle(AppTheme.textMuted)
                        }
                    }
                }
                if let overview = item.overview {
                    Text(overview)
                        .font(.subheadline)
                        .foregroundStyle(AppTheme.textSecondary)
                        .lineLimit(showsOverview ? nil : 3)
                        .onTapGesture { withAnimation { showsOverview.toggle() } }
                }
            }
            runner.messageSection
            Section {
                Toggle(localizer.t.arrMonitored, isOn: Binding(get: { item.monitored }, set: { value in
                    runner.ask(nil, id: "monitor", destructive: false) {
                        try await manager.setMonitored(.item(item), value)
                        item.monitored = value
                        await onChange()
                    }
                }))
                .disabled(runner.running != nil)
                DockerActionButton(
                    title: manager.app == .radarr ? localizer.t.arrSearch : localizer.t.arrSearchMissing,
                    systemImage: "magnifyingglass", isRunning: runner.running == "search", isDisabled: runner.running != nil
                ) {
                    runner.ask(nil, id: "search", destructive: false) {
                        try await manager.search(.item(item))
                        runner.notice = localizer.t.arrSearchStarted
                    }
                }
                if manager.canPickRelease(.item(item)) {
                    NavigationLink {
                        ArrReleaseScreen(manager: manager, target: .item(item), title: item.title)
                    } label: { Label(localizer.t.arrPickRelease, systemImage: "list.bullet.rectangle") }
                }
            }
            if let sections {
                ForEach(sections) { section in
                    Section(section.title) {
                        ForEach(section.children) { child in
                            NavigationLink {
                                ArrChildScreen(manager: manager, child: child, instance: instance, accent: accent) {
                                    await reload()
                                    await onChange()
                                }
                            } label: {
                                ArrChildRow(child: child, app: manager.app, instance: instance, accent: accent)
                            }
                            .contextMenu { childMenu(child) }
                            .swipeActions(edge: .trailing) { childMenu(child) }
                        }
                    }
                }
            } else if manager.app != .radarr {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .navigationTitle(item.title)
        .navigationBarTitleDisplayMode(.inline)
        .runnerAlerts(runner, localizer.t)
        .refreshable { await reload() }
        .task { await reload() }
    }

    @ViewBuilder
    private func childMenu(_ child: ArrChild) -> some View {
        Button {
            runner.ask(nil, id: "search-\(child.id)", destructive: false) {
                try await manager.search(.child(child))
                runner.notice = localizer.t.arrSearchStarted
            }
        } label: { Label(localizer.t.arrSearch, systemImage: "magnifyingglass") }
        Button {
            runner.ask(nil, id: "monitor-\(child.id)", destructive: false) {
                try await manager.setMonitored(.child(child), !child.monitored)
                await reload()
            }
        } label: {
            Label(child.monitored ? localizer.t.arrUnmonitor : localizer.t.arrMonitor,
                  systemImage: child.monitored ? "bookmark.slash" : "bookmark")
        }
    }

    private func reload() async {
        do {
            sections = try await manager.sections(of: item)
            if let fresh = try? await manager.item(item.id) { item = fresh }
        } catch {
            guard !Task.isCancelled else { return }
            if sections == nil { sections = [] }
            runner.show(error)
        }
    }
}

private struct ArrChildRow: View {
    let child: ArrChild
    let app: ArrApp
    let instance: ServiceInstance?
    let accent: Color

    var body: some View {
        HStack(spacing: 12) {
            if app == .lidarr {
                ArrArtwork(url: child.posterURL, instance: instance, ratio: 1, accent: accent, width: 48)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(child.title).lineLimit(2)
                if let subtitle = child.subtitle { Text(subtitle).font(.caption).foregroundStyle(AppTheme.textMuted) }
            }
            Spacer()
            ArrProgressLabel(have: child.have, total: child.total, app: app)
            Image(systemName: child.monitored ? "bookmark.fill" : "bookmark.slash")
                .font(.caption)
                .foregroundStyle(child.monitored ? accent : AppTheme.textMuted)
        }
    }
}

// MARK: - Album or season

struct ArrChildScreen: View {
    let manager: any ArrManager
    @State var child: ArrChild
    let instance: ServiceInstance?
    let accent: Color
    let onChange: () async -> Void

    @Environment(Localizer.self) private var localizer
    @State private var leaves: [ArrLeaf]?
    @State private var runner = DockerActionRunner()

    var body: some View {
        List {
            Section {
                HStack(spacing: 14) {
                    if manager.app == .lidarr {
                        ArrArtwork(url: child.posterURL, instance: instance, ratio: 1, accent: accent, width: 88)
                    }
                    VStack(alignment: .leading, spacing: 4) {
                        Text(child.title).font(.headline)
                        if let subtitle = child.subtitle { Text(subtitle).font(.caption).foregroundStyle(AppTheme.textSecondary) }
                        ArrProgressLabel(have: child.have, total: child.total, app: manager.app)
                    }
                }
            }
            runner.messageSection
            Section {
                Toggle(localizer.t.arrMonitored, isOn: Binding(get: { child.monitored }, set: { value in
                    runner.ask(nil, id: "monitor", destructive: false) {
                        try await manager.setMonitored(.child(child), value)
                        child.monitored = value
                        await onChange()
                    }
                }))
                .disabled(runner.running != nil)
                DockerActionButton(
                    title: localizer.t.arrSearch, systemImage: "magnifyingglass",
                    isRunning: runner.running == "search", isDisabled: runner.running != nil
                ) {
                    runner.ask(nil, id: "search", destructive: false) {
                        try await manager.search(.child(child))
                        runner.notice = localizer.t.arrSearchStarted
                    }
                }
                if manager.canPickRelease(.child(child)) {
                    NavigationLink {
                        ArrReleaseScreen(manager: manager, target: .child(child), title: child.title)
                    } label: { Label(localizer.t.arrPickRelease, systemImage: "list.bullet.rectangle") }
                }
            }
            Section {
                if let leaves {
                    if leaves.isEmpty { Text(localizer.t.noData).foregroundStyle(AppTheme.textMuted) }
                    ForEach(leaves) { leaf in leafRow(leaf) }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
        }
        .navigationTitle(child.title)
        .navigationBarTitleDisplayMode(.inline)
        .runnerAlerts(runner, localizer.t)
        .refreshable { await reload() }
        .task { await reload() }
    }

    @ViewBuilder
    private func leafRow(_ leaf: ArrLeaf) -> some View {
        let row = HStack(spacing: 10) {
            if let number = leaf.number {
                Text(number).font(.caption.monospacedDigit()).foregroundStyle(AppTheme.textMuted).frame(minWidth: 22, alignment: .trailing)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(leaf.title).lineLimit(2)
                if let date = leaf.date {
                    Text(date.formatted(date: .abbreviated, time: .omitted)).font(.caption).foregroundStyle(AppTheme.textMuted)
                }
            }
            Spacer()
            if let monitored = leaf.monitored, leaf.isActionable {
                Image(systemName: monitored ? "bookmark.fill" : "bookmark.slash")
                    .font(.caption).foregroundStyle(monitored ? accent : AppTheme.textMuted)
            }
            Image(systemName: leaf.hasFile ? "checkmark.circle.fill" : "circle.dashed")
                .foregroundStyle(leaf.hasFile ? AppTheme.running : AppTheme.textMuted)
                .accessibilityLabel(leaf.hasFile ? localizer.t.arrDownloaded : localizer.t.arrMissing)
        }
        if leaf.isActionable {
            NavigationLink {
                ArrReleaseScreen(manager: manager, target: .leaf(leaf, in: child), title: leaf.title)
            } label: { row }
                .swipeActions(edge: .trailing) {
                    Button {
                        runner.ask(nil, id: "search-\(leaf.id)", destructive: false) {
                            try await manager.search(.leaf(leaf, in: child))
                            runner.notice = localizer.t.arrSearchStarted
                        }
                    } label: { Label(localizer.t.arrSearch, systemImage: "magnifyingglass") }
                    Button {
                        runner.ask(nil, id: "monitor-\(leaf.id)", destructive: false) {
                            try await manager.setMonitored(.leaf(leaf, in: child), !(leaf.monitored ?? false))
                            await reload()
                        }
                    } label: {
                        Label(leaf.monitored == true ? localizer.t.arrUnmonitor : localizer.t.arrMonitor,
                              systemImage: leaf.monitored == true ? "bookmark.slash" : "bookmark")
                    }
                    .tint(accent)
                }
        } else {
            row
        }
    }

    private func reload() async {
        do {
            leaves = try await manager.leaves(of: child)
        } catch {
            guard !Task.isCancelled else { return }
            if leaves == nil { leaves = [] }
            runner.show(error)
        }
    }
}

// MARK: - Pick a release

struct ArrReleaseScreen: View {
    let manager: any ArrManager
    let target: ArrTarget
    let title: String

    @Environment(Localizer.self) private var localizer
    @State private var releases: [ArrRelease]?
    @State private var grabbed: Set<String> = []
    @State private var runner = DockerActionRunner()

    var body: some View {
        List {
            runner.messageSection
            if let releases {
                if releases.isEmpty { Text(localizer.t.arrNoReleases).foregroundStyle(AppTheme.textMuted) }
                ForEach(releases) { release in
                    Button { grab(release) } label: { row(release) }
                        .buttonStyle(.plain)
                        .disabled(runner.running != nil || grabbed.contains(release.id))
                }
            } else {
                VStack(spacing: 8) {
                    ProgressView()
                    Text(localizer.t.arrAskingIndexers).font(.caption).foregroundStyle(AppTheme.textMuted)
                }
                .frame(maxWidth: .infinity)
            }
        }
        .navigationTitle(localizer.t.arrPickRelease)
        .navigationBarTitleDisplayMode(.inline)
        .runnerAlerts(runner, localizer.t)
        .refreshable { await load() }
        .task { await load() }
    }

    private func row(_ release: ArrRelease) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .top) {
                Text(release.title).font(.subheadline).lineLimit(3)
                Spacer()
                if runner.running == release.id { ProgressView() }
                if grabbed.contains(release.id) { Image(systemName: "checkmark.circle.fill").foregroundStyle(AppTheme.running) }
            }
            let facts = [
                release.quality,
                release.size > 0 ? ByteCountFormatter.string(fromByteCount: release.size, countStyle: .file) : nil,
                release.ageHours.map(Self.age),
                release.indexer,
                release.isTorrent ? release.seeders.map { "▲\($0) ▼\(release.leechers ?? 0)" } : "Usenet"
            ].compactMap { $0 }
            Text(facts.joined(separator: " · ")).font(.caption).foregroundStyle(AppTheme.textSecondary)
            ForEach(release.rejections, id: \.self) { reason in
                Label(reason, systemImage: "exclamationmark.triangle").font(.caption2).foregroundStyle(AppTheme.danger)
            }
        }
        .opacity(release.isApproved ? 1 : 0.6)
        .contentShape(Rectangle())
    }

    private static func age(_ hours: Double) -> String {
        hours < 48 ? "\(Int(hours)) h" : "\(Int(hours / 24)) d"
    }

    private func grab(_ release: ArrRelease) {
        let confirmation = DockerConfirmation(
            title: release.isApproved ? localizer.t.arrGrabQuestion : localizer.t.arrGrabRejected,
            message: release.title,
            button: localizer.t.arrGrab
        )
        runner.ask(confirmation, id: release.id, destructive: !release.isApproved) {
            try await manager.grab(release)
            grabbed.insert(release.id)
            runner.notice = localizer.t.arrGrabbed
        }
    }

    private func load() async {
        do {
            releases = try await manager.releases(for: target)
        } catch {
            guard !Task.isCancelled else { return }
            if releases == nil { releases = [] }
            runner.show(error)
        }
    }
}

// MARK: - Activity, wanted, upcoming

private struct ArrActivityTab: View {
    let manager: any ArrManager
    let accent: Color

    @Environment(Localizer.self) private var localizer
    @State private var queue: [ArrQueueEntry]?
    @State private var history: [ArrHistoryEntry]?
    @State private var error: String?

    var body: some View {
        DockerSectionTitle(title: localizer.t.arrQueue, count: queue?.count ?? 0)
        if let error { Text(error).foregroundStyle(AppTheme.danger).frame(maxWidth: .infinity, alignment: .leading) }
        if queue?.isEmpty == true { DockerEmptyRow(text: localizer.t.arrEmptyQueue) }
        ForEach(queue ?? []) { entry in
            VStack(alignment: .leading, spacing: 6) {
                Text(entry.title).font(.subheadline.weight(.semibold)).lineLimit(2)
                if let subtitle = entry.subtitle { Text(subtitle).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(2) }
                ProgressView(value: entry.progress).tint(entry.isWarning ? AppTheme.warning : accent)
                HStack {
                    Text(entry.status.capitalized).font(.caption).foregroundStyle(entry.isWarning ? AppTheme.warning : AppTheme.textSecondary)
                    Spacer()
                    if let left = entry.timeLeft { Text(left).font(.caption.monospacedDigit()).foregroundStyle(AppTheme.textMuted) }
                }
                if let message = entry.message { Text(message).font(.caption2).foregroundStyle(AppTheme.warning) }
            }
            .padding(14)
            .glassCard()
        }
        DockerSectionTitle(title: localizer.t.arrHistory, count: history?.count ?? 0)
        ForEach(history ?? []) { entry in
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: Self.icon(entry.event))
                    .foregroundStyle(entry.isFailure ? AppTheme.danger : accent)
                    .frame(width: 22)
                VStack(alignment: .leading, spacing: 2) {
                    Text(entry.title).font(.subheadline).lineLimit(2)
                    if let subtitle = entry.subtitle { Text(subtitle).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(1) }
                }
                Spacer(minLength: 0)
                if let date = entry.date {
                    Text(date.formatted(.relative(presentation: .numeric))).font(.caption2).foregroundStyle(AppTheme.textMuted)
                }
            }
            .padding(12)
            .glassCard()
        }
        Color.clear.frame(height: 1).task { await load() }
    }

    private static func icon(_ event: String) -> String {
        let value = event.lowercased()
        if value.contains("fail") { return "exclamationmark.triangle.fill" }
        if value.contains("grab") { return "arrow.down.circle" }
        if value.contains("import") || value.contains("download") { return "tray.and.arrow.down.fill" }
        if value.contains("delete") { return "trash" }
        return "clock"
    }

    private func load() async {
        do {
            async let loadedQueue = manager.queue()
            async let loadedHistory = manager.history()
            queue = try await loadedQueue
            history = try await loadedHistory
            error = nil
        } catch {
            guard !Task.isCancelled else { return }
            self.error = error.localizedDescription
        }
    }
}

private struct ArrWantedTab: View {
    let manager: any ArrManager
    let runner: DockerActionRunner

    @Environment(Localizer.self) private var localizer
    @State private var cutoff = false
    @State private var entries: [ArrEntry]?
    @State private var error: String?

    var body: some View {
        Picker("", selection: $cutoff) {
            Text(localizer.t.arrMissing).tag(false)
            Text(localizer.t.arrCutoff).tag(true)
        }
        .pickerStyle(.segmented)
        if let entries, !entries.isEmpty {
            Button {
                runner.ask(nil, id: "searchAll", destructive: false) {
                    try await manager.search(entries)
                    runner.notice = localizer.t.arrSearchStarted
                }
            } label: {
                Label(String(format: localizer.t.arrSearchAll, entries.count), systemImage: "magnifyingglass")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.bordered)
            .disabled(runner.running != nil)
        }
        if let error { Text(error).foregroundStyle(AppTheme.danger).frame(maxWidth: .infinity, alignment: .leading) }
        if entries?.isEmpty == true { DockerEmptyRow(text: localizer.t.arrNothingWanted) }
        ForEach(entries ?? []) { entry in
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(entry.title).font(.subheadline.weight(.semibold)).lineLimit(2)
                    let line = [entry.subtitle, entry.date?.formatted(date: .abbreviated, time: .omitted)].compactMap { $0 }
                    if !line.isEmpty { Text(line.joined(separator: " · ")).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(2) }
                }
                Spacer(minLength: 0)
                Button {
                    runner.ask(nil, id: "search-\(entry.id)", destructive: false) {
                        try await manager.search([entry])
                        runner.notice = localizer.t.arrSearchStarted
                    }
                } label: { Image(systemName: "magnifyingglass") }
                .buttonStyle(.bordered)
                .disabled(runner.running != nil)
                .accessibilityLabel(localizer.t.arrSearch)
            }
            .padding(12)
            .glassCard()
        }
        Color.clear.frame(height: 1).task(id: cutoff) { await load() }
    }

    private func load() async {
        entries = nil
        do {
            entries = try await manager.wanted(cutoff: cutoff)
            error = nil
        } catch {
            guard !Task.isCancelled else { return }
            entries = []
            self.error = error.localizedDescription
        }
    }
}

private struct ArrUpcomingTab: View {
    let manager: any ArrManager

    @Environment(Localizer.self) private var localizer
    @State private var entries: [ArrEntry]?
    @State private var error: String?

    var body: some View {
        if let error { Text(error).foregroundStyle(AppTheme.danger).frame(maxWidth: .infinity, alignment: .leading) }
        if entries?.isEmpty == true { DockerEmptyRow(text: localizer.t.arrNothingUpcoming) }
        let days = Dictionary(grouping: entries ?? []) { entry in
            entry.date.map { Calendar.current.startOfDay(for: $0) } ?? .distantFuture
        }
        ForEach(days.keys.sorted(), id: \.self) { day in
            Text(day == .distantFuture ? "–" : day.formatted(date: .complete, time: .omitted))
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 8)
            ForEach(days[day] ?? []) { entry in
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(entry.title).font(.subheadline.weight(.semibold)).lineLimit(2)
                        if let subtitle = entry.subtitle { Text(subtitle).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(2) }
                    }
                    Spacer(minLength: 0)
                    if entry.hasFile { Image(systemName: "checkmark.circle.fill").foregroundStyle(AppTheme.running) }
                }
                .padding(12)
                .glassCard()
            }
        }
        Color.clear.frame(height: 1).task { await load() }
    }

    private func load() async {
        do {
            entries = try await manager.upcoming()
            error = nil
        } catch {
            guard !Task.isCancelled else { return }
            entries = []
            self.error = error.localizedDescription
        }
    }
}

// MARK: - Adding

private struct ArrAddSheet: View {
    let manager: any ArrManager
    let instance: ServiceInstance?
    let onAdded: () async -> Void

    @Environment(Localizer.self) private var localizer
    @Environment(\.dismiss) private var dismiss
    @State private var term = ""
    @State private var results: [ArrLookup]?
    @State private var isSearching = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            List {
                if let error { Text(error).foregroundStyle(AppTheme.danger) }
                if isSearching { ProgressView().frame(maxWidth: .infinity) }
                if results?.isEmpty == true { Text(localizer.t.noData).foregroundStyle(AppTheme.textMuted) }
                ForEach(results ?? []) { result in
                    NavigationLink {
                        ArrAddForm(manager: manager, lookup: result, instance: instance) {
                            await onAdded()
                            dismiss()
                        }
                    } label: {
                        HStack(spacing: 12) {
                            ArrArtwork(
                                url: result.posterURL, instance: instance, ratio: manager.app == .lidarr ? 1 : 1.5,
                                accent: AppTheme.accent, width: 48
                            )
                            VStack(alignment: .leading, spacing: 2) {
                                Text(result.title).font(.subheadline.weight(.semibold)).lineLimit(2)
                                let line = [result.year.map(String.init), result.subtitle].compactMap { $0 }.filter { !$0.isEmpty }
                                if !line.isEmpty { Text(line.joined(separator: " · ")).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(2) }
                                if result.isAlbum {
                                    Text(localizer.t.arrJustThisRelease).font(.caption2).foregroundStyle(AppTheme.info)
                                }
                            }
                            Spacer(minLength: 0)
                            if result.existingId != nil, !result.isAlbum {
                                Text(localizer.t.arrInLibrary).font(.caption2.weight(.semibold)).foregroundStyle(AppTheme.running)
                            }
                        }
                    }
                    .disabled(result.existingId != nil && !result.isAlbum)
                }
            }
            .searchable(text: $term, placement: .navigationBarDrawer(displayMode: .always), prompt: localizer.t.arrSearchToAdd)
            .onSubmit(of: .search) { Task { await search() } }
            .navigationTitle(localizer.t.arrAdd)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(localizer.t.close) { dismiss() } }
            }
        }
    }

    private func search() async {
        let query = term.trimmingCharacters(in: .whitespaces)
        guard !query.isEmpty else { return }
        isSearching = true
        defer { isSearching = false }
        do {
            results = try await manager.lookup(query)
            error = nil
        } catch {
            self.error = error.localizedDescription
        }
    }
}

private struct ArrAddForm: View {
    let manager: any ArrManager
    let lookup: ArrLookup
    let instance: ServiceInstance?
    let onAdded: () async -> Void

    @Environment(Localizer.self) private var localizer
    @State private var configuration: ArrRequestConfiguration?
    @State private var monitor = ""
    @State private var searchNow = false
    @State private var quality: ArrRequestOption?
    @State private var root: ArrRequestOption?
    @State private var language: ArrRequestOption?
    @State private var metadata: ArrRequestOption?
    @State private var runner = DockerActionRunner()

    var body: some View {
        List {
            Section {
                HStack(alignment: .top, spacing: 12) {
                    ArrArtwork(url: lookup.posterURL, instance: instance, ratio: manager.app == .lidarr ? 1 : 1.5, accent: AppTheme.accent, width: 72)
                    VStack(alignment: .leading, spacing: 4) {
                        Text(lookup.title).font(.headline)
                        if let subtitle = lookup.subtitle, !subtitle.isEmpty { Text(subtitle).font(.caption).foregroundStyle(AppTheme.textSecondary) }
                        if let overview = lookup.overview { Text(overview).font(.caption).foregroundStyle(AppTheme.textMuted).lineLimit(5) }
                    }
                }
                if lookup.isAlbum { Text(localizer.t.arrJustThisReleaseHint).font(.caption).foregroundStyle(AppTheme.textSecondary) }
            }
            runner.messageSection
            let options = manager.monitorOptions(for: lookup)
            if !options.isEmpty {
                Picker(localizer.t.arrMonitor, selection: $monitor) {
                    ForEach(options) { Text($0.title).tag($0.id) }
                }
            }
            Toggle(localizer.t.arrStartSearch, isOn: $searchNow)
            if let configuration {
                picker(localizer.arr.requestQualityProfile, configuration.qualityProfiles, $quality)
                picker(localizer.arr.requestRootFolder, configuration.rootFolders, $root)
                picker(localizer.arr.requestLanguageProfile, configuration.languageProfiles, $language)
                picker(localizer.arr.requestMetadataProfile, configuration.metadataProfiles, $metadata)
            } else if !runner.hasMessage {
                ProgressView().frame(maxWidth: .infinity)
            }
            Section {
                DockerActionButton(
                    title: localizer.t.arrAdd, systemImage: "plus.circle.fill",
                    isRunning: runner.running == "add", isDisabled: runner.running != nil || configuration == nil
                ) {
                    runner.ask(nil, id: "add", destructive: false) {
                        let selection = ArrRequestSelection(
                            qualityProfile: quality, rootFolder: root, languageProfile: language, metadataProfile: metadata
                        )
                        _ = try await manager.add(lookup, monitor: monitor, search: searchNow, selection: selection)
                        HapticManager.success()
                        await onAdded()
                    }
                }
            }
        }
        .navigationTitle(lookup.title)
        .navigationBarTitleDisplayMode(.inline)
        .runnerAlerts(runner, localizer.t)
        .task {
            // Nothing is monitored or searched unless asked for, so adding can't start big downloads by
            // accident. A single album is the exception: getting it is the point of adding it.
            monitor = "none"
            searchNow = lookup.isAlbum
            do {
                let loaded = try await manager.addConfiguration(for: lookup)
                configuration = loaded
                quality = loaded.qualityProfiles.first
                root = loaded.rootFolders.first
                language = loaded.languageProfiles.first
                metadata = loaded.metadataProfiles.first
            } catch {
                runner.show(error)
            }
        }
    }

    @ViewBuilder
    private func picker(_ title: String, _ options: [ArrRequestOption], _ selection: Binding<ArrRequestOption?>) -> some View {
        if options.count > 1 {
            Picker(title, selection: selection) {
                ForEach(options) { Text($0.label).tag(Optional($0)) }
            }
        }
    }
}
