package cc.vmukha.pfsense.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.FirewallAlias
import cc.vmukha.pfsense.domain.NetInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Кнопка действия под карточкой. */
@Composable
fun ActionButton(text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick) { Text(text) }
    }
}

/** Диалоги подтверждения, выполнения и результата текущего действия. */
@Composable
fun ActionHost(vm: DashboardViewModel, keys: ActionKeys) {
    val state by vm.actions.state.collectAsState()
    when (val s = state) {
        ActionState.Idle -> Unit
        is ActionState.Confirm -> ConfirmActionDialog(
            s.plan,
            onConfirm = { vm.actions.execute(s.plan) { keys.unlock(s.plan.title.removeSuffix("?")) } },
            onDismiss = vm.actions::dismiss,
        )
        is ActionState.Running -> AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(s.plan.title.removeSuffix("?")) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(16.dp))
                    Text("Выполняется и проверяется…")
                }
            },
            confirmButton = {},
        )
        is ActionState.Done -> AlertDialog(
            onDismissRequest = vm.actions::dismiss,
            title = { Text(s.result.summary) },
            text = { Column { s.result.details.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } } },
            confirmButton = { TextButton(vm.actions::dismiss) { Text("Готово") } },
        )
        is ActionState.Failed -> AlertDialog(
            onDismissRequest = vm.actions::dismiss,
            title = { Text("Не выполнено") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.message)
                    Muted(s.hint)
                }
            },
            confirmButton = { TextButton(vm.actions::dismiss) { Text("Закрыть") } },
        )
    }
}

@Composable
fun ConfirmActionDialog(plan: ActionPlan, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(plan.title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            plan.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            plan.warnings.forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp))
            }
            if (plan.blocked != null) Text(plan.blocked, color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
            else Muted("Подтвердите биометрией. Приложение проверит объект перед записью и после неё.")
        }
    },
    confirmButton = {
        if (plan.blocked == null) TextButton(onConfirm) { Text(plan.confirm) }
    },
    dismissButton = { TextButton(onDismiss) { Text(if (plan.blocked == null) "Отмена" else "Закрыть") } },
)

/** Экран настроек действий: ключ и защита WAN/LAN. */
@Composable
fun ActionSettingsScreen(vm: DashboardViewModel, keys: ActionKeys) {
    val scope = rememberCoroutineScope()
    val hasKey by vm.actionsEnabled.collectAsState()
    val allow by vm.allowWanLan.collectAsState()
    // Намеренно не rememberSaveable: ключ не должен попасть в сохранённое состояние системы.
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackendException) {
                error = e.message
            } catch (e: Exception) {
                error = "Не удалось сохранить ключ: ${e.javaClass.simpleName}"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            !keys.biometricAvailable -> Text(
                "Действия требуют строгой биометрии, а на телефоне она не настроена. Без неё приложение только читает данные."
            )
            hasKey -> {
                Text("Ключ для действий сохранён. Каждое действие подтверждается биометрией.")
                OutlinedButton({ run { keys.delete(); vm.actionsEnabled.value = false } }, enabled = !busy) {
                    Text("Удалить ключ")
                }
            }
            else -> {
                Text("Нужен ключ отдельного пользователя pfSense с правами только на действия. Ключ для чтения не подойдёт.")
                OutlinedTextField(
                    key, { key = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                    label = { Text("Ключ для действий") }, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Button({
                    val k = key.trim()
                    if (k.isEmpty() || k.any { it !in '!'..'~' }) error = "Ключ пустой или содержит недопустимые символы."
                    else run { if (keys.save(k)) { key = ""; vm.actionsEnabled.value = true } }
                }, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (busy) "Проверяем…" else "Проверить и сохранить") }
            }
        }
        error?.let { ErrorCard(it) }
        HorizontalDivider()
        Row(
            Modifier.fillMaxWidth().toggleable(allow, enabled = !busy, role = Role.Switch) {
                run { keys.setAllowWanLan(it); vm.allowWanLan.value = it }
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Разрешить переключать WAN и LAN")
                Muted("Интерфейс, через который приложение подключено, выключить нельзя в любом случае.")
            }
            Switch(allow, null, enabled = !busy)
        }
    }
}

@Composable
fun AliasAddDialog(alias: FirewallAlias, onSubmit: (value: String, detail: String) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Добавить в ${alias.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), singleLine = true, label = {
                    Text(when (alias.type) { "host" -> "IP или имя хоста"; "network" -> "Сеть, например 192.0.2.0/24"; "port" -> "Порт или диапазон 1000:2000"; else -> "Значение" })
                })
                OutlinedTextField(detail, { detail = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Описание") })
            }
        },
        confirmButton = { TextButton({ onSubmit(value, detail) }, enabled = value.isNotBlank()) { Text("Далее") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun WakeDialog(interfaces: List<NetInterface>, onSubmit: (iface: String?, mac: String) -> Unit, onDismiss: () -> Unit) {
    var mac by remember { mutableStateOf("") }
    val choices = interfaces.filter { it.enabled && it.id.isNotBlank() }
    var selected by remember { mutableStateOf(choices.firstOrNull { it.id == "lan" }?.id ?: choices.firstOrNull()?.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Разбудить по MAC") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(mac, { mac = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("MAC-адрес") }, placeholder = { Text("aa:bb:cc:dd:ee:ff") })
                if (choices.isEmpty()) Muted("Интерфейсы не загружены.")
                choices.forEach { i ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected == i.id, role = Role.RadioButton) { selected = i.id },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected == i.id, null)
                        Spacer(Modifier.width(8.dp))
                        Text(i.title)
                    }
                }
            }
        },
        confirmButton = { TextButton({ onSubmit(selected, mac) }, enabled = mac.isNotBlank()) { Text("Далее") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } },
    )
}
