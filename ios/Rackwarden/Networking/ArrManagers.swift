import Foundation

// Lidarr, Sonarr and Radarr share most of their API. Each adapter maps its app to the shared
// Servarr model, so the same screens work for all three.

private typealias J = ArrJSON

/// The part of a client the adapters need.
protocol ArrClient: Actor {
    func send(_ path: String, method: String, body: Data?) async throws -> Data
    func artworkURL(_ candidate: String?) -> String?
    func options(_ path: String) async throws -> [ArrRequestOption]
}

extension LidarrAPIClient: ArrClient {}
extension SonarrAPIClient: ArrClient {}
extension RadarrAPIClient: ArrClient {}

// Encoded before the call, so only `Data` crosses into the client's actor.
private extension ArrClient {
    nonisolated func get(_ path: String) async throws -> Data { try await send(path, method: "GET", body: nil) }

    nonisolated func post(_ path: String, _ object: Any) async throws -> Data {
        let body = try J.body(object)
        return try await send(path, method: "POST", body: body)
    }

    nonisolated func put(_ path: String, _ object: Any) async throws -> Data {
        let body = try J.body(object)
        return try await send(path, method: "PUT", body: body)
    }
}

/// The calls that work the same way in all three apps.
private struct ArrCommon {
    let client: any ArrClient
    let version: Int

    var base: String { "/api/v\(version)" }

    func command(_ name: String, _ fields: [String: Any] = [:]) async throws {
        var body = fields
        body["name"] = name
        _ = try await client.post("\(base)/command", body)
    }

    func releases(_ query: String) async throws -> [ArrRelease] {
        J.objects(try await client.get("\(base)/release?\(query)")).compactMap(J.release)
            .sorted { lhs, rhs in
                if lhs.isApproved != rhs.isApproved { return lhs.isApproved }
                return (lhs.seeders ?? 0) > (rhs.seeders ?? 0)
            }
    }

    func grab(_ release: ArrRelease) async throws {
        _ = try await client.post("\(base)/release", ["guid": release.guid, "indexerId": release.indexerId])
    }

    /// Fetches the item, changes it and sends it back, as the web interface does.
    func update(_ path: String, _ change: (inout [String: Any]) -> Void) async throws {
        var object = J.object(try await client.get(path))
        change(&object)
        _ = try await client.put(path, object)
    }

    func version() async -> String? {
        guard let data = try? await client.get("\(base)/system/status") else { return nil }
        return J.string(J.object(data)["version"])
    }

    static func range(days: Int = 30) -> String {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withFullDate]
        let now = Date()
        return "start=\(formatter.string(from: now))&end=\(formatter.string(from: now.addingTimeInterval(Double(days) * 86_400)))"
    }

    static func encode(_ term: String) -> String {
        term.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed.subtracting(CharacterSet(charactersIn: "&+="))) ?? term
    }

    static let commandIcons: [(String, String)] = [
        ("searchMissing", "magnifyingglass"), ("rssSync", "dot.radiowaves.left.and.right"),
        ("refresh", "arrow.clockwise"), ("rescan", "folder.badge.gearshape"),
        ("downloadedScan", "tray.and.arrow.down"), ("healthCheck", "checkmark.shield")
    ]

    static var commands: [ArrCommand] {
        commandIcons.map { ArrCommand(id: $0.0, title: $0.0, systemImage: $0.1) }
    }
}

private func lookupPayload(_ row: [String: Any]) -> Data {
    (try? JSONSerialization.data(withJSONObject: row)) ?? Data()
}

private func profileIds(_ selection: ArrRequestSelection, _ configuration: ArrRequestConfiguration) -> [String: Any] {
    var fields: [String: Any] = [:]
    if let id = (selection.qualityProfile ?? configuration.qualityProfiles.first)?.idValue { fields["qualityProfileId"] = id }
    if let id = (selection.metadataProfile ?? configuration.metadataProfiles.first)?.idValue { fields["metadataProfileId"] = id }
    if let id = (selection.languageProfile ?? configuration.languageProfiles.first)?.idValue { fields["languageProfileId"] = id }
    if let path = (selection.rootFolder ?? configuration.rootFolders.first)?.pathValue { fields["rootFolderPath"] = path }
    return fields
}

// MARK: - Lidarr

