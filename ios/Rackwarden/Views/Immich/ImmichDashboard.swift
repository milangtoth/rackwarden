import SwiftUI

/// Immich: version and updates, how much is stored, and the background jobs.
struct ImmichDashboard: View {
    let instanceId: UUID

    @Environment(ServicesStore.self) private var servicesStore
    @Environment(Localizer.self) private var localizer

    @State private var selectedInstanceId: UUID
    @State private var overview: ImmichOverview?
    @State private var state: LoadableState<Void> = .idle
    @State private var busy: String?
    @State private var notice: String?
    @State private var confirmAll: ImmichJob?

    private let accent = ServiceType.immich.colors.primary

    init(instanceId: UUID) {
        self.instanceId = instanceId
        _selectedInstanceId = State(initialValue: instanceId)
    }

    private var isBusy: Bool { overview?.jobs.contains { $0.active > 0 } == true }

    var body: some View {
        ServiceDashboardLayout(serviceType: .immich, instanceId: selectedInstanceId, state: state, onRefresh: fetch) {
            ServiceInstancePickerSection(type: .immich, selectedId: $selectedInstanceId, accent: accent) { overview = nil }
            if let overview {
                header(overview)
                if let statistics = overview.statistics {
                    library(statistics, storage: overview.storage)
                } else {
                    if let storage = overview.storage { disk(storage) }
                    DockerEmptyRow(text: localizer.t.immichNeedsAdmin)
                }
                jobs(overview.jobs)
            }
        }
        .navigationTitle(ServiceType.immich.displayName)
        .alert(notice ?? "", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
            Button(localizer.t.done) {}
        }
        .confirmationDialog(
            localizer.t.immichRunAllQuestion,
            isPresented: Binding(get: { confirmAll != nil }, set: { if !$0 { confirmAll = nil } }),
            titleVisibility: .visible,
            presenting: confirmAll
        ) { job in
            Button(localizer.t.immichRunAll) { send(.start, to: job, force: true) }
        } message: { job in
            Text(String(format: localizer.t.immichRunAllMessage, job.title))
        }
        .task(id: selectedInstanceId) { await fetch() }
        // Keeps the counts moving while jobs run.
        .task(id: isBusy) {
            while isBusy, !Task.isCancelled {
                try? await Task.sleep(for: .seconds(5))
                await fetch()
            }
        }
    }

    private func header(_ overview: ImmichOverview) -> some View {
        HStack(spacing: 12) {
            Image(systemName: "photo.on.rectangle.angled").font(.title2).foregroundStyle(accent)
            VStack(alignment: .leading, spacing: 2) {
                Text(overview.version.map { String(format: localizer.t.immichVersion, $0) } ?? ServiceType.immich.displayName)
                    .font(.subheadline.weight(.semibold))
                if overview.updateAvailable, let latest = overview.latestVersion {
                    Text(String(format: localizer.t.immichUpdateAvailable, latest))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(AppTheme.warning)
                }
            }
            Spacer()
        }
        .padding(14)
        .glassCard()
    }

    private func library(_ statistics: ImmichStatistics, storage: ImmichStorage?) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            LazyVGrid(columns: twoColumnGrid, spacing: AppTheme.gridSpacing) {
                GlassStatCard(title: localizer.t.immichPhotos, value: Formatters.formatNumber(statistics.photos), icon: "photo.fill", iconColor: accent)
                GlassStatCard(title: localizer.t.immichVideos, value: Formatters.formatNumber(statistics.videos), icon: "video.fill", iconColor: accent)
                GlassStatCard(title: localizer.t.immichStorage, value: Formatters.formatBytes(Double(statistics.usage)), icon: "internaldrive.fill", iconColor: accent)
            }
            if let storage { disk(storage) }
            if statistics.users.count > 1 {
                DockerSectionTitle(title: localizer.t.immichUsers, count: statistics.users.count)
                ForEach(statistics.users) { user in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(user.name).font(.subheadline.weight(.semibold))
                            Text("\(Formatters.formatNumber(user.photos)) · \(Formatters.formatNumber(user.videos))")
                                .font(.caption).foregroundStyle(AppTheme.textSecondary)
                        }
                        Spacer()
                        Text(user.quota.map { "\(Formatters.formatBytes(Double(user.usage))) / \(Formatters.formatBytes(Double($0)))" }
                             ?? Formatters.formatBytes(Double(user.usage)))
                            .font(.caption.weight(.semibold))
                    }
                    .padding(12)
                    .glassCard()
                }
            }
        }
    }

    private func disk(_ storage: ImmichStorage) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(localizer.t.immichDisk).font(.subheadline.weight(.semibold))
                Spacer()
                Text("\(Formatters.formatBytes(Double(storage.used))) / \(Formatters.formatBytes(Double(storage.size)))")
                    .font(.caption).foregroundStyle(AppTheme.textSecondary)
            }
            ProgressView(value: storage.fraction).tint(storage.fraction > 0.9 ? AppTheme.danger : accent)
        }
        .padding(14)
        .glassCard()
    }

    private func jobs(_ jobs: [ImmichJob]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            DockerSectionTitle(title: localizer.t.immichJobs, count: jobs.count)
            ForEach(jobs) { job in
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            Text(job.title).font(.subheadline.weight(.semibold))
                            if job.isPaused {
                                Text(localizer.t.immichPaused).font(.caption2.weight(.semibold)).foregroundStyle(AppTheme.warning)
                            }
                        }
                        Text(String(format: localizer.t.immichJobCounts, job.active, job.waiting))
                            .font(.caption).foregroundStyle(AppTheme.textSecondary)
                        if job.failed > 0 {
                            Text(String(format: localizer.t.immichFailed, job.failed)).font(.caption).foregroundStyle(AppTheme.danger)
                        }
                    }
                    Spacer()
                    if busy == job.id { ProgressView() }
                    Menu {
                        if job.isPaused {
                            Button(localizer.t.immichResume, systemImage: "play.fill") { send(.resume, to: job) }
                        } else {
                            Button(localizer.t.immichPause, systemImage: "pause.fill") { send(.pause, to: job) }
                        }
                        if job.canStart {
                            Button(localizer.t.immichRunMissing, systemImage: "arrow.triangle.2.circlepath") { send(.start, to: job) }
                            Button(localizer.t.immichRunAll, systemImage: "arrow.clockwise", role: .destructive) { confirmAll = job }
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle").font(.title3)
                    }
                    .disabled(busy != nil)
                }
                .padding(12)
                .glassCard()
            }
        }
    }

    private func send(_ command: ImmichJobCommand, to job: ImmichJob, force: Bool = false) {
        guard busy == nil else { return }
        busy = job.id
        Task {
            defer { busy = nil }
            guard let client = await servicesStore.immichClient(instanceId: selectedInstanceId) else { return }
            do {
                try await client.send(command, to: job.id, force: force)
                HapticManager.success()
                await fetch()
            } catch {
                notice = (error as? APIError)?.errorDescription ?? error.localizedDescription
            }
        }
    }

    private func fetch() async {
        let id = selectedInstanceId
        guard let client = await servicesStore.immichClient(instanceId: id) else {
            state = .error(.notConfigured)
            return
        }
        if overview == nil { state = .loading }
        do {
            let loaded = try await client.overview()
            guard id == selectedInstanceId else { return }
            overview = loaded
            state = .loaded(())
        } catch {
            guard !Task.isCancelled, id == selectedInstanceId else { return }
            state = .error(error as? APIError ?? .networkError(error))
        }
    }
}
