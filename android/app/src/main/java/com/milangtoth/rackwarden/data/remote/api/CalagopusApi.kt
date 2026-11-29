package com.milangtoth.rackwarden.data.remote.api

import com.milangtoth.rackwarden.data.remote.dto.calagopus.CalagopusPowerRequest
import com.milangtoth.rackwarden.data.remote.dto.calagopus.CalagopusResourcesResponse
import com.milangtoth.rackwarden.data.remote.dto.calagopus.CalagopusServerListResponse
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

interface CalagopusApi {

    @GET("api/client/servers")
    suspend fun getServers(
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): CalagopusServerListResponse

    @GET("api/client/servers/{uuidShort}/resources")
    suspend fun getServerResources(
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("uuidShort") uuidShort: String
    ): CalagopusResourcesResponse

    @POST("api/client/servers/{uuidShort}/power")
    suspend fun sendPowerSignal(
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("uuidShort") uuidShort: String,
        @Body body: CalagopusPowerRequest
    )
}
