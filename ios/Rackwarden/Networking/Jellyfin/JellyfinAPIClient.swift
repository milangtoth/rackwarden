import Foundation

private typealias J = ArrJSON

struct JellyfinSession: Identifiable, Hashable, Sendable {
    let id: String
    let user: String
    let device: String
    let title: String
    var subtitle: String? = nil
    var itemId: String? = nil
    /// 0...1, when the item's length is known.
    var progress: Double? = nil
    var isPaused = false
    var isTranscoding = false
}

struct JellyfinCounts: Hashable, Sendable {
    var movies = 0
    var series = 0
    var episodes = 0
    var albums = 0
    var songs = 0
    var books = 0
}

struct JellyfinLibrary: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    var kind: String? = nil
}

struct JellyfinItem: Identifiable, Hashable, Sendable {
    let id: String
    let title: String
    var subtitle: String? = nil
    var added: Date? = nil
}

struct JellyfinTask: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    var category: String? = nil
    var isRunning = false
    /// 0...1 while running.
    var progress: Double? = nil
    var lastRun: Date? = nil
    var lastFailed = false
}

struct JellyfinOverview: Sendable {
    var version: String?
    var serverName: String?
    var sessions: [JellyfinSession] = []
    var counts = JellyfinCounts()
    var libraries: [JellyfinLibrary] = []
    var recent: [JellyfinItem] = []
    var tasks: [JellyfinTask] = []
}

