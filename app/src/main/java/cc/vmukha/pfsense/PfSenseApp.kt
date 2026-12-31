package cc.vmukha.pfsense

import android.app.Application
import cc.vmukha.pfsense.auth.ConnectionStore
import cc.vmukha.pfsense.data.pfrest.PfRestActions
import cc.vmukha.pfsense.data.pfrest.PfRestBackend
import cc.vmukha.pfsense.data.pfrest.PfRestClient
import cc.vmukha.pfsense.domain.Credentials
import cc.vmukha.pfsense.domain.FirewallActions
import cc.vmukha.pfsense.domain.FirewallBackend
import okhttp3.HttpUrl

class PfSenseApp : Application() {
    val store by lazy { ConnectionStore(this) }

    /** Активное подключение живёт только в памяти процесса. */
    @Volatile var session: Session? = null

    /** Пользователь отключился сам: не открываем сохранённое подключение автоматически. */
    @Volatile var disconnected = false

    fun createBackend(url: HttpUrl, credentials: Credentials): FirewallBackend =
        PfRestBackend(PfRestClient.api(url, PfRestClient.okHttp(credentials, url)))

    /** Клиент действий создаётся на одно действие и сразу забывается вместе с расшифрованными данными входа. */
    fun createActions(url: HttpUrl, credentials: Credentials): FirewallActions =
        PfRestActions(PfRestClient.actionsApi(url, PfRestClient.actionsOkHttp(credentials, url)))
}

class Session(val url: HttpUrl, val version: String?, val backend: FirewallBackend) {
    val host: String get() = url.host
}
