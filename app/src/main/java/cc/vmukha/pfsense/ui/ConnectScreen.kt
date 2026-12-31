package cc.vmukha.pfsense.ui

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.withResumed
import cc.vmukha.pfsense.PfSenseApp
import cc.vmukha.pfsense.Session
import cc.vmukha.pfsense.auth.BiometricAuth
import cc.vmukha.pfsense.auth.BiometricResult
import cc.vmukha.pfsense.auth.CryptoManager
import cc.vmukha.pfsense.auth.SavedConnection
import cc.vmukha.pfsense.data.pfrest.PfRestClient
import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.Credentials
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher

private const val BAD_URL = "Нужен адрес HTTPS, например https://pfsense.example.com"

private const val KEYSTORE_ERROR = "Не удалось открыть хранилище ключей. Удалите подключение и введите ключ заново."

@Composable
fun ConnectRoute(app: PfSenseApp, activity: FragmentActivity, autoConnect: Boolean, onConnected: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<SavedConnection?>(null) }
    var loaded by remember { mutableStateOf(false) }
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
            } catch (e: KeyPermanentlyInvalidatedException) {
                app.store.clear()
                saved = null
                error = "Биометрия на телефоне изменилась. Введите ключ API заново."
            } catch (e: BackendException) {
                error = e.message
            } catch (e: GeneralSecurityException) {
                error = KEYSTORE_ERROR
            } catch (e: ProviderException) { // Сбой самого Keystore; не наследник GeneralSecurityException.
                error = KEYSTORE_ERROR
            } finally {
                busy = false
            }
        }
    }

    /** null, если пользователь отменил биометрию. */
    suspend fun unlock(cipher: Cipher, biometric: Boolean, title: String): Cipher? {
        if (!biometric) return cipher
        return when (val r = BiometricAuth.authenticate(activity, cipher, title)) {
            is BiometricResult.Success -> r.cipher
            is BiometricResult.Error -> { error = r.message; null }
            BiometricResult.Cancelled -> null
        }
    }

    suspend fun open(url: HttpUrl, credentials: Credentials): Session {
        val backend = app.createBackend(url, credentials)
        // Один запрос до всех остальных: неверный ключ не должен вызвать серию отказов и блокировку адреса.
        val version = try {
            backend.version()
        } catch (e: BackendException.Forbidden) {
            // Привилегии нет, но сам ключ принят. Остальные разделы проверят свои права сами.
            if (e.privilege == null) throw e else null
        }
        return Session(url, version, backend)
    }

    fun openSaved(c: SavedConnection) = run {
        val cipher = unlock(CryptoManager.decryptCipher(c.biometric, c.iv), c.biometric, "Подключение к pfSense")
            ?: return@run
        app.session = open(c.url.toHttpUrl(), Credentials.decode(cipher.doFinal(c.encryptedKey)))
        onConnected()
    }

    LaunchedEffect(Unit) {
        saved = app.store.load()
        loaded = true
        // BiometricPrompt нельзя показать, пока экран не на переднем плане (например, телефон заблокирован).
        if (autoConnect) saved?.let { activity.withResumed {}; openSaved(it) }
    }

    val current = saved
    when {
        !loaded -> Unit
        current != null -> SavedConnectionScreen(
            host = current.url.toHttpUrl().host, busy = busy, error = error,
            onConnect = { openSaved(current) },
            onForget = { run { app.store.clear(); CryptoManager.deleteKeys(); saved = null } },
        )
        else -> ConnectScreen(
            biometricAvailable = remember { BiometricAuth.isAvailable(activity) }, busy = busy, error = error,
        ) { rawUrl, credentials, biometric ->
            val url = PfRestClient.normalizeUrl(rawUrl)
            val problem = credentials.problem()
            when {
                url == null -> error = BAD_URL
                problem != null -> error = problem
                else -> run {
                    val session = open(url, credentials)
                    val cipher = unlock(CryptoManager.encryptCipher(biometric), biometric, "Сохранить вход")
                        ?: return@run
                    app.store.save(SavedConnection(url.toString(), biometric, cipher.iv, cipher.doFinal(Credentials.encode(credentials))))
                    app.session = session
                    onConnected()
                }
            }
        }
    }
}

@Composable
fun ConnectScreen(
    biometricAvailable: Boolean,
    busy: Boolean,
    error: String?,
    onSubmit: (url: String, credentials: Credentials, biometric: Boolean) -> Unit,
) {
    var url by rememberSaveable { mutableStateOf("") }
    // Намеренно не rememberSaveable: ключ и пароль не должны попасть в сохранённое состояние системы.
    val input = remember { CredentialsInput() }
    var biometric by rememberSaveable { mutableStateOf(biometricAvailable) }
    ConnectLayout("Подключение к pfSense") {
        Text("Нужен пакет REST API (pfREST) и отдельный пользователь с правами только на чтение.",
            style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            url, { url = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
            label = { Text("Адрес") }, placeholder = { Text("https://pfsense.example.com") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        CredentialsFields(input, enabled = !busy)
        if (biometricAvailable) Row(
            Modifier.fillMaxWidth().toggleable(biometric, enabled = !busy, role = Role.Switch) { biometric = it }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Открывать по биометрии", Modifier.weight(1f))
            Switch(biometric, null, enabled = !busy)
        }
        if (error != null) ErrorCard(error)
        Button({ onSubmit(url, input.value(), biometric) }, Modifier.fillMaxWidth(), enabled = !busy) {
            Text(if (busy) "Проверяем…" else "Подключиться")
        }
    }
}

@Composable
fun SavedConnectionScreen(host: String, busy: Boolean, error: String?, onConnect: () -> Unit, onForget: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    ConnectLayout(host) {
        if (error != null) ErrorCard(error)
        Button(onConnect, Modifier.fillMaxWidth(), enabled = !busy) {
            Text(if (busy) "Подключаемся…" else "Подключиться")
        }
        TextButton({ confirm = true }, Modifier.fillMaxWidth(), enabled = !busy) { Text("Удалить подключение") }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Удалить подключение?") },
        text = { Text("Ключ API или пароль будет удалён с телефона. Ключ на pfSense останется, отозвать его можно в System → REST API → Keys.") },
        confirmButton = { TextButton({ confirm = false; onForget() }) { Text("Удалить") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Отмена") } },
    )
}

@Composable
private fun ConnectLayout(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                content()
            }
        }
    }
}
