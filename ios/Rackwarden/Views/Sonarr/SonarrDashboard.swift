import SwiftUI

struct SonarrDashboard: View {
    let instanceId: UUID

    var body: some View {
        ArrDashboard(serviceType: .sonarr, instanceId: instanceId) { store, id in
            await store.sonarrClient(instanceId: id).map { SonarrArrManager(client: $0) }
        }
    }
}
