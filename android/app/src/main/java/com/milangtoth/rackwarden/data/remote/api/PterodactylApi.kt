package com.milangtoth.rackwarden.data.remote.api

import com.milangtoth.rackwarden.data.remote.dto.pterodactyl.PterodactylPowerRequest
import com.milangtoth.rackwarden.data.remote.dto.pterodactyl.PterodactylResourcesResponse
import com.milangtoth.rackwarden.data.remote.dto.pterodactyl.PterodactylServerListResponse
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

interface PterodactylApi {

    @GET("api/client")
    suspend fun getServers(
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): PterodactylServerListResponse

    @GET("api/client/servers/{identifier}/resources")
    suspend fun getServerResources(
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("identifier") identifier: String
    ): PterodactylResourcesResponse

    @POST("api/client/servers/{identifier}/power")
    suspend fun sendPowerSignal(
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("identifier") identifier: String,
        @Body body: PterodactylPowerRequest
    )
}
