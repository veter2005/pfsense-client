package cc.vmukha.pfsense.data.pfrest

import cc.vmukha.pfsense.domain.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject

/**
 * Действия поверх pfREST.
 *
 * Правила, алиасы и интерфейсы pfREST сначала записывает в конфигурацию, а применяет отдельным запросом apply.
 * Apply применяет все ожидающие изменения сразу, поэтому, если на pfSense уже есть чужие неприменённые
 * изменения, действие отменяется: приложение не должно применить то, чего пользователь не видел.
 *
 * id объектов в pfREST — это порядковый номер, который сдвигается при изменении списка. Поэтому объект
 * ищется по постоянному признаку (tracker правила, имя алиаса, имя интерфейса), а перед записью
 * перечитывается по id и сверяется ещё раз.
 */
class PfRestActions(
    private val api: PfRestActionsApi,
    private val applyPollMillis: Long = 1000,
    private val applyPolls: Int = 10,
) : FirewallActions {

    override suspend fun verify() {
        step("api-v2-firewall-apply-get") { api.firewallApplyStatus() }
    }

    override suspend fun setRuleDisabled(tracker: Long, disabled: Boolean): ActionResult {
        ensureFirewallClean()
        val found = step("api-v2-firewall-rules-get") { api.rules().data }.filter { it.tracker == tracker }
        val id = when (found.size) {
            0 -> refuse("Правило не найдено: его удалили или изменили. Обновите список.")
            1 -> found[0].id ?: refuse("pfREST не вернул id правила.")
            else -> refuse("Найдено несколько правил с одним идентификатором. Измените правило в веб-интерфейсе.")
        }
        val current = step("api-v2-firewall-rule-get") { api.rule(id).data }
        if (current.tracker != tracker) refuse("Порядок правил изменился во время проверки. Обновите список и попробуйте снова.")
        val title = current.descr.text() ?: "без описания"
        if ((current.disabled ?: false) == disabled) {
            return ActionResult(if (disabled) "Правило уже выключено." else "Правило уже включено.", listOf("Правило: $title"))
        }
        val updated = step("api-v2-firewall-rule-patch") { api.patchRule(RulePatchDto(id, disabled)).data }
        if (updated.tracker != tracker) unverified(
            "pfSense изменил не то правило. Изменение не применено: откройте Firewall → Rules и отмените его."
        )
        val apply = applyFirewall()
        val after = step("api-v2-firewall-rule-get") { api.rule(id).data }
        if (after.tracker != tracker || (after.disabled ?: false) != disabled) {
            unverified("После применения правило в другом состоянии. Проверьте его в веб-интерфейсе.")
        }
        return ActionResult(if (disabled) "Правило выключено." else "Правило включено.", listOf("Правило: $title") + apply)
    }

    override suspend fun addAliasEntry(alias: String, expected: List<String>, value: String, detail: String?): ActionResult =
        changeAlias(alias, expected) { a ->
            val v = value.trim()
            if (!Safety.validAliasValue(a.type.orEmpty(), v)) refuse("«$v» не подходит для алиаса типа ${a.type}.")
            if (v in a.address.orEmpty()) refuse("$v уже есть в алиасе $alias.")
            val details = padded(a)
            Triple(a.address.orEmpty() + v, details + detail?.trim().orEmpty(), "Добавлено: $v")
        }

    override suspend fun removeAliasEntry(alias: String, expected: List<String>, value: String): ActionResult =
        changeAlias(alias, expected) { a ->
            val index = a.address.orEmpty().indexOf(value)
            if (index < 0) refuse("$value уже нет в алиасе $alias.")
            val details = padded(a)
            Triple(
                a.address.orEmpty().filterIndexed { i, _ -> i != index },
                details.filterIndexed { i, _ -> i != index },
                "Удалено: $value",
            )
        }

    private fun padded(a: AliasRefDto): List<String> {
        val n = a.address.orEmpty().size
        return List(n) { a.detail?.getOrNull(it).orEmpty() }
    }

    private suspend fun changeAlias(
        alias: String,
        expected: List<String>,
        change: (AliasRefDto) -> Triple<List<String>, List<String>, String>,
    ): ActionResult {
        ensureFirewallClean()
        val found = step("api-v2-firewall-aliases-get") { api.aliases().data }.filter { it.name == alias }
        val id = found.singleOrNull()?.id ?: refuse("Алиас $alias не найден. Обновите список.")
        val current = step("api-v2-firewall-alias-get") { api.alias(id).data }
        if (current.name != alias) refuse("Список алиасов изменился во время проверки. Обновите его и попробуйте снова.")
        if (current.address.orEmpty() != expected) refuse("Алиас $alias изменился после загрузки. Обновите список и проверьте его.")
        val (address, detail, line) = change(current)
        val updated = step("api-v2-firewall-alias-patch") { api.patchAlias(AliasPatchDto(id, address, detail)).data }
        if (updated.name != alias) unverified(
            "pfSense изменил не тот алиас. Изменение не применено: откройте Firewall → Aliases и отмените его."
        )
        val apply = applyFirewall()
        val after = step("api-v2-firewall-alias-get") { api.alias(id).data }
        if (after.name != alias || after.address.orEmpty() != address) {
            unverified("После применения алиас $alias выглядит иначе, чем ожидалось. Проверьте его в веб-интерфейсе.")
        }
        return ActionResult("Алиас $alias изменён.", listOf(line) + apply)
    }

    override suspend fun restartService(name: String): ActionResult {
        val found = step("api-v2-status-services-get") { api.services().data }.filter { it.name == name }
        val id = found.singleOrNull()?.id ?: refuse("Служба $name не найдена или их несколько. Обновите список.")
        step("api-v2-status-service-post") { api.serviceAction(ServiceActionDto(id, name, "restart")) }
        val after = step("api-v2-status-services-get") { api.services().data }.firstOrNull { it.name == name }
        val state = when (after?.status) {
            true -> "Служба работает."
            false -> "Служба не запустилась. Проверьте журнал pfSense."
            null -> "Состояние службы после перезапуска неизвестно."
        }
        return ActionResult("Служба $name перезапущена.", listOf(state))
    }

    override suspend fun disconnectOpenVpn(server: String, client: OpenVpnConnection): ActionResult {
        val servers = step("api-v2-status-openvpn-servers-get") { api.openVpnServers().data }
        val matches = matchConnections(servers, server, client)
        val (serverId, connectionId) = when (matches.size) {
            0 -> refuse("Клиент ${client.name} уже отключён.")
            1 -> matches[0]
            else -> refuse("Найдено несколько одинаковых подключений ${client.name}. Отключите нужное в веб-интерфейсе.")
        }
        step("api-v2-status-openvpn-server-connection-delete") { api.killOpenVpnConnection(serverId, connectionId) }
        val left = matchConnections(step("api-v2-status-openvpn-servers-get") { api.openVpnServers().data }, server, client)
        val details = if (left.isEmpty()) listOf("Подключения больше нет в списке.")
        else listOf("Клиент снова в списке: возможно, он сразу переподключился.")
        return ActionResult("Клиент ${client.name} отключён.", details)
    }

    /** Пары (id сервера, номер подключения). Номер считается по исходному списку, вместе с пустыми записями. */
    private fun matchConnections(servers: List<OpenVpnServerRefDto>, server: String, client: OpenVpnConnection) =
        servers.filter { (it.name.text() ?: "OpenVPN") == server }.flatMap { s ->
            s.conns.orEmpty().withIndex().filter { (_, c) ->
                val name = c.commonName.text()?.takeIf { it != "UNDEF" } ?: c.userName.text() ?: "Без имени"
                name == client.name && c.remoteHost.text() == client.remote && c.connectTime.text() == client.since
            }.mapNotNull { (index, _) -> s.id?.let { it to index } }
        }

    override suspend fun wakeOnLan(networkInterface: String, mac: String): ActionResult {
        val normalized = Safety.normalizeMac(mac) ?: refuse("MAC-адрес $mac записан неверно.")
        if (networkInterface.isBlank()) refuse("Не указан интерфейс.")
        step("api-v2-services-wake-on-lan-send-post") { api.wakeOnLan(WakeOnLanDto(networkInterface, normalized)) }
        return ActionResult(
            "Пакет Wake-on-LAN отправлен.",
            listOf("MAC: $normalized", "Проверить, включилось ли устройство, приложение не может."),
        )
    }

    override suspend fun setInterfaceEnabled(id: String, enabled: Boolean): ActionResult {
        val pending = step("api-v2-interface-apply-get") { api.interfaceApplyStatus().data }
        if (pending.applied != true) refuse(
            "На pfSense есть неприменённые изменения интерфейсов" + listed(pending.pendingInterfaces) +
                ". Примените или отмените их в веб-интерфейсе: приложение не применяет чужие изменения."
        )
        val listed = step("api-v2-interfaces-get") { api.interfaces().data }.filter { it.id == id }
        val device = listed.singleOrNull()?.device ?: refuse("Интерфейс $id не найден. Обновите список.")
        val current = step("api-v2-interface-get") { api.networkInterface(id).data }
        if (current.id != id || current.device != device) refuse("Интерфейсы изменились во время проверки. Обновите список.")
        val title = current.descr.text() ?: id
        if ((current.enable ?: false) == enabled) {
            return ActionResult(if (enabled) "$title уже включён." else "$title уже выключен.")
        }
        val updated = step("api-v2-interface-patch") { api.patchInterface(InterfacePatchDto(id, enabled)).data }
        if (updated.id != id || updated.device != device) unverified(
            "pfSense изменил не тот интерфейс. Изменение не применено: откройте Interfaces и отмените его."
        )
        step("api-v2-interface-apply-post") { api.interfaceApply(JsonObject(emptyMap())) }
        val applied = poll { step("api-v2-interface-apply-get") { api.interfaceApplyStatus().data }.applied == true }
        val after = step("api-v2-interface-get") { api.networkInterface(id).data }
        if ((after.enable ?: false) != enabled) unverified("После применения $title в другом состоянии. Проверьте его в веб-интерфейсе.")
        return ActionResult(
            if (enabled) "$title включён." else "$title выключен.",
            listOf(if (applied) "Изменение применено." else "pfSense ещё применяет изменение. Обновите список через минуту."),
        )
    }

    private suspend fun ensureFirewallClean() {
        val status = step("api-v2-firewall-apply-get") { api.firewallApplyStatus().data }
        if (status.applied != true) refuse(
            "На pfSense есть неприменённые изменения файрвола" + listed(status.pendingSubsystems) +
                ". Примените или отмените их в веб-интерфейсе: приложение не применяет чужие изменения."
        )
    }

    /** Применяет изменения файрвола и ждёт, пока pfSense сообщит, что ожидающих изменений нет. */
    private suspend fun applyFirewall(): List<String> {
        step("api-v2-firewall-apply-post") { api.firewallApply(JsonObject(emptyMap())) }
        val applied = poll { step("api-v2-firewall-apply-get") { api.firewallApplyStatus().data }.applied == true }
        return listOf(if (applied) "Изменение применено." else "pfSense ещё применяет изменение. Обновите список через минуту.")
    }

    private suspend fun poll(done: suspend () -> Boolean): Boolean {
        repeat(applyPolls) { attempt ->
            if (done()) return true
            if (attempt < applyPolls - 1) delay(applyPollMillis)
        }
        return false
    }

    private fun listed(items: List<String>?): String {
        val names = items.orEmpty().filter { it.isNotBlank() }
        return if (names.isEmpty()) "" else " (${names.joinToString()})"
    }

    private suspend fun <T> step(privilege: String, block: suspend () -> T): T = try {
        pfRestCall(privilege, block)
    } catch (e: BackendException.Unauthorized) {
        throw BackendException.Refused("pfSense отклонил ключ или пароль для действий. Проверьте их в настройках действий.")
    }
}

private fun refuse(message: String): Nothing = throw BackendException.Refused(message)
private fun unverified(message: String): Nothing = throw BackendException.Unverified(message)