struct LidarrArrManager: ArrManager {
    let client: LidarrAPIClient
    let app = ArrApp.lidarr
    private var common: ArrCommon { ArrCommon(client: client, version: 1) }

    func library() async throws -> [ArrItem] {
        var items: [ArrItem] = []
        for row in J.objects(try await client.get("/api/v1/artist")) {
            if let item = await artist(row) { items.append(item) }
        }
        return items
    }

    func item(_ id: Int) async throws -> ArrItem {
        guard let item = await artist(J.object(try await client.get("/api/v1/artist/\(id)"))) else { throw APIError.notConfigured }
        return item
    }

    private func artist(_ row: [String: Any]) async -> ArrItem? {
        guard let id = J.int(row["id"]), let title = J.string(row["artistName"]) else { return nil }
        let stats = row["statistics"] as? [String: Any]
        return ArrItem(
            id: id, title: title, sortTitle: J.string(row["sortName"]) ?? title,
            overview: J.string(row["overview"]),
            genres: (row["genres"] as? [Any])?.compactMap(J.string) ?? [],
            detail: J.string(row["artistType"]), statusText: J.string(row["status"]),
            posterURL: await client.artworkURL(J.image(row, types: ["poster", "fanart", "banner"])),
            monitored: J.bool(row["monitored"]) ?? false,
            have: J.int(stats?["trackFileCount"]) ?? 0,
            total: J.int(stats?["trackCount"]) ?? J.int(stats?["totalTrackCount"]) ?? 0,
            sizeOnDisk: J.int64(stats?["sizeOnDisk"]) ?? 0,
            added: J.date(row["added"])
        )
    }

    func sections(of item: ArrItem) async throws -> [ArrSection] {
        let t = Translations.current()
        var groups: [String: [ArrChild]] = [:]
        for row in J.objects(try await client.get("/api/v1/album?artistId=\(item.id)")) {
            guard let id = J.int(row["id"]), let title = J.string(row["title"]) else { continue }
            let stats = row["statistics"] as? [String: Any]
            let date = J.date(row["releaseDate"])
            let child = ArrChild(
                id: id, itemId: item.id, title: title,
                subtitle: date.map { String(Calendar.current.component(.year, from: $0)) },
                posterURL: await client.artworkURL(J.image(row, types: ["cover", "disc"])),
                monitored: J.bool(row["monitored"]) ?? false,
                have: J.int(stats?["trackFileCount"]) ?? 0,
                total: J.int(stats?["totalTrackCount"]) ?? J.int(stats?["trackCount"]) ?? 0,
                date: date
            )
            groups[Self.group(of: row), default: []].append(child)
        }
        let titles = ["album": t.arrAlbums, "ep": t.arrEPs, "single": t.arrSingles, "other": t.arrOther]
        return ["album", "ep", "single", "other"].compactMap { key in
            guard let children = groups[key], !children.isEmpty else { return nil }
            return ArrSection(
                id: key, title: titles[key] ?? key,
                children: children.sorted { ($0.date ?? .distantPast) > ($1.date ?? .distantPast) }
            )
        }
    }

    /// Albums, EPs and singles; live albums, compilations and the like go to Other, as in Lidarr.
    static func group(of row: [String: Any]) -> String {
        let secondary = (row["secondaryTypes"] as? [Any])?.compactMap { J.string($0) ?? J.string(($0 as? [String: Any])?["name"]) } ?? []
        guard secondary.isEmpty else { return "other" }
        switch J.string(row["albumType"])?.lowercased() {
        case "album": return "album"
        case "ep": return "ep"
        case "single": return "single"
        default: return "other"
        }
    }

    func leaves(of child: ArrChild) async throws -> [ArrLeaf] {
        J.objects(try await client.get("/api/v1/track?albumId=\(child.id)")).compactMap { row in
            guard let id = J.int(row["id"]) else { return nil }
            return ArrLeaf(
                id: id, title: J.string(row["title"]) ?? "?",
                number: J.string(row["absoluteTrackNumber"]) ?? J.string(row["trackNumber"]),
                hasFile: J.bool(row["hasFile"]) ?? false
            )
        }
        .sorted { (Int($0.number ?? "") ?? 0) < (Int($1.number ?? "") ?? 0) }
    }

