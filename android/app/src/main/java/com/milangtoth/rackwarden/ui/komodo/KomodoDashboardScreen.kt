package com.milangtoth.rackwarden.ui.komodo

import androidx.compose.runtime.Composable
import com.milangtoth.rackwarden.ui.docker.DockerDashboardScreen
import com.milangtoth.rackwarden.util.ServiceType

@Composable
fun KomodoDashboardScreen(onNavigateBack: () -> Unit, onNavigateToInstance: (String) -> Unit) {
    DockerDashboardScreen(ServiceType.KOMODO.displayName, onNavigateBack, onNavigateToInstance)
}
