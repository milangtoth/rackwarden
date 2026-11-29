package com.milangtoth.rackwarden.ui.dockge

import androidx.compose.runtime.Composable
import com.milangtoth.rackwarden.ui.docker.DockerDashboardScreen
import com.milangtoth.rackwarden.util.ServiceType

@Composable
fun DockgeDashboardScreen(onNavigateBack: () -> Unit, onNavigateToInstance: (String) -> Unit) {
    DockerDashboardScreen(ServiceType.DOCKGE.displayName, onNavigateBack, onNavigateToInstance)
}
