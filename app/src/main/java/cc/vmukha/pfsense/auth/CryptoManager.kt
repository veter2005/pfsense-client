package cc.vmukha.pfsense.auth

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM в Android Keystore. Два независимых ключа: обычный и доступный только после строгой биометрии.
 * Биометрический ключ становится недействительным, если набор отпечатков или лиц изменился.
 *
 * Третий ключ шифрует ключ API для действий. Он всегда требует строгой биометрии, и каждое
 * расшифрование требует нового подтверждения: одно касание открывает ровно одно действие.
 */
object CryptoManager {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private val keyStore: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private const val ACTION_ALIAS = "pfsense_action_key_bio"

    private fun alias(biometric: Boolean) = if (biometric) "pfsense_read_key_bio" else "pfsense_read_key"

    private fun getOrCreateKey(biometric: Boolean): SecretKey = getOrCreateKey(alias(biometric), biometric)

    private fun getOrCreateKey(alias: String, biometric: Boolean): SecretKey {
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .apply {
                if (biometric) {
                    setUserAuthenticationRequired(true)
                    setInvalidatedByBiometricEnrollment(true)
                    if (Build.VERSION.SDK_INT >= 30) {
                        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    }
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    fun encryptCipher(biometric: Boolean): Cipher = try {
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey(biometric)) }
    } catch (e: KeyPermanentlyInvalidatedException) {
        keyStore.deleteEntry(alias(biometric))
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey(biometric)) }
    }

    /** Бросает [KeyPermanentlyInvalidatedException], если биометрия на телефоне изменилась. */
    fun decryptCipher(biometric: Boolean, iv: ByteArray): Cipher = Cipher.getInstance(TRANSFORMATION).apply {
        init(Cipher.DECRYPT_MODE, getOrCreateKey(biometric), GCMParameterSpec(128, iv))
    }

    fun actionEncryptCipher(): Cipher = try {
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey(ACTION_ALIAS, true)) }
    } catch (e: KeyPermanentlyInvalidatedException) {
        keyStore.deleteEntry(ACTION_ALIAS)
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey(ACTION_ALIAS, true)) }
    }

    /** Бросает [KeyPermanentlyInvalidatedException], если биометрия на телефоне изменилась. */
    fun actionDecryptCipher(iv: ByteArray): Cipher = Cipher.getInstance(TRANSFORMATION).apply {
        init(Cipher.DECRYPT_MODE, getOrCreateKey(ACTION_ALIAS, true), GCMParameterSpec(128, iv))
    }

    fun deleteActionKey() { if (keyStore.containsAlias(ACTION_ALIAS)) keyStore.deleteEntry(ACTION_ALIAS) }

    fun deleteKeys() {
        listOf(true, false).map(::alias).filter(keyStore::containsAlias).forEach(keyStore::deleteEntry)
        deleteActionKey()
    }
}
