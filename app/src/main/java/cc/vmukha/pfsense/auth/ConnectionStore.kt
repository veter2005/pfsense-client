package cc.vmukha.pfsense.auth

import android.content.Context
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.dataStore by preferencesDataStore("connection")

class SavedConnection(val url: String, val biometric: Boolean, val iv: ByteArray, val encryptedKey: ByteArray)

/** Адрес хранится открыто, ключ API только зашифрованным через Keystore. */
class ConnectionStore(private val context: Context) {
    private object K {
        val url = stringPreferencesKey("url")
        val biometric = booleanPreferencesKey("biometric")
        val iv = stringPreferencesKey("iv")
        val key = stringPreferencesKey("encrypted_key")
    }

    suspend fun load(): SavedConnection? = context.dataStore.data.first().let {
        SavedConnection(
            url = it[K.url] ?: return null,
            biometric = it[K.biometric] ?: return null,
            iv = decode(it[K.iv] ?: return null),
            encryptedKey = decode(it[K.key] ?: return null),
        )
    }

    suspend fun save(c: SavedConnection) {
        context.dataStore.edit {
            it[K.url] = c.url
            it[K.biometric] = c.biometric
            it[K.iv] = encode(c.iv)
            it[K.key] = encode(c.encryptedKey)
        }
    }

    suspend fun clear() {
        context.dataStore.edit { it.clear() }
    }

    private fun encode(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun decode(s: String) = Base64.decode(s, Base64.NO_WRAP)
}
