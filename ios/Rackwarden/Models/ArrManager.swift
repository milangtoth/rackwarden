import Foundation

/// Which Servarr app a screen is for, for the words it uses.
enum ArrApp: Sendable {
    case lidarr, sonarr, radarr
}

/// An artist, a series or a movie in the library.
struct ArrItem: Identifiable, Hashable, Sendable {
    let id: Int
    let title: String
    var sortTitle: String
    var year: Int? = nil
    var overview: String? = nil
    var genres: [String] = []
    /// Network for series, studio for movies, artist type for artists.
    var detail: String? = nil
    var statusText: String? = nil
    var posterURL: String? = nil
    var monitored: Bool
    /// Tracks, episodes or (for a movie) 1 when its file is there.
    var have: Int
    var total: Int
    var sizeOnDisk: Int64 = 0
    var added: Date? = nil
    /// The movie's quality, for Radarr.
    var quality: String? = nil

    var missing: Int { max(total - have, 0) }
    var isComplete: Bool { total > 0 && have >= total }
}

/// An album, EP or single of an artist, or a season of a series.
struct ArrChild: Identifiable, Hashable, Sendable {
    /// The album's id, or the season number.
    let id: Int
    let itemId: Int
    let title: String
    var subtitle: String? = nil
    var posterURL: String? = nil
    var monitored: Bool
    var have: Int
    var total: Int
    var date: Date? = nil
}

struct ArrSection: Identifiable, Hashable, Sendable {
    let id: String
    let title: String
    let children: [ArrChild]
}

/// A track of an album or an episode of a season.
struct ArrLeaf: Identifiable, Hashable, Sendable {
    let id: Int
    let title: String
    var number: String? = nil
    var date: Date? = nil
    var hasFile: Bool
    var monitored: Bool? = nil
    /// Tracks cannot be monitored or searched one by one; episodes can.
    var isActionable = false
}

/// What a search, a release list or a monitor switch is for.
enum ArrTarget: Hashable, Sendable {
    case item(ArrItem)
    case child(ArrChild)
    case leaf(ArrLeaf, in: ArrChild)
}

/// A release an indexer offers, as in Interactive Search.
struct ArrRelease: Identifiable, Hashable, Sendable {
    var id: String { "\(indexerId)|\(guid)" }
    let guid: String
    let indexerId: Int
    let title: String
    var quality: String? = nil
    var size: Int64 = 0
    var ageHours: Double? = nil
    var indexer: String? = nil
    var seeders: Int? = nil
    var leechers: Int? = nil
    var isTorrent = true
    var rejections: [String] = []

    var isApproved: Bool { rejections.isEmpty }
}

struct ArrQueueEntry: Identifiable, Hashable, Sendable {
    let id: Int
    let title: String
    var subtitle: String? = nil
    var progress: Double
    var timeLeft: String? = nil
    var status: String
    var isWarning = false
    var message: String? = nil
    var itemId: Int? = nil
}

struct ArrHistoryEntry: Identifiable, Hashable, Sendable {
    let id: Int
    let title: String
    var subtitle: String? = nil
    let event: String
    var date: Date? = nil
    var itemId: Int? = nil

    var isFailure: Bool { event.lowercased().contains("fail") }
}

/// A missing or not-yet-good-enough album, episode or movie, or an upcoming one.
struct ArrEntry: Identifiable, Hashable, Sendable {
    /// The album, episode or movie id.
    let id: Int
    let title: String
    var subtitle: String? = nil
    var date: Date? = nil
    var hasFile = false
    var itemId: Int? = nil
}

/// A search result to add, with the server's own description of it for adding it as it is.
struct ArrLookup: Identifiable, Hashable, Sendable {
    let id: String
    let title: String
    var subtitle: String? = nil
    var year: Int? = nil
    var overview: String? = nil
    var posterURL: String? = nil
    /// An album found on its own, in Lidarr.
    var isAlbum = false
    /// Already in the library.
    var existingId: Int? = nil
    let payload: Data
}

struct ArrMonitorOption: Identifiable, Hashable, Sendable {
    let id: String
    let title: String
}

struct ArrCommand: Identifiable, Hashable, Sendable {
    let id: String
    let title: String
    let systemImage: String
}

/// One Servarr app, as the shared screens see it.
protocol ArrManager: Sendable {
    var app: ArrApp { get }

    func library() async throws -> [ArrItem]
    func item(_ id: Int) async throws -> ArrItem
    /// Albums grouped by type, or seasons. Empty for movies.
    func sections(of item: ArrItem) async throws -> [ArrSection]
    func leaves(of child: ArrChild) async throws -> [ArrLeaf]

    func setMonitored(_ target: ArrTarget, _ monitored: Bool) async throws
    func search(_ target: ArrTarget) async throws
    func canPickRelease(_ target: ArrTarget) -> Bool
    func releases(for target: ArrTarget) async throws -> [ArrRelease]
    func grab(_ release: ArrRelease) async throws

    func queue() async throws -> [ArrQueueEntry]
    func history() async throws -> [ArrHistoryEntry]
    func wanted(cutoff: Bool) async throws -> [ArrEntry]
    func search(_ entries: [ArrEntry]) async throws
    func upcoming() async throws -> [ArrEntry]

