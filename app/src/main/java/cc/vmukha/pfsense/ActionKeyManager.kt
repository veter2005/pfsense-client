package cc.vmukha.pfsense

import android.security.keystore.KeyPermanentlyInvalidatedException
import androidx.fragment.app.FragmentActivity
import cc.vmukha.pfsense.auth.BiometricAuth
import cc.vmukha.pfsense.auth.BiometricResult
import cc.vmukha.pfsense.auth.CryptoManager
import cc.vmukha.pfsense.auth.SavedActionKey
import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.Credentials
import cc.vmukha.pfsense.domain.FirewallActions
import cc.vmukha.pfsense.ui.ActionKeys
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.Cipher

/**
 * Ключ для действий в Keystore. Расшифровывается на одно действие после строгой биометрии;
 * расшифрованный ключ живёт только в клиенте этого действия.
 */
class ActionKeyManager(
    private val app: PfSenseApp,
    private val activity: FragmentActivity,
    private val session: Session,
) : ActionKeys {
    override val biometricAvailable: Boolean = BiometricAuth.isAvailable(activity)

    override suspend fun hasKey() = app.store.loadActionKey() != null

    override suspend fun save(credentials: Credentials): Boolean {
        // Сначала проверяем данные входа запросом без изменений, потом сохраняем.
        app.createActions(session.url, credentials).verify()
        val cipher = authenticate(keystore { CryptoManager.actionEncryptCipher() }, "Сохранить вход для действий") ?: return false
        app.store.saveActionKey(SavedActionKey(cipher.iv, keystore { cipher.doFinal(Credentials.encode(credentials)) }))
        return true
    }

    override suspend fun delete() {
        app.store.clearActionKey()
        CryptoManager.deleteActionKey()
    }

    override suspend fun allowWanLan() = app.store.allowWanLan()

    override suspend fun setAllowWanLan(allow: Boolean) = app.store.setAllowWanLan(allow)

    override suspend fun unlock(title: String): FirewallActions? {
        val saved = app.store.loadActionKey() ?: throw BackendException.Refused("Ключ для действий не сохранён.")
        val cipher = try {
            CryptoManager.actionDecryptCipher(saved.iv)
        } catch (e: KeyPermanentlyInvalidatedException) {
            delete()
            throw BackendException.Refused("Биометрия на телефоне изменилась. Добавьте ключ для действий заново.")
        }.let { keystore { it } }
        val unlocked = authenticate(cipher, title) ?: return null
        val credentials = keystore { Credentials.decode(unlocked.doFinal(saved.encryptedKey)) }
        return app.createActions(session.url, credentials)
    }

    private suspend fun authenticate(cipher: Cipher, title: String): Cipher? =
        when (val r = BiometricAuth.authenticate(activity, cipher, title, session.host)) {
            is BiometricResult.Success -> r.cipher
            is BiometricResult.Error -> throw BackendException.Refused(r.message)
            BiometricResult.Cancelled -> null
        }

    private inline fun <T> keystore(block: () -> T): T = try {
        block()
    } catch (e: KeyPermanentlyInvalidatedException) {
        throw e
    } catch (e: GeneralSecurityException) {
        throw BackendException.Refused("Не удалось открыть хранилище ключей. Удалите ключ для действий и добавьте его заново.")
    } catch (e: ProviderException) {
        throw BackendException.Refused("Не удалось открыть хранилище ключей. Удалите ключ для действий и добавьте его заново.")
    }
}
