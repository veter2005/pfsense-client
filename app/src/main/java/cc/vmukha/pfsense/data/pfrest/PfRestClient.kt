package cc.vmukha.pfsense.data.pfrest

import cc.vmukha.pfsense.domain.Credentials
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

/**
 * Подписывает запрос и останавливает запросы после отказа. На 401 с JWT токен обновляется и запрос
 * повторяется один раз: 401 значит, что pfSense запрос не выполнил, поэтому повтор безопасен и для записи.
 */
internal fun signed(chain: Interceptor.Chain, auth: RequestAuth, rejected: () -> Boolean, reject: () -> Unit): Response {
    if (rejected()) throw KeyRejectedException()
    fun send(): Pair<Response, String> {
        val (name, value) = auth.header()
        val request = chain.request().newBuilder().header(name, value).header("Accept", "application/json").build()
        return chain.proceed(request) to value
    }
    val (first, used) = send()
    if (first.code != 401) return first
    if (!auth.refreshAfter401(used)) { reject(); return first }
    first.close()
    val (second, _) = send()
    if (second.code == 401) reject()
    return second
}

/** Пропускает только GET и останавливает запросы после первого окончательного отказа. */
class PfRestInterceptor(private val auth: RequestAuth) : Interceptor {
    constructor(apiKey: String) : this(KeyAuth(apiKey))

    @Volatile private var rejected = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") throw IOException("Read-only client: ${request.method} blocked")
        return signed(chain, auth, { rejected }, { rejected = true })
    }
}

/**
 * Клиент для ключа действий. Пропускает только запросы из [ALLOWED]: даже ошибка в коде приложения
 * не отправит этим ключом ничего другого.
 */
class PfRestActionsInterceptor(private val auth: RequestAuth) : Interceptor {
    constructor(apiKey: String) : this(KeyAuth(apiKey))

    @Volatile private var rejected = false

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath.removePrefix("/api/v2/")
        if ("${request.method} $path" !in ALLOWED) throw IOException("Request not allowed: ${request.method} $path")
        return signed(chain, auth, { rejected }, { rejected = true })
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

    /** [configure] применяется и к клиенту запросов, и к клиенту токена (в тестах — доверие к сертификату). */
    fun okHttp(credentials: Credentials, baseUrl: HttpUrl, configure: OkHttpClient.Builder.() -> Unit = {}): OkHttpClient =
        base().apply(configure).addInterceptor(PfRestInterceptor(auth(credentials, baseUrl, configure))).build()

    fun actionsOkHttp(apiKey: String): OkHttpClient = actions(KeyAuth(apiKey)).build()

    fun actionsOkHttp(credentials: Credentials, baseUrl: HttpUrl, configure: OkHttpClient.Builder.() -> Unit = {}): OkHttpClient =
        actions(auth(credentials, baseUrl, configure)).apply(configure).build()

    /** Применение правил может занять больше времени, чем чтение, поэтому таймаут чтения больше. */
    private fun actions(auth: RequestAuth) = base()
        .readTimeout(60, TimeUnit.SECONDS)
        // Повтор запроса на запись после обрыва может выполнить действие дважды.
        .retryOnConnectionFailure(false)
        .addInterceptor(PfRestActionsInterceptor(auth))

    private fun auth(credentials: Credentials, baseUrl: HttpUrl, configure: OkHttpClient.Builder.() -> Unit): RequestAuth =
        when (credentials) {
            is Credentials.ApiKey -> KeyAuth(credentials.key)
            // Клиент токена без перехватчиков: он отправляет только один POST на auth/jwt.
            is Credentials.Password -> JwtAuth(baseUrl, credentials, base().apply(configure).retryOnConnectionFailure(false).build())
        }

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
