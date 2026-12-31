package cc.vmukha.pfsense.ui

import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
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
fun MainScreen(vm: DashboardViewModel, host: String, version: String?, keys: ActionKeys? = null, onDisconnect: () -> Unit) {
    var current by rememberSaveable { mutableStateOf(Destination.OVERVIEW) }
    var settings by rememberSaveable { mutableStateOf(false) }
    // Вернулись в приложение спустя время: обновляем уже открывавшиеся разделы.
    LifecycleResumeEffect(vm) {
        vm.refreshStale()
        onPauseOrDispose {}
    }
    if (keys != null) {
        LaunchedEffect(keys) {
            vm.actionsEnabled.value = keys.biometricAvailable && keys.hasKey()
            vm.allowWanLan.value = keys.allowWanLan()
        }
        ActionHost(vm, keys)
        BackHandler(settings) { settings = false }
    }
    val holder = rememberSaveableStateHolder()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val title = when { settings -> "Действия"; current == Destination.OVERVIEW -> host; else -> current.title }
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    if (settings) IconButton({ settings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                },
                actions = {
                    if (keys != null && !settings) IconButton({ settings = true }) { Icon(Icons.Default.Settings, "Действия") }
                    if (!settings) IconButton(onDisconnect) { Icon(Icons.Default.Close, "Отключиться") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                Destination.entries.forEach {
                    NavigationBarItem(
                        selected = it == current && !settings, onClick = { current = it; settings = false },
                        icon = { Icon(it.icon, null) }, label = { Text(it.title, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            if (settings && keys != null) ActionSettingsScreen(vm, keys)
            else holder.SaveableStateProvider(current) {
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