    func setMonitored(_ target: ArrTarget, _ monitored: Bool) async throws {
        switch target {
        case .item(let item): try await common.update("/api/v1/artist/\(item.id)") { $0["monitored"] = monitored }
        case .child(let child):
            _ = try await client.put("/api/v1/album/monitor", ["albumIds": [child.id], "monitored": monitored])
        case .leaf: break
        }
    }

    func search(_ target: ArrTarget) async throws {
        switch target {
        case .item(let item): try await common.command("ArtistSearch", ["artistId": item.id])
        case .child(let child): try await common.command("AlbumSearch", ["albumIds": [child.id]])
        case .leaf: break
        }
    }

    func canPickRelease(_ target: ArrTarget) -> Bool {
        if case .child = target { return true }
        return false
    }

    func releases(for target: ArrTarget) async throws -> [ArrRelease] {
        guard case .child(let child) = target else { return [] }
        return try await common.releases("albumId=\(child.id)")
    }

    func grab(_ release: ArrRelease) async throws { try await common.grab(release) }

    func queue() async throws -> [ArrQueueEntry] {
        J.objects(try await client.get("/api/v1/queue?page=1&pageSize=100&includeArtist=true&includeAlbum=true"))
            .compactMap { row in J.queue(row, title: Self.title(row), itemKey: "artistId") }
    }

    func history() async throws -> [ArrHistoryEntry] {
        J.objects(try await client.get("/api/v1/history?page=1&pageSize=50&sortKey=date&sortDirection=descending&includeArtist=true&includeAlbum=true"))
            .compactMap { row in J.history(row, title: Self.title(row), itemKey: "artistId") }
    }

