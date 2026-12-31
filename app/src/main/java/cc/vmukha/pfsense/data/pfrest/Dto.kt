package cc.vmukha.pfsense.data.pfrest

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Ответы pfREST v2. Описаны только нужные экранам поля; их наличие в спецификации проверяет ContractTest.
 * Секреты из ответов (например, preshared_key у WireGuard) намеренно не читаем.
 */

@Serializable
data class Envelope<T>(val data: T)

@Serializable
data class ErrorDto(val message: String? = null, @SerialName("response_id") val responseId: String? = null)

@Serializable
data class SystemVersionDto(val version: String? = null)

@Serializable
data class SystemStatusDto(
    val platform: String? = null,
    val uptime: String? = null,
    @SerialName("cpu_model") val cpuModel: String? = null,
    @SerialName("cpu_count") val cpuCount: Int? = null,
    @SerialName("cpu_load_avg") val cpuLoadAvg: List<Double>? = null,
    @SerialName("cpu_usage") val cpuUsage: Double? = null,
    @SerialName("mem_usage") val memUsage: Double? = null,
    @SerialName("swap_usage") val swapUsage: Double? = null,
    @SerialName("disk_usage") val diskUsage: Double? = null,
    @SerialName("temp_c") val tempC: Double? = null,
)

@Serializable
data class InterfaceDto(
    val name: String? = null,
    val descr: String? = null,
    val hwif: String? = null,
    val macaddr: String? = null,
    val enable: Boolean? = null,
    val status: String? = null,
    val ipaddr: String? = null,
    val subnet: String? = null,
    val ipaddrv6: String? = null,
    val subnetv6: String? = null,
    val inerrs: Long? = null,
    val outerrs: Long? = null,
    val inbytes: Long? = null,
    val outbytes: Long? = null,
    val media: String? = null,
)

/**
 * Поле enable из status/interfaces не используем: pfREST v2.11.2 сравнивает булево значение pfSense
 * со строкой и всегда отдаёт false. Состояние берём из настроек интерфейсов.
 */
@Serializable
data class InterfaceConfigDto(val id: String? = null, val enable: Boolean? = null)

@Serializable
data class GatewayDto(
    val name: String? = null,
    val monitorip: String? = null,
    val delay: Double? = null,
    val stddev: Double? = null,
    val loss: Double? = null,
    val status: String? = null,
    val substatus: String? = null,
)

@Serializable
data class ServiceDto(
    val name: String,
    val description: String? = null,
    val enabled: Boolean? = null,
    val status: Boolean? = null,
)

@Serializable
data class DhcpLeaseDto(
    val ip: String? = null,
    val mac: String? = null,
    val hostname: String? = null,
    @SerialName("if") val iface: String? = null,
    val ends: String? = null,
    @SerialName("active_status") val activeStatus: String? = null,
    @SerialName("online_status") val onlineStatus: String? = null,
    val descr: String? = null,
)

@Serializable
data class OpenVpnServerDto(
    val name: String? = null,
    val mode: String? = null,
    val port: String? = null,
    val conns: List<OpenVpnConnectionDto>? = null,
)

@Serializable
data class OpenVpnConnectionDto(
    @SerialName("common_name") val commonName: String? = null,
    @SerialName("user_name") val userName: String? = null,
    @SerialName("remote_host") val remoteHost: String? = null,
    @SerialName("virtual_addr") val virtualAddr: String? = null,
    @SerialName("virtual_addr6") val virtualAddr6: String? = null,
    @SerialName("bytes_recv") val bytesRecv: Long? = null,
    @SerialName("bytes_sent") val bytesSent: Long? = null,
    @SerialName("connect_time") val connectTime: String? = null,
)

@Serializable
data class OpenVpnClientDto(
    val name: String? = null,
    val status: String? = null,
    @SerialName("state_detail") val stateDetail: String? = null,
    @SerialName("connect_time") val connectTime: String? = null,
    @SerialName("virtual_addr") val virtualAddr: String? = null,
    @SerialName("virtual_addr6") val virtualAddr6: String? = null,
    @SerialName("remote_host") val remoteHost: String? = null,
)

@Serializable
data class IpsecSaDto(
    @SerialName("con_id") val conId: String? = null,
    val version: Int? = null,
    val state: String? = null,
    @SerialName("local_host") val localHost: String? = null,
    @SerialName("remote_host") val remoteHost: String? = null,
    @SerialName("encr_alg") val encrAlg: String? = null,
    @SerialName("encr_keysize") val encrKeysize: Int? = null,
    val established: Long? = null,
    @SerialName("child_sas") val childSas: List<IpsecChildSaDto>? = null,
)

@Serializable
data class IpsecChildSaDto(
    val name: String? = null,
    val state: String? = null,
    @SerialName("local_ts") val localTs: List<String>? = null,
    @SerialName("remote_ts") val remoteTs: List<String>? = null,
    @SerialName("bytes_in") val bytesIn: Long? = null,
    @SerialName("bytes_out") val bytesOut: Long? = null,
)

@Serializable
data class WireGuardTunnelDto(
    val name: String? = null,
    val descr: String? = null,
    val status: String? = null,
    @SerialName("listen_port") val listenPort: String? = null,
    val peers: List<WireGuardPeerDto>? = null,
)

@Serializable
data class WireGuardPeerDto(
    @SerialName("public_key") val publicKey: String? = null,
    val descr: String? = null,
    val endpoint: String? = null,
    @SerialName("allowed_ips") val allowedIps: List<String>? = null,
    @SerialName("latest_handshake") val latestHandshake: Long? = null,
    @SerialName("transfer_rx") val transferRx: Long? = null,
    @SerialName("transfer_tx") val transferTx: Long? = null,
)

@Serializable
data class FirewallRuleDto(
    val type: String? = null,
    @SerialName("interface") val interfaces: List<String>? = null,
    val ipprotocol: String? = null,
    val protocol: String? = null,
    val source: String? = null,
    @SerialName("source_port") val sourcePort: String? = null,
    val destination: String? = null,
    @SerialName("destination_port") val destinationPort: String? = null,
    val descr: String? = null,
    val disabled: Boolean? = null,
    val log: Boolean? = null,
    val gateway: String? = null,
    val floating: Boolean? = null,
    val tracker: Long? = null,
)

@Serializable
data class FirewallAliasDto(
    val name: String,
    val type: String? = null,
    val descr: String? = null,
    val address: List<String>? = null,
    val detail: List<String>? = null,
)

@Serializable
data class LogDto(val text: String? = null)

@Serializable
data class RoutingGatewayDto(val name: String? = null, @SerialName("interface") val iface: String? = null)
