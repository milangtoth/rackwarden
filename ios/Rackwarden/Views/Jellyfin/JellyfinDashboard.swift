import SwiftUI

/// Jellyfin: what is playing, the libraries, what was added and the scheduled tasks.
struct JellyfinDashboard: View {
    let instanceId: UUID

    @Environment(ServicesStore.self) private var servicesStore
    @Environment(Localizer.self) private var localizer

    @State private var selectedInstanceId: UUID
    @State private var overview: JellyfinOverview?
    @State private var state: LoadableState<Void> = .idle
    @State private var imageHeaders: [String: String] = [:]
    @State private var imageURLs: [String: URL] = [:]
    @State private var busy: String?
    @State private var notice: String?

    private let accent = ServiceType.jellyfin.colors.primary

    init(instanceId: UUID) {
        self.instanceId = instanceId
        _selectedInstanceId = State(initialValue: instanceId)
    }

    private var isTaskRunning: Bool { overview?.tasks.contains(where: \.isRunning) == true }

    var body: some View {
        ServiceDashboardLayout(serviceType: .jellyfin, instanceId: selectedInstanceId, state: state, onRefresh: fetch) {
            ServiceInstancePickerSection(type: .jellyfin, selectedId: $selectedInstanceId, accent: accent) { overview = nil }
            if let overview {
                counts(overview.counts)
                nowPlaying(overview.sessions)
                libraries(overview.libraries)
                if !overview.recent.isEmpty { recent(overview.recent) }
                tasks(overview.tasks)
            }
        }
        .navigationTitle(overview?.serverName ?? ServiceType.jellyfin.displayName)
        .alert(notice ?? "", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
            Button(localizer.t.done) {}
        }
        .task(id: selectedInstanceId) { await fetch() }
        // Follows a running task until it is done.
        .task(id: isTaskRunning) {
            while isTaskRunning, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(4))
                await fetch()
            }
        }
    }

    private func counts(_ counts: JellyfinCounts) -> some View {
        LazyVGrid(columns: twoColumnGrid, spacing: AppTheme.gridSpacing) {
            GlassStatCard(title: localizer.t.jellyfinMovies, value: Formatters.formatNumber(counts.movies), icon: "film.fill", iconColor: accent)
            GlassStatCard(title: localizer.t.jellyfinSeries, value: Formatters.formatNumber(counts.series), icon: "tv.fill", iconColor: accent,
                          subtitle: String(format: localizer.t.jellyfinEpisodes, Formatters.formatNumber(counts.episodes)))
            if counts.albums > 0 || counts.songs > 0 {
                GlassStatCard(title: localizer.t.jellyfinAlbums, value: Formatters.formatNumber(counts.albums), icon: "music.note", iconColor: accent,
                              subtitle: String(format: localizer.t.jellyfinSongs, Formatters.formatNumber(counts.songs)))
            }
            if counts.books > 0 {
                GlassStatCard(title: localizer.t.jellyfinBooks, value: Formatters.formatNumber(counts.books), icon: "book.fill", iconColor: accent)
            }
        }
    }

    private func nowPlaying(_ sessions: [JellyfinSession]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            DockerSectionTitle(title: localizer.t.jellyfinNowPlaying, count: sessions.count)
            if sessions.isEmpty { DockerEmptyRow(text: localizer.t.jellyfinNothingPlaying) }
            ForEach(sessions) { session in
                HStack(spacing: 12) {
                    poster(session.itemId, width: 44, height: 66)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(session.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                        if let subtitle = session.subtitle {
                            Text(subtitle).font(.caption).foregroundStyle(AppTheme.textSecondary).lineLimit(1)
                        }
                        Text("\(session.user) · \(session.device)").font(.caption2).foregroundStyle(AppTheme.textMuted).lineLimit(1)
                        if let progress = session.progress {
                            ProgressView(value: progress).tint(session.isPaused ? AppTheme.textMuted : accent)
                        }
                        HStack(spacing: 6) {
                            if session.isPaused { tag(localizer.t.jellyfinPaused, AppTheme.textMuted) }
                            if session.isTranscoding { tag(localizer.t.jellyfinTranscoding, AppTheme.warning) }
                        }
                    }
                }
                .padding(12)
                .glassCard()
            }
        }
    }

    private func libraries(_ libraries: [JellyfinLibrary]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                DockerSectionTitle(title: localizer.t.jellyfinLibraries, count: libraries.count)
                Button(localizer.t.jellyfinScanAll, systemImage: "arrow.clockwise") {
                    run("scan", started: localizer.t.jellyfinScanStarted) { try await $0.scanLibraries() }
                }
                .font(.caption.weight(.semibold))
                .disabled(busy != nil)
            }
            ForEach(libraries) { library in
                HStack {
                    Image(systemName: symbol(for: library.kind)).foregroundStyle(accent).frame(width: 24)
                    Text(library.name).font(.subheadline)
                    Spacer()
                }
                .padding(12)
                .glassCard()
            }
        }
    }

    private func recent(_ items: [JellyfinItem]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(localizer.t.jellyfinRecentlyAdded).font(.headline)
            ScrollView(.horizontal, showsIndicators: false) {
                LazyHStack(alignment: .top, spacing: 12) {
                    ForEach(items) { item in
                        VStack(alignment: .leading, spacing: 4) {
                            poster(item.id, width: 96, height: 144)
                            Text(item.title).font(.caption.weight(.semibold)).lineLimit(2)
                            if let subtitle = item.subtitle {
                                Text(subtitle).font(.caption2).foregroundStyle(AppTheme.textSecondary).lineLimit(1)
                            }
                        }
                        .frame(width: 96, alignment: .leading)
                    }
                }
            }
        }
    }

    private func tasks(_ tasks: [JellyfinTask]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            DockerSectionTitle(title: localizer.t.jellyfinTasks, count: tasks.count)
            ForEach(tasks) { task in
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(task.name).font(.subheadline.weight(.semibold))
                        if task.isRunning {
                            ProgressView(value: task.progress ?? 0).tint(accent)
                        } else if let lastRun = task.lastRun {
                            Text(String(format: localizer.t.jellyfinLastRun, lastRun.formatted(.relative(presentation: .named))))
                                .font(.caption)
                                .foregroundStyle(task.lastFailed ? AppTheme.danger : AppTheme.textSecondary)
                        }
                    }
                    Spacer()
                    if task.isRunning {
                        Text(localizer.t.jellyfinRunning).font(.caption.weight(.semibold)).foregroundStyle(accent)
                    } else {
                        Button {
                            run(task.id, started: localizer.t.jellyfinTaskStarted) { try await $0.runTask(task.id) }
                        } label: {
                            if busy == task.id { ProgressView() } else { Image(systemName: "play.fill") }
                        }
                        .buttonStyle(.bordered)
                        .tint(accent)
                        .disabled(busy != nil)
                        .accessibilityLabel(localizer.t.jellyfinRun)
                    }
                }
                .padding(12)
                .glassCard()
            }
        }
    }

    private func tag(_ text: String, _ color: Color) -> some View {
        Text(text).font(.caption2.weight(.semibold)).foregroundStyle(color)
            .padding(.horizontal, 6).padding(.vertical, 2)
            .background(color.opacity(0.12), in: Capsule())
    }

    @ViewBuilder
    private func poster(_ itemId: String?, width: CGFloat, height: CGFloat) -> some View {
        ServiceArtworkView(
            url: itemId.flatMap { imageURLs[$0] },
            headers: imageHeaders,
            instance: servicesStore.instance(id: selectedInstanceId),
            width: width,
            height: height
        ) {
            ZStack {
                accent.opacity(0.15)
                Image(systemName: "film").foregroundStyle(accent)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 8))
    }

    private func symbol(for kind: String?) -> String {
        switch kind {
        case "movies": return "film.fill"
        case "tvshows": return "tv.fill"
        case "music": return "music.note"
        case "books": return "book.fill"
        case "homevideos", "photos": return "photo.fill"
        default: return "folder.fill"
        }
    }

    private func run(_ id: String, started: String, _ work: @escaping (JellyfinAPIClient) async throws -> Void) {
        guard busy == nil else { return }
        busy = id
        Task {
            defer { busy = nil }
            guard let client = await servicesStore.jellyfinClient(instanceId: selectedInstanceId) else { return }
            do {
                try await work(client)
                HapticManager.success()
                notice = started
                await fetch()
            } catch {
                notice = (error as? APIError)?.errorDescription ?? error.localizedDescription
            }
        }
    }

    private func fetch() async {
        let id = selectedInstanceId
        guard let client = await servicesStore.jellyfinClient(instanceId: id) else {
            state = .error(.notConfigured)
            return
        }
        if overview == nil { state = .loading }
        do {
            let loaded = try await client.overview()
            var urls: [String: URL] = [:]
            for itemId in loaded.sessions.compactMap(\.itemId) + loaded.recent.map(\.id) {
                urls[itemId] = await client.imageURL(for: itemId)
            }
            let headers = await client.imageHeaders()
            guard id == selectedInstanceId else { return }
            imageURLs = urls
            imageHeaders = headers
            overview = loaded
            state = .loaded(())
        } catch {
            guard !Task.isCancelled, id == selectedInstanceId else { return }
            state = .error(error as? APIError ?? .networkError(error))
        }
    }
}