    private static func title(_ row: [String: Any]) -> String? {
        let artist = J.string((row["artist"] as? [String: Any])?["artistName"])
        let album = J.string((row["album"] as? [String: Any])?["title"])
        let parts = [artist, album].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " – ")
    }

    private static func entry(_ row: [String: Any]) -> ArrEntry? {
        guard let id = J.int(row["id"]), let title = J.string(row["title"]) else { return nil }
        let stats = row["statistics"] as? [String: Any]
        let have = J.int(stats?["trackFileCount"]) ?? 0
        let total = J.int(stats?["trackCount"]) ?? 0
        return ArrEntry(
            id: id, title: title, subtitle: J.string((row["artist"] as? [String: Any])?["artistName"]),
            date: J.date(row["releaseDate"]), hasFile: total > 0 && have >= total, itemId: J.int(row["artistId"])
        )
    }

    func wanted(cutoff: Bool) async throws -> [ArrEntry] {
        let path = cutoff ? "cutoff" : "missing"
        return J.objects(try await client.get("/api/v1/wanted/\(path)?page=1&pageSize=100&sortKey=releaseDate&sortDirection=descending&includeArtist=true"))
            .compactMap(Self.entry)
    }

    func search(_ entries: [ArrEntry]) async throws {
        try await common.command("AlbumSearch", ["albumIds": entries.map(\.id)])
    }

    func upcoming() async throws -> [ArrEntry] {
        J.objects(try await client.get("/api/v1/calendar?\(ArrCommon.range())&includeArtist=true"))
            .compactMap(Self.entry)
            .sorted { ($0.date ?? .distantFuture) < ($1.date ?? .distantFuture) }
    }

    func lookup(_ term: String) async throws -> [ArrLookup] {
        let query = ArrCommon.encode(term)
        async let artistRows = client.get("/api/v1/artist/lookup?term=\(query)")
        async let albumRows = client.get("/api/v1/album/lookup?term=\(query)")
        var results: [ArrLookup] = []
        for row in J.objects(try await artistRows).prefix(15) {
            guard let title = J.string(row["artistName"]) else { continue }
            results.append(ArrLookup(
                id: "artist-\(J.string(row["foreignArtistId"]) ?? title)", title: title,
                subtitle: [J.string(row["disambiguation"]), J.string(row["artistType"])].compactMap { $0 }.joined(separator: " · "),
                overview: J.string(row["overview"]),
                posterURL: await client.artworkURL(J.image(row, types: ["poster", "fanart"])),
                existingId: J.int(row["id"]).flatMap { $0 > 0 ? $0 : nil }, payload: lookupPayload(row)
            ))
        }
        for row in J.objects((try? await albumRows) ?? Data()).prefix(15) {
            guard let title = J.string(row["title"]) else { continue }
            let artist = row["artist"] as? [String: Any]
            let date = J.date(row["releaseDate"])
            results.append(ArrLookup(
                id: "album-\(J.string(row["foreignAlbumId"]) ?? title)", title: title,
                subtitle: [J.string(artist?["artistName"]), J.string(row["albumType"])].compactMap { $0 }.joined(separator: " · "),
                year: date.map { Calendar.current.component(.year, from: $0) },
                overview: J.string(row["overview"]),
                posterURL: await client.artworkURL(J.image(row, types: ["cover"])),
                isAlbum: true,
                existingId: J.int(row["id"]).flatMap { $0 > 0 ? J.int(row["artistId"]) : nil },
                payload: lookupPayload(row)
            ))
        }
        return results
    }

    func monitorOptions(for lookup: ArrLookup) -> [ArrMonitorOption] {
        guard !lookup.isAlbum else { return [] }
        let t = Translations.current()
        return [
            .init(id: "all", title: t.arrMonitorAll), .init(id: "future", title: t.arrMonitorFuture),
            .init(id: "missing", title: t.arrMonitorMissing), .init(id: "existing", title: t.arrMonitorExisting),
            .init(id: "latest", title: t.arrMonitorLatest), .init(id: "first", title: t.arrMonitorFirst),
            .init(id: "none", title: t.arrMonitorNone)
        ]
    }

    func addConfiguration(for lookup: ArrLookup) async throws -> ArrRequestConfiguration {
        ArrRequestConfiguration(
            title: lookup.title,
            qualityProfiles: try await client.options("/api/v1/qualityprofile"),
            rootFolders: try await client.options("/api/v1/rootfolder"),
            languageProfiles: [],
            metadataProfiles: try await client.options("/api/v1/metadataprofile")
        )
    }

    func add(_ lookup: ArrLookup, monitor: String, search: Bool, selection: ArrRequestSelection) async throws -> Int? {
        let configuration = try await addConfiguration(for: lookup)
        let ids = profileIds(selection, configuration)
        var row = J.object(lookup.payload)
        if lookup.isAlbum {
            // The artist comes along with nothing else monitored, so only this release is downloaded.
            var artist = row["artist"] as? [String: Any] ?? [:]
            artist.merge(ids) { _, new in new }
            artist["monitored"] = true
            artist["monitorNewItems"] = "none"
            artist["addOptions"] = ["monitor": "none", "searchForMissingAlbums": false]
            row["artist"] = artist
            row["monitored"] = true
            row["addOptions"] = ["searchForNewAlbum": search]
            return J.int(J.object(try await client.post("/api/v1/album", row))["artistId"])
        }
        row.merge(ids) { _, new in new }
        row["monitored"] = monitor != "none"
        row["monitorNewItems"] = monitor == "all" || monitor == "future" ? "all" : "none"
        row["addOptions"] = ["monitor": monitor, "searchForMissingAlbums": search]
        return J.int(J.object(try await client.post("/api/v1/artist", row))["id"])
    }

    var commands: [ArrCommand] { ArrCommon.commands }

    func run(_ command: ArrCommand) async throws {
        let names = ["searchMissing": "MissingAlbumSearch", "rssSync": "RssSync", "refresh": "RefreshArtist",
                     "rescan": "RescanFolders", "downloadedScan": "DownloadedAlbumsScan", "healthCheck": "CheckHealth"]
        try await common.command(names[command.id] ?? command.id)
    }

    func version() async -> String? { await common.version() }
}

// MARK: - Sonarr

struct SonarrArrManager: ArrManager {
    let client: SonarrAPIClient
    let app = ArrApp.sonarr
    private var common: ArrCommon { ArrCommon(client: client, version: 3) }

    func library() async throws -> [ArrItem] {
        var items: [ArrItem] = []
        for row in J.objects(try await client.get("/api/v3/series")) {
            if let item = await series(row) { items.append(item) }
        }
        return items
    }

    func item(_ id: Int) async throws -> ArrItem {
        guard let item = await series(J.object(try await client.get("/api/v3/series/\(id)"))) else { throw APIError.notConfigured }
        return item
    }

