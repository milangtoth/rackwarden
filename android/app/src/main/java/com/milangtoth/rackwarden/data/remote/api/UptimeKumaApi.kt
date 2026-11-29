package com.milangtoth.rackwarden.data.remote.api

import okhttp3.ResponseBody
import retrofit2.http.GET
import retrofit2.http.Header

interface UptimeKumaApi {

    @GET("metrics")
    suspend fun getMetrics(
        @Header("X-Rackwarden-Service") service: String = "Uptime Kuma",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Header("Accept") accept: String = "text/plain"
    ): ResponseBody
}
