package cc.vmukha.pfsense.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow

enum class Destination(val title: String, val icon: ImageVector) {
    OVERVIEW("Обзор", Icons.Default.Home),
    NETWORK("Сеть", Icons.Default.Lan),
    VPN("VPN", Icons.Default.VpnKey),
    FIREWALL("Файрвол", Icons.Default.Security),
    SERVICES("Службы", Icons.AutoMirrored.Filled.List),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: DashboardViewModel, host: String, version: String?, onDisconnect: () -> Unit) {
    var current by rememberSaveable { mutableStateOf(Destination.OVERVIEW) }
    val holder = rememberSaveableStateHolder()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (current == Destination.OVERVIEW) host else current.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = { IconButton(onDisconnect) { Icon(Icons.Default.Close, "Отключиться") } },
            )
        },
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach {
                    NavigationBarItem(
                        selected = it == current, onClick = { current = it },
                        icon = { Icon(it.icon, null) }, label = { Text(it.title, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            holder.SaveableStateProvider(current) {
                when (current) {
                    Destination.OVERVIEW -> OverviewScreen(vm, version)
                    Destination.NETWORK -> NetworkScreen(vm)
                    Destination.VPN -> VpnScreen(vm)
                    Destination.FIREWALL -> FirewallScreen(vm)
                    Destination.SERVICES -> ServicesScreen(vm)
                }
            }
        }
    }
}