    private func series(_ row: [String: Any]) async -> ArrItem? {
        guard let id = J.int(row["id"]), let title = J.string(row["title"]) else { return nil }
        let stats = row["statistics"] as? [String: Any]
        return ArrItem(
            id: id, title: title, sortTitle: J.string(row["sortTitle"]) ?? title, year: J.int(row["year"]),
            overview: J.string(row["overview"]),
            genres: (row["genres"] as? [Any])?.compactMap(J.string) ?? [],
            detail: J.string(row["network"]), statusText: J.string(row["status"]),
            posterURL: await client.artworkURL(J.image(row, types: ["poster", "fanart", "banner"])),
            monitored: J.bool(row["monitored"]) ?? false,
            have: J.int(stats?["episodeFileCount"]) ?? 0,
            total: J.int(stats?["episodeCount"]) ?? 0,
            sizeOnDisk: J.int64(stats?["sizeOnDisk"]) ?? 0,
            added: J.date(row["added"])
        )
    }

    func sections(of item: ArrItem) async throws -> [ArrSection] {
        let t = Translations.current()
        let row = J.object(try await client.get("/api/v3/series/\(item.id)"))
        let seasons = (row["seasons"] as? [[String: Any]] ?? []).compactMap { season -> ArrChild? in
            guard let number = J.int(season["seasonNumber"]) else { return nil }
            let stats = season["statistics"] as? [String: Any]
            return ArrChild(
                id: number, itemId: item.id,
                title: number == 0 ? t.arrSpecials : String(format: t.arrSeason, number),
                monitored: J.bool(season["monitored"]) ?? false,
                have: J.int(stats?["episodeFileCount"]) ?? 0,
                total: J.int(stats?["episodeCount"]) ?? J.int(stats?["totalEpisodeCount"]) ?? 0
            )
        }
        // Newest first, specials last.
        let sorted = seasons.sorted { ($0.id == 0 ? -1 : $0.id) > ($1.id == 0 ? -1 : $1.id) }
        return sorted.isEmpty ? [] : [ArrSection(id: "seasons", title: t.arrSeasons, children: sorted)]
    }

    func leaves(of child: ArrChild) async throws -> [ArrLeaf] {
        J.objects(try await client.get("/api/v3/episode?seriesId=\(child.itemId)&seasonNumber=\(child.id)"))
            .compactMap { row in
                guard let id = J.int(row["id"]), J.int(row["seasonNumber"]) == child.id else { return nil }
                return ArrLeaf(
                    id: id, title: J.string(row["title"]) ?? "?", number: J.string(row["episodeNumber"]),
                    date: J.date(row["airDateUtc"]) ?? J.date(row["airDate"]),
                    hasFile: J.bool(row["hasFile"]) ?? false, monitored: J.bool(row["monitored"]), isActionable: true
                )
            }
            .sorted { (Int($0.number ?? "") ?? 0) < (Int($1.number ?? "") ?? 0) }
    }

    func setMonitored(_ target: ArrTarget, _ monitored: Bool) async throws {
        switch target {
        case .item(let item): try await common.update("/api/v3/series/\(item.id)") { $0["monitored"] = monitored }
        case .child(let child):
            try await common.update("/api/v3/series/\(child.itemId)") { series in
                let seasons = (series["seasons"] as? [[String: Any]] ?? []).map { season -> [String: Any] in
                    var copy = season
                    if J.int(season["seasonNumber"]) == child.id { copy["monitored"] = monitored }
                    return copy
                }
                series["seasons"] = seasons
            }
        case .leaf(let leaf, _):
            _ = try await client.put("/api/v3/episode/monitor", ["episodeIds": [leaf.id], "monitored": monitored])
        }
    }

    func search(_ target: ArrTarget) async throws {
        switch target {
        case .item(let item): try await common.command("SeriesSearch", ["seriesId": item.id])
        case .child(let child): try await common.command("SeasonSearch", ["seriesId": child.itemId, "seasonNumber": child.id])
        case .leaf(let leaf, _): try await common.command("EpisodeSearch", ["episodeIds": [leaf.id]])
        }
    }

    func canPickRelease(_ target: ArrTarget) -> Bool {
        if case .item = target { return false }
        return true
    }

    func releases(for target: ArrTarget) async throws -> [ArrRelease] {
        switch target {
        case .item: return []
        case .child(let child): return try await common.releases("seriesId=\(child.itemId)&seasonNumber=\(child.id)")
        case .leaf(let leaf, _): return try await common.releases("episodeId=\(leaf.id)")
        }
    }

    func grab(_ release: ArrRelease) async throws { try await common.grab(release) }

