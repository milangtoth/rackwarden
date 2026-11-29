package com.milangtoth.rackwarden.data.remote.api

import kotlinx.serialization.json.JsonElement
import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

interface MaltrailApi {

    @GET("counts")
    suspend fun getCounts(
        @Header("X-Rackwarden-Service") service: String = "Maltrail",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): JsonElement

    @GET("events")
    suspend fun getEvents(
        @Header("X-Rackwarden-Service") service: String = "Maltrail",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("date") date: String
    ): ResponseBody
}
