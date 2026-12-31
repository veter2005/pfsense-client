package cc.vmukha.pfsense

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import cc.vmukha.pfsense.domain.*
import cc.vmukha.pfsense.ui.ActionKeys
import cc.vmukha.pfsense.ui.ConnectScreen
import cc.vmukha.pfsense.ui.DashboardViewModel
import cc.vmukha.pfsense.ui.MainScreen
import cc.vmukha.pfsense.ui.theme.PfSenseTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Проверяет экраны на вымышленных данных и сохраняет снимки в build/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi", application = android.app.Application::class)
class ScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) =
        rule.setContent { PfSenseTheme(dark) { Surface { content() } } }

    private fun shot(name: String) {
        rule.waitForIdle()
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun main(dark: Boolean = false) =
        DashboardViewModel(FakeBackend).let { vm -> show(dark) { MainScreen(vm, "pfsense.example.com", "2.9.2-RELEASE") {} } }

    @Test fun connect() {
        var sent: Triple<String, Credentials, Boolean>? = null
        show { ConnectScreen(true, false, "Ключ API отклонён.") { u, k, b -> sent = Triple(u, k, b) } }
        rule.onNodeWithText("Адрес").performTextInput("https://pfsense.example.com")
        val keyField = rule.onNode(hasSetTextAction() and hasText("Ключ API"))
        keyField.performTextInput("secret")
        keyField.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("••••••")))
        shot("connect")
        rule.onNodeWithText("Подключиться").performClick()
        assertEquals(Triple("https://pfsense.example.com", Credentials.ApiKey("secret"), true), sent)
    }

    @Test fun overview() { main(); rule.onNodeWithText("WAN_DHCP").assertExists(); shot("overview") }

    @Test fun overviewDark() { main(dark = true); shot("overview_dark") }

    @Test fun network() {
        main()
        rule.onNodeWithText("Сеть").performClick()
        rule.onNodeWithText("192.0.2.1/24").assertExists()
        shot("interfaces")
        rule.onNodeWithText("Аренды DHCP").performClick()
        // Внутреннее «lan» заменено названием интерфейса.
        rule.onAllNodesWithText("LAN").assertCountEquals(2)
        rule.onAllNodesWithText("lan").assertCountEquals(0)
        shot("leases")
        rule.onNodeWithText("Имя, IP или MAC").performTextInput("phone")
        rule.onNodeWithText("nas").assertDoesNotExist()
    }

    @Test fun vpn() {
        main()
        rule.onNodeWithText("VPN").performClick()
        shot("openvpn")
        rule.onNodeWithText("IPsec").performClick()
        shot("ipsec")
        // Ошибка одного раздела не мешает остальным.
        rule.onNodeWithText("WireGuard").performClick()
        rule.onNodeWithText("Пакет не установлен на pfSense.").assertExists()
        shot("wireguard")
    }

    @Test fun firewall() {
        main()
        rule.onNodeWithText("Файрвол").performClick()
        shot("rules")
        rule.onNodeWithText("Алиасы").performClick()
        shot("aliases")
        rule.onNodeWithText("Журнал").performClick()
        shot("log")
        rule.onNodeWithText("Только блокировки").performClick()
        rule.onNodeWithText("Разрешено").assertDoesNotExist()
        rule.onNodeWithText("Заблокировано").assertExists()
    }

    @Test fun services() { main(); rule.onNodeWithText("Службы").performClick(); shot("services") }

    private val keys = FakeKeys()

    private fun mainWithActions() = DashboardViewModel(FakeBackend).let { vm ->
        show { MainScreen(vm, "pfsense.example.com", "2.9.2-RELEASE", keys) {} }
        vm
    }

    @Test fun actionButtonsHiddenWithoutKey() {
        keys.saved = false
        mainWithActions()
        rule.onNodeWithText("Службы").performClick()
        rule.onAllNodesWithText("Перезапустить").assertCountEquals(0)
    }

    @Test fun ruleToggleAsksAndRuns() {
        mainWithActions()
        rule.onNodeWithText("Файрвол").performClick()
        rule.onAllNodesWithText("Выключить")[0].performClick()
        rule.onNodeWithText("Выключить правило?").assertExists()
        // Интерфейс подключения неизвестен, поэтому выключение разрешающего правила сопровождается предупреждением.
        rule.onNodeWithText("Не удалось определить интерфейс подключения", substring = true).assertExists()
        shot("action_confirm_rule")
        rule.onAllNodesWithText("Выключить").filterToOne(hasAnyAncestor(isDialog())).performClick()
        rule.onNodeWithText("Правило выключено.").assertExists()
        assertEquals(listOf("rule 1 disabled=true"), keys.actions.calls)
        shot("action_done")
    }

    @Test fun wanIsProtected() {
        mainWithActions()
        rule.onNodeWithText("Сеть").performClick()
        rule.onAllNodesWithText("Выключить")[0].performClick()
        rule.onNodeWithText("WAN защищён", substring = true).assertExists()
        rule.onNodeWithText("защита снята", substring = true).assertDoesNotExist()
        rule.onAllNodesWithText("Выключить").filter(hasAnyAncestor(isDialog())).assertCountEquals(0)
        shot("action_blocked_wan")
        rule.onNodeWithText("Закрыть").performClick()
        assertEquals(emptyList<String>(), keys.actions.calls)
    }

    @Test fun refusedActionExplainsNothingChanged() {
        keys.actions.refuse = "На pfSense есть неприменённые изменения файрвола."
        mainWithActions()
        rule.onNodeWithText("Файрвол").performClick()
        rule.onNodeWithText("Алиасы").performClick()
        rule.onNodeWithContentDescription("Убрать 192.0.2.1").performClick()
        rule.onNodeWithText("Используется в правилах: 1").assertExists()
        rule.onNodeWithText("Убрать").performClick()
        rule.onNodeWithText("На pfSense ничего не изменено.").assertExists()
        shot("action_refused")
    }

    @Test fun settings() {
        keys.saved = false
        mainWithActions()
        rule.onNodeWithContentDescription("Действия").performClick()
        shot("action_settings")
        rule.onNodeWithText("Ключ для действий").performTextInput("action-key")
        rule.onNodeWithText("Проверить и сохранить").performClick()
        rule.onNodeWithText("Вход для действий сохранён", substring = true).assertExists()
        assertEquals(Credentials.ApiKey("action-key"), keys.savedKey)
    }

    @Test fun connectWithPassword() {
        var sent: Credentials? = null
        show { ConnectScreen(true, false, null) { _, c, _ -> sent = c } }
        rule.onNodeWithText("Логин и пароль").performClick()
        rule.onNodeWithText("Адрес").performTextInput("https://pfsense.example.com")
        rule.onNodeWithText("Пользователь").performTextInput("android")
        rule.onNodeWithText("Пароль").performTextInput("p@ss word")
        shot("connect_password")
        rule.onNodeWithText("Подключиться").performClick()
        assertEquals(Credentials.Password("android", "p@ss word"), sent)
    }
}

