import SwiftUI

struct DockhandDashboard: View {
    let instanceId: UUID

    var body: some View {
        DockerDashboard(serviceType: .dockhand, instanceId: instanceId) { store, id in
            await store.dockhandClient(instanceId: id).map { DockhandDockerManager(client: $0) }
        }
    }
}
