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

object PfRestClient {
    /** Приводит ввод пользователя к корню сервера. Возвращает null, если адрес не HTTPS или не разбирается. */
    fun normalizeUrl(raw: String): HttpUrl? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        return url.newBuilder().encodedPath("/").query(null).fragment(null).build()
    }

    fun okHttp(apiKey: String): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        // OkHttp не убирает X-API-Key при переходе на другой хост, поэтому редиректы выключены.
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(PfRestInterceptor(apiKey))
        .build()

    fun api(baseUrl: HttpUrl, client: OkHttpClient): PfRestApi = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(pfRestJson.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(PfRestApi::class.java)
}
