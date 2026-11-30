import Foundation

private typealias J = ArrJSON

struct ImmichUserUsage: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    var photos = 0
    var videos = 0
    var usage: Int64 = 0
    var quota: Int64? = nil
}

struct ImmichStatistics: Hashable, Sendable {
    var photos = 0
    var videos = 0
    var usage: Int64 = 0
    var users: [ImmichUserUsage] = []
}

struct ImmichStorage: Hashable, Sendable {
    var size: Int64 = 0
    var used: Int64 = 0
    var fraction: Double { size > 0 ? min(Double(used) / Double(size), 1) : 0 }
}

struct ImmichJob: Identifiable, Hashable, Sendable {
    /// Immich's queue name, as `thumbnailGeneration`.
    let id: String
    var active = 0
    var waiting = 0
    var failed = 0
    var delayed = 0
    var isPaused = false
    var isActive = false

    /// Queues that can be started for missing items or for everything.
    var canStart: Bool { Self.startable.contains(id) }

    var title: String {
        let spaced = id.replacingOccurrences(of: "([a-z])([A-Z])", with: "$1 $2", options: .regularExpression)
        return spaced.prefix(1).uppercased() + spaced.dropFirst().lowercased()
    }

    static let startable: Set<String> = [
        "thumbnailGeneration", "metadataExtraction", "videoConversion", "faceDetection", "facialRecognition",
        "smartSearch", "duplicateDetection", "sidecar", "library", "storageTemplateMigration", "ocr"
    ]
}

enum ImmichJobCommand: String, Sendable {
    case start, pause, resume
}

struct ImmichOverview: Sendable {
    var version: String?
    var latestVersion: String?
    var statistics: ImmichStatistics?
    var storage: ImmichStorage?
    var jobs: [ImmichJob] = []

    var updateAvailable: Bool {
        guard let version, let latestVersion else { return false }
        return ImmichAPIClient.isNewer(latestVersion, than: version)
    }
}

