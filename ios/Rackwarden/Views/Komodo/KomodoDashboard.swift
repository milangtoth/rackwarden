import SwiftUI

struct KomodoDashboard: View {
    let instanceId: UUID

    var body: some View {
        DockerDashboard(serviceType: .komodo, instanceId: instanceId) { store, id in
            await store.komodoClient(instanceId: id).map { KomodoDockerManager(client: $0) }
        }
    }
}
