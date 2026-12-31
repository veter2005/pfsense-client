package cc.vmukha.pfsense.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cc.vmukha.pfsense.domain.*
import cc.vmukha.pfsense.ui.theme.color

@Composable
fun OverviewScreen(vm: DashboardViewModel, version: String?) {
    val system = vm.system.collect()
    val gateways = vm.gateways.collect()
    val services = vm.services.collect()
    val on = vm.actionsOn()
    RefreshableList(
        loading = system.loading || gateways.loading || services.loading,
        onRefresh = { vm.system.refresh(); vm.gateways.refresh(); vm.services.refresh() },
    ) {
        status("Система", system)
        system.data?.let { s ->
            item {
                InfoCard {
                    Labeled("pfSense", version)
                    Labeled("Платформа", s.platform)
                    Labeled("Работает", s.uptime)
                    Labeled("Процессор", s.cpuModel)
                    Labeled("Нагрузка", s.loadAverage.takeIf { it.isNotEmpty() }
                        ?.joinToString("  ") { formatNumber(it, 2) })
                    Labeled("Температура", s.temperatureC?.takeIf { it > 0 }?.let { "${formatNumber(it)} °C" })
                    Usage("Процессор", s.cpuUsage)
                    Usage("Память", s.memoryUsage)
                    Usage("Диск", s.diskUsage)
                    Usage("Подкачка", s.swapUsage?.takeIf { it > 0 })
                }
            }
        }
        section("Шлюзы", gateways, "Шлюзы не настроены.") { GatewayCard(it) }
        // Службы без известного состояния здесь не считаем остановленными.
        val stopped = SectionState(
            services.data?.filter { it.enabled != false && it.running == false },
            services.error, services.loading, services.updatedAt,
        )
        section("Остановленные службы", stopped, "Все включённые службы работают.") {
            ServiceCard(it, if (on) {{ vm.actions.propose(vm.serviceRestart(it)) }} else null)
        }
    }
}

