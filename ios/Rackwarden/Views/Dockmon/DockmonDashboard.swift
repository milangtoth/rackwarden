import SwiftUI

struct DockmonDashboard: View {
    let instanceId: UUID

    var body: some View {
        DockerDashboard(serviceType: .dockmon, instanceId: instanceId) { store, id in
            await store.dockmonClient(instanceId: id).map { DockmonDockerManager(client: $0) }
        }
    }
}
