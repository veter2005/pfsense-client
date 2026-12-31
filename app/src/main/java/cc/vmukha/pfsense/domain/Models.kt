package cc.vmukha.pfsense.domain

/** Модели экранов. Не зависят от конкретного API: их заполняет реализация [FirewallBackend]. */

data class SystemInfo(
    val platform: String?,
    val uptime: String?,
    val cpuModel: String?,
    val cpuCount: Int?,
    val loadAverage: List<Double>,
    val cpuUsage: Double?,
    val memoryUsage: Double?,
    val swapUsage: Double?,
    val diskUsage: Double?,
    val temperatureC: Double?,
)

enum class Health { OK, WARNING, DOWN, UNKNOWN }

data class NetInterface(
    val id: String,
    val title: String,
    val device: String?,
    /** null — состояние неизвестно: нет прав на настройки интерфейсов. */
    val enabled: Boolean?,
    val health: Health,
    val status: String?,
    val ipv4: String?,
    val ipv6: String?,
    val mac: String?,
    val media: String?,
    val bytesIn: Long,
    val bytesOut: Long,
    val errors: Long,
)

data class Gateway(
    val name: String,
    val health: Health,
    val status: String?,
    val monitorIp: String?,
    val delayMs: Double?,
    val stddevMs: Double?,
    val lossPercent: Double?,
)

data class ServiceInfo(val name: String, val description: String, val enabled: Boolean?, val running: Boolean?)

data class DhcpLease(
    val ip: String,
    val mac: String?,
    val hostname: String?,
    val description: String?,
    val networkInterface: String?,
    val active: String?,
    val online: String?,
    val ends: String?,
)

data class OpenVpnServer(val name: String, val mode: String?, val port: String?, val clients: List<OpenVpnConnection>)

data class OpenVpnConnection(
    val name: String,
    val remote: String?,
    val virtualAddresses: List<String>,
    val bytesIn: Long,
    val bytesOut: Long,
    val since: String?,
)

data class OpenVpnClient(
    val name: String,
    val health: Health,
    val status: String?,
    val remote: String?,
    val virtualAddresses: List<String>,
    val since: String?,
)

data class IpsecTunnel(
    val id: String,
    val health: Health,
    val state: String?,
    val local: String?,
    val remote: String?,
    val ikeVersion: Int?,
    val encryption: String?,
    val establishedSeconds: Long?,
    val children: List<IpsecChild>,
)

data class IpsecChild(
    val name: String,
    val state: String?,
    val localNetworks: List<String>,
    val remoteNetworks: List<String>,
    val bytesIn: Long,
    val bytesOut: Long,
)

data class WireGuardTunnel(
    val name: String,
    val description: String?,
    val health: Health,
    val listenPort: String?,
    val peers: List<WireGuardPeer>,
)

data class WireGuardPeer(
    val title: String,
    val endpoint: String?,
    val allowedIps: List<String>,
    /** Unix-время в секундах; null, если рукопожатия ещё не было. */
    val latestHandshake: Long?,
    val bytesIn: Long,
    val bytesOut: Long,
)

enum class RuleAction { PASS, BLOCK, REJECT, OTHER }

data class FirewallRule(
    /** Постоянный идентификатор правила; порядковый id из API для этого не годится. */
    val tracker: Long?,
    val action: RuleAction,
    val interfaces: List<String>,
    val floating: Boolean,
    val ipVersion: String,
    val protocol: String?,
    val source: String,
    val destination: String,
    val description: String,
    val disabled: Boolean,
    val logged: Boolean,
    val gateway: String?,
)

data class AliasEntry(val value: String, val detail: String?)

data class FirewallAlias(val name: String, val type: String, val description: String, val entries: List<AliasEntry>)

data class LogEntry(
    val raw: String,
    val time: String?,
    val action: RuleAction,
    val direction: String?,
    val device: String?,
    val protocol: String?,
    val source: String?,
    val destination: String?,
    val tracker: Long?,
)

data class GatewayInterface(val name: String, val networkInterface: String)