private class FakeKeys : ActionKeys {
    var saved = true
    var savedKey: Credentials? = null
    val actions = FakeActions()
    override val biometricAvailable = true
    override suspend fun hasKey() = saved
    override suspend fun save(credentials: Credentials): Boolean { savedKey = credentials; saved = true; return true }
    override suspend fun delete() { saved = false }
    override suspend fun allowWanLan() = false
    override suspend fun setAllowWanLan(allow: Boolean) {}
    override suspend fun unlock(title: String): FirewallActions = actions
}

private class FakeActions : FirewallActions {
    val calls = mutableListOf<String>()
    var refuse: String? = null
    private fun done(call: String, summary: String): ActionResult {
        refuse?.let { throw BackendException.Refused(it) }
        calls += call
        return ActionResult(summary, listOf("Изменение применено."))
    }
    override suspend fun verify() {}
    override suspend fun setRuleDisabled(tracker: Long, disabled: Boolean) =
        done("rule $tracker disabled=$disabled", if (disabled) "Правило выключено." else "Правило включено.")
    override suspend fun addAliasEntry(alias: String, expected: List<String>, value: String, detail: String?) = done("alias+ $value", "ok")
    override suspend fun removeAliasEntry(alias: String, expected: List<String>, value: String) = done("alias- $value", "ok")
    override suspend fun restartService(name: String) = done("restart $name", "ok")
    override suspend fun disconnectOpenVpn(server: String, client: OpenVpnConnection) = done("kill ${client.name}", "ok")
    override suspend fun wakeOnLan(networkInterface: String, mac: String) = done("wol $mac", "ok")
    override suspend fun setInterfaceEnabled(id: String, enabled: Boolean) = done("if $id $enabled", "ok")
}

