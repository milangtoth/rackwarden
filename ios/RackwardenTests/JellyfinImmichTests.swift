import XCTest
@testable import Rackwarden

final class JellyfinImmichTests: XCTestCase {
    private func data(_ json: String) -> Data { Data(json.utf8) }

    // MARK: - Jellyfin

    func testOnlyPlayingSessionsAreShown() {
        let sessions = JellyfinAPIClient.sessions(data(#"""
        [{"Id":"a","UserName":"Ann","DeviceName":"TV","Client":"Jellyfin Web",
          "NowPlayingItem":{"Id":"e1","Name":"Pilot","SeriesName":"Show","SeriesId":"s1","ParentIndexNumber":1,"IndexNumber":2,"RunTimeTicks":1000},
          "PlayState":{"PositionTicks":250,"IsPaused":true,"PlayMethod":"Transcode"}},
         {"Id":"b","UserName":"Bob"}]
        """#))
        XCTAssertEqual(sessions.count, 1)
        let session = sessions[0]
        XCTAssertEqual(session.title, "Show")
        XCTAssertEqual(session.subtitle, "S01E02 · Pilot")
        XCTAssertEqual(session.itemId, "s1")
        XCTAssertEqual(session.device, "TV · Jellyfin Web")
        XCTAssertEqual(session.progress ?? 0, 0.25, accuracy: 0.001)
        XCTAssertTrue(session.isPaused)
        XCTAssertTrue(session.isTranscoding)
    }

    func testCountsLibrariesItemsAndTasks() {
        let counts = JellyfinAPIClient.counts(data(#"{"MovieCount":12,"SeriesCount":3,"EpisodeCount":40,"AlbumCount":0}"#))
        XCTAssertEqual(counts.movies, 12)
        XCTAssertEqual(counts.episodes, 40)

        let libraries = JellyfinAPIClient.libraries(data(#"[{"ItemId":"l1","Name":"Movies","CollectionType":"movies"},{"Name":"No id"}]"#))
        XCTAssertEqual(libraries.map(\.name), ["Movies"])

        let items = JellyfinAPIClient.items(data(#"{"Items":[{"Id":"e","Name":"Pilot","SeriesName":"Show"},{"Id":"m","Name":"Film","ProductionYear":2024}]}"#))
        XCTAssertEqual(items.map(\.title), ["Show", "Film"])
        XCTAssertEqual(items.map(\.subtitle), ["Pilot", "2024"])

        let tasks = JellyfinAPIClient.tasks(data(#"""
        [{"Id":"2","Name":"Scan","Category":"Library","State":"Running","CurrentProgressPercentage":40},
         {"Id":"1","Name":"Clean","Category":"Application","State":"Idle","LastExecutionResult":{"EndTimeUtc":"2026-01-02T03:04:05Z","Status":"Failed"}}]
        """#))
        XCTAssertEqual(tasks.map(\.id), ["1", "2"])
        XCTAssertTrue(tasks[0].lastFailed)
        XCTAssertNotNil(tasks[0].lastRun)
        XCTAssertEqual(tasks[1].progress ?? 0, 0.4, accuracy: 0.001)
    }

    // MARK: - Immich

    func testJobsFromBothShapes() {
        let old = ImmichAPIClient.jobs(data(#"""
        {"thumbnailGeneration":{"jobCounts":{"active":2,"waiting":5,"failed":1},"queueStatus":{"isActive":true,"isPaused":false}},
         "backgroundTask":{"jobCounts":{"active":0,"waiting":0},"queueStatus":{"isPaused":true}}}
        """#))
        XCTAssertEqual(old.map(\.id), ["backgroundTask", "thumbnailGeneration"])
        XCTAssertEqual(old[1].title, "Thumbnail generation")
        XCTAssertEqual(old[1].active, 2)
        XCTAssertEqual(old[1].failed, 1)
        XCTAssertTrue(old[1].canStart)
        XCTAssertTrue(old[0].isPaused)
        XCTAssertFalse(old[0].canStart)

        let new = ImmichAPIClient.jobs(data(#"[{"name":"smartSearch","isPaused":false,"statistics":{"active":1,"waiting":3}}]"#))
        XCTAssertEqual(new.first?.id, "smartSearch")
        XCTAssertEqual(new.first?.waiting, 3)
    }

    func testStatisticsStorageAndVersions() {
        let stats = ImmichAPIClient.statistics(data(#"""
        {"photos":10,"videos":2,"usage":300,"usageByUser":[{"userId":"a","userName":"Ann","usage":100},{"userId":"b","userName":"Bob","usage":200,"quotaSizeInBytes":1000}]}
        """#))
        XCTAssertEqual(stats.photos, 10)
        XCTAssertEqual(stats.users.map(\.name), ["Bob", "Ann"])
        XCTAssertEqual(stats.users[0].quota, 1000)

        let storage = ImmichAPIClient.storage(data(#"{"diskSizeRaw":1000,"diskUseRaw":250}"#))
        XCTAssertEqual(storage.fraction, 0.25, accuracy: 0.001)

        XCTAssertTrue(ImmichAPIClient.isNewer("v1.10.0", than: "v1.9.3"))
        XCTAssertFalse(ImmichAPIClient.isNewer("v1.9.3", than: "1.9.3"))
        XCTAssertFalse(ImmichAPIClient.isNewer("v1.9.0", than: "v1.10.0"))
    }

    func testJobsFallBackToQueuesAndCommandsSendTheirBody() async throws {
        final class Box: @unchecked Sendable { var body = "" }
        let box = Box()
        let server = try await MockServer { request in
            switch request.route {
            case "GET /api/jobs": return (404, #"{"message":"Not found"}"#)
            case "GET /api/queues": return (200, #"[{"name":"library","isPaused":true,"statistics":{"active":0}}]"#)
            case "PUT /api/jobs/library":
                box.body = request.body
                return (200, "{}")
            default: return (404, "{}")
            }
        }
        defer { server.stop() }
        let client = ImmichAPIClient(instanceId: UUID())
        await client.configure(url: server.url, apiKey: "key", allowSelfSigned: false)
        let jobs = try await client.jobs()
        XCTAssertEqual(jobs.map(\.id), ["library"])
        try await client.send(.start, to: "library", force: true)
        let body = try JSONSerialization.jsonObject(with: Data(box.body.utf8)) as? [String: Any]
        XCTAssertEqual(body?["command"] as? String, "start")
        XCTAssertEqual(body?["force"] as? Bool, true)
    }

    // MARK: - Bookmarks

    func testStatusRule() {
        XCTAssertEqual(BookmarkStatusChecker.status(forCode: 200, milliseconds: 5), .up(code: 200, milliseconds: 5))
        XCTAssertEqual(BookmarkStatusChecker.status(forCode: 302, milliseconds: 5), .up(code: 302, milliseconds: 5))
        XCTAssertEqual(BookmarkStatusChecker.status(forCode: 401, milliseconds: 5), .up(code: 401, milliseconds: 5))
        XCTAssertEqual(BookmarkStatusChecker.status(forCode: 502, milliseconds: 5), .down(code: 502))
    }

    func testOldBookmarksLoadWithTheCheckOff() throws {
        let json = #"{"id":"11111111-2222-3333-4444-555555555555","categoryId":"11111111-2222-3333-4444-555555555556","title":"A","url":"example.com","iconType":"favicon","iconValue":"","tags":[],"sortOrder":0}"#
        let bookmark = try JSONDecoder().decode(Bookmark.self, from: Data(json.utf8))
        XCTAssertFalse(bookmark.checksStatus)
        XCTAssertEqual(bookmark.statusURL?.absoluteString, "https://example.com")

        var on = bookmark
        on.checksStatus = true
        let again = try JSONDecoder().decode(Bookmark.self, from: JSONEncoder().encode(on))
        XCTAssertTrue(again.checksStatus)
    }
}
