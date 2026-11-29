import SwiftUI
import UniformTypeIdentifiers

// MARK: - Edit mode for one widget

/// Wiggles a widget in edit mode, shows its remove badge, and lets it be dragged onto others.
struct WidgetEditing: ViewModifier {
    let widget: Widget
    let tab: WidgetTab
    let isEditing: Bool
    @Binding var draggingId: UUID?
    let onEnterEditing: () -> Void

    @Environment(ServicesStore.self) private var servicesStore
    @Environment(Localizer.self) private var localizer
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var tilted = false

    func body(content: Content) -> some View {
        if isEditing {
            content
                .allowsHitTesting(false)
                .rotationEffect(.degrees(reduceMotion ? 0 : (tilted ? 1.2 : -1.2)))
                .opacity(draggingId == widget.id ? 0.4 : 1)
                .overlay(alignment: .topLeading) { removeBadge }
                .contentShape(Rectangle())
                .onAppear(perform: startWiggle)
                .onDisappear { tilted = false }
                .onDrag {
                    draggingId = widget.id
                    return NSItemProvider(object: widget.id.uuidString as NSString)
                }
                .onDrop(of: [.text], delegate: WidgetDropDelegate(
                    target: widget, tab: tab, draggingId: $draggingId, servicesStore: servicesStore
                ))
                .accessibilityElement(children: .combine)
                .accessibilityAction(named: localizer.t.widgetMoveEarlier) {
                    servicesStore.moveWidget(widget.id, by: -1, on: tab)
                }
                .accessibilityAction(named: localizer.t.widgetMoveLater) {
                    servicesStore.moveWidget(widget.id, by: 1, on: tab)
                }
                .accessibilityAction(named: localizer.t.widgetRemove) {
                    servicesStore.removeWidget(widget.id, from: tab)
                }
        } else {
            content
                .simultaneousGesture(LongPressGesture(minimumDuration: 0.5).onEnded { _ in
                    HapticManager.medium()
                    onEnterEditing()
                })
        }
    }

    private var removeBadge: some View {
        Button {
            HapticManager.light()
            withAnimation(.snappy) { servicesStore.removeWidget(widget.id, from: tab) }
        } label: {
            Image(systemName: "minus")
                .font(.caption.weight(.heavy))
                .foregroundStyle(.white)
                .frame(width: 26, height: 26)
                .background(Color.gray.opacity(0.85), in: Circle())
                .overlay(Circle().stroke(.white.opacity(0.6), lineWidth: 1))
        }
        .buttonStyle(.plain)
        .offset(x: -8, y: -8)
        .accessibilityLabel(localizer.t.widgetRemove)
    }

    private func startWiggle() {
        guard !reduceMotion else { return }
        // A small random delay keeps the widgets from moving in step.
        withAnimation(
            .easeInOut(duration: 0.14)
                .repeatForever(autoreverses: true)
                .delay(Double.random(in: 0...0.12))
        ) {
            tilted = true
        }
    }
}

extension View {
    func widgetEditing(
        _ widget: Widget, tab: WidgetTab, isEditing: Bool,
        draggingId: Binding<UUID?>, onEnterEditing: @escaping () -> Void
    ) -> some View {
        modifier(WidgetEditing(
            widget: widget, tab: tab, isEditing: isEditing, draggingId: draggingId, onEnterEditing: onEnterEditing
        ))
    }
}

/// Moves the dragged widget into place as soon as it passes over another one.
private struct WidgetDropDelegate: DropDelegate {
    let target: Widget
    let tab: WidgetTab
    @Binding var draggingId: UUID?
    let servicesStore: ServicesStore

    func dropEntered(info: DropInfo) {
        guard let draggingId, draggingId != target.id,
              let index = servicesStore.widgets[tab].firstIndex(where: { $0.id == target.id }) else { return }
        HapticManager.selection()
        withAnimation(.snappy) {
            servicesStore.moveWidget(draggingId, to: index, on: tab)
        }
    }

