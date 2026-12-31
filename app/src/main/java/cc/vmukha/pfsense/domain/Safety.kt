package cc.vmukha.pfsense.domain

import java.net.InetAddress

/** Проверки перед действиями. Чистые функции, чтобы их можно было проверить тестами. */
object Safety {
    /** Внутренние имена pfSense, которые защищены по умолчанию. */
    val PROTECTED_INTERFACES = setOf("wan", "lan")

    /**
     * Длина префикса из «27» или из маски «255.255.255.224». null, если маска не непрерывная
     * (например, 255.0.255.0) или запись не разбирается.
     */
    fun prefixLength(text: String): Int? {
        val t = text.trim()
        t.toIntOrNull()?.let { return it.takeIf { n -> n in 0..128 } }
        val mask = literal(t)?.address?.takeIf { it.size == 4 } ?: return null
        val bits = mask.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
        val ones = java.lang.Long.bitCount(bits)
        val expected = if (ones == 0) 0L else ((0xffffffffL shl (32 - ones)) and 0xffffffffL)
        return ones.takeIf { bits == expected }
    }

    /** Разбирает «адрес/префикс» или «адрес/маска». Адрес без префикса считается одиночным хостом. */
    fun parseCidr(text: String): Pair<InetAddress, Int>? {
        val parts = text.trim().split("/")
        if (parts.size > 2 || parts[0].isEmpty()) return null
        val address = literal(parts[0]) ?: return null
        val max = address.address.size * 8
        val bits = parts.getOrNull(1)?.let(::prefixLength) ?: if (parts.size == 1) max else return null
        return if (bits in 0..max) address to bits else null
    }

    fun contains(cidr: String, address: InetAddress): Boolean {
        val (network, bits) = parseCidr(cidr) ?: return false
        val a = network.address
        val b = address.address
        if (a.size != b.size) return false
        for (i in 0 until bits) {
            val mask = 0x80 ushr (i % 8)
            if ((a[i / 8].toInt() and mask) != (b[i / 8].toInt() and mask)) return false
        }
        return true
    }

    /**
     * Интерфейс pfSense, через адрес которого приложение подключено. null, если определить однозначно нельзя:
     * адрес не найден ни в одной подсети или найден в нескольких.
     */
    fun connectionInterface(interfaces: List<NetInterface>, hostAddresses: List<InetAddress>): String? {
        if (hostAddresses.isEmpty()) return null
        val matches = interfaces.filter { i ->
            hostAddresses.any { a -> listOfNotNull(i.ipv4, i.ipv6).any { contains(it, a) } }
        }.map { it.id }.distinct()
        return matches.singleOrNull()
    }

    /** Причина, по которой переключать интерфейс нельзя, или null. */
    fun interfaceBlock(target: NetInterface, enable: Boolean, connection: String?, allowWanLan: Boolean): String? = when {
        target.id.isBlank() -> "У интерфейса нет внутреннего имени, переключить его нельзя."
        target.id.lowercase() in PROTECTED_INTERFACES && !allowWanLan ->
            "${target.title} защищён. Разрешить переключение WAN и LAN можно в настройках действий."
        enable -> null
        connection == null ->
            "Не удалось определить, через какой интерфейс приложение подключено к pfSense, поэтому выключать интерфейсы нельзя."
        connection == target.id -> "Приложение подключено к pfSense через ${target.title}. Если его выключить, связь пропадёт."
        else -> null
    }

    /** Предупреждение о риске потерять доступ к pfSense, или null. */
    fun ruleWarning(rule: FirewallRule, disable: Boolean, connection: String?): String? {
        val opensOrCloses = when (rule.action) {
            RuleAction.PASS -> disable
            RuleAction.BLOCK, RuleAction.REJECT -> !disable
            RuleAction.OTHER -> true
        }
        if (!opensOrCloses) return null
        val here = rule.floating || connection == null || connection in rule.interfaces
        if (!here) return null
        return if (connection == null) "Не удалось определить интерфейс подключения. Это правило может отрезать доступ к pfSense."
        else "Правило действует на интерфейсе, через который приложение подключено. Оно может отрезать доступ к pfSense."
    }

    private val MAC = Regex("^[0-9a-fA-F]{2}([:-]?)[0-9a-fA-F]{2}(\\1[0-9a-fA-F]{2}){4}$")

    /** Приводит MAC к виду aa:bb:cc:dd:ee:ff или возвращает null. */
    fun normalizeMac(text: String): String? {
        val t = text.trim()
        if (!MAC.matches(t)) return null
        return t.filter { it.isLetterOrDigit() }.lowercase().chunked(2).joinToString(":")
    }

    private val HOSTNAME = Regex("^(?=.{1,253}$)([a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)(\\.[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?)*$")

    /** Проверяет значение для алиаса данного типа. Окончательно его проверит pfSense. */
    fun validAliasValue(type: String, value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty() || v.any { it.isWhitespace() }) return false
        return when (type) {
            "host" -> literal(v) != null || HOSTNAME.matches(v)
            "network" -> parseCidr(v) != null || HOSTNAME.matches(v)
            "port" -> v.split(":").let { p -> p.size in 1..2 && p.all { it.toIntOrNull() in 1..65535 } }
            else -> false
        }
    }

    /** Разбирает только IP-литералы: без обращения к DNS. */
    fun literal(text: String): InetAddress? {
        val t = text.trim().removePrefix("[").removeSuffix("]")
        val v4 = t.split(".")
        if (v4.size == 4 && v4.all { p -> p.isNotEmpty() && p.length <= 3 && p.all(Char::isDigit) && p.toInt() <= 255 }) {
            return InetAddress.getByAddress(v4.map { it.toInt().toByte() }.toByteArray())
        }
        if (':' !in t || t.any { !(it.isDigit() || it.lowercaseChar() in 'a'..'f' || it == ':' || it == '.') }) return null
        return runCatching { InetAddress.getByName(t) }.getOrNull()
    }
}
