package com.milangtoth.rackwarden.data.repository

import com.milangtoth.rackwarden.data.remote.api.PortainerApi
import com.milangtoth.rackwarden.data.remote.dto.nginxpm.NpmDeadHostRequest
import com.milangtoth.rackwarden.data.remote.dto.nginxpm.NpmProxyHost
import com.milangtoth.rackwarden.data.remote.dto.nginxpm.NpmProxyHostRequest
import com.milangtoth.rackwarden.data.remote.dto.nginxpm.NpmRedirectionHostRequest
import com.milangtoth.rackwarden.data.remote.dto.nginxpm.NpmStreamRequest
import com.milangtoth.rackwarden.data.remote.dto.portainer.PortainerEnvVar
import com.milangtoth.rackwarden.data.remote.dto.portainer.PortainerStackDetail
import com.milangtoth.rackwarden.data.remote.dto.portainer.UpdateStackRequest
import com.milangtoth.rackwarden.di.NetworkModule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What saving sends, with the app's own Json setup: anything missing or extra changes the server's data. */
class SavedRequestsTest {
    private val json = NetworkModule.provideJson()
    private inline fun <reified T> sent(request: T): JsonObject = json.parseToJsonElement(json.encodeToString(request)).jsonObject

    @Test
    fun `npm options that are off are sent`() {
        val body = sent(NpmProxyHostRequest(domainNames = listOf("a.test"), forwardHost = "h", forwardPort = 80))
        for (key in listOf("ssl_forced", "caching_enabled", "block_exploits", "allow_websocket_upgrade", "http2_support", "hsts_enabled", "certificate_id", "access_list_id")) {
            assertEquals(key, "0", body.getValue(key).jsonPrimitive.content)
        }
        assertEquals("http", body.getValue("forward_scheme").jsonPrimitive.content)
    }

    @Test
    fun `npm leaves out what was not changed`() {
        val body = sent(NpmProxyHostRequest(domainNames = listOf("a.test"), forwardHost = "h", forwardPort = 80))
        for (key in listOf("advanced_config", "hsts_subdomains", "locations", "meta")) assertFalse(key, key in body)
        val cleared = sent(NpmProxyHostRequest(domainNames = listOf("a.test"), forwardHost = "h", forwardPort = 80, advancedConfig = ""))
        assertEquals("", cleared.getValue("advanced_config").jsonPrimitive.content)
    }

    @Test
    fun `npm proxy host reads switches and the advanced config`() {
        val host = json.decodeFromString<NpmProxyHost>(
            """{"id":1,"ssl_forced":true,"hsts_subdomains":true,"enabled":false,"advanced_config":"auth_request /x;"}"""
        )
        assertEquals(listOf(1, 1, 0), listOf(host.sslForced, host.hstsSubdomains, host.enabled))
        assertEquals("auth_request /x;", host.advancedConfig)
        assertEquals(null, json.decodeFromString<NpmProxyHost>("""{"id":1}""").advancedConfig)
    }

    @Test
    fun `npm redirects, streams and 404 hosts hold only accepted fields`() {
        val bodies = listOf(
            sent(NpmRedirectionHostRequest(domainNames = listOf("a.test"), forwardDomainName = "b.test")),
            sent(NpmStreamRequest(incomingPort = 1, forwardingHost = "h", forwardingPort = 2)),
            sent(NpmDeadHostRequest(domainNames = listOf("a.test")))
        )
        for (body in bodies) assertTrue("enabled" !in body && "access_list_id" !in body)
        assertEquals("0", bodies[1].getValue("udp_forwarding").jsonPrimitive.content)
    }

    @Test
    fun `portainer sends the variables back`() = runTest {
        val api = mockk<PortainerApi>(relaxed = true)
        val variables = listOf(PortainerEnvVar("TOKEN", ""), PortainerEnvVar("TZ", "UTC"))
        coEvery { api.getStack(any(), "i", 4) } returns PortainerStackDetail(env = variables)
        val request = slot<UpdateStackRequest>()
        coEvery { api.updateStackFile(any(), "i", 4, 2, capture(request)) } returns mockk(relaxed = true)
        PortainerRepository(api).updateStackFile("i", 4, 2, "services: {}")
        assertEquals(variables, request.captured.env)
        assertTrue(json.encodeToString(request.captured).contains("""{"name":"TOKEN","value":""}"""))
    }

    @Test
    fun `portainer saves nothing when the variables can not be read`() = runTest {
        val api = mockk<PortainerApi>(relaxed = true)
        coEvery { api.getStack(any(), any(), any()) } throws IllegalStateException("500")
        assertTrue(runCatching { PortainerRepository(api).updateStackFile("i", 4, 2, "services: {}") }.isFailure)
        coVerify(exactly = 0) { api.updateStackFile(any(), any(), any(), any(), any()) }
    }
}
