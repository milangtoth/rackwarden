package com.milangtoth.rackwarden.data.remote.api

import com.milangtoth.rackwarden.data.remote.dto.pihole.PiholeAuthResponse
import com.milangtoth.rackwarden.data.remote.dto.pihole.PiholeBlockingRequest
import com.milangtoth.rackwarden.data.remote.dto.pihole.PiholeBlockingStatus
import com.milangtoth.rackwarden.data.remote.dto.pihole.PiholeQueryHistory
import com.milangtoth.rackwarden.data.remote.dto.pihole.PiholeStats
import com.milangtoth.rackwarden.data.remote.dto.pihole.PiholeUpstream
import com.milangtoth.rackwarden.data.remote.dto.pihole.PiholeAddDomainRequest
import kotlinx.serialization.json.JsonElement
import retrofit2.http.*

interface PiholeApi {

    @POST
    suspend fun authenticate(
        @Url url: String,
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Bypass") bypass: String = "true",
        @Header("X-Rackwarden-Allow-Self-Signed") allowSelfSigned: String = "false",
        @Body credentials: Map<String, String>
    ): PiholeAuthResponse

    @GET
    suspend fun validateLegacyAuth(
        @Url url: String,
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Bypass") bypass: String = "true",
        @Header("X-Rackwarden-Allow-Self-Signed") allowSelfSigned: String = "false"
    ): JsonElement

    @GET("api/stats/summary")
    suspend fun getStats(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null
    ): PiholeStats

    @GET("api/dns/blocking")
    suspend fun getBlockingStatus(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null
    ): PiholeBlockingStatus

    @POST("api/dns/blocking")
    suspend fun setBlocking(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Body request: PiholeBlockingRequest
    )

    // Domains (v6 API)
    @GET("api/domains")
    suspend fun getDomainsRaw(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null
    ): JsonElement

    @GET("admin/api.php")
    suspend fun getDomainsLegacy(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("list") list: String = "all",
        @Query("auth") auth: String? = null
    ): JsonElement

    @POST("api/domains/{list}/exact")
    suspend fun addDomain(
        @Path("list") list: String,
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Body request: PiholeAddDomainRequest
    )

    @GET("admin/api.php")
    suspend fun addDomainLegacy(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("list") list: String,
        @Query("add") domain: String,
        @Query("auth") auth: String? = null
    ): JsonElement

    @DELETE("api/domains/{list}/exact/{domain}")
    suspend fun removeDomain(
        @Path("list") list: String,
        @Path("domain") domain: String,
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null
    )

    @GET("admin/api.php")
    suspend fun removeDomainLegacy(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("list") list: String,
        @Query("sub") domain: String,
        @Query("auth") auth: String? = null
    ): JsonElement

    // Pi-Hole APIs return dynamic formats (arrays vs objects based on version v5/v6)
    // We return JsonElement and parse it manually in Repository exactly as iOS does.
    
    @GET("api/stats/top_domains")
    suspend fun getTopDomains(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Query("count") count: Int = 10
    ): JsonElement

    @GET("api/stats/top_queries")
    suspend fun getTopQueries(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Query("count") count: Int = 10
    ): JsonElement

    @GET("api/stats/top_blocked")
    suspend fun getTopBlocked(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Query("count") count: Int = 10
    ): JsonElement

    @GET("api/stats/top_ads")
    suspend fun getTopAds(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Query("count") count: Int = 10
    ): JsonElement

    @GET("api/stats/top_clients")
    suspend fun getTopClients(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Query("count") count: Int = 10
    ): JsonElement

    @GET("api/stats/top_sources")
    suspend fun getTopSources(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Query("count") count: Int = 10
    ): JsonElement

    @GET("api/history")
    suspend fun getQueryHistory(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null
    ): PiholeQueryHistory

    @GET("api/queries")
    suspend fun getQueries(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null,
        @Query("from") from: Long,
        @Query("until") until: Long
    ): JsonElement

    @GET("admin/api.php")
    suspend fun getQueriesLegacy(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("getAllQueriesRaw") getAllQueriesRaw: Int = 1,
        @Query("from") from: Long,
        @Query("until") until: Long,
        @Query("auth") auth: String? = null
    ): JsonElement

    @GET("api/stats/upstreams")
    suspend fun getUpstreams(
        @Header("X-Rackwarden-Service") service: String = "Pihole",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("auth") auth: String? = null
    ): PiholeUpstream
}
