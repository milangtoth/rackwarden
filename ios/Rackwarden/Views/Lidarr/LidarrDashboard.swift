import SwiftUI

struct LidarrDashboard: View {
    let instanceId: UUID

    var body: some View {
        ArrDashboard(serviceType: .lidarr, instanceId: instanceId) { store, id in
            await store.lidarrClient(instanceId: id).map { LidarrArrManager(client: $0) }
        }
    }
}
