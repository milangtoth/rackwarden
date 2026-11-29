import Foundation
import UIKit

/// Feedback goes to GitHub issues. Only the app version, system and device model are filled
/// in; nothing about the user's services leaves the device.
enum Feedback {
    enum Kind: String {
        case problem
        case idea

        var template: String { "\(rawValue).yml" }
    }

    static let newIssueURL = "https://github.com/milangtoth/rackwarden/issues/new"

    /// Plain text for the issue's "App details" field, in English so reports read the same.
    static func details(version: String, build: String, system: String, device: String) -> String {
        """
        Rackwarden \(version) (\(build))
        \(system)
        \(device)
        """
    }

    static func url(for kind: Kind, details: String) -> URL? {
        guard var components = URLComponents(string: newIssueURL) else { return nil }
        components.queryItems = [
            URLQueryItem(name: "template", value: kind.template),
            URLQueryItem(name: "details", value: details)
        ]
        // A plus sign is read as a space in a query.
        let query = components.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        components.percentEncodedQuery = query
        return components.url
    }

    @MainActor
    static var currentDetails: String {
        let info = Bundle.main.infoDictionary
        return details(
            version: info?["CFBundleShortVersionString"] as? String ?? "?",
            build: info?["CFBundleVersion"] as? String ?? "?",
            system: "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion)",
            device: deviceModel
        )
    }

    /// The hardware name, such as iPhone17,1; on a simulator, the simulated device.
    private static var deviceModel: String {
        if let simulated = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] {
            return "\(simulated) (Simulator)"
        }
        var system = utsname()
        uname(&system)
        return withUnsafeBytes(of: &system.machine) { raw in
            String(decoding: raw.prefix { $0 != 0 }, as: UTF8.self)
        }
    }
}
