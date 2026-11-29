import Foundation

/// The tabs that show widgets.
enum WidgetTab: String, Codable, CaseIterable, Identifiable {
    case home
    case servarr

    var id: String { rawValue }

    static func tab(for type: ServiceType) -> WidgetTab {
        type.isMediaService ? .servarr : .home
    }

    var serviceTypes: [ServiceType] {
        switch self {
        case .home: return ServiceType.homeServices
        case .servarr: return ServiceType.mediaServices
        }
    }
}

/// Only one size exists so far. Sizes a later version adds are read as small.
enum WidgetSize: String, Codable {
    case small

    init(from decoder: Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        self = WidgetSize(rawValue: raw) ?? .small
    }
}

/// One service instance placed on a tab.
struct Widget: Codable, Identifiable, Hashable {
    let id: UUID
    let instanceId: UUID
    var size: WidgetSize

    init(id: UUID = UUID(), instanceId: UUID, size: WidgetSize = .small) {
        self.id = id
        self.instanceId = instanceId
        self.size = size
    }
}

/// A widget together with the service it shows.
struct WidgetEntry: Identifiable {
    let widget: Widget
    let instance: ServiceInstance

    var id: UUID { widget.id }
}

/// The widgets on each tab, in order. Removing a widget never deletes its service.
struct WidgetLayout: Codable, Equatable {
    private(set) var home: [Widget] = []
    private(set) var servarr: [Widget] = []

    init(home: [Widget] = [], servarr: [Widget] = []) {
        self.home = home
        self.servarr = servarr
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        home = try container.decodeIfPresent([Widget].self, forKey: .home) ?? []
        servarr = try container.decodeIfPresent([Widget].self, forKey: .servarr) ?? []
    }

    subscript(tab: WidgetTab) -> [Widget] {
        get { tab == .home ? home : servarr }
        set {
            if tab == .home { home = newValue } else { servarr = newValue }
        }
    }

    func contains(instanceId: UUID, on tab: WidgetTab) -> Bool {
        self[tab].contains { $0.instanceId == instanceId }
    }

    /// Adds the instance at the end of the tab, unless it is already there.
    @discardableResult
    mutating func append(instanceId: UUID, on tab: WidgetTab) -> Bool {
        guard !contains(instanceId: instanceId, on: tab) else { return false }
        self[tab].append(Widget(instanceId: instanceId))
        return true
    }

    mutating func remove(_ widgetId: UUID, from tab: WidgetTab) {
        self[tab].removeAll { $0.id == widgetId }
    }

    /// Moves a widget to the place another widget had, as when dragging it there.
    mutating func move(_ widgetId: UUID, to index: Int, on tab: WidgetTab) {
        var widgets = self[tab]
        guard let from = widgets.firstIndex(where: { $0.id == widgetId }) else { return }
        let target = min(max(index, 0), widgets.count - 1)
        guard from != target else { return }
        let widget = widgets.remove(at: from)
        widgets.insert(widget, at: target)
        self[tab] = widgets
    }

    /// One step earlier (negative) or later (positive), for screen reader actions.
    mutating func move(_ widgetId: UUID, by offset: Int, on tab: WidgetTab) {
        guard let from = self[tab].firstIndex(where: { $0.id == widgetId }) else { return }
        move(widgetId, to: from + offset, on: tab)
    }

    /// Drops widgets whose service was deleted. Returns whether anything changed.
    @discardableResult
    mutating func prune(keeping instanceIds: Set<UUID>) -> Bool {
        let before = self
        home.removeAll { !instanceIds.contains($0.instanceId) }
        servarr.removeAll { !instanceIds.contains($0.instanceId) }
        return before != self
    }

    /// The layout for someone updating from 2.0.0: what their tabs showed, minus the cards for
    /// services they had not set up. New installs have no instances, so they start empty.
    static func migrated(
        order: [ServiceType],
        hidden: Set<ServiceType>,
        instancesOfType: (ServiceType) -> [UUID]
    ) -> WidgetLayout {
        var seen = Set<ServiceType>()
        let fullOrder = (order + ServiceType.allCases).filter { seen.insert($0).inserted }
        var layout = WidgetLayout()
        for type in fullOrder where !hidden.contains(type) {
            for instanceId in instancesOfType(type) {
                layout.append(instanceId: instanceId, on: .tab(for: type))
            }
        }
        return layout
    }
}