    private static func title(_ row: [String: Any]) -> String? {
        let series = J.string((row["series"] as? [String: Any])?["title"])
        let episode = row["episode"] as? [String: Any]
        let code = episode.flatMap { episode -> String? in
            guard let season = J.int(episode["seasonNumber"]), let number = J.int(episode["episodeNumber"]) else { return nil }
            return String(format: "S%02dE%02d", season, number)
        }
        let parts = [series, code].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }

    func queue() async throws -> [ArrQueueEntry] {
        J.objects(try await client.get("/api/v3/queue?page=1&pageSize=100&includeSeries=true&includeEpisode=true"))
            .compactMap { row in J.queue(row, title: Self.title(row), itemKey: "seriesId") }
    }

    func history() async throws -> [ArrHistoryEntry] {
        J.objects(try await client.get("/api/v3/history?page=1&pageSize=50&sortKey=date&sortDirection=descending&includeSeries=true&includeEpisode=true"))
            .compactMap { row in J.history(row, title: Self.title(row), itemKey: "seriesId") }
    }

    private static func entry(_ row: [String: Any]) -> ArrEntry? {
        guard let id = J.int(row["id"]) else { return nil }
        let season = J.int(row["seasonNumber"]) ?? 0
        let number = J.int(row["episodeNumber"]) ?? 0
        let series = J.string((row["series"] as? [String: Any])?["title"])
        return ArrEntry(
            id: id, title: series ?? J.string(row["title"]) ?? "?",
            subtitle: [String(format: "S%02dE%02d", season, number), J.string(row["title"])].compactMap { $0 }.joined(separator: " · "),
            date: J.date(row["airDateUtc"]) ?? J.date(row["airDate"]),
            hasFile: J.bool(row["hasFile"]) ?? false, itemId: J.int(row["seriesId"])
        )
    }

    func wanted(cutoff: Bool) async throws -> [ArrEntry] {
        let path = cutoff ? "cutoff" : "missing"
        return J.objects(try await client.get("/api/v3/wanted/\(path)?page=1&pageSize=100&sortKey=airDateUtc&sortDirection=descending&includeSeries=true"))
            .compactMap(Self.entry)
    }

    func search(_ entries: [ArrEntry]) async throws {
        try await common.command("EpisodeSearch", ["episodeIds": entries.map(\.id)])
    }

    func upcoming() async throws -> [ArrEntry] {
        J.objects(try await client.get("/api/v3/calendar?\(ArrCommon.range())&includeSeries=true"))
            .compactMap(Self.entry)
            .sorted { ($0.date ?? .distantFuture) < ($1.date ?? .distantFuture) }
    }

    func lookup(_ term: String) async throws -> [ArrLookup] {
        var results: [ArrLookup] = []
        for row in J.objects(try await client.get("/api/v3/series/lookup?term=\(ArrCommon.encode(term))")).prefix(20) {
            guard let title = J.string(row["title"]) else { continue }
            results.append(ArrLookup(
                id: "series-\(J.string(row["tvdbId"]) ?? title)", title: title,
                subtitle: [J.string(row["network"]), J.string(row["status"])].compactMap { $0 }.joined(separator: " · "),
                year: J.int(row["year"]), overview: J.string(row["overview"]),
                posterURL: await client.artworkURL(J.image(row, types: ["poster"])),
                existingId: J.int(row["id"]).flatMap { $0 > 0 ? $0 : nil }, payload: lookupPayload(row)
            ))
        }
        return results
    }

    func monitorOptions(for lookup: ArrLookup) -> [ArrMonitorOption] {
        let t = Translations.current()
        return [
            .init(id: "all", title: t.arrMonitorAll), .init(id: "future", title: t.arrMonitorFuture),
            .init(id: "missing", title: t.arrMonitorMissing), .init(id: "existing", title: t.arrMonitorExisting),
            .init(id: "pilot", title: t.arrMonitorPilot), .init(id: "firstSeason", title: t.arrMonitorFirstSeason),
            .init(id: "lastSeason", title: t.arrMonitorLastSeason), .init(id: "none", title: t.arrMonitorNone)
        ]
    }

    func addConfiguration(for lookup: ArrLookup) async throws -> ArrRequestConfiguration {
        ArrRequestConfiguration(
            title: lookup.title,
            qualityProfiles: try await client.options("/api/v3/qualityprofile"),
            rootFolders: try await client.options("/api/v3/rootfolder"),
            // Language profiles are gone since Sonarr 4.
            languageProfiles: (try? await client.options("/api/v3/languageprofile")) ?? [],
            metadataProfiles: []
        )
    }

