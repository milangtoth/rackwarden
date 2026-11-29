import SwiftUI

struct DockgeDashboard: View {
    let instanceId: UUID

    var body: some View {
        DockerDashboard(serviceType: .dockge, instanceId: instanceId) { store, id in
            await store.dockgeClient(instanceId: id).map { DockgeDockerManager(client: $0) }
        }
    }
}
