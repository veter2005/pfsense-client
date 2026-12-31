package cc.vmukha.pfsense

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import cc.vmukha.pfsense.ui.ConnectRoute
import cc.vmukha.pfsense.ui.DashboardViewModel
import cc.vmukha.pfsense.ui.MainScreen
import cc.vmukha.pfsense.ui.theme.PfSenseTheme

// AppCompatActivity (FragmentActivity) нужна для BiometricPrompt.
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val app = application as PfSenseApp
        // После убийства процесса сессии нет, поэтому сохранённый экран не восстанавливаем.
        super.onCreate(if (app.session == null) null else savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PfSenseTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = if (app.session == null) "connect" else "main") {
                    composable("connect") {
                        ConnectRoute(app, this@MainActivity, autoConnect = !app.disconnected) {
                            app.disconnected = false
                            nav.navigate("main") { popUpTo("connect") { inclusive = true } }
                        }
                    }
                    composable("main") {
                        val session = app.session ?: return@composable
                        val vm: DashboardViewModel = viewModel(
                            factory = viewModelFactory { initializer { DashboardViewModel(session.backend, session.host) } }
                        )
                        val keys = remember(session) { ActionKeyManager(app, this@MainActivity, session) }
                        MainScreen(vm, session.host, session.version, keys) {
                            app.session = null
                            app.disconnected = true
                            nav.navigate("connect") { popUpTo("main") { inclusive = true } }
                        }
                    }
                }
            }
        }
    }
}
