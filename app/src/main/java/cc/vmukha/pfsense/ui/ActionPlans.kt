package cc.vmukha.pfsense.ui

import cc.vmukha.pfsense.domain.*

/** Планы действий. Проверки здесь — только для пользователя; окончательные делает [FirewallActions]. */

private fun DashboardViewModel.interfaceNames(): Map<String, String> =
    interfaces.state.value.data.orEmpty().associate { it.id to it.title }

fun DashboardViewModel.ruleToggle(rule: FirewallRule): ActionPlan {
    val disable = !rule.disabled
    val names = interfaceNames()
    val tracker = rule.tracker
    return ActionPlan(
        title = if (disable) "Выключить правило?" else "Включить правило?",
        lines = listOf(
            rule.description.ifEmpty { "Без описания" },
            "Интерфейс: " + if (rule.floating) "плавающее" else rule.interfaces.joinToString { names[it] ?: it },
            "Откуда: ${rule.source}",
            "Куда: ${rule.destination}",
        ),
        confirm = if (disable) "Выключить" else "Включить",
        warnings = listOfNotNull(Safety.ruleWarning(rule, disable, connectionInterface())),
        blocked = if (tracker == null) "У правила нет постоянного идентификатора, изменить его из приложения нельзя." else null,
        run = { it.setRuleDisabled(tracker!!, disable) },
        after = { rules.refresh(force = true) },
    )
}

private fun DashboardViewModel.aliasUsage(alias: FirewallAlias): String {
    val used = rules.state.value.data?.count { r ->
        listOf(r.source, r.destination).any { field -> field.split(", ", " ").any { it.removePrefix("!") == alias.name } }
    }
    return when (used) {
        null -> "Где используется: неизвестно, правила не загружены"
        0 -> "В правилах не используется"
        else -> "Используется в правилах: $used"
    }
}

fun DashboardViewModel.aliasAdd(alias: FirewallAlias, value: String, detail: String): ActionPlan {
    val v = value.trim()
    val expected = alias.entries.map { it.value }
    return ActionPlan(
        title = "Добавить в ${alias.name}?",
        lines = listOfNotNull(v, detail.trim().ifEmpty { null }?.let { "Описание: $it" }, aliasUsage(alias)),
        confirm = "Добавить",
        blocked = when {
            !Safety.validAliasValue(alias.type, v) -> "«$v» не подходит для алиаса типа «${alias.type}»."
            v in expected -> "$v уже есть в алиасе."
            else -> null
        },
        run = { it.addAliasEntry(alias.name, expected, v, detail.trim().ifEmpty { null }) },
        after = { aliases.refresh(force = true) },
    )
}

fun DashboardViewModel.aliasRemove(alias: FirewallAlias, entry: AliasEntry): ActionPlan {
    val expected = alias.entries.map { it.value }
    return ActionPlan(
        title = "Убрать из ${alias.name}?",
        lines = listOfNotNull(entry.value, entry.detail?.let { "Описание: $it" }, aliasUsage(alias)),
        confirm = "Убрать",
        warnings = listOfNotNull(
            if (expected.size == 1) "Это последняя запись: алиас станет пустым." else null,
        ),
        run = { it.removeAliasEntry(alias.name, expected, entry.value) },
        after = { aliases.refresh(force = true) },
    )
}

fun DashboardViewModel.serviceRestart(service: ServiceInfo) = ActionPlan(
    title = "Перезапустить службу?",
    lines = listOf(service.name, service.description).distinct(),
    confirm = "Перезапустить",
    warnings = listOf("Пока служба перезапускается, она недоступна."),
    run = { it.restartService(service.name) },
    after = { services.refresh(force = true) },
)

fun DashboardViewModel.openVpnDisconnect(server: OpenVpnServer, client: OpenVpnConnection) = ActionPlan(
    title = "Отключить клиента OpenVPN?",
    lines = listOfNotNull(client.name, "Сервер: ${server.name}", client.remote?.let { "Откуда: $it" }),
    confirm = "Отключить",
    warnings = listOf(
        "Клиент может сразу подключиться снова: отключение его не блокирует.",
        "Если телефон подключён к pfSense через этот сервер, связь пропадёт.",
    ),
    run = { it.disconnectOpenVpn(server.name, client) },
    after = { openVpnServers.refresh(force = true) },
)

fun DashboardViewModel.wakeOnLan(networkInterface: String?, mac: String?, label: String?): ActionPlan {
    val normalized = mac?.let(Safety::normalizeMac)
    val names = interfaceNames()
    return ActionPlan(
        title = "Разбудить устройство?",
        lines = listOfNotNull(label, "MAC: ${normalized ?: mac.orEmpty()}", networkInterface?.let { "Интерфейс: ${names[it] ?: it}" }),
        confirm = "Отправить",
        blocked = when {
            normalized == null -> "MAC-адрес не указан или записан неверно."
            networkInterface.isNullOrBlank() -> "Не указан интерфейс, в который отправить пакет."
            else -> null
        },
        run = { it.wakeOnLan(networkInterface!!, normalized!!) },
    )
}

fun DashboardViewModel.interfaceToggle(target: NetInterface): ActionPlan {
    val enable = target.enabled == false
    val connection = connectionInterface()
    val affected = if (enable) emptyList() else buildList {
        val gw = routingGateways.state.value
        add(when {
            gw.data != null -> gw.data.filter { it.networkInterface == target.id }.map { it.name }
                .let { if (it.isEmpty()) "Шлюзов на интерфейсе нет" else "Шлюзы: ${it.joinToString()}" }
            gw.error != null -> "Шлюзы: не удалось загрузить (${gw.error})"
            else -> "Шлюзы: ещё загружаются"
        })
        rules.state.value.data?.count { target.id in it.interfaces }?.let { add("Правил на интерфейсе: $it") }
        leases.state.value.data?.count { it.networkInterface == target.id }?.let { add("Аренд DHCP на интерфейсе: $it") }
        add("VPN и службы, привязанные к интерфейсу, перестанут на нём работать.")
    }
    return ActionPlan(
        title = if (enable) "Включить ${target.title}?" else "Выключить ${target.title}?",
        lines = listOfNotNull(target.title, target.device?.let { "Устройство: $it" }, target.ipv4, target.ipv6) + affected,
        confirm = if (enable) "Включить" else "Выключить",
        warnings = listOfNotNull(
            if (target.id.lowercase() in Safety.PROTECTED_INTERFACES && allowWanLan.value) "Это ${target.id.uppercase()}: защита снята в настройках." else null,
        ),
        blocked = if (target.enabled == null) "Состояние интерфейса неизвестно: ключу чтения нужна привилегия api-v2-interfaces-get."
        else Safety.interfaceBlock(target, enable, connection, allowWanLan.value),
        run = { it.setInterfaceEnabled(target.id, enable) },
        after = { interfaces.refresh(force = true); gateways.refresh(force = true) },
    )
}
