import XCTest
@testable import Rackwarden

final class FeedbackTests: XCTestCase {
    private let details = Feedback.details(version: "2.1.0", build: "41", system: "iOS 26.1", device: "iPhone17,1")

    func testDetailsListTheAppSystemAndDevice() {
        XCTAssertEqual(details, "Rackwarden 2.1.0 (41)\niOS 26.1\niPhone17,1")
    }

    func testLinksOpenTheRightFormWithTheDetails() throws {
        for kind in [Feedback.Kind.problem, .idea] {
            let url = try XCTUnwrap(Feedback.url(for: kind, details: details))
            let components = try XCTUnwrap(URLComponents(url: url, resolvingAgainstBaseURL: false))
            XCTAssertEqual(components.host, "github.com")
            XCTAssertEqual(components.path, "/milangtoth/rackwarden/issues/new")
            XCTAssertEqual(components.queryItems?.first { $0.name == "template" }?.value, kind.template)
            XCTAssertEqual(components.queryItems?.first { $0.name == "details" }?.value, details)
        }
    }

    func testPlusSignsSurvive() throws {
        let url = try XCTUnwrap(Feedback.url(for: .problem, details: "a+b & c"))
        XCTAssertTrue(url.absoluteString.contains("a%2Bb%20%26%20c"), url.absoluteString)
    }
}