@Composable
private fun Usage(label: String, percent: Double?) {
    if (percent == null) return
    Column(Modifier.padding(top = 8.dp)) {
        Row {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(formatPercent(percent), style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(4.dp))
        val health = when { percent >= 90 -> Health.DOWN; percent >= 75 -> Health.WARNING; else -> Health.OK }
        LinearProgressIndicator(
            progress = { (percent / 100).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(), color = health.color(), drawStopIndicator = {},
        )
    }
}

@Composable
private fun GatewayCard(g: Gateway) = InfoCard {
    TitleRow(g.name, gatewayStatus(g), g.health.color())
    Labeled("Проверяет", g.monitorIp)
    Labeled("Задержка", g.delayMs?.let { d ->
        "${formatNumber(d)} мс" + (g.stddevMs?.let { " ± ${formatNumber(it)}" } ?: "")
    })
    Labeled("Потери", g.lossPercent?.let(::formatPercent))
}

private fun gatewayStatus(g: Gateway) = when (g.health) {
    Health.OK -> "Работает"
    Health.DOWN -> "Недоступен"
    Health.WARNING -> when {
        "loss" in g.status.orEmpty() -> "Потери пакетов"
        "delay" in g.status.orEmpty() -> "Высокая задержка"
        else -> g.status ?: "Внимание"
    }
    Health.UNKNOWN -> "Нет данных"
}

@Composable
fun ServicesScreen(vm: DashboardViewModel) {
    val s = vm.services.collect()
    val on = vm.actionsOn()
    RefreshableList(s.loading, vm.services::refresh) {
        section(null, s, "Службы не найдены.") { ServiceCard(it, if (on) {{ vm.actions.propose(vm.serviceRestart(it)) }} else null) }
    }
}

/** true, если сохранён ключ для действий. */
@Composable
private fun DashboardViewModel.actionsOn(): Boolean = actionsEnabled.collectAsState().value

@Composable
private fun ServiceCard(s: ServiceInfo, onRestart: (() -> Unit)?) = InfoCard {
    val (text, health) = when {
        s.running == true -> "Работает" to Health.OK
        s.enabled == false -> "Выключена" to Health.UNKNOWN
        s.running == false -> "Остановлена" to Health.DOWN
        else -> "Нет данных" to Health.UNKNOWN
    }
    TitleRow(s.name, text, health.color())
    if (s.description != s.name) Muted(s.description)
    if (onRestart != null && s.enabled != false) ActionButton("Перезапустить", onRestart)
}

@Composable
fun NetworkScreen(vm: DashboardViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val on = vm.actionsOn()
    Column {
        Tabs(listOf("Интерфейсы", "Аренды DHCP"), tab) { tab = it }
        if (tab == 0) {
            val s = vm.interfaces.collect()
            if (on) {
                // Для списка того, что затронет выключение интерфейса.
                vm.routingGateways.collect(); vm.rules.collect(); vm.leases.collect()
            }
            RefreshableList(s.loading, vm.interfaces::refresh) {
                section(null, s, "Интерфейсы не найдены.") {
                    InterfaceCard(it, if (on) {{ vm.actions.propose(vm.interfaceToggle(it)) }} else null)
                }
            }
        } else {
            val s = vm.leases.collect()
            // Названия вроде «HOME» вместо внутренних «opt6». Если прав на интерфейсы нет, остаются внутренние.
            val names = vm.interfaces.collect().data.orEmpty().associate { it.id to it.title }
            var query by rememberSaveable { mutableStateOf("") }
            var manual by remember { mutableStateOf(false) }
            val shown = s.filtered(query) {
                listOf(it.ip, it.mac, it.hostname, it.description, it.networkInterface?.let { i -> names[i] ?: i })
            }
            RefreshableList(s.loading, vm.leases::refresh) {
                item { SearchField(query, { query = it }, "Имя, IP или MAC") }
                if (on) item { ActionButton("Разбудить по MAC") { vm.interfaces.loadOnce(); manual = true } }
                section(null, shown, if (query.isBlank()) "Аренд нет." else "Ничего не найдено.") { l ->
                    LeaseCard(l, l.networkInterface?.let { names[it] ?: it }, if (on && l.mac != null) {{
                        vm.actions.propose(vm.wakeOnLan(l.networkInterface, l.mac, l.hostname ?: l.description ?: l.ip))
                    }} else null)
                }
            }
            if (manual) WakeDialog(
                vm.interfaces.state.collectAsState().value.data.orEmpty(),
                onSubmit = { iface, mac -> manual = false; vm.actions.propose(vm.wakeOnLan(iface, mac, null)) },
                onDismiss = { manual = false },
            )
        }
    }
}

@Composable
private fun InterfaceCard(i: NetInterface, onToggle: (() -> Unit)?) = InfoCard {
    val status = when {
        i.enabled == false -> "Выключен"
        i.health == Health.OK -> "Работает"
        i.health == Health.DOWN -> if (i.status == "no carrier") "Нет линка" else "Не работает"
        else -> i.status ?: "Нет данных"
    }
    TitleRow(i.title, status, i.health.color())
    Labeled("Устройство", i.device)
    Labeled("IPv4", i.ipv4)
    Labeled("IPv6", i.ipv6)
    Labeled("MAC", i.mac)
    Labeled("Скорость", i.media)
    Labeled("Трафик", traffic(i.bytesIn, i.bytesOut))
    Labeled("Ошибки", i.errors.takeIf { it > 0 }?.toString())
    if (onToggle != null && i.enabled != null) ActionButton(if (i.enabled) "Выключить" else "Включить", onToggle)
}

@Composable
private fun LeaseCard(l: DhcpLease, networkInterface: String?, onWake: (() -> Unit)?) = InfoCard {
    val (status, health) = when {
        l.online == null -> null to Health.UNKNOWN
        // ISC и Kea пишут состояние по-разному: «online», «active/online», «idle/offline».
        "online" in l.online.lowercase() -> "В сети" to Health.OK
        else -> "Не в сети" to Health.UNKNOWN
    }
    TitleRow(l.hostname ?: l.description ?: l.ip, status, health.color())
    Labeled("IP", l.ip)
    Labeled("MAC", l.mac)
    Labeled("Описание", l.description?.takeIf { l.hostname != null })
    Labeled("Интерфейс", networkInterface)
    Labeled("Тип", when (l.active) {
        "static" -> "Статическая"; "active" -> "Активная"; "expired" -> "Истекла"; else -> l.active
    })
    Labeled("До", l.ends)
    if (onWake != null) ActionButton("Разбудить", onWake)
}

@Composable
fun VpnScreen(vm: DashboardViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val on = vm.actionsOn()
    Column {
        Tabs(listOf("OpenVPN", "IPsec", "WireGuard"), tab) { tab = it }
        when (tab) {
            0 -> {
                val servers = vm.openVpnServers.collect()
                val clients = vm.openVpnClients.collect()
                RefreshableList(servers.loading || clients.loading, {
                    vm.openVpnServers.refresh(); vm.openVpnClients.refresh()
                }) {
                    section("Серверы", servers, "Серверы не настроены.") { srv ->
                        OpenVpnServerCard(srv, if (on) {{ c -> vm.actions.propose(vm.openVpnDisconnect(srv, c)) }} else null)
                    }
                    section("Клиенты", clients, "Клиенты не настроены.") { OpenVpnClientCard(it) }
                }
            }
            1 -> {
                val s = vm.ipsec.collect()
                RefreshableList(s.loading, vm.ipsec::refresh) {
                    section(null, s, "Активных туннелей нет.") { IpsecCard(it) }
                }
            }
            else -> {
                val s = vm.wireGuard.collect()
                RefreshableList(s.loading, vm.wireGuard::refresh) {
                    section(null, s, "Туннели не настроены.") { WireGuardCard(it) }
                }
            }
        }
    }
}

@Composable
private fun OpenVpnServerCard(s: OpenVpnServer, onDisconnect: ((OpenVpnConnection) -> Unit)?) = InfoCard {
    TitleRow(s.name, null, Health.UNKNOWN.color())
    Labeled("Порт", s.port)
    if (s.clients.isEmpty()) Muted("Подключённых клиентов нет.") else Labeled("Подключено", "${s.clients.size}")
    s.clients.forEach { c ->
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(c.name, style = MaterialTheme.typography.titleSmall)
        Labeled("Откуда", c.remote)
        Labeled("Адрес в VPN", c.virtualAddresses.joinToString("\n"))
        Labeled("С", c.since)
        Labeled("Трафик", traffic(c.bytesIn, c.bytesOut))
        if (onDisconnect != null) ActionButton("Отключить") { onDisconnect(c) }
    }
}

@Composable
private fun OpenVpnClientCard(c: OpenVpnClient) = InfoCard {
    TitleRow(c.name, when (c.health) {
        Health.OK -> "Подключён"; Health.DOWN -> "Отключён"; Health.WARNING -> "Подключается"
        Health.UNKNOWN -> "Нет данных"
    }, c.health.color())
    Labeled("Состояние", c.status)
    Labeled("Сервер", c.remote)
    Labeled("Адрес в VPN", c.virtualAddresses.joinToString("\n"))
    Labeled("С", c.since)
}

@Composable
private fun IpsecCard(t: IpsecTunnel) = InfoCard {
    TitleRow(t.id, if (t.health == Health.OK) "Установлен" else t.state ?: "Нет данных", t.health.color())
    Labeled("Локально", t.local)
    Labeled("Удалённо", t.remote)
    Labeled("Шифрование", listOfNotNull(t.ikeVersion?.let { "IKEv$it" }, t.encryption).joinToString(", "))
    Labeled("Установлен", t.establishedSeconds?.takeIf { it > 0 }?.let { "${formatDuration(it)} назад" })
    t.children.forEach { c ->
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(c.name, style = MaterialTheme.typography.titleSmall)
        Labeled("Сети", c.localNetworks.joinToString("\n") + "\n↔ " + c.remoteNetworks.joinToString("\n"))
        Labeled("Трафик", traffic(c.bytesIn, c.bytesOut))
    }
}

@Composable
private fun WireGuardCard(t: WireGuardTunnel) = InfoCard {
    TitleRow(listOfNotNull(t.name, t.description).joinToString(" · "), when (t.health) {
        Health.OK -> "Работает"; Health.DOWN -> "Не работает"; else -> "Нет данных"
    }, t.health.color())
    Labeled("Порт", t.listenPort)
    if (t.peers.isEmpty()) Muted("Пиров нет.")
    t.peers.forEach { p ->
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(p.title, style = MaterialTheme.typography.titleSmall)
        Labeled("Откуда", p.endpoint)
        Labeled("Сети", p.allowedIps.joinToString("\n"))
        Labeled("Рукопожатие", p.latestHandshake?.let { formatAgo(it) } ?: "не было")
        Labeled("Трафик", traffic(p.bytesIn, p.bytesOut))
    }
}

@Composable
fun FirewallScreen(vm: DashboardViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column {
        Tabs(listOf("Правила", "Алиасы", "Журнал"), tab) { tab = it }
        when (tab) { 0 -> RulesTab(vm); 1 -> AliasesTab(vm); else -> LogTab(vm) }
    }
}

@Composable
private fun RulesTab(vm: DashboardViewModel) {
    val s = vm.rules.collect()
    // Названия вроде «LAN» вместо внутренних «lan» и «opt1». Если прав на интерфейсы нет, остаются внутренние.
    val names = vm.interfaces.collect().data.orEmpty().associate { it.id to it.title }
    var query by rememberSaveable { mutableStateOf("") }
    val shown = s.filtered(query) {
        listOf(it.description, it.source, it.destination, it.protocol) + it.interfaces.map { i -> names[i] ?: i }
    }
    val groups = shown.data.orEmpty().groupBy { r ->
        if (r.floating) "Плавающие" else r.interfaces.joinToString { names[it] ?: it }
    }
    val on = vm.actionsOn()
    RefreshableList(s.loading, { vm.rules.refresh(); vm.interfaces.refresh() }) {
        item { SearchField(query, { query = it }, "Описание или адрес") }
        status(null, shown)
        if (shown.data?.isEmpty() == true) item { Muted(if (query.isBlank()) "Правил нет." else "Ничего не найдено.") }
        groups.forEach { (title, rules) ->
            section(title, SectionState(rules), "") { RuleCard(it, if (on) {{ vm.actions.propose(vm.ruleToggle(it)) }} else null) }
        }
    }
}

@Composable
private fun RuleCard(r: FirewallRule, onToggle: (() -> Unit)?) = InfoCard {
    val action = r.action.title()
    TitleRow(
        r.description.ifEmpty { "Без описания" },
        if (r.disabled) "Выключено" else action,
        if (r.disabled) Health.UNKNOWN.color() else r.action.color(),
    )
    if (r.disabled) Labeled("Действие", action)
    Labeled("Протокол", listOfNotNull(r.ipVersion, r.protocol?.uppercase() ?: "любой").joinToString(", "))
    Labeled("Откуда", r.source)
    Labeled("Куда", r.destination)
    Labeled("Шлюз", r.gateway)
    if (r.logged) Muted("Записывается в журнал")
    if (onToggle != null) ActionButton(if (r.disabled) "Включить" else "Выключить", onToggle)
}

private fun RuleAction.title() = when (this) {
    RuleAction.PASS -> "Разрешить"
    RuleAction.BLOCK -> "Блокировать"
    RuleAction.REJECT -> "Отклонить"
    RuleAction.OTHER -> "Другое"
}

@Composable
private fun AliasesTab(vm: DashboardViewModel) {
    val s = vm.aliases.collect()
    var query by rememberSaveable { mutableStateOf("") }
    val shown = s.filtered(query) { a -> listOf(a.name, a.description) + a.entries.flatMap { listOf(it.value, it.detail) } }
    val on = vm.actionsOn()
    var adding by remember { mutableStateOf<FirewallAlias?>(null) }
    if (on) vm.rules.collect() // Чтобы показать, в скольких правилах используется алиас.
    RefreshableList(s.loading, vm.aliases::refresh) {
        item { SearchField(query, { query = it }, "Имя или адрес") }
        section(null, shown, if (query.isBlank()) "Алиасов нет." else "Ничего не найдено.") { a ->
            AliasCard(
                a,
                onAdd = if (on && a.type in EDITABLE_ALIAS_TYPES) {{ adding = a }} else null,
                onRemove = if (on && a.type in EDITABLE_ALIAS_TYPES) {{ e -> vm.actions.propose(vm.aliasRemove(a, e)) }} else null,
            )
        }
    }
    adding?.let { a ->
        AliasAddDialog(a, onSubmit = { v, d -> adding = null; vm.actions.propose(vm.aliasAdd(a, v, d)) }, onDismiss = { adding = null })
    }
}

/** Типы, записи которых приложение умеет проверять. URL-алиасы и таблицы меняются только в веб-интерфейсе. */
private val EDITABLE_ALIAS_TYPES = setOf("host", "network", "port")

@Composable
private fun AliasCard(a: FirewallAlias, onAdd: (() -> Unit)?, onRemove: ((AliasEntry) -> Unit)?) {
    var expanded by rememberSaveable(a.name) { mutableStateOf(false) }
    InfoCard {
        TitleRow(a.name, null, Health.UNKNOWN.color())
        if (a.description.isNotEmpty()) Muted(a.description)
        Labeled("Тип", when (a.type) { "host" -> "Адреса"; "network" -> "Сети"; "port" -> "Порты"; else -> a.type })
        val visible = if (expanded) a.entries else a.entries.take(COLLAPSED_ENTRIES)
        visible.forEach { e ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(listOfNotNull(e.value, e.detail).joinToString("  ·  "), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (onRemove != null) IconButton({ onRemove(e) }) { Icon(Icons.Default.Close, "Убрать ${e.value}") }
            }
        }
        if (a.entries.isEmpty()) Muted("Записей нет.")
        if (a.entries.size > COLLAPSED_ENTRIES) TextButton({ expanded = !expanded }) {
            Text(if (expanded) "Свернуть" else "Показать все: ${a.entries.size}")
        }
        if (onAdd != null) ActionButton("Добавить", onAdd)
    }
}

private const val COLLAPSED_ENTRIES = 5

@Composable
private fun LogTab(vm: DashboardViewModel) {
    val s = vm.log.collect()
    var query by rememberSaveable { mutableStateOf("") }
    var blockedOnly by rememberSaveable { mutableStateOf(false) }
    // Чтобы показать описание правила рядом с записью журнала.
    val rules = vm.rules.collect().data.orEmpty()
        .mapNotNull { r -> r.tracker?.let { it to r.description } }.toMap()
    val shown = s.filtered(query) { listOf(it.raw) }.let { st ->
        if (blockedOnly) st.copy(data = st.data?.filter { it.action == RuleAction.BLOCK || it.action == RuleAction.REJECT })
        else st
    }
    RefreshableList(s.loading, vm.log::refresh) {
        item { SearchField(query, { query = it }, "Адрес, порт или интерфейс") }
        item { FilterChip(blockedOnly, { blockedOnly = !blockedOnly }, { Text("Только блокировки") }) }
        section(null, shown, "Записей нет.") { LogCard(it, it.tracker?.let(rules::get)) }
        if (s.data != null) item { Muted("Показаны последние записи, не больше ${DashboardViewModel.LOG_LIMIT}.") }
    }
}

@Composable
private fun LogCard(e: LogEntry, rule: String?) = InfoCard {
    if (e.source == null) {
        Text(e.raw, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        return@InfoCard
    }
    TitleRow(e.time ?: "Без времени", when (e.action) {
        RuleAction.PASS -> "Разрешено"; RuleAction.BLOCK -> "Заблокировано"
        RuleAction.REJECT -> "Отклонено"; RuleAction.OTHER -> "Другое"
    }, e.action.color())
    Labeled("Откуда", e.source)
    Labeled("Куда", e.destination)
    Labeled("Интерфейс", listOfNotNull(e.device, when (e.direction) { "in" -> "входящий"; "out" -> "исходящий"; else -> null },
        e.protocol?.uppercase()).joinToString(", "))
    Labeled("Правило", rule)
}

private fun traffic(received: Long, sent: Long) = "↓ ${formatBytes(received)}  ↑ ${formatBytes(sent)}"

private fun <T> SectionState<List<T>>.filtered(query: String, fields: (T) -> List<String?>): SectionState<List<T>> {
    val q = query.trim()
    if (q.isEmpty()) return this
    return copy(data = data?.filter { row -> fields(row).any { it?.contains(q, ignoreCase = true) == true } })
}
