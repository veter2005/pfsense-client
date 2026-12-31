package cc.vmukha.pfsense.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cc.vmukha.pfsense.domain.Credentials

/** Ввод ключа API или логина и пароля. Секреты намеренно не попадают в сохранённое состояние системы. */
@Stable
class CredentialsInput {
    var usePassword by mutableStateOf(false)
    var key by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")

    fun value(): Credentials =
        if (usePassword) Credentials.Password(username.trim(), password) else Credentials.ApiKey(key.trim())

    fun clear() { key = ""; password = "" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CredentialsFields(input: CredentialsInput, enabled: Boolean, keyLabel: String = "Ключ API") {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(false to "Ключ API", true to "Логин и пароль").forEachIndexed { i, (password, title) ->
                SegmentedButton(
                    selected = input.usePassword == password, onClick = { input.usePassword = password },
                    shape = SegmentedButtonDefaults.itemShape(i, 2), enabled = enabled,
                ) { Text(title) }
            }
        }
        if (input.usePassword) {
            OutlinedTextField(
                input.username, { input.username = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
                label = { Text("Пользователь") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                input.password, { input.password = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
                label = { Text("Пароль") }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            )
            Muted("Пароль хранится на телефоне в зашифрованном виде. По нему приложение получает токен JWT и обновляет его, когда срок подходит к концу.")
        } else {
            OutlinedTextField(
                input.key, { input.key = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
                label = { Text(keyLabel) }, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            )
        }
    }
}
