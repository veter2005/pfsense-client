package cc.vmukha.pfsense.ui

import java.util.Locale

private val ru = Locale.forLanguageTag("ru")

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes Б"
    var v = bytes.toDouble()
    var i = -1
    val units = listOf("КБ", "МБ", "ГБ", "ТБ", "ПБ")
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return String.format(ru, "%.1f %s", v, units[i])
}

fun formatNumber(v: Double, digits: Int = 1): String = String.format(ru, "%.${digits}f", v)

fun formatPercent(v: Double): String = "${formatNumber(v, 0)}%"

fun formatDuration(seconds: Long): String {
    val d = seconds / 86400; val h = seconds % 86400 / 3600; val m = seconds % 3600 / 60
    return when {
        d > 0 -> "$d д $h ч"
        h > 0 -> "$h ч $m мин"
        m > 0 -> "$m мин"
        else -> "$seconds с"
    }
}

/** Сколько прошло с момента [unix]; часы телефона могут немного отставать от pfSense. */
fun formatAgo(unix: Long, now: Long = System.currentTimeMillis() / 1000): String =
    if (now - unix < 5) "только что" else "${formatDuration(now - unix)} назад"
