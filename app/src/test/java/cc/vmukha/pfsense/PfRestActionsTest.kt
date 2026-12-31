package cc.vmukha.pfsense

import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.OpenVpnConnection
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** Проверяет запросы действий на тестовом сервере: что отправляется, в каком порядке и когда действие отменяется. */
class PfRestActionsTest {
    private val clean = """{"data":{"applied":true,"pending_subsystems":[]}}"""
    private val ok = """{"code":200,"status":"ok","data":{}}"""

    private fun mockwebserver3.MockWebServer.requests() =
        (0 until requestCount).map { takeRequest().let { r -> "${r.method} ${r.target}" + (r.body?.utf8()?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "") } }

    private fun body(s: String) = Json.parseToJsonElement(s) as JsonObject

    private inline fun <reified E : Throwable> failure(crossinline block: suspend () -> Unit): E =
        assertThrows(E::class.java) { runBlocking { block() } }

    @Test fun ruleToggle() = withActions { server, actions ->
        server.enqueue(json(clean))
        server.enqueue(json("""{"data":[{"id":0,"tracker":100},{"id":1,"tracker":200,"descr":"SSH"}]}"""))
        server.enqueue(json("""{"data":{"id":1,"tracker":200,"disabled":false,"descr":"SSH"}}"""))
        server.enqueue(json("""{"data":{"id":1,"tracker":200,"disabled":true,"descr":"SSH"}}"""))
        server.enqueue(json(clean)) // POST apply
        server.enqueue(json(clean)) // GET apply
        server.enqueue(json("""{"data":{"id":1,"tracker":200,"disabled":true,"descr":"SSH"}}"""))
        val result = runBlocking { actions.setRuleDisabled(200, true) }
        assertEquals("Правило выключено.", result.summary)
        assertEquals(listOf(
            "GET /api/v2/firewall/apply",
            "GET /api/v2/firewall/rules",
            "GET /api/v2/firewall/rule?id=1",
            """PATCH /api/v2/firewall/rule {"id":1,"disabled":true}""",
            "POST /api/v2/firewall/apply {}",
            "GET /api/v2/firewall/apply",
            "GET /api/v2/firewall/rule?id=1",
        ), server.requests())
    }

    @Test fun pendingChangesStopEverything() = withActions { server, actions ->
        server.enqueue(json("""{"data":{"applied":false,"pending_subsystems":["aliases"]}}"""))
        val e = failure<BackendException.Refused> { actions.setRuleDisabled(200, true) }
        assertTrue(e.message!!.contains("aliases"))
        assertEquals(listOf("GET /api/v2/firewall/apply"), server.requests())
    }

    @Test fun shiftedRuleIsNotTouched() = withActions { server, actions ->
        server.enqueue(json(clean))
        server.enqueue(json("""{"data":[{"id":1,"tracker":200}]}"""))
        // Между двумя запросами правило сдвинулось: по id 1 теперь другое.
        server.enqueue(json("""{"data":{"id":1,"tracker":300,"disabled":false}}"""))
        failure<BackendException.Refused> { actions.setRuleDisabled(200, true) }
        assertTrue(server.requests().none { it.startsWith("PATCH") || it.startsWith("POST") })
    }

    @Test fun alreadyInStateDoesNothing() = withActions { server, actions ->
        server.enqueue(json(clean))
        server.enqueue(json("""{"data":[{"id":0,"tracker":200}]}"""))
        server.enqueue(json("""{"data":{"id":0,"tracker":200,"disabled":true}}"""))
        assertEquals("Правило уже выключено.", runBlocking { actions.setRuleDisabled(200, true) }.summary)
        assertEquals(3, server.requestCount)
    }

    @Test fun aliasAddKeepsDescriptionsAligned() = withActions { server, actions ->
        server.enqueue(json(clean))
        server.enqueue(json("""{"data":[{"id":4,"name":"web"}]}"""))
        server.enqueue(json("""{"data":{"id":4,"name":"web","type":"host","address":["192.0.2.1","192.0.2.2"],"detail":["a"]}}"""))
        server.enqueue(json("""{"data":{"id":4,"name":"web","address":["192.0.2.1","192.0.2.2","192.0.2.3"]}}"""))
        server.enqueue(json(clean)); server.enqueue(json(clean))
        server.enqueue(json("""{"data":{"id":4,"name":"web","address":["192.0.2.1","192.0.2.2","192.0.2.3"]}}"""))
        runBlocking { actions.addAliasEntry("web", listOf("192.0.2.1", "192.0.2.2"), "192.0.2.3", "new") }
        val patch = server.requests().single { it.startsWith("PATCH") }.substringAfter(" {").let { body("{$it") }
        assertEquals(body("""{"id":4,"address":["192.0.2.1","192.0.2.2","192.0.2.3"],"detail":["a","","new"]}"""), patch)
    }

    @Test fun changedAliasIsRefused() = withActions { server, actions ->
        server.enqueue(json(clean))
        server.enqueue(json("""{"data":[{"id":4,"name":"web"}]}"""))
        server.enqueue(json("""{"data":{"id":4,"name":"web","type":"host","address":["192.0.2.9"]}}"""))
        failure<BackendException.Refused> { actions.removeAliasEntry("web", listOf("192.0.2.1"), "192.0.2.1") }
        assertTrue(server.requests().none { it.startsWith("PATCH") })
    }

