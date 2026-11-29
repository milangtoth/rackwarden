package com.milangtoth.rackwarden.data.repository

import com.milangtoth.rackwarden.data.remote.api.DockhandApi
import com.milangtoth.rackwarden.data.remote.api.DockmonApi
import com.milangtoth.rackwarden.data.remote.api.KomodoApi
import com.milangtoth.rackwarden.data.remote.api.PortainerApi
import com.milangtoth.rackwarden.ui.docker.DockerState
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** The calls the shared Docker screens added, against a simulated server. */
class DockerApisTest {
    private val server = MockWebServer()
    private val routes = mutableMapOf<String, MockResponse>()
    private val seen = mutableListOf<Triple<String, String, String>>()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
    private lateinit var retrofit: Retrofit

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!
                synchronized(seen) { seen += Triple(request.method!!, path, request.body.readUtf8()) }
                return routes["${request.method} ${path.substringBefore('?')}"]?.clone()
                    ?: MockResponse().setResponseCode(404).setBody("{}")
            }
        }
        server.start()
        retrofit = Retrofit.Builder().baseUrl(server.url("/"))
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
    }

    @After
    fun stop() = server.shutdown()

    private fun reply(route: String, body: String, code: Int = 200) {
        routes[route] = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
    }

    private fun body(method: String, path: String) =
        json.parseToJsonElement(seen.last { it.first == method && it.second.startsWith(path) }.third).jsonObject

    // MARK: - Portainer

    private val portainer get() = PortainerRepository(retrofit.create(PortainerApi::class.java))

    @Test
    fun `portainer starts and stops whole stacks`() = runTest {
        reply("POST /api/stacks/7/start", "{}")
        reply("POST /api/stacks/7/stop", "{}")
        portainer.stackAction("p", 7, 3, start = true)
        portainer.stackAction("p", 7, 3, start = false)
        assertEquals(listOf("/api/stacks/7/start?endpointId=3", "/api/stacks/7/stop?endpointId=3"), seen.map { it.second })
    }

    @Test
    fun `portainer updates keep the stack's variables and pull images`() = runTest {
        reply("GET /api/stacks/7", """{"Id":7,"Env":[{"name":"TZ","value":"UTC"}]}""")
        reply("GET /api/stacks/7/file", """{"StackFileContent":"services: {}"}""")
        reply("PUT /api/stacks/7", "{}")
        portainer.redeployStack("p", 7, 3)
        val sent = body("PUT", "/api/stacks/7")
        assertEquals("services: {}", sent["stackFileContent"]!!.jsonPrimitive.content)
        assertEquals("true", sent["pullImage"]!!.jsonPrimitive.content)
        assertEquals("UTC", sent["env"].toString().substringAfter("\"value\":\"").substringBefore('"'))
    }

    @Test
    fun `portainer git stacks redeploy from git`() = runTest {
        reply("GET /api/stacks/7", """{"Id":7,"GitConfig":{"URL":"https://git.example.test/a.git"}}""")
        reply("PUT /api/stacks/7/git/redeploy", "{}")
        portainer.redeployStack("p", 7, 3)
        assertTrue(seen.any { it.first == "PUT" && it.second == "/api/stacks/7/git/redeploy?endpointId=3" })
        assertFalse(seen.any { it.second.startsWith("/api/stacks/7/file") })
    }

    // MARK: - Dockhand

    @Test
    fun `dockhand redeploys with a pull`() = runTest {
        reply("POST /api/stacks/media/deploy", """{"success":true}""")
        val repository = DockhandRepository(retrofit.create(DockhandApi::class.java), mockk(relaxed = true), mockk(relaxed = true))
        assertTrue(repository.redeployStack("h", "2", "media").success)
        val sent = body("POST", "/api/stacks/media/deploy")
        assertEquals("true", sent["pull"]!!.jsonPrimitive.content)
        assertEquals("true", sent["forceRecreate"]!!.jsonPrimitive.content)
        assertTrue(seen.last().second.endsWith("env=2"))
    }

    // MARK: - Komodo

    private val komodo get() = KomodoRepository(retrofit.create(KomodoApi::class.java), mockk(relaxed = true))

    @Test
    fun `komodo lists containers under either name`() = runTest {
        reply("POST /read/ListDockerContainers", """[{"name":"web","state":"running","image":"nginx"}]""")
        val containers = komodo.getContainers("k", "server-1")
        assertEquals("web", containers.single()["name"]!!.jsonPrimitive.content)
        assertEquals(listOf("/read/ListContainers", "/read/ListDockerContainers"), seen.map { it.second })
    }

    @Test
    fun `komodo container actions and logs`() = runTest {
        reply("POST /execute/RestartContainer", "{}")
        reply("POST /read/GetContainerLog", """{"stdout":"ready","stderr":""}""")
        komodo.containerAction("k", "server-1", "web", "Restart")
        assertEquals("web", body("POST", "/execute/RestartContainer")["container"]!!.jsonPrimitive.content)
        assertEquals("ready", komodo.getContainerLog("k", "server-1", "web"))
    }

    @Test
    fun `komodo compose is editable only when kept in komodo`() = runTest {
        reply("POST /read/GetStack", """{"config":{"file_contents":"services: {}","files_on_host":false}}""")
        assertEquals("services: {}" to true, komodo.getStackFile("k", "s"))
        reply("POST /read/GetStack", """{"config":{"files_on_host":true},"info":{"deployed_contents":[{"contents":"a"}]}}""")
        assertEquals("a" to false, komodo.getStackFile("k", "s"))
        reply("POST /write/UpdateStack", "{}")
        komodo.saveStackFile("k", "s", "services: {x: {}}")
        assertEquals(
            "services: {x: {}}",
            body("POST", "/write/UpdateStack")["config"]!!.jsonObject["file_contents"]!!.jsonPrimitive.content
        )
    }

    // MARK: - DockMon

    private val dockmon get() = DockmonRepository(retrofit.create(DockmonApi::class.java), mockk(relaxed = true))

    @Test
    fun `dockmon tries the host path first, then the older one`() = runTest {
        reply("POST /api/containers/c1/stop", """{"success":true}""")
        assertTrue(dockmon.containerAction("m", "c1", "h1", "stop").success)
        assertEquals(listOf("/api/hosts/h1/containers/c1/stop", "/api/containers/c1/stop"), seen.map { it.second })
    }

    @Test
    fun `dockmon stacks deploy through deployments`() = runTest {
        reply("GET /api/stacks", """[{"name":"media","deployed_to":[{"host_id":"h1"}]}]""")
        reply("POST /api/deployments/deploy", "{}")
        assertEquals(listOf("h1"), dockmon.getStacks("m").single().hostIds)
        dockmon.deployStack("m", "media", "h1", "up", pullImages = true)
        val sent = body("POST", "/api/deployments/deploy")
        assertEquals(listOf("media", "h1", "up", "true"), listOf("stack_name", "host_id", "action", "pull_images").map {
            sent[it]!!.jsonPrimitive.content
        })
    }

    // MARK: - Shared

    @Test
    fun `states read the same for every tool`() {
        assertEquals(DockerState.RUNNING, DockerState.from("Up 3 hours (healthy)"))
        assertEquals(DockerState.UNHEALTHY, DockerState.from("Up 3 hours (unhealthy)"))
        assertEquals(DockerState.STOPPED, DockerState.from("exited"))
        assertEquals(DockerState.PAUSED, DockerState.from("paused"))
        assertEquals(DockerState.UNKNOWN, DockerState.from(null))
        assertTrue(DockerState.PARTIAL.isRunning)
    }
}
