import SwiftUI

struct PortainerDashboard: View {
    let instanceId: UUID

    var body: some View {
        DockerDashboard(serviceType: .portainer, instanceId: instanceId) { store, id in
            await store.portainerClient(instanceId: id).map { PortainerDockerManager(client: $0) }
        }
    }
}