actor JellyfinAPIClient {
    private let instanceId: UUID
    private var engine: BaseNetworkEngine
    private var storedAllowSelfSigned = true
    private(set) var baseURL: String = ""
    private var fallbackURL: String = ""
    private var apiKey: String = ""

    init(instanceId: UUID) {
        self.instanceId = instanceId
        self.engine = BaseNetworkEngine(serviceType: .jellyfin, instanceId: instanceId)
    }

    func configure(url: String, apiKey: String, fallbackUrl: String? = nil, allowSelfSigned: Bool? = nil) {
        baseURL = Self.cleanURL(url)
        fallbackURL = Self.cleanURL(fallbackUrl ?? "")
        self.apiKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        if let allowSelfSigned { storedAllowSelfSigned = allowSelfSigned }
        engine = BaseNetworkEngine(serviceType: .jellyfin, instanceId: instanceId, allowSelfSigned: storedAllowSelfSigned)
    }

    func ping() async -> Bool {
        guard !baseURL.isEmpty, !apiKey.isEmpty else { return false }
        if await engine.pingURL(baseURL + "/System/Info", extraHeaders: authHeaders()) { return true }
        guard !fallbackURL.isEmpty else { return false }
        return await engine.pingURL(fallbackURL + "/System/Info", extraHeaders: authHeaders())
    }

    /// Checks the address and the key; a key from Dashboard → API Keys is needed.
    func authenticate(url: String, apiKey: String, fallbackUrl: String? = nil) async throws {
        let key = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !Self.cleanURL(url).isEmpty, !key.isEmpty else { throw APIError.notConfigured }
        _ = try await engine.requestData(
            baseURL: Self.cleanURL(url), fallbackURL: Self.cleanURL(fallbackUrl ?? ""),
            path: "/System/Info", headers: authHeaders(key)
        )
    }

    func overview() async throws -> JellyfinOverview {
        let info = J.object(try await get("/System/Info"))
        async let sessions = get("/Sessions?activeWithinSeconds=960")
        async let counts = get("/Items/Counts")
        async let libraries = get("/Library/VirtualFolders")
        async let recent = get("/Items?SortBy=DateCreated&SortOrder=Descending&Recursive=true&IncludeItemTypes=Movie,Episode,MusicAlbum&Limit=20&Fields=DateCreated")
        async let tasks = get("/ScheduledTasks?isHidden=false")
        return JellyfinOverview(
            version: J.string(info["Version"]),
            serverName: J.string(info["ServerName"]),
            sessions: Self.sessions(try await sessions),
            counts: Self.counts((try? await counts) ?? Data()),
            libraries: Self.libraries((try? await libraries) ?? Data()),
            recent: Self.items((try? await recent) ?? Data()),
            tasks: Self.tasks((try? await tasks) ?? Data())
        )
    }

    func summary() async throws -> (playing: Int, counts: JellyfinCounts) {
        async let sessions = get("/Sessions?activeWithinSeconds=960")
        async let counts = get("/Items/Counts")
        return (Self.sessions(try await sessions).count, Self.counts((try? await counts) ?? Data()))
    }

    func runTask(_ id: String) async throws {
        _ = try await send("/ScheduledTasks/Running/\(id)", method: "POST")
    }

    func scanLibraries() async throws {
        _ = try await send("/Library/Refresh", method: "POST")
    }

    func imageURL(for itemId: String) -> URL? {
        URL(string: "\(baseURL)/Items/\(itemId)/Images/Primary?maxHeight=300")
    }

    func imageHeaders() -> [String: String] { ["X-Emby-Token": apiKey] }

    private func get(_ path: String) async throws -> Data { try await send(path, method: "GET") }

    private func send(_ path: String, method: String) async throws -> Data {
        try await engine.requestData(baseURL: baseURL, fallbackURL: fallbackURL, path: path, method: method, headers: authHeaders())
    }

    private func authHeaders(_ key: String? = nil) -> [String: String] {
        ["X-Emby-Token": key ?? apiKey, "Accept": "application/json"]
    }

    private static func cleanURL(_ value: String) -> String {
        var url = value.trimmingCharacters(in: .whitespacesAndNewlines)
        while url.hasSuffix("/") { url.removeLast() }
        return url
    }

    // MARK: - Parsing

    /// Only sessions that are playing something.
    static func sessions(_ data: Data) -> [JellyfinSession] {
        J.objects(data).compactMap { row in
            guard let id = J.string(row["Id"]), let item = row["NowPlayingItem"] as? [String: Any] else { return nil }
            let play = row["PlayState"] as? [String: Any]
            let length = J.double(item["RunTimeTicks"]) ?? 0
            let position = J.double(play?["PositionTicks"]) ?? 0
            let series = J.string(item["SeriesName"])
            let name = J.string(item["Name"]) ?? "?"
            var subtitle: String?
            if series != nil, let season = J.int(item["ParentIndexNumber"]), let episode = J.int(item["IndexNumber"]) {
                subtitle = String(format: "S%02dE%02d · %@", season, episode, name)
            } else if let artist = J.string(item["AlbumArtist"]) {
                subtitle = artist
            }
            return JellyfinSession(
                id: id,
                user: J.string(row["UserName"]) ?? "?",
                device: [J.string(row["DeviceName"]), J.string(row["Client"])].compactMap { $0 }.joined(separator: " · "),
                title: series ?? name,
                subtitle: subtitle,
                itemId: J.string(item["SeriesId"]) ?? J.string(item["Id"]),
                progress: length > 0 ? min(max(position / length, 0), 1) : nil,
                isPaused: J.bool(play?["IsPaused"]) ?? false,
                isTranscoding: row["TranscodingInfo"] != nil || J.string(play?["PlayMethod"]) == "Transcode"
            )
        }
    }

    static func counts(_ data: Data) -> JellyfinCounts {
        let row = J.object(data)
        return JellyfinCounts(
            movies: J.int(row["MovieCount"]) ?? 0, series: J.int(row["SeriesCount"]) ?? 0,
            episodes: J.int(row["EpisodeCount"]) ?? 0, albums: J.int(row["AlbumCount"]) ?? 0,
            songs: J.int(row["SongCount"]) ?? 0, books: J.int(row["BookCount"]) ?? 0
        )
    }

    static func libraries(_ data: Data) -> [JellyfinLibrary] {
        J.objects(data).compactMap { row in
            guard let id = J.string(row["ItemId"]), let name = J.string(row["Name"]) else { return nil }
            return JellyfinLibrary(id: id, name: name, kind: J.string(row["CollectionType"]))
        }
    }

    static func items(_ data: Data) -> [JellyfinItem] {
        let rows = J.object(data)["Items"] as? [[String: Any]] ?? J.objects(data)
        return rows.compactMap { row in
            guard let id = J.string(row["Id"]), let name = J.string(row["Name"]) else { return nil }
            let series = J.string(row["SeriesName"])
            let artist = J.string(row["AlbumArtist"])
            return JellyfinItem(
                id: id,
                title: series ?? name,
                subtitle: series != nil ? name : artist ?? J.int(row["ProductionYear"]).map(String.init),
                added: J.date(row["DateCreated"])
            )
        }
    }

    static func tasks(_ data: Data) -> [JellyfinTask] {
        J.objects(data).compactMap { row in
            guard let id = J.string(row["Id"]), let name = J.string(row["Name"]) else { return nil }
            let last = row["LastExecutionResult"] as? [String: Any]
            let running = J.string(row["State"]) == "Running"
            return JellyfinTask(
                id: id, name: name, category: J.string(row["Category"]), isRunning: running,
                progress: running ? J.double(row["CurrentProgressPercentage"]).map { $0 / 100 } : nil,
                lastRun: J.date(last?["EndTimeUtc"]),
                lastFailed: ["Failed", "Aborted"].contains(J.string(last?["Status"]) ?? "")
            )
        }
        .sorted { ($0.category ?? "", $0.name) < ($1.category ?? "", $1.name) }
    }
}
