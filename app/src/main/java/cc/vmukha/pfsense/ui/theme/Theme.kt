package cc.vmukha.pfsense.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import cc.vmukha.pfsense.domain.Health
import cc.vmukha.pfsense.domain.RuleAction

@Composable
fun PfSenseTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme) {
        androidx.compose.runtime.CompositionLocalProvider(LocalDark provides dark, content = content)
    }
}

private val LocalDark = androidx.compose.runtime.staticCompositionLocalOf { false }

private val green @Composable get() = if (LocalDark.current) Color(0xFF81C995) else Color(0xFF1E7B34)
private val amber @Composable get() = if (LocalDark.current) Color(0xFFFDD663) else Color(0xFF8A5A00)

@Composable
fun Health.color(): Color = when (this) {
    Health.OK -> green
    Health.WARNING -> amber
    Health.DOWN -> MaterialTheme.colorScheme.error
    Health.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun RuleAction.color(): Color = when (this) {
    RuleAction.PASS -> green
    RuleAction.BLOCK -> MaterialTheme.colorScheme.error
    RuleAction.REJECT -> amber
    RuleAction.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
}