    @Test fun serviceRestart() = withActions { server, actions ->
        server.enqueue(json("""{"data":[{"id":0,"name":"dhcpd"},{"id":1,"name":"unbound","status":true}]}"""))
        server.enqueue(json("""{"data":{"id":1,"name":"unbound","status":true}}"""))
        server.enqueue(json("""{"data":[{"id":0,"name":"dhcpd"},{"id":1,"name":"unbound","status":true}]}"""))
        assertEquals(listOf("Служба работает."), runBlocking { actions.restartService("unbound") }.details)
        assertEquals("""POST /api/v2/status/service {"id":1,"name":"unbound","action":"restart"}""", server.requests()[1])
    }

    @Test fun openVpnDisconnectCountsAllEntries() = withActions { server, actions ->
        val servers = """{"data":[{"id":0,"name":"Other","conns":[]},{"id":1,"name":"RA","conns":[
            {"common_name":"","remote_host":""},
            {"common_name":"laptop","remote_host":"198.51.100.5:1000","connect_time":"t1"},
            {"common_name":"phone","remote_host":"198.51.100.7:2000","connect_time":"t2"}]}]}"""
        server.enqueue(json(servers))
        server.enqueue(json(ok))
        server.enqueue(json("""{"data":[]}"""))
        val phone = OpenVpnConnection("phone", "198.51.100.7:2000", emptyList(), 0, 0, "t2")
        runBlocking { actions.disconnectOpenVpn("RA", phone) }
        assertEquals("DELETE /api/v2/status/openvpn/server/connection?parent_id=1&id=2", server.requests()[1])
    }

    @Test fun wakeOnLanValidatesBeforeSending() = withActions { server, actions ->
        failure<BackendException.Refused> { actions.wakeOnLan("lan", "not-a-mac") }
        assertEquals(0, server.requestCount)
        server.enqueue(json(ok))
        runBlocking { actions.wakeOnLan("lan", "AA-BB-CC-DD-EE-FF") }
        assertEquals("""POST /api/v2/services/wake_on_lan/send {"interface":"lan","mac_addr":"aa:bb:cc:dd:ee:ff"}""", server.requests().single())
    }

    @Test fun interfaceToggle() = withActions { server, actions ->
        val clean = """{"data":{"applied":true,"pending_interfaces":[]}}"""
        server.enqueue(json(clean))
        server.enqueue(json("""{"data":[{"id":"wan","if":"igc0"},{"id":"opt1","if":"igc2","enable":true}]}"""))
        server.enqueue(json("""{"data":{"id":"opt1","if":"igc2","descr":"GUEST","enable":true}}"""))
        server.enqueue(json("""{"data":{"id":"opt1","if":"igc2","descr":"GUEST","enable":false}}"""))
        server.enqueue(json(clean)); server.enqueue(json(clean))
        server.enqueue(json("""{"data":{"id":"opt1","if":"igc2","descr":"GUEST","enable":false}}"""))
        assertEquals("GUEST выключен.", runBlocking { actions.setInterfaceEnabled("opt1", false) }.summary)
        val sent = server.requests()
        assertEquals("""PATCH /api/v2/interface {"id":"opt1","enable":false}""", sent[3])
        assertEquals("POST /api/v2/interface/apply {}", sent[4])
    }

    @Test fun pendingInterfaceChangesStop() = withActions { server, actions ->
        server.enqueue(json("""{"data":{"applied":false,"pending_interfaces":["lan"]}}"""))
        failure<BackendException.Refused> { actions.setInterfaceEnabled("opt1", false) }
        assertEquals(1, server.requestCount)
    }

    @Test fun rejectedKeyStopsRequests() = withActions { server, actions ->
        server.enqueue(json("""{"response_id":"AUTH_AUTHENTICATION_FAILED"}""", 401))
        failure<BackendException.Refused> { actions.verify() }
        failure<BackendException.Refused> { actions.verify() }
        assertEquals(1, server.requestCount)
    }

    @Test fun onlyAllowedRequestsLeaveTheClient() = withActions { server, _ ->
        val client = actionsTestClient()
        val blocked = listOf(
            "DELETE" to "/api/v2/firewall/rule", "POST" to "/api/v2/firewall/rule", "PUT" to "/api/v2/firewall/rules",
            "POST" to "/api/v2/diagnostics/command_prompt", "POST" to "/api/v2/diagnostics/reboot",
            "DELETE" to "/api/v2/interface", "PATCH" to "/api/v2/system/restapi/settings", "GET" to "/api/v2/auth/keys",
        )
        for ((method, path) in blocked) {
            val body = if (method == "GET") null else "{}".toRequestBody()
            val request = Request.Builder().url(server.url(path)).method(method, body).build()
            assertThrows("$method $path", IOException::class.java) { client.newCall(request).execute() }
        }
        assertEquals(0, server.requestCount)
    }
}
