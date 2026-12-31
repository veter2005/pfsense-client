package cc.vmukha.pfsense.data.pfrest

import cc.vmukha.pfsense.domain.Credentials
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

/** Как подписывать запросы к pfREST. */
interface RequestAuth {
    /** Имя и значение заголовка для очередного запроса. Может сходить за новым токеном. */
    fun header(): Pair<String, String>

    /** pfSense ответил 401 на запрос с [used]. true — данные обновлены, запрос можно повторить один раз. */
    fun refreshAfter401(used: String): Boolean
}

class KeyAuth(private val key: String) : RequestAuth {
    override fun header() = "X-API-Key" to key
    override fun refreshAfter401(used: String) = false
}

/** Ответ pfREST на запрос токена с кодом ошибки. Переводится в [cc.vmukha.pfsense.domain.BackendException]. */
class AuthHttpException(val code: Int, val body: String) : IOException("JWT request failed: $code")

/**
 * JWT по логину и паролю. Токен берётся при первом запросе и заново, когда до конца срока меньше [margin]
 * или когда pfSense ответил 401. Если pfSense отклонил сам пароль, новых попыток нет: иначе Login Protection
 * заблокирует адрес телефона.
 */
class JwtAuth(
    private val baseUrl: HttpUrl,
    private val credentials: Credentials.Password,
    private val client: OkHttpClient,
    private val now: () -> Long = System::currentTimeMillis,
    private val margin: Long = 60_000,
) : RequestAuth {
    private var token: String? = null
    private var expiresAt = 0L
    private var rejected = false

    @Synchronized override fun header(): Pair<String, String> {
        val t = token?.takeIf { now() < expiresAt - margin } ?: fetch()
        return "Authorization" to "Bearer $t"
    }

    @Synchronized override fun refreshAfter401(used: String): Boolean {
        if (rejected) return false
        // Токен уже обновил другой запрос: просто повторяем с ним.
        if (used != "Bearer $token") return true
        token = null
        return true
    }

    private fun fetch(): String {
        if (rejected) throw KeyRejectedException()
        val request = Request.Builder()
            .url(baseUrl.newBuilder().addPathSegments("api/v2/auth/jwt").build())
            .header("Authorization", okhttp3.Credentials.basic(credentials.username, credentials.password, Charsets.UTF_8))
            .header("Accept", "application/json")
            .post("{}".toRequestBody("application/json".toMediaType()))
            .build()
        val started = now()
        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (response.code == 401) {
                rejected = true
                throw KeyRejectedException()
            }
            if (!response.isSuccessful) throw AuthHttpException(response.code, body)
            val value = runCatching { pfRestJson.decodeFromString<Envelope<JwtDto>>(body).data.token }.getOrNull()
                ?.takeIf { it.isNotBlank() } ?: throw AuthHttpException(response.code, body)
            token = value
            // Если срок в токене не прочитать, считаем, что он короткий.
            expiresAt = expiry(value) ?: (started + FALLBACK_LIFETIME)
            return value
        }
    }

    companion object {
        const val FALLBACK_LIFETIME = 5 * 60_000L

        /** Поле exp из полезной нагрузки JWT, в миллисекундах. Подпись не проверяем: её проверит pfSense. */
        fun expiry(jwt: String): Long? = runCatching {
            val payload = String(Base64.getUrlDecoder().decode(jwt.split(".")[1].trimEnd('=')))
            pfRestJson.parseToJsonElement(payload).jsonObject["exp"]?.jsonPrimitive?.longOrNull?.times(1000)
        }.getOrNull()
    }
}

@Serializable
data class JwtDto(val token: String? = null)
