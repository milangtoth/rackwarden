package com.milangtoth.rackwarden.data.remote.api

import com.milangtoth.rackwarden.data.remote.dto.gitea.*
import retrofit2.http.*

interface GiteaApi {
    @GET("api/v1/version")
    suspend fun getVersion(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): GiteaServerVersion

    @GET("api/v1/user")
    suspend fun getCurrentUser(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): GiteaUser

    @GET
    suspend fun authenticateUser(
        @Url url: String,
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Bypass") bypass: String = "true",
        @Header("X-Rackwarden-Allow-Self-Signed") allowSelfSigned: String = "false",
        @Header("Authorization") authHeader: String
    ): GiteaUser

    @POST
    suspend fun createToken(
        @Url url: String,
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Bypass") bypass: String = "true",
        @Header("X-Rackwarden-Allow-Self-Signed") allowSelfSigned: String = "false",
        @Header("Authorization") authHeader: String,
        @Body body: GiteaTokenRequest
    ): GiteaTokenResponse

    @GET("api/v1/user/repos")
    suspend fun getUserRepos(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
        @Query("sort") sort: String = "updated"
    ): List<GiteaRepo>

    @GET("api/v1/user/orgs")
    suspend fun getOrgs(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String
    ): List<GiteaOrg>

    @GET("api/v1/notifications")
    suspend fun getNotifications(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Query("limit") limit: Int = 20
    ): List<GiteaNotification>

    @GET("api/v1/users/{username}/heatmap")
    suspend fun getUserHeatmap(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("username") username: String
    ): List<GiteaHeatmapItem>

    @GET("api/v1/repos/{owner}/{repo}")
    suspend fun getRepo(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): GiteaRepo



    @GET("api/v1/repos/{owner}/{repo}/contents/{path}")
    suspend fun getRepoContents(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path(value = "path", encoded = true) path: String = "",
        @Query("ref") ref: String? = null
    ): List<GiteaFileContent>

    @GET("api/v1/repos/{owner}/{repo}/contents")
    suspend fun getRepoRootContents(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("ref") ref: String? = null
    ): List<GiteaFileContent>

    @GET("api/v1/repos/{owner}/{repo}/contents/{path}")
    suspend fun getFileContent(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path(value = "path", encoded = true) path: String,
        @Query("ref") ref: String? = null
    ): GiteaFileContent

    @GET("api/v1/repos/{owner}/{repo}/commits")
    suspend fun getRepoCommits(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
        @Query("sha") ref: String? = null
    ): List<GiteaCommit>

    @GET("api/v1/repos/{owner}/{repo}/issues")
    suspend fun getRepoIssues(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("state") state: String = "open",
        @Query("type") type: String = "issues",
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): List<GiteaIssue>

    @GET("api/v1/repos/{owner}/{repo}/branches")
    suspend fun getRepoBranches(
        @Header("X-Rackwarden-Service") service: String = "Gitea",
        @Header("X-Rackwarden-Instance-Id") instanceId: String,
        @Path("owner") owner: String,
        @Path("repo") repo: String
    ): List<GiteaBranch>
}
