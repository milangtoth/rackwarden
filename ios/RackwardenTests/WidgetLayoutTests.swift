import XCTest
@testable import Rackwarden

final class WidgetLayoutTests: XCTestCase {
    private let beszelA = UUID(), beszelB = UUID(), dockge = UUID(), radarr = UUID()

    private func instances(_ type: ServiceType) -> [UUID] {
        switch type {
        case .beszel: return [beszelA, beszelB]
        case .dockge: return [dockge]
        case .radarr: return [radarr]
        default: return []
        }
    }

    func testUpdatingKeepsTheVisibleConnectedServicesInOrder() {
        let layout = WidgetLayout.migrated(order: [.dockge, .radarr, .beszel], hidden: [], instancesOfType: instances)
        XCTAssertEqual(layout[.home].map(\.instanceId), [dockge, beszelA, beszelB])
        XCTAssertEqual(layout[.servarr].map(\.instanceId), [radarr])
    }

    func testHiddenServicesStayHidden() {
        let layout = WidgetLayout.migrated(order: [.dockge, .beszel], hidden: [.beszel], instancesOfType: instances)
        XCTAssertEqual(layout[.home].map(\.instanceId), [dockge])
    }

    func testServicesMissingFromTheSavedOrderStillAppear() {
        let layout = WidgetLayout.migrated(order: [.beszel], hidden: [], instancesOfType: instances)
        XCTAssertEqual(layout[.home].map(\.instanceId), [beszelA, beszelB, dockge])
    }

    func testNewInstallsStartEmpty() {
        let layout = WidgetLayout.migrated(order: [], hidden: [], instancesOfType: { _ in [] })
        XCTAssertTrue(layout[.home].isEmpty)
        XCTAssertTrue(layout[.servarr].isEmpty)
    }

    func testAnInstanceIsOnlyAddedOncePerTab() {
        var layout = WidgetLayout()
        XCTAssertTrue(layout.append(instanceId: dockge, on: .home))
        XCTAssertFalse(layout.append(instanceId: dockge, on: .home))
        XCTAssertEqual(layout[.home].count, 1)
    }

    func testMovingAndRemoving() throws {
        var layout = WidgetLayout()
        [beszelA, beszelB, dockge].forEach { layout.append(instanceId: $0, on: .home) }
        let last = try XCTUnwrap(layout[.home].last)
        layout.move(last.id, to: 0, on: .home)
        XCTAssertEqual(layout[.home].map(\.instanceId), [dockge, beszelA, beszelB])
        layout.move(last.id, by: 1, on: .home)
        XCTAssertEqual(layout[.home].map(\.instanceId), [beszelA, dockge, beszelB])
        layout.move(last.id, to: 99, on: .home)
        XCTAssertEqual(layout[.home].map(\.instanceId), [beszelA, beszelB, dockge])
        layout.remove(last.id, from: .home)
        XCTAssertEqual(layout[.home].map(\.instanceId), [beszelA, beszelB])
    }

    func testDeletedServicesLoseTheirWidgets() {
        var layout = WidgetLayout()
        layout.append(instanceId: dockge, on: .home)
        layout.append(instanceId: radarr, on: .servarr)
        XCTAssertTrue(layout.prune(keeping: [radarr]))
        XCTAssertTrue(layout[.home].isEmpty)
        XCTAssertFalse(layout.prune(keeping: [radarr]))
    }

    func testLayoutsFromLaterVersionsStillLoad() throws {
        let json = """
        {"home":[{"id":"\(UUID().uuidString)","instanceId":"\(dockge.uuidString)","size":"wide"}]}
        """
        let layout = try JSONDecoder().decode(WidgetLayout.self, from: Data(json.utf8))
        XCTAssertEqual(layout[.home].first?.size, .small)
        XCTAssertTrue(layout[.servarr].isEmpty)
    }
}
