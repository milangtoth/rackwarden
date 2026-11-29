package com.milangtoth.rackwarden.data.remote.api

import com.milangtoth.rackwarden.data.remote.dto.wakapi.WakapiSummaryResponse
import com.milangtoth.rackwarden.data.remote.dto.wakapi.WakapiDailySummariesResponse
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

interface WakapiApi {
    @GET("api/summary")
    suspend fun getSummary(
        @Header("X-Rackwarden-Service") service: String = "Wakapi",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("interval") interval: String = "today",
        @Query("project") project: String? = null,
        @Query("language") language: String? = null,
        @Query("editor") editor: String? = null,
        @Query("operating_system") operatingSystem: String? = null,
        @Query("machine") machine: String? = null,
        @Query("label") label: String? = null
    ): WakapiSummaryResponse

    @GET("summary")
    suspend fun getSummaryRoot(
        @Header("X-Rackwarden-Service") service: String = "Wakapi",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("interval") interval: String = "today",
        @Query("project") project: String? = null,
        @Query("language") language: String? = null,
        @Query("editor") editor: String? = null,
        @Query("operating_system") operatingSystem: String? = null,
        @Query("machine") machine: String? = null,
        @Query("label") label: String? = null
    ): WakapiSummaryResponse

    @GET("api/compat/wakatime/v1/users/current/summaries")
    suspend fun getDailySummaries(
        @Header("X-Rackwarden-Service") service: String = "Wakapi",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("range") range: String = "last_6_months",
        @Query("project") project: String? = null,
        @Query("language") language: String? = null,
        @Query("editor") editor: String? = null,
        @Query("operating_system") operatingSystem: String? = null,
        @Query("machine") machine: String? = null,
        @Query("label") label: String? = null
    ): WakapiDailySummariesResponse

    @GET("compat/wakatime/v1/users/current/summaries")
    suspend fun getDailySummariesRoot(
        @Header("X-Rackwarden-Service") service: String = "Wakapi",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("range") range: String = "last_6_months",
        @Query("project") project: String? = null,
        @Query("language") language: String? = null,
        @Query("editor") editor: String? = null,
        @Query("operating_system") operatingSystem: String? = null,
        @Query("machine") machine: String? = null,
        @Query("label") label: String? = null
    ): WakapiDailySummariesResponse
}