private object FakeBackend : FirewallBackend {
    override suspend fun version() = "2.9.2-RELEASE"
    override suspend fun system() = SystemInfo(
        "Netgate 0000", "12 Days 03 Hours 10 Minutes 05 Seconds", "Example CPU @ 2.00GHz", 4,
        listOf(0.42, 0.38, 0.31), 7.0, 34.0, 0.0, 78.0, 47.5,
    )
    override suspend fun interfaces() = listOf(
        NetInterface("wan", "WAN", "igc0", true, Health.OK, "up", "198.51.100.10/24", "2001:db8:1::10/64", "00:00:5e:00:53:01", "1000baseT <full-duplex>", 812_345_678_901, 98_765_432_100, 0),
        NetInterface("lan", "LAN", "igc1", true, Health.OK, "up", "192.0.2.1/24", null, "00:00:5e:00:53:02", "2500Base-T <full-duplex>", 98_765_432_100, 812_345_678_901, 3),
        NetInterface("opt1", "GUEST", "igc2", true, Health.DOWN, "no carrier", "203.0.113.1/24", null, null, null, 0, 0, 0),
    )
    override suspend fun gateways() = listOf(
        Gateway("WAN_DHCP", Health.OK, "online", "198.51.100.1", 4.2, 0.6, 0.0),
        Gateway("BACKUP_LTE", Health.WARNING, "online, highloss", "203.0.113.254", 61.0, 14.2, 12.0),
    )
    override suspend fun services() = listOf(
        ServiceInfo("dhcpd", "Kea DHCP Server", true, true), ServiceInfo("ntpd", "NTP clock sync", true, false),
        ServiceInfo("snmpd", "SNMP Service", false, false), ServiceInfo("unbound", "DNS Resolver", true, true),
    )
    override suspend fun dhcpLeases() = listOf(
        DhcpLease("192.0.2.20", "00:00:5e:00:53:20", "nas", "Хранилище", "lan", "static", "active/online", null),
        DhcpLease("192.0.2.101", "00:00:5e:00:53:21", "phone", null, "lan", "active", "idle/offline", "2026/12/31 18:00:00"),
    )
    override suspend fun openVpnServers() = listOf(OpenVpnServer("Remote access UDP4:1194", "server_tls_user", "1194", listOf(
        OpenVpnConnection("phone", "198.51.100.77:51820", listOf("10.0.8.2"), 12_345_678, 98_765_432, "2026-12-31 09:12:44"))))
    override suspend fun openVpnClients() = listOf(OpenVpnClient("Office", Health.OK, "Connected (Success)", "203.0.113.9", listOf("10.0.9.6"), "2026-12-30 21:00:01"))
    override suspend fun ipsecTunnels() = listOf(IpsecTunnel("con1", Health.OK, "ESTABLISHED", "198.51.100.10", "203.0.113.50", 2, "AES_GCM_16-256", 7300,
        listOf(IpsecChild("con1_1", "INSTALLED", listOf("192.0.2.0/24"), listOf("10.20.0.0/16"), 5_000_000, 7_000_000))))
    override suspend fun wireGuardTunnels(): List<WireGuardTunnel> = throw BackendException.MissingPackage()
    private fun rule(t: Long, a: RuleAction, i: String, d: String, off: Boolean = false, dst: String = "any") =
        FirewallRule(t, a, listOf(i), false, "IPv4", "tcp", "any", dst, d, off, a == RuleAction.BLOCK, null)
    override suspend fun rules() = listOf(
        rule(1, RuleAction.PASS, "wan", "Доступ к веб-серверу", dst = "web_servers, порт 443"),
        rule(2, RuleAction.BLOCK, "wan", "Блокировка сканеров"),
        rule(3, RuleAction.PASS, "lan", "Очень длинное описание правила, которое не помещается в одну строку", off = true),
    )
    override suspend fun aliases() = listOf(FirewallAlias("web_servers", "host", "Публикуемые серверы", (1..7).map { AliasEntry("192.0.2.$it", "web$it") }))
    override suspend fun interfaceStates() = mapOf("wan" to true, "lan" to true, "opt1" to true)
    override suspend fun gatewayInterfaces() = listOf(GatewayInterface("WAN_DHCP", "wan"), GatewayInterface("BACKUP_LTE", "opt1"))
    override suspend fun firewallLog(limit: Int) = listOf(
        LogEntry("a", "Dec 31 10:00:02", RuleAction.BLOCK, "in", "igc0", "tcp", "198.51.100.7:51515", "198.51.100.10:22", 2),
        LogEntry("b", "Dec 31 10:00:01", RuleAction.PASS, "in", "igc0", "tcp", "[2001:db8::7]:40000", "[2001:db8:1::10]:443", 1),
    )
}
