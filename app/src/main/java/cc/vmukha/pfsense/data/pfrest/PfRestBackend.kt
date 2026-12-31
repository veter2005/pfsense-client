package cc.vmukha.pfsense.data.pfrest

import cc.vmukha.pfsense.domain.*
import kotlinx.serialization.SerializationException
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class PfRestBackend(private val api: PfRestApi) : FirewallBackend {

    override suspend fun version() = call("api-v2-system-version-get") {
        api.version().data.version ?: "неизвестна"
    }

    override suspend fun system() = call("api-v2-status-system-get") {
        api.system().data.run {
            SystemInfo(
                platform, uptime, cpuModel, cpuCount, cpuLoadAvg.orEmpty(),
                cpuUsage, memUsage, swapUsage, diskUsage, tempC,
            )
        }
    }

    override suspend fun interfaceStates() = call("api-v2-interfaces-get") {
        api.interfaceConfigs().data.mapNotNull { c -> c.id.text()?.let { it to (c.enable ?: false) } }.toMap()
    }

    override suspend fun interfaces(): List<NetInterface> {
        val status = call("api-v2-status-interfaces-get") { api.interfaces().data }
        // Без прав на настройки состояние неизвестно, но статус всё равно показываем.
        val states = try { interfaceStates() } catch (e: BackendException) { null }
        return status.map {
            val enabled = states?.get(it.name.orEmpty())
            NetInterface(
                id = it.name.orEmpty(),
                title = it.descr.text() ?: it.name.text() ?: it.hwif.orEmpty(),
                device = it.hwif.text(),
                enabled = enabled,
                health = when {
                    enabled == false -> Health.UNKNOWN
                    it.status == "up" || it.status == "associated" -> Health.OK
                    it.status == null -> Health.UNKNOWN
                    else -> Health.DOWN
                },
                status = it.status.text(),
                ipv4 = cidr(it.ipaddr, it.subnet),
                ipv6 = cidr(it.ipaddrv6, it.subnetv6),
                mac = it.macaddr.text(),
                media = it.media.text(),
                bytesIn = it.inbytes ?: 0,
                bytesOut = it.outbytes ?: 0,
                errors = (it.inerrs ?: 0) + (it.outerrs ?: 0),
            )
        }
    }

    override suspend fun gateways() = call("api-v2-status-gateways-get") {
        api.gateways().data.map {
            val sub = it.substatus.text()?.takeIf { s -> s != "none" }
            Gateway(
                name = it.name.orEmpty(),
                health = when {
                    it.status == null || it.status == "pending" -> Health.UNKNOWN
                    "down" in it.status || sub == "force_down" -> Health.DOWN
                    sub != null || it.status != "online" -> Health.WARNING
                    else -> Health.OK
                },
                status = listOfNotNull(it.status.text(), sub).distinct().joinToString(", ").text(),
                monitorIp = it.monitorip.text(),
                delayMs = it.delay,
                stddevMs = it.stddev,
                lossPercent = it.loss,
            )
        }
    }

    override suspend fun services() = call("api-v2-status-services-get") {
        api.services().data
            .map { ServiceInfo(it.name, it.description.text() ?: it.name, it.enabled, it.status) }
            .sortedBy { it.name.lowercase() }
    }

    override suspend fun dhcpLeases() = call("api-v2-status-dhcp-server-leases-get") {
        api.dhcpLeases().data.map {
            DhcpLease(
                it.ip.orEmpty(), it.mac.text(), it.hostname.text(), it.descr.text(), it.iface.text(),
                it.activeStatus.text(), it.onlineStatus.text(), it.ends.text(),
            )
        }
    }

    override suspend fun openVpnServers() = call("api-v2-status-openvpn-servers-get") {
        api.openVpnServers().data.map { s ->
            OpenVpnServer(s.name.text() ?: "OpenVPN", s.mode.text(), s.port.text(), s.conns.orEmpty()
                // Management-интерфейс OpenVPN при сбое отдаёт пустую запись вместо клиента.
                .filter { it.commonName.text() != null || it.remoteHost.text() != null }
                .map {
                    OpenVpnConnection(
                        name = it.commonName.text()?.takeIf { n -> n != "UNDEF" }
                            ?: it.userName.text() ?: "Без имени",
                        remote = it.remoteHost.text(),
                        virtualAddresses = listOfNotNull(it.virtualAddr.text(), it.virtualAddr6.text()),
                        bytesIn = it.bytesRecv ?: 0,
                        bytesOut = it.bytesSent ?: 0,
                        since = it.connectTime.text(),
                    )
                })
        }
    }

    override suspend fun openVpnClients() = call("api-v2-status-openvpn-clients-get") {
        api.openVpnClients().data.map {
            OpenVpnClient(
                name = it.name.text() ?: "OpenVPN",
                health = when (it.status?.lowercase()) {
                    "up", "connected" -> Health.OK
                    "down" -> Health.DOWN
                    null -> Health.UNKNOWN
                    else -> Health.WARNING
                },
                status = it.stateDetail.text() ?: it.status.text(),
                remote = it.remoteHost.text(),
                virtualAddresses = listOfNotNull(it.virtualAddr.text(), it.virtualAddr6.text()),
                since = it.connectTime.text(),
            )
        }
    }

    override suspend fun ipsecTunnels() = call("api-v2-status-ipsec-sas-get") {
        api.ipsecSas().data.map {
            IpsecTunnel(
                id = it.conId.text() ?: "IPsec",
                health = if (it.state == "ESTABLISHED") Health.OK else Health.WARNING,
                state = it.state.text(),
                local = it.localHost.text(),
                remote = it.remoteHost.text(),
                ikeVersion = it.version,
                encryption = listOfNotNull(it.encrAlg.text(), it.encrKeysize?.takeIf { k -> k > 0 }?.toString())
                    .joinToString("-").text(),
                establishedSeconds = it.established,
                children = it.childSas.orEmpty().map { c ->
                    IpsecChild(
                        c.name.orEmpty(), c.state.text(), c.localTs.orEmpty(), c.remoteTs.orEmpty(),
                        c.bytesIn ?: 0, c.bytesOut ?: 0,
                    )
                },
            )
        }
    }

    override suspend fun wireGuardTunnels() = call("api-v2-status-wireguard-tunnels-get") {
        api.wireGuardTunnels().data.map { t ->
            WireGuardTunnel(
                name = t.name.orEmpty(),
                description = t.descr.text(),
                health = when (t.status) { "up" -> Health.OK; "down" -> Health.DOWN; else -> Health.UNKNOWN },
                listenPort = t.listenPort.text(),
                peers = t.peers.orEmpty().map {
                    WireGuardPeer(
                        title = it.descr.text() ?: it.publicKey?.take(12)?.plus("…") ?: "Без имени",
                        endpoint = it.endpoint.text()?.takeIf { e -> e != "(none)" },
                        allowedIps = it.allowedIps.orEmpty(),
                        latestHandshake = it.latestHandshake?.takeIf { h -> h > 0 },
                        bytesIn = it.transferRx ?: 0,
                        bytesOut = it.transferTx ?: 0,
                    )
                },
            )
        }
    }

    override suspend fun rules() = call("api-v2-firewall-rules-get") {
        api.rules().data.map {
            FirewallRule(
                tracker = it.tracker,
                action = ruleAction(it.type),
                interfaces = it.interfaces.orEmpty(),
                floating = it.floating ?: false,
                ipVersion = when (it.ipprotocol) {
                    "inet" -> "IPv4"; "inet6" -> "IPv6"; "inet46" -> "IPv4+6"; else -> it.ipprotocol.orEmpty()
                },
                protocol = it.protocol.text(),
                source = withPort(it.source, it.sourcePort),
                destination = withPort(it.destination, it.destinationPort),
                description = it.descr.orEmpty(),
                disabled = it.disabled ?: false,
                logged = it.log ?: false,
                gateway = it.gateway.text(),
            )
        }
    }

    override suspend fun aliases() = call("api-v2-firewall-aliases-get") {
        api.aliases().data.map {
            FirewallAlias(
                it.name, it.type.orEmpty(), it.descr.orEmpty(),
                it.address.orEmpty().mapIndexed { i, a -> AliasEntry(a, it.detail?.getOrNull(i).text()) },
            )
        }.sortedBy { it.name.lowercase() }
    }

    override suspend fun firewallLog(limit: Int) = call("api-v2-status-logs-firewall-get") {
        // API отдаёт последние записи в хронологическом порядке.
        api.firewallLog(limit).data.mapNotNull { it.text.text() }.asReversed().map(FilterLogParser::parse)
    }

    override suspend fun gatewayInterfaces() = call("api-v2-routing-gateways-get") {
        api.routingGateways().data.mapNotNull { g ->
            val name = g.name.text() ?: return@mapNotNull null
            GatewayInterface(name, g.iface.text() ?: return@mapNotNull null)
        }
    }

    private suspend fun <T> call(privilege: String, block: suspend () -> T): T = pfRestCall(privilege, block)
}

