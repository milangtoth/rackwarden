import XCTest
@testable import Rackwarden

/// The shared Servarr layer, against a fake Lidarr or Sonarr.
final class ArrTests: XCTestCase {
    /// Request bodies by route, as the fake server saw them.
    private final class Bodies: @unchecked Sendable {
        private let lock = NSLock()
        private var bodies: [String: [String]] = [:]
        func add(_ route: String, _ body: String) { lock.withLock { bodies[route, default: []].append(body) } }
        func json(_ route: String, _ index: Int = 0) -> [String: Any] {
            let body = lock.withLock { bodies[route]?[safe: index] } ?? ""
            return (try? JSONSerialization.jsonObject(with: Data(body.utf8))) as? [String: Any] ?? [:]
        }
    }

    private func lidarr(_ routes: [String: String]) async throws -> (MockServer, LidarrArrManager, Bodies) {
        let bodies = Bodies()
        let server = try await MockServer { request in
            bodies.add(request.route, request.body)
            let key = request.query.isEmpty ? request.route : "\(request.route)?\(request.query)"
            return routes[key].map { (200, $0) } ?? routes[request.route].map { (200, $0) } ?? (404, "{}")
        }
        let client = LidarrAPIClient(instanceId: UUID())
        await client.configure(url: server.url, apiKey: "key", allowSelfSigned: false)
        return (server, LidarrArrManager(client: client), bodies)
    }

    private func sonarr(_ routes: [String: String]) async throws -> (MockServer, SonarrArrManager, Bodies) {
        let bodies = Bodies()
        let server = try await MockServer { request in
            bodies.add(request.route, request.body)
            let key = request.query.isEmpty ? request.route : "\(request.route)?\(request.query)"
            return routes[key].map { (200, $0) } ?? routes[request.route].map { (200, $0) } ?? (404, "{}")
        }
        let client = SonarrAPIClient(instanceId: UUID())
        await client.configure(url: server.url, apiKey: "key", allowSelfSigned: false)
        return (server, SonarrArrManager(client: client), bodies)
    }

