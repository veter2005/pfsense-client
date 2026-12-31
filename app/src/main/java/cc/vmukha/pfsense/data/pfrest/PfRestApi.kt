package cc.vmukha.pfsense.data.pfrest

import retrofit2.http.GET
import retrofit2.http.Query

/** Только чтение: в версии 0.1 здесь нет ничего, кроме GET. */
interface PfRestApi {
    @GET("api/v2/system/version")
    suspend fun version(): Envelope<SystemVersionDto>

    @GET("api/v2/status/system")
    suspend fun system(): Envelope<SystemStatusDto>

    @GET("api/v2/status/interfaces")
    suspend fun interfaces(): Envelope<List<InterfaceDto>>

    @GET("api/v2/interfaces")
    suspend fun interfaceConfigs(): Envelope<List<InterfaceConfigDto>>

    @GET("api/v2/status/gateways")
    suspend fun gateways(): Envelope<List<GatewayDto>>

    @GET("api/v2/status/services")
    suspend fun services(): Envelope<List<ServiceDto>>

    @GET("api/v2/status/dhcp_server/leases")
    suspend fun dhcpLeases(): Envelope<List<DhcpLeaseDto>>

    @GET("api/v2/status/openvpn/servers")
    suspend fun openVpnServers(): Envelope<List<OpenVpnServerDto>>

    @GET("api/v2/status/openvpn/clients")
    suspend fun openVpnClients(): Envelope<List<OpenVpnClientDto>>

    @GET("api/v2/status/ipsec/sas")
    suspend fun ipsecSas(): Envelope<List<IpsecSaDto>>

    @GET("api/v2/status/wireguard/tunnels")
    suspend fun wireGuardTunnels(): Envelope<List<WireGuardTunnelDto>>

    @GET("api/v2/firewall/rules")
    suspend fun rules(): Envelope<List<FirewallRuleDto>>

    @GET("api/v2/firewall/aliases")
    suspend fun aliases(): Envelope<List<FirewallAliasDto>>

    @GET("api/v2/status/logs/firewall")
    suspend fun firewallLog(@Query("limit") limit: Int): Envelope<List<LogDto>>

    @GET("api/v2/routing/gateways")
    suspend fun routingGateways(): Envelope<List<RoutingGatewayDto>>
}