/** Переводит ошибки HTTP, сети и разбора в [BackendException] с понятным текстом. */
internal suspend fun <T> pfRestCall(privilege: String, block: suspend () -> T): T = try {
    block()
} catch (e: HttpException) {
    throw httpError(e, privilege)
} catch (e: KeyRejectedException) {
    throw BackendException.Unauthorized()
} catch (e: AuthHttpException) {
    throw httpError(e.code, e.body, "api-v2-auth-jwt-post")
} catch (e: SerializationException) {
    throw BackendException.Server("Не удалось разобрать ответ. Возможно, это другая версия pfREST.")
} catch (e: IOException) {
    throw BackendException.Network(
        // У имени может быть несколько адресов (IPv4 и IPv6). OkHttp бросает ошибку первого,
        // остальные кладёт в suppressed; проблема с сертификатом важнее недоступного адреса.
        // Корутины могут обернуть исключение копией, поэтому смотрим и причины.
        when (generateSequence<Throwable>(e) { it.cause }.take(10)
            .flatMap { sequenceOf(it, *it.suppressed) }.firstOrNull { it is SSLException } ?: e) {
            is SSLException -> "Не удалось проверить сертификат pfSense или установить HTTPS."
            is UnknownHostException -> "Адрес не найден. Проверьте имя сервера, DNS и VPN."
            is SocketTimeoutException, is ConnectException ->
                "pfSense не отвечает. Проверьте, что телефон в локальной сети или подключён к VPN."
            else -> "Ошибка сети. Проверьте подключение."
        }, e,
    )
}

