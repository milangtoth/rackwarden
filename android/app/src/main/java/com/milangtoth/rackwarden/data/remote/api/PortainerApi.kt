package com.milangtoth.rackwarden.data.remote.api

import com.milangtoth.rackwarden.data.remote.dto.portainer.*
import okhttp3.ResponseBody
import retrofit2.http.*

interface PortainerApi {

    @POST
    suspend fun authenticate(
        @Url url: String,
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Bypass") bypass: String = "true",
        @Header("X-Rackwarden-Allow-Self-Signed") allowSelfSigned: String = "false",
        @Body credentials: Map<String, String>
    ): PortainerAuthResponse

    @GET
    suspend fun testApiKey(
        @Url url: String,
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Bypass") bypass: String = "true",
        @Header("X-Rackwarden-Allow-Self-Signed") allowSelfSigned: String = "false",
        @Header("X-API-Key") apiKey: String
    ): List<PortainerEndpoint>

    @GET("api/endpoints")
    suspend fun getEndpoints(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): List<PortainerEndpoint>

    @GET("api/endpoints/{id}/docker/containers/json")
    suspend fun getContainers(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") endpointId: Int,
        @Query("all") all: Boolean = true
    ): List<PortainerContainer>

    @GET("api/endpoints/{id}/docker/containers/{containerId}/json")
    suspend fun getContainerDetail(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") endpointId: Int,
        @Path("containerId") containerId: String
    ): ContainerDetail

    @GET("api/endpoints/{id}/docker/containers/{containerId}/stats")
    suspend fun getContainerStats(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") endpointId: Int,
        @Path("containerId") containerId: String,
        @Query("stream") stream: Boolean = false
    ): ContainerStats

    @GET("api/endpoints/{id}/docker/containers/{containerId}/logs")
    suspend fun getContainerLogs(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") endpointId: Int,
        @Path("containerId") containerId: String,
        @Query("stdout") stdout: Boolean = true,
        @Query("stderr") stderr: Boolean = true,
        @Query("tail") tail: Int = 100,
        @Query("timestamps") timestamps: Boolean = true
    ): ResponseBody

    @POST("api/endpoints/{id}/docker/containers/{containerId}/{action}")
    suspend fun containerAction(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") endpointId: Int,
        @Path("containerId") containerId: String,
        @Path("action") action: String
    )

    @DELETE("api/endpoints/{id}/docker/containers/{containerId}")
    suspend fun removeContainer(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") endpointId: Int,
        @Path("containerId") containerId: String,
        @Query("force") force: Boolean = false
    )

    @POST("api/endpoints/{id}/docker/containers/{containerId}/rename")
    suspend fun renameContainer(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") endpointId: Int,
        @Path("containerId") containerId: String,
        @Query("name") name: String
    )

    @GET("api/stacks")
    suspend fun getStacks(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("filters") filters: String
    ): List<PortainerStack>

    @GET("api/stacks/{id}/file")
    suspend fun getStackFile(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") stackId: Int
    ): PortainerStackFile

    @GET("api/stacks/{id}")
    suspend fun getStack(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") stackId: Int
    ): PortainerStackDetail

    @POST("api/stacks/{id}/{action}")
    suspend fun stackAction(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") stackId: Int,
        @Path("action") action: String,
        @Query("endpointId") endpointId: Int
    ): okhttp3.ResponseBody

    @PUT("api/stacks/{id}/git/redeploy")
    suspend fun gitRedeploy(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") stackId: Int,
        @Query("endpointId") endpointId: Int,
        @Body request: GitRedeployRequest
    ): okhttp3.ResponseBody

    @PUT("api/stacks/{id}")
    suspend fun updateStackFile(
        @Header("X-Rackwarden-Service") service: String = "Portainer",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("id") stackId: Int,
        @Query("endpointId") endpointId: Int,
        @Body request: UpdateStackRequest
    )
}
