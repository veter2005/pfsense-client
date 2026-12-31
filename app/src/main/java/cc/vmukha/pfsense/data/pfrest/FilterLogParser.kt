package cc.vmukha.pfsense.data.pfrest

import cc.vmukha.pfsense.domain.LogEntry
import cc.vmukha.pfsense.domain.RuleAction

/** Разбирает строки filterlog (CSV после имени процесса). Незнакомые строки остаются как есть. */
object FilterLogParser {
    private val bsd = Regex("""^(\w{3}\s+\d+ \d\d:\d\d:\d\d) """)
    private val rfc5424 = Regex("""^<\d+>\d+ (\d{4}-\d\d-\d\d)T(\d\d:\d\d:\d\d)""")

    fun parse(line: String): LogEntry {
        val time = bsd.find(line)?.groupValues?.get(1)
            ?: rfc5424.find(line)?.let { "${it.groupValues[1]} ${it.groupValues[2]}" }
        val marker = line.indexOf("filterlog")
        // После «filterlog» идёт pid и служебные поля; данные начинаются после последнего пробела.
        val f = if (marker < 0) emptyList() else line.substring(marker).substringAfterLast(' ').split(',')
        if (f.size < 9) return LogEntry(line, time, RuleAction.OTHER, null, null, null, null, null, null)

        val v6 = f[8] == "6"
        val protocol = f.getOrNull(if (v6) 12 else 16)?.lowercase()
        val src = if (v6) 15 else 18
        val hasPorts = protocol == "tcp" || protocol == "udp"
        return LogEntry(
            raw = line,
            time = time,
            action = ruleAction(f[6]),
            direction = f[7],
            device = f[4],
            protocol = protocol,
            source = endpoint(f.getOrNull(src), f.getOrNull(src + 2).takeIf { hasPorts }),
            destination = endpoint(f.getOrNull(src + 1), f.getOrNull(src + 3).takeIf { hasPorts }),
            tracker = f[3].toLongOrNull(),
        )
    }

    private fun endpoint(host: String?, port: String?): String? = when {
        host.isNullOrEmpty() -> null
        port.isNullOrEmpty() -> host
        ':' in host -> "[$host]:$port"
        else -> "$host:$port"
    }
}

internal fun ruleAction(type: String?): RuleAction = when (type) {
    "pass" -> RuleAction.PASS
    "block" -> RuleAction.BLOCK
    "reject" -> RuleAction.REJECT
    else -> RuleAction.OTHER
}
