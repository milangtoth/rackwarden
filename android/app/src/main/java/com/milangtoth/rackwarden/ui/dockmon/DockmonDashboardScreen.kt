package com.milangtoth.rackwarden.ui.dockmon

import androidx.compose.runtime.Composable
import com.milangtoth.rackwarden.ui.docker.DockerDashboardScreen
import com.milangtoth.rackwarden.util.ServiceType

@Composable
fun DockmonDashboardScreen(onNavigateBack: () -> Unit, onNavigateToInstance: (String) -> Unit) {
    DockerDashboardScreen(ServiceType.DOCKMON.displayName, onNavigateBack, onNavigateToInstance)
}
