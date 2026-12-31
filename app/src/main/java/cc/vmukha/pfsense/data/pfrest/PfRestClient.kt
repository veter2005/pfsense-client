package cc.vmukha.pfsense.data.pfrest

import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit

internal val pfRestJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

/** Ключ уже отклонён: дальше не ходим в сеть, чтобы Login Protection на pfSense не заблокировал телефон. */
class KeyRejectedException : IOException("API key rejected")

/** Добавляет ключ, пропускает только GET и останавливает запросы после первого ответа 401. */
class PfRestInterceptor(private val apiKey: String) : Interceptor {
    @Volatile private var rejected = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") throw IOException("Read-only client: ${request.method} blocked")
        if (rejected) throw KeyRejectedException()
        val response = chain.proceed(
            request.newBuilder().header("X-API-Key", apiKey).header("Accept", "application/json").build()
        )
        if (response.code == 401) rejected = true
        return response
    }
}

/**
 * Клиент для ключа действий. Пропускает только запросы из [ALLOWED]: даже ошибка в коде приложения
 * не отправит этим ключом ничего другого.
 */
class PfRestActionsInterceptor(private val apiKey: String) : Interceptor {
    @Volatile private var rejected = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath.removePrefix("/api/v2/")
        if ("${request.method} $path" !in ALLOWED) throw IOException("Request not allowed: ${request.method} $path")
        if (rejected) throw KeyRejectedException()
        val response = chain.proceed(
            request.newBuilder().header("X-API-Key", apiKey).header("Accept", "application/json").build()
        )
        if (response.code == 401) rejected = true
        return response
    }

    companion object {
        val ALLOWED = setOf(
            "GET firewall/rules", "GET firewall/rule", "PATCH firewall/rule",
            "GET firewall/aliases", "GET firewall/alias", "PATCH firewall/alias",
            "GET firewall/apply", "POST firewall/apply",
            "GET status/services", "POST status/service",
            "GET status/openvpn/servers", "DELETE status/openvpn/server/connection",
            "POST services/wake_on_lan/send",
            "GET interfaces", "GET interface", "PATCH interface",
            "GET interface/apply", "POST interface/apply",
        )
    }
}

object PfRestClient {
    /** Приводит ввод пользователя к корню сервера. Возвращает null, если адрес не HTTPS или не разбирается. */
    fun normalizeUrl(raw: String): HttpUrl? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        return url.newBuilder().encodedPath("/").query(null).fragment(null).build()
    }

    fun okHttp(apiKey: String): OkHttpClient = base().addInterceptor(PfRestInterceptor(apiKey)).build()

    /** Применение правил может занять больше времени, чем чтение, поэтому таймаут чтения больше. */
    fun actionsOkHttp(apiKey: String): OkHttpClient = base()
        .readTimeout(60, TimeUnit.SECONDS)
        // Повтор запроса на запись после обрыва может выполнить действие дважды.
        .retryOnConnectionFailure(false)
        .addInterceptor(PfRestActionsInterceptor(apiKey))
        .build()

    private fun base() = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // OkHttp не убирает X-API-Key при переходе на другой хост, поэтому редиректы выключены.
        .followRedirects(false)
        .followSslRedirects(false)

    fun api(baseUrl: HttpUrl, client: OkHttpClient): PfRestApi = retrofit(baseUrl, client).create(PfRestApi::class.java)

    fun actionsApi(baseUrl: HttpUrl, client: OkHttpClient): PfRestActionsApi =
        retrofit(baseUrl, client).create(PfRestActionsApi::class.java)

    private fun retrofit(baseUrl: HttpUrl, client: OkHttpClient) = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(pfRestJson.asConverterFactory("application/json".toMediaType()))
        .build()
}
