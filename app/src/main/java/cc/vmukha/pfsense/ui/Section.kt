package cc.vmukha.pfsense.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cc.vmukha.pfsense.domain.BackendException
import cc.vmukha.pfsense.domain.FirewallBackend
import cc.vmukha.pfsense.domain.Safety
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.InetAddress

data class SectionState<T>(
    val data: T? = null,
    val error: String? = null,
    val loading: Boolean = false,
    val updatedAt: Long? = null,
)

/**
 * Одна независимая порция данных. Ошибка в ней не мешает соседним разделам,
 * а при неудачном обновлении прежние данные остаются на экране вместе с ошибкой.
 */
class Section<T>(private val scope: CoroutineScope, private val fetch: suspend () -> T) {
    private val _state = MutableStateFlow(SectionState<T>())
    val state: StateFlow<SectionState<T>> = _state.asStateFlow()
    private var job: Job? = null

    /** [force] отменяет идущую загрузку: её ответ мог быть получен до действия и показать старое состояние. */
    fun refresh(force: Boolean = false) {
        if (job?.isActive == true) {
            if (!force) return
            job?.cancel()
        }
        _state.update { it.copy(loading = true) }
        job = scope.launch {
            try {
                val data = fetch()
                _state.value = SectionState(data, updatedAt = System.currentTimeMillis())
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackendException) {
                _state.update { it.copy(error = e.message, loading = false) }
            } catch (e: Exception) {
                _state.update { it.copy(error = "Непредвиденная ошибка: ${e.javaClass.simpleName}", loading = false) }
            }
        }
    }

    /** Обновляет раздел, если он уже загружался и данные старше [maxAgeMillis]. */
    fun refreshIfOlder(maxAgeMillis: Long, now: Long = System.currentTimeMillis()) {
        val updated = _state.value.updatedAt ?: return
        if (now - updated > maxAgeMillis) refresh()
    }

    fun loadOnce() {
        val s = _state.value
        if (s.data == null && s.error == null) refresh()
    }
}

/** Разделы живут, пока открыто подключение, поэтому переход между вкладками не вызывает новых запросов. */
class DashboardViewModel(backend: FirewallBackend, host: String? = null) : ViewModel() {
    private fun <T> section(fetch: suspend () -> T) = Section(viewModelScope, fetch)

    val system = section(backend::system)
    val interfaces = section(backend::interfaces)
    val gateways = section(backend::gateways)
    val services = section(backend::services)
    val leases = section(backend::dhcpLeases)
    val openVpnServers = section(backend::openVpnServers)
    val openVpnClients = section(backend::openVpnClients)
    val ipsec = section(backend::ipsecTunnels)
    val wireGuard = section(backend::wireGuardTunnels)
    val rules = section(backend::rules)
    val aliases = section(backend::aliases)
    val log = section { backend.firewallLog(LOG_LIMIT) }
    val routingGateways = section(backend::gatewayInterfaces)

    private val all = listOf(system, interfaces, gateways, services, leases, openVpnServers, openVpnClients,
        ipsec, wireGuard, rules, aliases, log, routingGateways)

    /** При возврате в приложение обновляет то, что уже показывалось и устарело. */
    fun refreshStale(maxAgeMillis: Long = STALE_AFTER) = all.forEach { it.refreshIfOlder(maxAgeMillis) }

    val actions = ActionsController(viewModelScope)
    /** Сохранён ли ключ для действий. Без него кнопки действий не показываются. */
    val actionsEnabled = MutableStateFlow(false)
    val allowWanLan = MutableStateFlow(false)

    /** Адреса pfSense, к которым подключено приложение. Пустой список — определить не удалось. */
    private val hostAddresses = MutableStateFlow<List<InetAddress>>(emptyList())

    init {
        if (host != null) viewModelScope.launch(Dispatchers.IO) {
            hostAddresses.value = runCatching { InetAddress.getAllByName(host).toList() }.getOrDefault(emptyList())
        }
    }

    /** Внутреннее имя интерфейса подключения или null, если оно неизвестно. */
    fun connectionInterface(): String? =
        interfaces.state.value.data?.let { Safety.connectionInterface(it, hostAddresses.value) }

    companion object {
        const val LOG_LIMIT = 200
        const val STALE_AFTER = 2 * 60_000L
    }
}
