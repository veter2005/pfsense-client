package cc.vmukha.pfsense

import cc.vmukha.pfsense.data.pfrest.*
import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.FirewallBackend
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Сверяет DTO, пути и названия привилегий со спецификацией релиза pfREST. */
@OptIn(ExperimentalSerializationApi::class)
class ContractTest {
    private val endpoints = Json.parseToJsonElement(
        javaClass.getResource("/pfrest-contract.json")!!.readText()
    ).jsonObject["endpoints"]!!.jsonObject

    private val dtos = mapOf(
        "system/version" to SystemVersionDto.serializer(),
        "status/system" to SystemStatusDto.serializer(),
        "status/interfaces" to InterfaceDto.serializer(),
        "status/gateways" to GatewayDto.serializer(),
        "status/services" to ServiceDto.serializer(),
        "status/dhcp_server/leases" to DhcpLeaseDto.serializer(),
        "status/openvpn/servers" to OpenVpnServerDto.serializer(),
        "status/openvpn/clients" to OpenVpnClientDto.serializer(),
        "status/ipsec/sas" to IpsecSaDto.serializer(),
        "status/wireguard/tunnels" to WireGuardTunnelDto.serializer(),
        "firewall/rules" to FirewallRuleDto.serializer(),
        "firewall/aliases" to FirewallAliasDto.serializer(),
        "status/logs/firewall" to LogDto.serializer(),
        "routing/gateways" to RoutingGatewayDto.serializer(),
        "interfaces" to InterfaceConfigDto.serializer(),
    )

    private val actions = Json.parseToJsonElement(
        javaClass.getResource("/pfrest-contract.json")!!.readText()
    ).jsonObject["actions"]!!.jsonObject

    /** Запрос действия → (DTO ответа, DTO тела запроса). */
    private val actionDtos: Map<String, Pair<KSerializer<*>?, KSerializer<*>?>> = mapOf(
        "GET firewall/rules" to (RuleRefDto.serializer() to null),
        "GET firewall/rule" to (RuleRefDto.serializer() to null),
        "PATCH firewall/rule" to (RuleRefDto.serializer() to RulePatchDto.serializer()),
        "GET firewall/aliases" to (AliasRefDto.serializer() to null),
        "GET firewall/alias" to (AliasRefDto.serializer() to null),
        "PATCH firewall/alias" to (AliasRefDto.serializer() to AliasPatchDto.serializer()),
        "GET firewall/apply" to (FirewallApplyDto.serializer() to null),
        "POST firewall/apply" to (FirewallApplyDto.serializer() to null),
        "GET status/services" to (ServiceRefDto.serializer() to null),
        "POST status/service" to (ServiceRefDto.serializer() to ServiceActionDto.serializer()),
        "GET status/openvpn/servers" to (OpenVpnServerRefDto.serializer() to null),
        "DELETE status/openvpn/server/connection" to (null to null),
        "POST services/wake_on_lan/send" to (null to WakeOnLanDto.serializer()),
        "GET interfaces" to (NetworkInterfaceRefDto.serializer() to null),
        "GET interface" to (NetworkInterfaceRefDto.serializer() to null),
        "PATCH interface" to (NetworkInterfaceRefDto.serializer() to InterfacePatchDto.serializer()),
        "GET interface/apply" to (InterfaceApplyDto.serializer() to null),
        "POST interface/apply" to (InterfaceApplyDto.serializer() to null),
    )

    /**
     * Известные расхождения спецификации с самим pfREST. В PATCH /interface общая схема пишет id как integer,
     * но у интерфейсов id — строка вроде «opt1», как в ответах GET /interfaces и GET /interface.
     */
    private val knownDeviations = setOf("PATCH interface request.id: в приложении STRING, в спецификации \"integer\"")

    @Test fun actionDtosMatchSpec() {
        assertEquals(actions.keys, actionDtos.keys)
        assertEquals(PfRestActionsInterceptor.ALLOWED, actions.keys)
        val problems = mutableListOf<String>()
        actionDtos.forEach { (key, dtos) ->
            val spec = actions[key]!!.jsonObject
            dtos.first?.let { d ->
                val data = spec["data"]!!
                compare("$key data", d.descriptor, if (data is JsonArray) data[0] else data, problems)
            }
            dtos.second?.let { compare("$key request", it.descriptor, spec["request"]!!, problems) }
        }
        val unexpected = problems - knownDeviations
        assertTrue(unexpected.joinToString("\n"), unexpected.isEmpty())
    }

    /** README перечисляет ровно те привилегии, которые нужны действиям. */
    @Test fun readmeListsActionPrivileges() {
        val needed = actions.values.map { a ->
            a.jsonObject["privileges"]!!.jsonArray.map { it.jsonPrimitive.content }.single { it != "page-all" }
        }.toSortedSet()
        val readme = java.io.File("../README.md").readText()
        val block = readme.substringAfter("<!-- action-privileges -->").substringAfter("```").substringBefore("```")
        assertEquals(needed, block.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSortedSet())
    }

    @Test fun dtoFieldsMatchSpec() {
        assertEquals(endpoints.keys, dtos.keys)
        val problems = mutableListOf<String>()
        dtos.forEach { (path, serializer) ->
            val data = endpoints[path]!!.jsonObject["data"]!!
            compare(path, serializer.descriptor, if (data is JsonArray) data[0] else data, problems)
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    private fun compare(at: String, d: SerialDescriptor, spec: JsonElement, problems: MutableList<String>) {
        when (d.kind) {
            StructureKind.CLASS -> for (i in 0 until d.elementsCount) {
                val name = d.getElementName(i)
                val field = (spec as? JsonObject)?.get(name)
                if (field == null) problems += "$at.$name: нет в спецификации"
                else compare("$at.$name", d.getElementDescriptor(i), field, problems)
            }
            StructureKind.LIST ->
                if (spec is JsonArray) compare("$at[]", d.getElementDescriptor(0), spec[0], problems)
                else problems += "$at: ожидался массив, в спецификации $spec"
            else -> {
                val type = (spec as? JsonPrimitive)?.content
                val ok = when (d.kind) {
                    PrimitiveKind.STRING -> type == "string"
                    PrimitiveKind.BOOLEAN -> type == "boolean"
                    PrimitiveKind.INT, PrimitiveKind.LONG -> type == "integer"
                    PrimitiveKind.DOUBLE -> type == "number" || type == "integer"
                    else -> false
                }
                if (!ok) problems += "$at: в приложении ${d.kind}, в спецификации $spec"
            }
        }
    }

    @Test fun forbiddenNamesPrivilegeFromSpec() = withServer { server, backend ->
        val calls: List<suspend FirewallBackend.() -> Any> = listOf(
            { version() }, { system() }, { interfaces() }, { gateways() }, { services() }, { dhcpLeases() },
            { openVpnServers() }, { openVpnClients() }, { ipsecTunnels() }, { wireGuardTunnels() },
            { rules() }, { aliases() }, { firewallLog(5) }, { gatewayInterfaces() }, { interfaceStates() },
        )
        val paths = calls.map { call ->
            server.enqueue(json("""{"response_id":"AUTH_AUTHORIZATION_FAILED"}""", 403))
            val error = runCatching { runBlocking { backend.call() } }.exceptionOrNull() as BackendException.Forbidden
            val path = server.takeRequest().url.encodedPath.removePrefix("/api/v2/")
            val allowed = endpoints[path]!!.jsonObject["privileges"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertTrue("$path: ${error.privilege} нет в $allowed", error.privilege in allowed)
            path
        }
        assertEquals(endpoints.keys, paths.toSet())
    }
}