private fun httpError(e: HttpException, privilege: String): BackendException =
    httpError(e.code(), e.response()?.errorBody()?.string().orEmpty(), privilege)

private fun httpError(code: Int, text: String, privilege: String): BackendException {
    val body = runCatching { pfRestJson.decodeFromString<ErrorDto>(text) }.getOrNull()
    return when (code) {
        401 -> BackendException.Unauthorized()
        403 -> BackendException.Forbidden(privilege.takeIf { body?.responseId == "AUTH_AUTHORIZATION_FAILED" })
        404 -> BackendException.NotFound()
        424 -> BackendException.MissingPackage()
        in 300..399 -> BackendException.Server("Сервер перенаправляет на другой адрес. Укажите конечный адрес pfSense.")
        else -> BackendException.Server(
            listOfNotNull("Ошибка сервера $code", body?.message.text()).joinToString(": ")
        )
    }
}

internal fun String?.text(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
/** pfSense отдаёт маску IPv4 как «255.255.255.224»; показываем её префиксом «/27». */
private fun cidr(ip: String?, bits: String?): String? = ip.text()?.let { a ->
    bits.text()?.let { b -> "$a/${Safety.prefixLength(b) ?: b}" } ?: a
}
private fun withPort(address: String?, port: String?): String =
    listOfNotNull(address.text() ?: "any", port.text()?.let { "порт $it" }).joinToString(", ")