actor ImmichAPIClient {
    private let instanceId: UUID
    private var engine: BaseNetworkEngine
    private var storedAllowSelfSigned = true
    private var baseURL: String = ""
    private var fallbackURL: String = ""
    private var apiKey: String = ""

    init(instanceId: UUID) {
        self.instanceId = instanceId
        self.engine = BaseNetworkEngine(serviceType: .immich, instanceId: instanceId)
    }

    func configure(url: String, apiKey: String, fallbackUrl: String? = nil, allowSelfSigned: Bool? = nil) {
        baseURL = Self.cleanURL(url)
        fallbackURL = Self.cleanURL(fallbackUrl ?? "")
        self.apiKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if let allowSelfSigned { storedAllowSelfSigned = allowSelfSigned }
        engine = BaseNetworkEngine(serviceType: .immich, instanceId: instanceId, allowSelfSigned: storedAllowSelfSigned)
    }

    func ping() async -> Bool {
        guard !baseURL.isEmpty else { return false }
        if await engine.pingURL(baseURL + "/api/server/ping", extraHeaders: authHeaders()) { return true }
        guard !fallbackURL.isEmpty else { return false }
        return await engine.pingURL(fallbackURL + "/api/server/ping", extraHeaders: authHeaders())
    }

    /// Checks the address and the key, which comes from Account settings → API keys.
    func authenticate(url: String, apiKey: String, fallbackUrl: String? = nil) async throws {
        let key = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !Self.cleanURL(url).isEmpty, !key.isEmpty else { throw APIError.notConfigured }
        _ = try await engine.requestData(
            baseURL: Self.cleanURL(url), fallbackURL: Self.cleanURL(fallbackUrl ?? ""),
            path: "/api/users/me", headers: authHeaders(key)
        )
    }

    func overview() async throws -> ImmichOverview {
        async let version = version()
        async let latest = try? get("/api/server/version-check")
        async let statistics = try? get("/api/server/statistics")
        async let storage = try? get("/api/server/storage")
        let jobs = try await jobs()
        return ImmichOverview(
            version: await version,
            latestVersion: (await latest).flatMap { J.string(J.object($0)["releaseVersion"]) },
            statistics: (await statistics).map(Self.statistics),
            storage: (await storage).map(Self.storage),
            jobs: jobs
        )
    }

    /// Photo and video counts, which need an admin key, and the number of busy queues.
    func summary() async throws -> (statistics: ImmichStatistics?, activeJobs: Int) {
        async let statistics = try? get("/api/server/statistics")
        let jobs = (try? await self.jobs()) ?? []
        let stats = (await statistics).map(Self.statistics)
        if stats == nil && jobs.isEmpty { _ = try await get("/api/users/me") }
        return (stats, jobs.filter { $0.active > 0 }.count)
    }

    func jobs() async throws -> [ImmichJob] {
        do {
            return Self.jobs(try await get("/api/jobs"))
        } catch {
            guard Self.isNotFound(error) else { throw error }
            return Self.jobs(try await get("/api/queues"))
        }
    }

    static func isNotFound(_ error: Error) -> Bool {
        switch error as? APIError {
        case .httpError(let status, _): return status == 404
        case .bothURLsFailed(let primary, let fallback): return isNotFound(primary) || isNotFound(fallback)
        default: return false
        }
    }

    /// Starting with `force` runs a queue for every asset, not only the missing ones.
    func send(_ command: ImmichJobCommand, to job: String, force: Bool = false) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["command": command.rawValue, "force": force])
        _ = try await engine.requestData(
            baseURL: baseURL, fallbackURL: fallbackURL, path: "/api/jobs/\(job)", method: "PUT",
            headers: authHeaders().merging(["Content-Type": "application/json"]) { $1 }, body: body
        )
    }

    private func version() async -> String? {
        if let about = try? await get("/api/server/about"), let version = J.string(J.object(about)["version"]) {
            return version
        }
        guard let data = try? await get("/api/server/version") else { return nil }
        let row = J.object(data)
        guard let major = J.int(row["major"]) else { return nil }
        return "v\(major).\(J.int(row["minor"]) ?? 0).\(J.int(row["patch"]) ?? 0)"
    }

    private func get(_ path: String) async throws -> Data {
        try await engine.requestData(baseURL: baseURL, fallbackURL: fallbackURL, path: path, headers: authHeaders())
    }

    private func authHeaders(_ key: String? = nil) -> [String: String] {
        ["x-api-key": key ?? apiKey, "Accept": "application/json"]
    }

    private static func cleanURL(_ value: String) -> String {
        var url = value.trimmingCharacters(in: .whitespacesAndNewlines)
        while url.hasSuffix("/") { url.removeLast() }
        return url
    }

    // MARK: - Parsing

    static func statistics(_ data: Data) -> ImmichStatistics {
        let row = J.object(data)
        let users = (row["usageByUser"] as? [[String: Any]] ?? []).compactMap { user -> ImmichUserUsage? in
            guard let id = J.string(user["userId"]) else { return nil }
            return ImmichUserUsage(
                id: id, name: J.string(user["userName"]) ?? id,
                photos: J.int(user["photos"]) ?? 0, videos: J.int(user["videos"]) ?? 0,
                usage: J.int64(user["usage"]) ?? 0, quota: J.int64(user["quotaSizeInBytes"])
            )
        }
        return ImmichStatistics(
            photos: J.int(row["photos"]) ?? 0, videos: J.int(row["videos"]) ?? 0,
            usage: J.int64(row["usage"]) ?? 0, users: users.sorted { $0.usage > $1.usage }
        )
    }

    static func storage(_ data: Data) -> ImmichStorage {
        let row = J.object(data)
        return ImmichStorage(size: J.int64(row["diskSizeRaw"]) ?? 0, used: J.int64(row["diskUseRaw"]) ?? 0)
    }

    /// Reads `/api/jobs` (an object by queue name) and `/api/queues` (a list of queues).
    static func jobs(_ data: Data) -> [ImmichJob] {
        let root = try? JSONSerialization.jsonObject(with: data)
        var rows: [(String, [String: Any])] = []
        if let object = root as? [String: Any] {
            rows = object.compactMap { key, value in (value as? [String: Any]).map { (key, $0) } }
        } else if let list = root as? [[String: Any]] {
            rows = list.compactMap { row in J.string(row["name"]).map { ($0, row) } }
        }
        return rows.map { name, row in
            let counts = (row["jobCounts"] ?? row["statistics"]) as? [String: Any] ?? [:]
            let status = row["queueStatus"] as? [String: Any] ?? row
            return ImmichJob(
                id: name,
                active: J.int(counts["active"]) ?? 0, waiting: J.int(counts["waiting"]) ?? 0,
                failed: J.int(counts["failed"]) ?? 0, delayed: J.int(counts["delayed"]) ?? 0,
                isPaused: J.bool(status["isPaused"]) ?? false, isActive: J.bool(status["isActive"]) ?? false
            )
        }
        .sorted { $0.title < $1.title }
    }

    /// Compares versions such as `v1.2.3` and `1.10.0`.
    static func isNewer(_ candidate: String, than current: String) -> Bool {
        func parts(_ text: String) -> [Int] {
            text.trimmingCharacters(in: CharacterSet(charactersIn: "vV ")).split(separator: ".").map { Int($0.prefix { $0.isNumber }) ?? 0 }
        }
        let lhs = parts(candidate), rhs = parts(current)
        for index in 0..<max(lhs.count, rhs.count) {
            let a = index < lhs.count ? lhs[index] : 0, b = index < rhs.count ? rhs[index] : 0
            if a != b { return a > b }
        }
        return false
    }
}
