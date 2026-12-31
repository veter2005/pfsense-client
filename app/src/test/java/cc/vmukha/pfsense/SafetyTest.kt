package cc.vmukha.pfsense

import cc.vmukha.pfsense.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class SafetyTest {
    private fun iface(id: String, v4: String?, v6: String? = null, enabled: Boolean = true) =
        NetInterface(id, id.uppercase(), "igc0", enabled, Health.OK, "up", v4, v6, null, null, 0, 0, 0)

    private val ifaces = listOf(iface("wan", "198.51.100.10/24"), iface("lan", "192.0.2.1/24", "2001:db8:2::1/64"), iface("opt1", "203.0.113.1/24"))
    private fun ip(s: String) = InetAddress.getByName(s)

    @Test fun cidr() {
        assertTrue(Safety.contains("192.0.2.1/24", ip("192.0.2.200")))
        assertFalse(Safety.contains("192.0.2.1/24", ip("192.0.3.1")))
        assertTrue(Safety.contains("2001:db8:2::1/64", ip("2001:db8:2::abcd")))
        assertFalse(Safety.contains("2001:db8:2::1/64", ip("192.0.2.1")))
        assertTrue(Safety.contains("10.0.0.0/7", ip("11.255.0.1")))
        assertNull(Safety.parseCidr("192.0.2.1/33"))
        assertNull(Safety.parseCidr("example.com"))
        // Так подсеть отдаёт pfSense.
        assertTrue(Safety.contains("10.72.97.225/255.255.255.224", ip("10.72.97.230")))
        assertFalse(Safety.contains("10.72.97.225/255.255.255.224", ip("10.72.97.193")))
    }

    @Test fun prefixLength() {
        assertEquals(27, Safety.prefixLength("255.255.255.224"))
        assertEquals(32, Safety.prefixLength("255.255.255.255"))
        assertEquals(0, Safety.prefixLength("0.0.0.0"))
        assertEquals(24, Safety.prefixLength("24"))
        assertEquals(64, Safety.prefixLength("64"))
        assertNull(Safety.prefixLength("255.0.255.0"))
        assertNull(Safety.prefixLength("abc"))
    }

    @Test fun connectionInterface() {
        assertEquals("lan", Safety.connectionInterface(ifaces, listOf(ip("192.0.2.1"))))
        assertEquals("lan", Safety.connectionInterface(ifaces, listOf(ip("192.0.2.1"), ip("2001:db8:2::1"))))
        // Адреса в разных подсетях или вне всех подсетей: интерфейс неизвестен.
        assertNull(Safety.connectionInterface(ifaces, listOf(ip("192.0.2.1"), ip("203.0.113.1"))))
        assertNull(Safety.connectionInterface(ifaces, listOf(ip("10.8.0.1"))))
        assertNull(Safety.connectionInterface(ifaces, emptyList()))
    }

    @Test fun interfaceProtection() {
        val (wan, lan, opt1) = ifaces
        assertNotNull(Safety.interfaceBlock(wan, enable = false, connection = "opt1", allowWanLan = false))
        assertNotNull(Safety.interfaceBlock(lan, enable = true, connection = "opt1", allowWanLan = false))
        assertNull(Safety.interfaceBlock(wan, enable = false, connection = "lan", allowWanLan = true))
        // Интерфейс подключения нельзя выключить даже с разрешением.
        assertNotNull(Safety.interfaceBlock(lan, enable = false, connection = "lan", allowWanLan = true))
        // Интерфейс подключения неизвестен: выключать нельзя, включать можно.
        assertNotNull(Safety.interfaceBlock(opt1, enable = false, connection = null, allowWanLan = true))
        assertNull(Safety.interfaceBlock(opt1, enable = true, connection = null, allowWanLan = false))
        assertNull(Safety.interfaceBlock(opt1, enable = false, connection = "lan", allowWanLan = false))
    }

    @Test fun ruleWarnings() {
        fun rule(a: RuleAction, i: String, floating: Boolean = false) =
            FirewallRule(1, a, listOf(i), floating, "IPv4", null, "any", "any", "", false, false, null)
        assertNotNull(Safety.ruleWarning(rule(RuleAction.PASS, "lan"), disable = true, connection = "lan"))
        assertNull(Safety.ruleWarning(rule(RuleAction.PASS, "lan"), disable = false, connection = "lan"))
        assertNotNull(Safety.ruleWarning(rule(RuleAction.BLOCK, "lan"), disable = false, connection = "lan"))
        assertNull(Safety.ruleWarning(rule(RuleAction.BLOCK, "lan"), disable = true, connection = "lan"))
        assertNull(Safety.ruleWarning(rule(RuleAction.PASS, "wan"), disable = true, connection = "lan"))
        assertNotNull(Safety.ruleWarning(rule(RuleAction.PASS, "wan", floating = true), disable = true, connection = "lan"))
        assertNotNull(Safety.ruleWarning(rule(RuleAction.PASS, "wan"), disable = true, connection = null))
    }

    @Test fun mac() {
        assertEquals("aa:bb:cc:dd:ee:ff", Safety.normalizeMac("AA-BB-CC-DD-EE-FF"))
        assertEquals("aa:bb:cc:dd:ee:ff", Safety.normalizeMac("aabbccddeeff"))
        assertNull(Safety.normalizeMac("aa:bb-cc:dd:ee:ff"))
        assertNull(Safety.normalizeMac("aa:bb:cc:dd:ee"))
    }

    @Test fun aliasValues() {
        assertTrue(Safety.validAliasValue("host", "192.0.2.5"))
        assertTrue(Safety.validAliasValue("host", "nas.example.com"))
        assertTrue(Safety.validAliasValue("host", "2001:db8::5"))
        assertFalse(Safety.validAliasValue("host", "192.0.2.5 192.0.2.6"))
        assertTrue(Safety.validAliasValue("network", "192.0.2.0/24"))
        assertFalse(Safety.validAliasValue("network", "192.0.2.0/40"))
        assertTrue(Safety.validAliasValue("port", "1000:2000"))
        assertFalse(Safety.validAliasValue("port", "70000"))
        assertFalse(Safety.validAliasValue("urltable", "https://example.com"))
    }
}
