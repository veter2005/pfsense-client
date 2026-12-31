package cc.vmukha.pfsense.domain

/**
 * Действия версии 0.2. Выполняются отдельным ключом от отдельного пользователя pfSense.
 *
 * Каждая реализация перед записью заново читает объект и сверяет его с тем, что видел пользователь,
 * а после записи читает ещё раз и проверяет результат. Если что-то не сходится, бросает
 * [BackendException.Refused] (ничего не изменено) или [BackendException.Unverified] (изменено, но не подтверждено).
 */
interface FirewallActions {
    /** Проверяет, что ключ принят. Ничего не меняет. */
    suspend fun verify()
    suspend fun setRuleDisabled(tracker: Long, disabled: Boolean): ActionResult
    /** [expected] — адреса алиаса, которые видел пользователь. Если на pfSense они другие, действие отменяется. */
    suspend fun addAliasEntry(alias: String, expected: List<String>, value: String, detail: String?): ActionResult
    suspend fun removeAliasEntry(alias: String, expected: List<String>, value: String): ActionResult
    suspend fun restartService(name: String): ActionResult
    suspend fun disconnectOpenVpn(server: String, client: OpenVpnConnection): ActionResult
    suspend fun wakeOnLan(networkInterface: String, mac: String): ActionResult
    suspend fun setInterfaceEnabled(id: String, enabled: Boolean): ActionResult
}

data class ActionResult(val summary: String, val details: List<String> = emptyList())
