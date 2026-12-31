package cc.vmukha.pfsense.data.pfrest

import kotlinx.serialization.json.JsonObject
import retrofit2.http.*

/** Запросы ключа действий. Список совпадает с [PfRestActionsInterceptor.ALLOWED]. */
interface PfRestActionsApi {
    @GET("api/v2/firewall/rules")
    suspend fun rules(): Envelope<List<RuleRefDto>>

    @GET("api/v2/firewall/rule")
    suspend fun rule(@Query("id") id: Int): Envelope<RuleRefDto>

    @PATCH("api/v2/firewall/rule")
    suspend fun patchRule(@Body body: RulePatchDto): Envelope<RuleRefDto>

    @GET("api/v2/firewall/aliases")
    suspend fun aliases(): Envelope<List<AliasRefDto>>

    @GET("api/v2/firewall/alias")
    suspend fun alias(@Query("id") id: Int): Envelope<AliasRefDto>

    @PATCH("api/v2/firewall/alias")
    suspend fun patchAlias(@Body body: AliasPatchDto): Envelope<AliasRefDto>

    @GET("api/v2/firewall/apply")
    suspend fun firewallApplyStatus(): Envelope<FirewallApplyDto>

    @POST("api/v2/firewall/apply")
    suspend fun firewallApply(@Body body: JsonObject): Envelope<FirewallApplyDto>

    @GET("api/v2/status/services")
    suspend fun services(): Envelope<List<ServiceRefDto>>

    @POST("api/v2/status/service")
    suspend fun serviceAction(@Body body: ServiceActionDto): Envelope<ServiceRefDto>

    @GET("api/v2/status/openvpn/servers")
    suspend fun openVpnServers(): Envelope<List<OpenVpnServerRefDto>>

    @DELETE("api/v2/status/openvpn/server/connection")
    suspend fun killOpenVpnConnection(@Query("parent_id") serverId: Int, @Query("id") connectionId: Int)

    @POST("api/v2/services/wake_on_lan/send")
    suspend fun wakeOnLan(@Body body: WakeOnLanDto)

    @GET("api/v2/interfaces")
    suspend fun interfaces(): Envelope<List<NetworkInterfaceRefDto>>

    @GET("api/v2/interface")
    suspend fun networkInterface(@Query("id") id: String): Envelope<NetworkInterfaceRefDto>

    @PATCH("api/v2/interface")
    suspend fun patchInterface(@Body body: InterfacePatchDto): Envelope<NetworkInterfaceRefDto>

    @GET("api/v2/interface/apply")
    suspend fun interfaceApplyStatus(): Envelope<InterfaceApplyDto>

    @POST("api/v2/interface/apply")
    suspend fun interfaceApply(@Body body: JsonObject): Envelope<InterfaceApplyDto>
}
