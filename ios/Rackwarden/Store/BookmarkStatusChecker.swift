import Foundation
import Observation

/// Checks whether bookmarked addresses answer, only while the Bookmarks tab is open.
@Observable
@MainActor
final class BookmarkStatusChecker {
    static let shared = BookmarkStatusChecker()

    enum Status: Equatable, Sendable {
        case checking
        case up(code: Int, milliseconds: Int)
        /// `code` is nil when nothing answered.
        case down(code: Int?)
    }

    /// Results by bookmark, kept in memory only.
    private(set) var statuses: [UUID: Status] = [:]

    nonisolated static let interval: Duration = .seconds(60)
    nonisolated static let timeout: TimeInterval = 5
    nonisolated static let parallel = 6

    /// Checks now and then every minute, until the task is cancelled.
    func run(bookmarks: @escaping @MainActor () -> [Bookmark], instances: @escaping @MainActor () -> [ServiceInstance]) async {
        while !Task.isCancelled {
            await checkAll(bookmarks(), instances: instances())
            try? await Task.sleep(for: Self.interval)
        }
    }

    func status(of bookmark: Bookmark) -> Status? {
        bookmark.checksStatus ? statuses[bookmark.id] : nil
    }

    func checkAll(_ bookmarks: [Bookmark], instances: [ServiceInstance]) async {
        let targets = bookmarks.filter(\.checksStatus).compactMap { bookmark in
            bookmark.statusURL.map { (bookmark.id, $0) }
        }
        let wanted = Set(targets.map(\.0))
        statuses = statuses.filter { wanted.contains($0.key) }
        for (id, _) in targets where statuses[id] == nil { statuses[id] = .checking }

        let requests = targets.map { id, url in (id, Self.request(for: url, instances: instances)) }
        await withTaskGroup(of: (UUID, Status).self) { group in
            var pending = requests[...]
            func startNext() {
                guard let (id, prepared) = pending.popFirst() else { return }
                group.addTask { (id, await Self.check(prepared.request, allowSelfSigned: prepared.allowSelfSigned)) }
            }
            for _ in 0..<Self.parallel { startNext() }
            for await (id, status) in group {
                guard !Task.isCancelled else { break }
                statuses[id] = status
                startNext()
            }
        }
    }

    /// When the address belongs to a service that is set up in the app, its proxy access and
    /// certificate setting are used, so the check reaches the service itself.
    static func request(for url: URL, instances: [ServiceInstance]) -> (request: URLRequest, allowSelfSigned: Bool) {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        request.httpMethod = "GET"
        let origin = AccessOrigin(url: url)
        let instance = origin.flatMap { origin in
            instances.first { AccessOrigin(string: $0.url) == origin || AccessOrigin(string: $0.fallbackUrl) == origin }
        }
        guard let instance else { return (request, false) }
        if let profile = AccessProfileStore.shared.profile(for: instance.id),
           let prepared = try? profile.prepared(request, allowSelfSigned: instance.allowSelfSigned) {
            request = prepared
        }
        return (request, instance.allowSelfSigned)
    }

    /// Up is any answer below 500, a sign-in page included; down is a server error or no answer.
    nonisolated static func status(forCode code: Int, milliseconds: Int) -> Status {
        code < 500 ? .up(code: code, milliseconds: milliseconds) : .down(code: code)
    }

    nonisolated static func check(_ request: URLRequest, allowSelfSigned: Bool) async -> Status {
        let start = ContinuousClock.now
        do {
            let (_, response) = try await (allowSelfSigned ? insecureSession : secureSession).data(for: request)
            guard let http = response as? HTTPURLResponse else { return .down(code: nil) }
            let elapsed = ContinuousClock.now - start
            let milliseconds = Int(elapsed.components.seconds * 1000 + elapsed.components.attoseconds / 1_000_000_000_000_000)
            return status(forCode: http.statusCode, milliseconds: milliseconds)
        } catch {
            return .down(code: nil)
        }
    }

    private nonisolated static func configuration() -> URLSessionConfiguration {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = timeout
        configuration.timeoutIntervalForResource = timeout + 2
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.urlCache = nil
        return configuration
    }

    private nonisolated static let secureSession = URLSession(configuration: configuration())
    private nonisolated static let insecureSession = URLSession(
        configuration: configuration(), delegate: InsecureTrustDelegate(), delegateQueue: nil
    )
}
