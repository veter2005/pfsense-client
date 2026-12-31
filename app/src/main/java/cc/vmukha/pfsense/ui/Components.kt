package cc.vmukha.pfsense.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.DateFormat
import java.util.Date

@Composable
fun <T> Section<T>.collect(): SectionState<T> {
    LaunchedEffect(this) { loadOnce() }
    val s by state.collectAsStateWithLifecycle()
    return s
}

/** Список с обновлением потягиванием вниз. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshableList(loading: Boolean, onRefresh: () -> Unit, content: LazyListScope.() -> Unit) {
    PullToRefreshBox(isRefreshing = loading, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** Заголовок раздела, ошибка или пустое состояние, затем строки. */
fun <T> LazyListScope.section(
    title: String?,
    state: SectionState<List<T>>,
    empty: String,
    row: @Composable (T) -> Unit,
) {
    status(title, state)
    val data = state.data ?: return
    if (data.isEmpty()) item { Muted(empty) }
    items(data.size) { row(data[it]) }
}

fun LazyListScope.status(title: String?, state: SectionState<*>) {
    // Данные сами не обновляются, поэтому всегда видно, на какое время они получены.
    val updated = state.updatedAt?.takeIf { state.error == null }?.let { "Обновлено ${formatTime(it)}" }
    if (title != null || updated != null) item {
        Row(
            Modifier.fillMaxWidth().padding(top = if (title != null) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title.orEmpty(),
                Modifier.weight(1f).then(if (title != null) Modifier.semantics { heading() } else Modifier),
                style = MaterialTheme.typography.titleMedium,
            )
            if (updated != null) Text(
                updated,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (state.error != null) item { ErrorCard(state.error, state.updatedAt) }
}

private fun formatTime(millis: Long): String {
    val style = if (DateUtils.isToday(millis)) DateFormat.getTimeInstance(DateFormat.SHORT)
    else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
    return style.format(Date(millis))
}

@Composable
fun ErrorCard(message: String, dataFrom: Long? = null) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(message, style = MaterialTheme.typography.bodyMedium)
            if (dataFrom != null) Text(
                "Ниже данные на ${formatTime(dataFrom)}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
fun InfoCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

/** Название слева, состояние словом и цветом справа. Цвет никогда не единственный признак. */
@Composable
fun TitleRow(title: String, status: String?, color: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (status != null) {
            Spacer(Modifier.width(12.dp))
            Box(Modifier.size(8.dp).background(color, CircleShape).clearAndSetSemantics { })
            Spacer(Modifier.width(6.dp))
            Text(status, color = color, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun Muted(text: String) =
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
fun Labeled(label: String, value: String?) {
    if (value.isNullOrEmpty()) return
    Row(Modifier.fillMaxWidth()) {
        Text(
            label, Modifier.width(112.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
        )
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value, onChange,
        Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (value.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Default.Clear, "Очистить поиск") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Tabs(titles: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    PrimaryTabRow(selected) {
        titles.forEachIndexed { i, t -> Tab(i == selected, { onSelect(i) }, text = { Text(t, maxLines = 1) }) }
    }
}
