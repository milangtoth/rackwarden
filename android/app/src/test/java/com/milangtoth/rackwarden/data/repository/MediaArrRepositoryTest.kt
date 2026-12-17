package com.milangtoth.rackwarden.data.repository

import com.milangtoth.rackwarden.data.remote.TlsClientSelector
import com.milangtoth.rackwarden.data.remote.qbittorrentCookie
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import com.milangtoth.rackwarden.util.ServiceType
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaArrRepositoryTest {

    @Test
    fun `servarr authentication only sends api key header`() = runTest {
        val requests = mutableListOf<Request>()
        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requests += chain.request()
                success(chain.request())
            }
            .build()
        val tlsClientSelector = mockk<TlsClientSelector>()
        every { tlsClientSelector.forAllowSelfSigned(false) } returns okHttpClient
        val repository = MediaArrRepository(
            serviceInstancesRepository = mockk(relaxed = true),
            tlsClientSelector = tlsClientSelector
        )

        repository.authenticateWithApiKey(
            url = "https://radarr.example.com",
            serviceType = ServiceType.RADARR,
            apiKey = "radarr-key"
        )

        val request = requests.single()
        assertEquals("radarr-key", request.header("X-Api-Key"))
        assertNull(request.header("Authorization"))
        assertEquals("true", request.header("X-Rackwarden-Bypass"))
        assertEquals("/api/v3/system/status", request.url.encodedPath)
    }

    @Test
    fun `authentication falls back to secondary url when primary probe fails`() = runTest {
        val hosts = mutableListOf<String>()
        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val request = chain.request()
                hosts += request.url.host
                if (request.url.host == "primary.example.com") {
                    throw IOException("primary down")
                }
                success(request)
            })
            .build()
        val tlsClientSelector = mockk<TlsClientSelector>()
        every { tlsClientSelector.forAllowSelfSigned(false) } returns okHttpClient
        val repository = MediaArrRepository(
            serviceInstancesRepository = mockk(relaxed = true),
            tlsClientSelector = tlsClientSelector
        )

        repository.authenticateWithApiKey(
            url = "https://primary.example.com/sonarr",
            serviceType = ServiceType.SONARR,
            apiKey = "sonarr-key",
            fallbackUrl = "https://fallback.example.com/sonarr"
        )

        assertEquals(listOf("primary.example.com", "fallback.example.com"), hosts)
    }

    @Test
    fun `qbittorrent authentication falls back to secondary url`() = runTest {
        val hosts = mutableListOf<String>()
        val okHttpClient = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val request = chain.request()
                hosts += request.url.host
                if (request.url.host == "primary.example.com") {
                    throw IOException("primary down")
                }
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .addHeader("Set-Cookie", "SID=abc123; HttpOnly")
                    .body("Ok.".toResponseBody("text/plain".toMediaType()))
                    .build()
            })
            .build()
        val tlsClientSelector = mockk<TlsClientSelector>()
        every { tlsClientSelector.forAllowSelfSigned(false) } returns okHttpClient
        val repository = MediaArrRepository(
            serviceInstancesRepository = mockk(relaxed = true),
            tlsClientSelector = tlsClientSelector
        )

        val sid = repository.authenticateQbittorrent(
            url = "https://primary.example.com/qbt",
            username = "user",
            password = "pass",
            fallbackUrl = "https://fallback.example.com/qbt"
        )

        assertEquals("abc123", sid)
        assertEquals(listOf("primary.example.com", "fallback.example.com"), hosts)
    }

    /** Runs one torrent action against a server that knows only [routes]; returns the paths called. */
    private suspend fun pauseOn(vararg routes: String): List<String> {
        val paths = mutableListOf<String>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            paths += request.url.encodedPath
            val known = request.url.encodedPath.substringAfterLast('/') in routes
            success(request).newBuilder().code(if (known) 200 else 404).message(if (known) "OK" else "Not Found")
                .body("".toResponseBody("text/plain".toMediaType())).build()
        }.build()
        val instance = ServiceInstance(
            id = "q", type = ServiceType.QBITTORRENT, label = "q", url = "https://q.example.com", token = "abc"
        )
        val instances = mockk<ServiceInstancesRepository>(relaxed = true)
        coEvery { instances.getInstance("q") } returns instance
        val selector = mockk<TlsClientSelector>()
        coEvery { selector.forInstance("q") } returns client
        every { selector.forAllowSelfSigned(any()) } returns client
        MediaArrRepository(serviceInstancesRepository = instances, tlsClientSelector = selector)
            .runQbittorrentTorrentAction("q", "hash", null, action = MediaArrAction.QBITTORRENT_PAUSE_TORRENT)
        return paths
    }

    @Test
    fun `pausing uses stop and falls back to pause on version 4`() = runTest {
        assertEquals(listOf("/api/v2/torrents/stop"), pauseOn("stop"))
        assertEquals(listOf("/api/v2/torrents/stop", "/api/v2/torrents/pause"), pauseOn("pause"))
    }

    @Test
    fun `qbittorrent 5_2 session keeps its cookie name`() = runTest {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            success(chain.request()).newBuilder()
                .addHeader("Set-Cookie", "PHPSESSID=other; path=/")
                .addHeader("Set-Cookie", "QBT_SID_8080=a/b+c=; HttpOnly; path=/").build()
        }.build()
        val selector = mockk<TlsClientSelector>()
        every { selector.forAllowSelfSigned(false) } returns client
        val session = MediaArrRepository(serviceInstancesRepository = mockk(relaxed = true), tlsClientSelector = selector)
            .authenticateQbittorrent(url = "https://q.example.com", username = "u", password = "p")
        assertEquals("QBT_SID_8080=a/b+c=", session)
        assertEquals("QBT_SID_8080=a/b+c=", qbittorrentCookie(session))
        assertEquals("SID=abc", qbittorrentCookie("abc"))
    }

    private fun success(request: Request): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody("application/json".toMediaType()))
            .build()
    }
}
