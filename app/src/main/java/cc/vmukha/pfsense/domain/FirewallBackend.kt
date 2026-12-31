package cc.vmukha.pfsense.domain

/**
 * Граница между экранами и API. Сейчас реализация одна, поверх пакета pfREST.
 * Официальный API Netgate можно добавить второй реализацией, не меняя экраны.
 */
interface FirewallBackend {
    /** Версия pfSense. Первый запрос после ввода ключа, он же проверка подключения. */
    suspend fun version(): String
    suspend fun system(): SystemInfo
    suspend fun interfaces(): List<NetInterface>
    /** Включён ли интерфейс, по внутреннему имени. Берётся из настроек, а не из статуса. */
    suspend fun interfaceStates(): Map<String, Boolean>
    suspend fun gateways(): List<Gateway>
    suspend fun services(): List<ServiceInfo>
    suspend fun dhcpLeases(): List<DhcpLease>
    suspend fun openVpnServers(): List<OpenVpnServer>
    suspend fun openVpnClients(): List<OpenVpnClient>
    suspend fun ipsecTunnels(): List<IpsecTunnel>
    suspend fun wireGuardTunnels(): List<WireGuardTunnel>
    suspend fun rules(): List<FirewallRule>
    suspend fun aliases(): List<FirewallAlias>
    /** Последние записи журнала, новые сверху. */
    suspend fun firewallLog(limit: Int): List<LogEntry>
    /** Шлюзы из настроек маршрутизации: нужны, чтобы показать, что затронет выключение интерфейса. */
    suspend fun gatewayInterfaces(): List<GatewayInterface>
}

sealed class BackendException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class Unauthorized : BackendException("pfSense отклонил ключ API или логин и пароль. Проверьте их и создайте подключение заново.")
    class Forbidden(val privilege: String?) : BackendException(
        if (privilege != null) "Нет прав. Пользователю ключа нужна привилегия $privilege."
        else "Доступ запрещён настройками REST API на pfSense."
    )
    class MissingPackage : BackendException("Пакет не установлен на pfSense.")
    class NotFound : BackendException("REST API не найден по этому адресу. Проверьте адрес и установлен ли пакет pfREST.")
    class Network(message: String, cause: Throwable) : BackendException(message, cause)
    class Server(message: String) : BackendException(message)
    /** Действие не выполнено, потому что проверка перед записью не прошла. На pfSense ничего не изменено. */
    class Refused(message: String) : BackendException(message)
    /** Запись прошла, но проверка после неё не подтвердила результат. */
    class Unverified(message: String) : BackendException(message)
}