    func dropUpdated(info: DropInfo) -> DropProposal? {
        DropProposal(operation: .move)
    }

    func performDrop(info: DropInfo) -> Bool {
        draggingId = nil
        return true
    }
}

// MARK: - Empty tab

struct WidgetEmptyState: View {
    let onAdd: () -> Void
    @Environment(Localizer.self) private var localizer

    var body: some View {
        VStack(spacing: 14) {
            Image(systemName: "square.grid.2x2")
                .font(.system(size: 40, weight: .semibold))
                .foregroundStyle(AppTheme.accent.opacity(0.7))
                .accessibilityHidden(true)
            Text(localizer.t.widgetEmptyHint)
                .font(.subheadline)
                .foregroundStyle(AppTheme.textMuted)
                .multilineTextAlignment(.center)
            Button {
                HapticManager.light()
                onAdd()
            } label: {
                Label(localizer.t.widgetAdd, systemImage: "plus")
                    .font(.body.weight(.semibold))
                    .padding(.horizontal, 18)
                    .padding(.vertical, 10)
            }
            .buttonStyle(.borderedProminent)
            .tint(AppTheme.accent)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 56)
        .padding(.horizontal, 24)
    }
}

// MARK: - Adding widgets

/// Set-up services that are not on the tab yet, and every service that can be added to it.
struct AddWidgetSheet: View {
    let tab: WidgetTab
    /// Called after the sheet closes, to sign in to a service that is not set up yet.
    let onAddNewService: (ServiceType) -> Void

    @Environment(ServicesStore.self) private var servicesStore
    @Environment(Localizer.self) private var localizer
    @Environment(\.dismiss) private var dismiss

    private var newServiceTypes: [ServiceType] {
        tab.serviceTypes.sorted {
            $0.displayName.localizedCaseInsensitiveCompare($1.displayName) == .orderedAscending
        }
    }

    var body: some View {
        NavigationStack {
            List {
                let available = servicesStore.instancesNotOnTab(tab)
                if !available.isEmpty {
                    Section(localizer.t.widgetYourServices) {
                        ForEach(available) { instance in
                            Button {
                                HapticManager.light()
                                servicesStore.addWidget(for: instance.id, on: tab)
                                dismiss()
                            } label: {
                                row(type: instance.type, title: instance.displayLabel,
                                    subtitle: instance.displayLabel == instance.type.displayName ? nil : instance.type.displayName,
                                    symbol: "plus.circle.fill")
                            }
                        }
                    }
                }
                Section(localizer.t.widgetAddNewService) {
                    ForEach(newServiceTypes) { type in
                        Button {
                            dismiss()
                            onAddNewService(type)
                        } label: {
                            row(type: type, title: type.displayName, subtitle: nil, symbol: "chevron.right")
                        }
                    }
                }
            }
            .navigationTitle(localizer.t.widgetAdd)
            .navigationBarTitleDisplayMode(.inline)
            .listStyle(.insetGrouped)
            .scrollContentBackground(.hidden)
            .background(AppTheme.background)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(localizer.t.done) { dismiss() }
                }
            }
        }
    }

    private func row(type: ServiceType, title: String, subtitle: String?, symbol: String) -> some View {
        HStack(spacing: 12) {
            ServiceIconView(type: type, size: 28)
                .frame(width: 32, height: 32)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.body.weight(.medium))
                    .foregroundStyle(.primary)
                if let subtitle {
                    Text(subtitle)
                        .font(.caption)
                        .foregroundStyle(AppTheme.textMuted)
                }
            }
            Spacer()
            Image(systemName: symbol)
                .foregroundStyle(symbol == "chevron.right" ? AppTheme.textMuted : AppTheme.accent)
                .accessibilityHidden(true)
        }
        .contentShape(Rectangle())
    }
}
