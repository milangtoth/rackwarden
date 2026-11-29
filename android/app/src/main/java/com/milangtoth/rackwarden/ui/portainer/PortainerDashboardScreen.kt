package com.milangtoth.rackwarden.ui.portainer

import androidx.compose.runtime.Composable
import com.milangtoth.rackwarden.ui.docker.DockerDashboardScreen
import com.milangtoth.rackwarden.util.ServiceType

@Composable
fun PortainerDashboardScreen(onNavigateBack: () -> Unit, onNavigateToInstance: (String) -> Unit) {
    DockerDashboardScreen(ServiceType.PORTAINER.displayName, onNavigateBack, onNavigateToInstance)
}
