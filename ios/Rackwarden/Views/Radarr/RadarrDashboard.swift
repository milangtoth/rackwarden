import SwiftUI

struct RadarrDashboard: View {
    let instanceId: UUID

    var body: some View {
        ArrDashboard(serviceType: .radarr, instanceId: instanceId) { store, id in
            await store.radarrClient(instanceId: id).map { RadarrArrManager(client: $0) }
        }
    }
}