    func lookup(_ term: String) async throws -> [ArrLookup]
    func monitorOptions(for lookup: ArrLookup) -> [ArrMonitorOption]
    func addConfiguration(for lookup: ArrLookup) async throws -> ArrRequestConfiguration
    /// Returns the new item's id.
    func add(_ lookup: ArrLookup, monitor: String, search: Bool, selection: ArrRequestSelection) async throws -> Int?

    var commands: [ArrCommand] { get }
    func run(_ command: ArrCommand) async throws
    func version() async -> String?
}

// MARK: - Reading the JSON the three apps share

enum ArrJSON {
    static func objects(_ data: Data) -> [[String: Any]] {
        let root = try? JSONSerialization.jsonObject(with: data)
        if let list = root as? [[String: Any]] { return list }
        return (root as? [String: Any])?["records"] as? [[String: Any]] ?? []
    }

    static func object(_ data: Data) -> [String: Any] {
        (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
    }

    static func string(_ value: Any?) -> String? {
        if let text = value as? String {
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        }
        if let number = value as? NSNumber { return number.stringValue }
        return nil
    }

    static func int(_ value: Any?) -> Int? {
        if let number = value as? NSNumber { return number.intValue }
        if let text = value as? String { return Int(text) }
        return nil
    }

    static func int64(_ value: Any?) -> Int64? {
        if let number = value as? NSNumber { return number.int64Value }
        if let text = value as? String { return Int64(text) }
        return nil
    }

    static func double(_ value: Any?) -> Double? {
        if let number = value as? NSNumber { return number.doubleValue }
        if let text = value as? String { return Double(text) }
        return nil
    }

    static func bool(_ value: Any?) -> Bool? {
        if let number = value as? NSNumber { return number.boolValue }
        if let text = value as? String { return text.lowercased() == "true" }
        return nil
    }

    static func date(_ value: Any?) -> Date? {
        guard let text = string(value) else { return nil }
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = formatter.date(from: text) { return date }
        formatter.formatOptions = [.withInternetDateTime]
        if let date = formatter.date(from: text) { return date }
        formatter.formatOptions = [.withFullDate]
        return formatter.date(from: String(text.prefix(10)))
    }

    /// The image of a type, preferring the server's own copy.
    static func image(_ row: [String: Any], types: [String]) -> String? {
        let images = row["images"] as? [[String: Any]] ?? []
        for type in types {
            if let match = images.first(where: { string($0["coverType"])?.lowercased() == type }) {
                return string(match["url"]) ?? string(match["remoteUrl"])
            }
        }
        return images.first.flatMap { string($0["url"]) ?? string($0["remoteUrl"]) }
    }

    static func release(_ row: [String: Any]) -> ArrRelease? {
        guard let guid = string(row["guid"]), let indexerId = int(row["indexerId"]) else { return nil }
        let quality = (row["quality"] as? [String: Any])?["quality"] as? [String: Any]
        return ArrRelease(
            guid: guid,
            indexerId: indexerId,
            title: string(row["title"]) ?? guid,
            quality: string(quality?["name"]),
            size: int64(row["size"]) ?? 0,
            ageHours: double(row["ageHours"]),
            indexer: string(row["indexer"]),
            seeders: int(row["seeders"]),
            leechers: int(row["leechers"]),
            isTorrent: string(row["protocol"])?.lowercased() != "usenet",
            rejections: (row["rejections"] as? [Any])?.compactMap { item in
                string(item) ?? string((item as? [String: Any])?["reason"])
            } ?? []
        )
    }

    static func queue(_ row: [String: Any], title: String?, itemKey: String) -> ArrQueueEntry? {
        guard let id = int(row["id"]) else { return nil }
        let size = double(row["size"]) ?? 0
        let left = double(row["sizeleft"]) ?? 0
        let messages = (row["statusMessages"] as? [[String: Any]])?
            .flatMap { ($0["messages"] as? [Any])?.compactMap(string) ?? [] }
        return ArrQueueEntry(
            id: id,
            title: title ?? string(row["title"]) ?? "?",
            subtitle: title == nil ? nil : string(row["title"]),
            progress: size > 0 ? min(max(1 - left / size, 0), 1) : 0,
            timeLeft: string(row["timeleft"]),
            status: string(row["trackedDownloadState"]) ?? string(row["status"]) ?? "",
            isWarning: string(row["trackedDownloadStatus"])?.lowercased() == "warning"
                || string(row["status"])?.lowercased() == "warning",
            message: string(row["errorMessage"]) ?? messages?.first,
            itemId: int(row[itemKey])
        )
    }

    static func history(_ row: [String: Any], title: String?, itemKey: String) -> ArrHistoryEntry? {
        guard let id = int(row["id"]) else { return nil }
        return ArrHistoryEntry(
            id: id,
            title: title ?? string(row["sourceTitle"]) ?? "?",
            subtitle: title == nil ? nil : string(row["sourceTitle"]),
            event: string(row["eventType"]) ?? "",
            date: date(row["date"]),
            itemId: int(row[itemKey])
        )
    }

    static func body(_ object: Any) throws -> Data {
        try JSONSerialization.data(withJSONObject: object)
    }
}
