package cc.vmukha.pfsense

import cc.vmukha.pfsense.data.pfrest.FilterLogParser
import cc.vmukha.pfsense.domain.FirewallBackend
import cc.vmukha.pfsense.domain.Health
import cc.vmukha.pfsense.domain.RuleAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MapperTest {
    private fun <T> given(data: String, call: suspend FirewallBackend.() -> T): T {
        var result: Result<T>? = null
        withServer { server, backend ->
            server.enqueue(json("""{"code":200,"status":"ok","response_id":"SUCCESS","message":"","data":$data}"""))
            result = runCatching { runBlocking { backend.call() } }
        }
        return result!!.getOrThrow()
    }

    @Test fun gatewayHealth() {
        val g = given(
            """[{"name":"A","status":"online","substatus":"none","delay":4.2,"loss":0},
                {"name":"B","status":"online","substatus":"highloss","loss":12.5},
                {"name":"C","status":"down"},{"name":"D","status":"online","substatus":"force_down"},
                {"name":"E","status":"pending"}]"""
        ) { gateways() }
        assertEquals(listOf(Health.OK, Health.WARNING, Health.DOWN, Health.DOWN, Health.UNKNOWN), g.map { it.health })
        assertEquals(4.2, g[0].delayMs!!, 0.0)
    }

    @Test fun interfaceWithEmptyAndNullFields() {
        val i = given(
            """[{"name":"lan","descr":"LAN","hwif":"igc1","enable":true,"status":"up","ipaddr":"192.0.2.1","subnet":"24",
                "ipaddrv6":"","subnetv6":null,"inbytes":10,"outbytes":20,"inerrs":1,"outerrs":2},
                {"name":"opt1","enable":true,"status":"no carrier","ipaddr":"198.51.100.66","subnet":"255.255.255.224"},{"name":"opt2","enable":false,"status":"down"}]"""
        ) { interfaces() }
        assertEquals("192.0.2.1/24", i[0].ipv4)
        assertEquals("198.51.100.66/27", i[1].ipv4)
        assertNull(i[0].ipv6)
        assertEquals(3, i[0].errors)
        // enable из статуса не используется (в pfREST 2.11.2 он всегда false), а настроек в ответе нет.
        assertEquals(listOf(Health.OK, Health.DOWN, Health.DOWN), i.map { it.health })
        assertEquals(listOf(null, null, null), i.map { it.enabled })
        assertEquals("opt1", i[1].title)
    }

    @Test fun ruleAndAlias() {
        val r = given(
            """[{"id":0,"type":"block","interface":["wan"],"ipprotocol":"inet46","protocol":null,"source":"any",
                "destination":"wanip","destination_port":"22","descr":"SSH","disabled":true,"tracker":1700000001}]"""
        ) { rules() }.single()
        assertEquals(RuleAction.BLOCK, r.action)
        assertEquals("IPv4+6", r.ipVersion)
        assertEquals("wanip, порт 22", r.destination)
        assertEquals(1700000001L, r.tracker)
        assertTrue(r.disabled)
        val a = given("""[{"name":"hosts","type":"host","address":["192.0.2.5","192.0.2.6"],"detail":["nas"]}]""") { aliases() }.single()
        assertEquals("nas", a.entries[0].detail)
        assertNull(a.entries[1].detail)
    }

    @Test fun emptyOpenVpnConnectionIsSkipped() {
        val s = given(
            """[{"name":"RA","port":"1194","conns":[{"common_name":"","remote_host":""},
                {"common_name":"UNDEF","user_name":"phone","remote_host":"198.51.100.7:4500","bytes_recv":5}]}]"""
        ) { openVpnServers() }.single()
        assertEquals("phone", s.clients.single().name)
    }

    @Test fun peerWithoutHandshake() {
        val t = given("""[{"name":"tun_wg0","status":"up","peers":[{"public_key":"AAAAAAAAAAAAAAAAAAAA","endpoint":"(none)","latest_handshake":0}]}]""") { wireGuardTunnels() }.single()
        assertNull(t.peers.single().latestHandshake)
        assertNull(t.peers.single().endpoint)
        assertEquals("AAAAAAAAAAAA…", t.peers.single().title)
    }

    @Test fun logIsNewestFirst() {
        val l = given("""[{"text":"old"},{"text":""},{"text":"new"}]""") { firewallLog(3) }
        assertEquals(listOf("new", "old"), l.map { it.raw })
    }

    @Test fun filterLogParsing() {
        val v4 = FilterLogParser.parse("Dec 31 10:00:01 fw filterlog[123]: 4,,,1000000103,igc0,match,block,in,4,0x0,,64,1,0,none,6,tcp,60,198.51.100.7,192.0.2.1,51515,22,0,S,1,,1024,,")
        assertEquals("Dec 31 10:00:01", v4.time)
        assertEquals(RuleAction.BLOCK, v4.action)
        assertEquals("198.51.100.7:51515", v4.source)
        assertEquals("192.0.2.1:22", v4.destination)
        assertEquals(1000000103L, v4.tracker)
        val v6 = FilterLogParser.parse("<134>1 2026-12-31T10:00:02.5+01:00 fw filterlog 123 - - 5,,,1000000105,igc1,match,pass,out,6,0x00,0x1,64,UDP,17,40,2001:db8::1,2001:db8::2,5353,53,40")
        assertEquals("2026-12-31 10:00:02", v6.time)
        assertEquals("[2001:db8::1]:5353", v6.source)
        assertEquals("[2001:db8::2]:53", v6.destination)
        val icmp = FilterLogParser.parse("Dec 31 10:00:03 fw filterlog[123]: 4,,,1,igc0,match,pass,in,4,0x0,,64,1,0,none,1,icmp,84,198.51.100.7,192.0.2.1,request,1,2")
        assertEquals("192.0.2.1", icmp.destination)
        assertNull(FilterLogParser.parse("что-то другое").source)
    }
}