    private func row(_ json: String) -> [String: Any] {
        (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? [String: Any] ?? [:]
    }

    func testAlbumsAreGroupedAsLidarrDoes() {
        XCTAssertEqual(LidarrArrManager.group(of: row(#"{"albumType":"Album","secondaryTypes":[]}"#)), "album")
        XCTAssertEqual(LidarrArrManager.group(of: row(#"{"albumType":"EP"}"#)), "ep")
        XCTAssertEqual(LidarrArrManager.group(of: row(#"{"albumType":"Single"}"#)), "single")
        XCTAssertEqual(LidarrArrManager.group(of: row(#"{"albumType":"Album","secondaryTypes":["Live"]}"#)), "other")
        XCTAssertEqual(LidarrArrManager.group(of: row(#"{"albumType":"Broadcast"}"#)), "other")
    }

    func testSectionsKeepTheirOrderAndProgress() async throws {
        let (mock, manager, _) = try await lidarr([
            "GET /api/v1/album?artistId=1": #"""
            [{"id":11,"title":"Old","albumType":"Album","monitored":true,"releaseDate":"2001-01-01T00:00:00Z","statistics":{"trackFileCount":10,"totalTrackCount":10}},
             {"id":12,"title":"New","albumType":"Album","monitored":false,"releaseDate":"2020-01-01T00:00:00Z","statistics":{"trackFileCount":2,"totalTrackCount":9}},
             {"id":13,"title":"Single","albumType":"Single","monitored":true},
             {"id":14,"title":"Live","albumType":"Album","secondaryTypes":["Live"]}]
            """#
        ])
        defer { mock.stop() }
        let artist = ArrItem(id: 1, title: "A", sortTitle: "a", monitored: true, have: 0, total: 0)
        let sections = try await manager.sections(of: artist)
        XCTAssertEqual(sections.map(\.id), ["album", "single", "other"])
        XCTAssertEqual(sections[0].children.map(\.title), ["New", "Old"])
        XCTAssertEqual(sections[0].children[0].have, 2)
        XCTAssertEqual(sections[0].children[0].total, 9)
        XCTAssertFalse(sections[0].children[0].monitored)
    }

    func testReleasesPutApprovedAndBetterSeededFirst() async throws {
        let (mock, manager, bodies) = try await lidarr([
            "GET /api/v1/release?albumId=5": #"""
            [{"guid":"a","indexerId":1,"title":"Rejected","seeders":90,"rejections":["Wrong quality"],"protocol":"torrent"},
             {"guid":"b","indexerId":1,"title":"Few","seeders":2,"rejections":[],"protocol":"torrent","size":1000,"quality":{"quality":{"name":"FLAC"}}},
             {"guid":"c","indexerId":2,"title":"Many","seeders":40,"protocol":"torrent"},
             {"guid":"d","indexerId":3,"title":"News","protocol":"usenet"}]
            """#,
            "POST /api/v1/release": "{}"
        ])
        defer { mock.stop() }
        let album = ArrChild(id: 5, itemId: 1, title: "X", monitored: true, have: 0, total: 1)
        let releases = try await manager.releases(for: .child(album))
        XCTAssertEqual(releases.map(\.title), ["Many", "Few", "News", "Rejected"])
        XCTAssertEqual(releases[1].quality, "FLAC")
        XCTAssertFalse(releases[2].isTorrent)
        XCTAssertEqual(releases[3].rejections, ["Wrong quality"])
        try await manager.grab(releases[0])
        let grab = bodies.json("POST /api/v1/release")
        XCTAssertEqual(grab["guid"] as? String, "c")
        XCTAssertEqual(grab["indexerId"] as? Int, 2)
    }

    func testMonitoringAndSearchingAnAlbum() async throws {
        let (mock, manager, bodies) = try await lidarr(["PUT /api/v1/album/monitor": "[]", "POST /api/v1/command": "{}"])
        defer { mock.stop() }
        let album = ArrChild(id: 7, itemId: 1, title: "X", monitored: false, have: 0, total: 1)
        try await manager.setMonitored(.child(album), true)
        try await manager.search(.child(album))
        XCTAssertEqual(bodies.json("PUT /api/v1/album/monitor")["albumIds"] as? [Int], [7])
        XCTAssertEqual(bodies.json("PUT /api/v1/album/monitor")["monitored"] as? Bool, true)
        XCTAssertEqual(bodies.json("POST /api/v1/command")["name"] as? String, "AlbumSearch")
        XCTAssertEqual(bodies.json("POST /api/v1/command")["albumIds"] as? [Int], [7])
    }

    func testAddingOneAlbumMonitorsNothingElse() async throws {
        let (mock, manager, bodies) = try await lidarr([
            "GET /api/v1/qualityprofile": #"[{"id":3,"name":"Lossless"}]"#,
            "GET /api/v1/rootfolder": #"[{"id":1,"path":"/music"}]"#,
            "GET /api/v1/metadataprofile": #"[{"id":4,"name":"Standard"}]"#,
            "POST /api/v1/album": #"{"id":9,"artistId":21}"#
        ])
        defer { mock.stop() }
        let payload = Data(#"{"title":"EP","foreignAlbumId":"x","artist":{"artistName":"A","foreignArtistId":"y"}}"#.utf8)
        let lookup = ArrLookup(id: "album-x", title: "EP", isAlbum: true, payload: payload)
        let selection = ArrRequestSelection(qualityProfile: nil, rootFolder: nil, languageProfile: nil, metadataProfile: nil)
        let id = try await manager.add(lookup, monitor: "all", search: true, selection: selection)
        XCTAssertEqual(id, 21)
        let body = bodies.json("POST /api/v1/album")
        XCTAssertEqual(body["monitored"] as? Bool, true)
        XCTAssertEqual((body["addOptions"] as? [String: Any])?["searchForNewAlbum"] as? Bool, true)
        let artist = try XCTUnwrap(body["artist"] as? [String: Any])
        XCTAssertEqual(artist["monitorNewItems"] as? String, "none")
        XCTAssertEqual((artist["addOptions"] as? [String: Any])?["monitor"] as? String, "none")
        XCTAssertEqual(artist["qualityProfileId"] as? Int, 3)
        XCTAssertEqual(artist["metadataProfileId"] as? Int, 4)
        XCTAssertEqual(artist["rootFolderPath"] as? String, "/music")
    }

    func testMonitoringASeasonChangesOnlyThatSeason() async throws {
        let series = #"{"id":2,"title":"S","monitored":true,"seasons":[{"seasonNumber":1,"monitored":true},{"seasonNumber":2,"monitored":true}]}"#
        let (mock, manager, bodies) = try await sonarr(["GET /api/v3/series/2": series, "PUT /api/v3/series/2": series])
        defer { mock.stop() }
        let season = ArrChild(id: 2, itemId: 2, title: "2", monitored: true, have: 0, total: 1)
        try await manager.setMonitored(.child(season), false)
        let seasons = try XCTUnwrap(bodies.json("PUT /api/v3/series/2")["seasons"] as? [[String: Any]])
        XCTAssertEqual(seasons.map { $0["monitored"] as? Bool }, [true, false])
        XCTAssertEqual(bodies.json("PUT /api/v3/series/2")["title"] as? String, "S")
    }

    func testSeasonAndEpisodeSearches() async throws {
        let (mock, manager, bodies) = try await sonarr(["POST /api/v3/command": "{}"])
        defer { mock.stop() }
        let season = ArrChild(id: 3, itemId: 8, title: "3", monitored: true, have: 0, total: 1)
        let episode = ArrLeaf(id: 40, title: "E", hasFile: false, monitored: true, isActionable: true)
        try await manager.search(.child(season))
        try await manager.search(.leaf(episode, in: season))
        let first = bodies.json("POST /api/v3/command", 0)
        XCTAssertEqual(first["name"] as? String, "SeasonSearch")
        XCTAssertEqual(first["seriesId"] as? Int, 8)
        XCTAssertEqual(first["seasonNumber"] as? Int, 3)
        let second = bodies.json("POST /api/v3/command", 1)
        XCTAssertEqual(second["name"] as? String, "EpisodeSearch")
        XCTAssertEqual(second["episodeIds"] as? [Int], [40])
        XCTAssertTrue(manager.canPickRelease(.child(season)))
        XCTAssertFalse(manager.canPickRelease(.item(ArrItem(id: 8, title: "S", sortTitle: "s", monitored: true, have: 0, total: 0))))
    }

    func testWantedAndUpcomingEpisodes() async throws {
        let (mock, manager, _) = try await sonarr([
            "GET /api/v3/wanted/missing": #"{"records":[{"id":5,"title":"Pilot","seasonNumber":1,"episodeNumber":1,"seriesId":2,"airDateUtc":"2020-01-01T00:00:00Z","series":{"title":"Show"}}]}"#,
            "GET /api/v3/calendar": #"[{"id":6,"title":"Next","seasonNumber":1,"episodeNumber":2,"seriesId":2,"airDateUtc":"2099-01-01T00:00:00Z","hasFile":false,"series":{"title":"Show"}}]"#
        ])
        defer { mock.stop() }
        let wanted = try await manager.wanted(cutoff: false)
        XCTAssertEqual(wanted.map(\.id), [5])
        XCTAssertEqual(wanted.first?.itemId, 2)
        XCTAssertNotNil(wanted.first?.date)
        let upcoming = try await manager.upcoming()
        XCTAssertEqual(upcoming.map(\.id), [6])
        XCTAssertFalse(upcoming[0].hasFile)
    }
}

private extension Array {
    subscript(safe index: Int) -> Element? { indices.contains(index) ? self[index] : nil }
}