    func add(_ lookup: ArrLookup, monitor: String, search: Bool, selection: ArrRequestSelection) async throws -> Int? {
        let configuration = try await addConfiguration(for: lookup)
        var row = J.object(lookup.payload)
        row.merge(profileIds(selection, configuration)) { _, new in new }
        row["monitored"] = monitor != "none"
        row["seasonFolder"] = true
        row["addOptions"] = ["monitor": monitor, "searchForMissingEpisodes": search, "searchForCutoffUnmetEpisodes": false]
        return J.int(J.object(try await client.post("/api/v3/series", row))["id"])
    }

    var commands: [ArrCommand] { ArrCommon.commands }

    func run(_ command: ArrCommand) async throws {
        let names = ["searchMissing": "MissingEpisodeSearch", "rssSync": "RssSync", "refresh": "RefreshSeries",
                     "rescan": "RescanSeries", "downloadedScan": "DownloadedEpisodesScan", "healthCheck": "CheckHealth"]
        try await common.command(names[command.id] ?? command.id)
    }

    func version() async -> String? { await common.version() }
}

// MARK: - Radarr

struct RadarrArrManager: ArrManager {
    let client: RadarrAPIClient
    let app = ArrApp.radarr
    private var common: ArrCommon { ArrCommon(client: client, version: 3) }

    func library() async throws -> [ArrItem] {
        var items: [ArrItem] = []
        for row in J.objects(try await client.get("/api/v3/movie")) {
            if let item = await movie(row) { items.append(item) }
        }
        return items
    }

    func item(_ id: Int) async throws -> ArrItem {
        guard let item = await movie(J.object(try await client.get("/api/v3/movie/\(id)"))) else { throw APIError.notConfigured }
        return item
    }

    private func movie(_ row: [String: Any]) async -> ArrItem? {
        guard let id = J.int(row["id"]), let title = J.string(row["title"]) else { return nil }
        let file = row["movieFile"] as? [String: Any]
        let quality = ((file?["quality"] as? [String: Any])?["quality"] as? [String: Any])?["name"]
        let hasFile = J.bool(row["hasFile"]) ?? (file != nil)
        return ArrItem(
            id: id, title: title, sortTitle: J.string(row["sortTitle"]) ?? title, year: J.int(row["year"]),
            overview: J.string(row["overview"]),
            genres: (row["genres"] as? [Any])?.compactMap(J.string) ?? [],
            detail: J.string(row["studio"]), statusText: J.string(row["status"]),
            posterURL: await client.artworkURL(J.image(row, types: ["poster", "fanart"])),
            monitored: J.bool(row["monitored"]) ?? false,
            have: hasFile ? 1 : 0, total: 1,
            sizeOnDisk: J.int64(row["sizeOnDisk"]) ?? 0,
            added: J.date(row["added"]),
            quality: J.string(quality)
        )
    }

    func sections(of item: ArrItem) async throws -> [ArrSection] { [] }
    func leaves(of child: ArrChild) async throws -> [ArrLeaf] { [] }

    func setMonitored(_ target: ArrTarget, _ monitored: Bool) async throws {
        guard case .item(let item) = target else { return }
        try await common.update("/api/v3/movie/\(item.id)") { $0["monitored"] = monitored }
    }

    func search(_ target: ArrTarget) async throws {
        guard case .item(let item) = target else { return }
        try await common.command("MoviesSearch", ["movieIds": [item.id]])
    }

    func canPickRelease(_ target: ArrTarget) -> Bool {
        if case .item = target { return true }
        return false
    }

    func releases(for target: ArrTarget) async throws -> [ArrRelease] {
        guard case .item(let item) = target else { return [] }
        return try await common.releases("movieId=\(item.id)")
    }

    func grab(_ release: ArrRelease) async throws { try await common.grab(release) }

    private static func title(_ row: [String: Any]) -> String? {
        J.string((row["movie"] as? [String: Any])?["title"])
    }

    func queue() async throws -> [ArrQueueEntry] {
        J.objects(try await client.get("/api/v3/queue?page=1&pageSize=100&includeMovie=true"))
            .compactMap { row in J.queue(row, title: Self.title(row), itemKey: "movieId") }
    }

