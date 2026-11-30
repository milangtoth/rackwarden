package com.milangtoth.rackwarden.data.remote.api

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

interface KomodoApi {

    /** Any request, as `/read/…`, `/write/…` or `/execute/…`. */
    @POST("{group}/{request}")
    suspend fun call(
        @Path("group") group: String,
        @Path("request") request: String,
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/GetVersion")
    suspend fun getVersion(
        @Body body: JsonObject = JsonObject(emptyMap()),
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/GetServersSummary")
    suspend fun getServersSummary(
        @Body body: JsonObject = JsonObject(emptyMap()),
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/GetDeploymentsSummary")
    suspend fun getDeploymentsSummary(
        @Body body: JsonObject = JsonObject(emptyMap()),
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/GetStacksSummary")
    suspend fun getStacksSummary(
        @Body body: JsonObject = JsonObject(emptyMap()),
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/GetDockerContainersSummary")
    suspend fun getDockerContainersSummary(
        @Body body: JsonObject = JsonObject(emptyMap()),
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/ListStacks")
    suspend fun listStacks(
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/GetStack")
    suspend fun getStack(
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("read/ListStackServices")
    suspend fun listStackServices(
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("execute/DeployStack")
    suspend fun deployStack(
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("execute/StartStack")
    suspend fun startStack(
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("execute/StopStack")
    suspend fun stopStack(
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @POST("execute/RestartStack")
    suspend fun restartStack(
        @Body body: JsonObject,
        @Header("X-Rackwarden-Service") service: String = "Komodo",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement
}
