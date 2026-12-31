package cc.vmukha.pfsense

import android.app.Application
import cc.vmukha.pfsense.auth.ConnectionStore
import cc.vmukha.pfsense.data.pfrest.PfRestBackend
import cc.vmukha.pfsense.data.pfrest.PfRestClient
import cc.vmukha.pfsense.domain.FirewallBackend
import okhttp3.HttpUrl

class PfSenseApp : Application() {
    val store by lazy { ConnectionStore(this) }

    /** Активное подключение живёт только в памяти процесса. */
    @Volatile var session: Session? = null

    /** Пользователь отключился сам: не открываем сохранённое подключение автоматически. */
    @Volatile var disconnected = false

    fun createBackend(url: HttpUrl, apiKey: String): FirewallBackend =
        PfRestBackend(PfRestClient.api(url, PfRestClient.okHttp(apiKey)))
}

class Session(val host: String, val version: String?, val backend: FirewallBackend)