    func history() async throws -> [ArrHistoryEntry] {
        J.objects(try await client.get("/api/v3/history?page=1&pageSize=50&sortKey=date&sortDirection=descending&includeMovie=true"))
            .compactMap { row in J.history(row, title: Self.title(row), itemKey: "movieId") }
    }

    private static func entry(_ row: [String: Any]) -> ArrEntry? {
        guard let id = J.int(row["id"]), let title = J.string(row["title"]) else { return nil }
        return ArrEntry(
            id: id, title: title, subtitle: J.string(row["year"]),
            date: J.date(row["digitalRelease"]) ?? J.date(row["physicalRelease"]) ?? J.date(row["inCinemas"]),
            hasFile: J.bool(row["hasFile"]) ?? false, itemId: id
        )
    }

    func wanted(cutoff: Bool) async throws -> [ArrEntry] {
        let path = cutoff ? "cutoff" : "missing"
        do {
            return J.objects(try await client.get("/api/v3/wanted/\(path)?page=1&pageSize=100&monitored=true"))
                .compactMap(Self.entry)
        } catch {
            guard !cutoff else { throw error }
            // Older versions have no missing list; it is the monitored movies without a file.
            return J.objects(try await client.get("/api/v3/movie"))
                .filter { J.bool($0["monitored"]) == true && J.bool($0["hasFile"]) == false && J.bool($0["isAvailable"]) != false }
                .compactMap(Self.entry)
        }
    }

    func search(_ entries: [ArrEntry]) async throws {
        try await common.command("MoviesSearch", ["movieIds": entries.map(\.id)])
    }

    func upcoming() async throws -> [ArrEntry] {
        J.objects(try await client.get("/api/v3/calendar?\(ArrCommon.range(days: 60))"))
            .compactMap(Self.entry)
            .sorted { ($0.date ?? .distantFuture) < ($1.date ?? .distantFuture) }
    }

    func lookup(_ term: String) async throws -> [ArrLookup] {
        var results: [ArrLookup] = []
        for row in J.objects(try await client.get("/api/v3/movie/lookup?term=\(ArrCommon.encode(term))")).prefix(20) {
            guard let title = J.string(row["title"]) else { continue }
            results.append(ArrLookup(
                id: "movie-\(J.string(row["tmdbId"]) ?? title)", title: title,
                subtitle: J.string(row["studio"]), year: J.int(row["year"]), overview: J.string(row["overview"]),
                posterURL: await client.artworkURL(J.image(row, types: ["poster"])),
                existingId: J.int(row["id"]).flatMap { $0 > 0 ? $0 : nil }, payload: lookupPayload(row)
            ))
        }
        return results
    }

    func monitorOptions(for lookup: ArrLookup) -> [ArrMonitorOption] {
        let t = Translations.current()
        return [.init(id: "movieOnly", title: t.arrMonitorMovie), .init(id: "none", title: t.arrMonitorNone)]
    }

    func addConfiguration(for lookup: ArrLookup) async throws -> ArrRequestConfiguration {
        ArrRequestConfiguration(
            title: lookup.title,
            qualityProfiles: try await client.options("/api/v3/qualityprofile"),
            rootFolders: try await client.options("/api/v3/rootfolder"),
            languageProfiles: [],
            metadataProfiles: []
        )
    }

    func add(_ lookup: ArrLookup, monitor: String, search: Bool, selection: ArrRequestSelection) async throws -> Int? {
        let configuration = try await addConfiguration(for: lookup)
        var row = J.object(lookup.payload)
        row.merge(profileIds(selection, configuration)) { _, new in new }
        row["monitored"] = monitor != "none"
        if row["minimumAvailability"] == nil { row["minimumAvailability"] = "released" }
        row["addOptions"] = ["monitor": monitor, "searchForMovie": search]
        return J.int(J.object(try await client.post("/api/v3/movie", row))["id"])
    }

    var commands: [ArrCommand] { ArrCommon.commands }

    func run(_ command: ArrCommand) async throws {
        let names = ["searchMissing": "MissingMoviesSearch", "rssSync": "RssSync", "refresh": "RefreshMovie",
                     "rescan": "RescanMovie", "downloadedScan": "DownloadedMoviesScan", "healthCheck": "CheckHealth"]
        try await common.command(names[command.id] ?? command.id)
    }

    func version() async -> String? { await common.version() }
}
