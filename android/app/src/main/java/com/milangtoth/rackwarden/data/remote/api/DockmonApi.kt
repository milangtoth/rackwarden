package com.milangtoth.rackwarden.data.remote.api

import kotlinx.serialization.json.JsonElement
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface DockmonApi {

    @GET("api/hosts")
    suspend fun getHosts(
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @GET("api/containers")
    suspend fun getContainers(
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("host_id") hostId: String? = null
    ): JsonElement

    @GET("api/containers/{id}/logs")
    suspend fun getContainerLogs(
        @Path("id", encoded = true) containerId: String,
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("tail") tail: Int = 200
    ): ResponseBody

    @POST("api/containers/{id}/restart")
    suspend fun restartContainer(
        @Path("id", encoded = true) containerId: String,
        @Header("Accept") accept: String = "application/json",
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): Response<JsonElement>

    /** Start, stop or restart, in the path style of older versions. */
    @POST("api/containers/{id}/{action}")
    suspend fun containerAction(
        @Path("id", encoded = true) containerId: String,
        @Path("action") action: String,
        @Header("Accept") accept: String = "application/json",
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): Response<JsonElement>

    /** Start, stop or restart, with the host in the path as newer versions expect. */
    @POST("api/hosts/{host}/containers/{id}/{action}")
    suspend fun hostContainerAction(
        @Path("host", encoded = true) hostId: String,
        @Path("id", encoded = true) containerId: String,
        @Path("action") action: String,
        @Header("Accept") accept: String = "application/json",
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): Response<JsonElement>

    @GET("api/stacks")
    suspend fun getStacks(
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @GET("api/stacks/{name}")
    suspend fun getStack(
        @Path("name", encoded = true) name: String,
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @PUT("api/stacks/{name}")
    suspend fun saveStack(
        @Path("name", encoded = true) name: String,
        @Body body: kotlinx.serialization.json.JsonObject,
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): ResponseBody

    @POST("api/deployments/deploy")
    suspend fun deploy(
        @Body body: kotlinx.serialization.json.JsonObject,
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): ResponseBody

    @POST("api/containers/{id}/update")
    suspend fun updateContainer(
        @Path("id", encoded = true) containerId: String,
        @Body body: Map<String, String>,
        @Header("Accept") accept: String = "application/json",
        @Header("X-Rackwarden-Service") service: String = "DockMon",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): Response<JsonElement>
}
