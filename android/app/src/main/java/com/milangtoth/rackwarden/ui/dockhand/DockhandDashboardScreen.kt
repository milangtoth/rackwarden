package com.milangtoth.rackwarden.ui.dockhand

import androidx.compose.runtime.Composable
import com.milangtoth.rackwarden.ui.docker.DockerDashboardScreen
import com.milangtoth.rackwarden.util.ServiceType

@Composable
fun DockhandDashboardScreen(onNavigateBack: () -> Unit, onNavigateToInstance: (String) -> Unit) {
    DockerDashboardScreen(ServiceType.DOCKHAND.displayName, onNavigateBack, onNavigateToInstance)
}
