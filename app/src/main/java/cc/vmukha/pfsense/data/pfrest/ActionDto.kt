package cc.vmukha.pfsense.data.pfrest

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Запросы и ответы действий. В ответах только поля, по которым приложение сверяет объект;
 * в запросах только изменяемое поле и id. Наличие полей в спецификации проверяет ContractTest.
 */

@Serializable
data class RuleRefDto(
    val id: Int? = null,
    val tracker: Long? = null,
    val disabled: Boolean? = null,
    val descr: String? = null,
)

@Serializable
data class RulePatchDto(val id: Int, val disabled: Boolean)

@Serializable
data class AliasRefDto(
    val id: Int? = null,
    val name: String? = null,
    val type: String? = null,
    val address: List<String>? = null,
    val detail: List<String>? = null,
)

@Serializable
data class AliasPatchDto(val id: Int, val address: List<String>, val detail: List<String>)

@Serializable
data class FirewallApplyDto(
    val applied: Boolean? = null,
    @SerialName("pending_subsystems") val pendingSubsystems: List<String>? = null,
)

@Serializable
data class ServiceRefDto(val id: Int? = null, val name: String? = null, val status: Boolean? = null)

@Serializable
data class ServiceActionDto(val id: Int, val name: String, val action: String)

@Serializable
data class OpenVpnServerRefDto(
    val id: Int? = null,
    val name: String? = null,
    val conns: List<OpenVpnConnectionDto>? = null,
)

@Serializable
data class WakeOnLanDto(@SerialName("interface") val iface: String, @SerialName("mac_addr") val mac: String)

@Serializable
data class NetworkInterfaceRefDto(
    val id: String? = null,
    @SerialName("if") val device: String? = null,
    val descr: String? = null,
    val enable: Boolean? = null,
)

@Serializable
data class InterfacePatchDto(val id: String, val enable: Boolean)

@Serializable
data class InterfaceApplyDto(
    val applied: Boolean? = null,
    @SerialName("pending_interfaces") val pendingInterfaces: List<String>? = null,
)
