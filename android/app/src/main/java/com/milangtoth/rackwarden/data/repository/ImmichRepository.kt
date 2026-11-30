package com.milangtoth.rackwarden.data.repository

import com.milangtoth.rackwarden.data.remote.TlsClientSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import javax.inject.Inject
import javax.inject.Singleton

data class ImmichUserUsage(
    val id: String,
    val name: String,
    val photos: Int = 0,
    val videos: Int = 0,
    val usage: Long = 0,
    val quota: Long? = null
)

data class ImmichStatistics(val photos: Int = 0, val videos: Int = 0, val usage: Long = 0, val users: List<ImmichUserUsage> = emptyList())

data class ImmichStorage(val size: Long = 0, val used: Long = 0) {
    val fraction: Float get() = if (size > 0) (used.toFloat() / size).coerceAtMost(1f) else 0f
}

data class ImmichJob(
    /** Immich's queue name, as `thumbnailGeneration`. */
    val id: String,
    val active: Int = 0,
    val waiting: Int = 0,
    val failed: Int = 0,
    val delayed: Int = 0,
    val isPaused: Boolean = false,
    val isActive: Boolean = false
) {
    /** Queues that can be started for missing items or for everything. */
    val canStart: Boolean get() = id in STARTABLE

    val title: String get() = id.replace(Regex("([a-z])([A-Z])"), "$1 $2").lowercase().replaceFirstChar { it.uppercase() }

    companion object {
        val STARTABLE = setOf(
            "thumbnailGeneration", "metadataExtraction", "videoConversion", "faceDetection", "facialRecognition",
            "smartSearch", "duplicateDetection", "sidecar", "library", "storageTemplateMigration", "ocr"
        )
    }
}

enum class ImmichJobCommand(val value: String) { START("start"), PAUSE("pause"), RESUME("resume") }

data class ImmichOverview(
    val version: String?,
    val latestVersion: String?,
    val statistics: ImmichStatistics?,
    val storage: ImmichStorage?,
    val jobs: List<ImmichJob>
) {
    val updateAvailable: Boolean
        get() = version != null && latestVersion != null && ImmichParser.isNewer(latestVersion, version)
}

@Singleton
class ImmichRepository @Inject constructor(
    instances: ServiceInstancesRepository,
    clients: TlsClientSelector
) {
    private val caller = KeyedServiceCaller(instances, clients, "x-api-key")

    /** Checks the address and a key from Account settings → API keys. */
    suspend fun validate(url: String, fallbackUrl: String?, apiKey: String, allowSelfSigned: Boolean) =
        caller.validate(url, fallbackUrl, apiKey, allowSelfSigned, "/api/users/me")

    suspend fun getOverview(instanceId: String): ImmichOverview = coroutineScope {
        val version = async { version(instanceId) }
        val latest = async { optional { caller.get(instanceId, "/api/server/version-check") } }
        val statistics = async { optional { caller.get(instanceId, "/api/server/statistics") } }
        val storage = async { optional { caller.get(instanceId, "/api/server/storage") } }
        val jobs = jobs(instanceId)
        ImmichOverview(
            version = version.await(),
            latestVersion = latest.await()?.let { ImmichParser.obj(it).str("releaseVersion") },
            statistics = statistics.await()?.let(ImmichParser::statistics),
            storage = storage.await()?.let(ImmichParser::storage),
            jobs = jobs
        )
    }

    /** Photo and video counts (an admin key is needed for them) and how many queues are busy. */
    suspend fun getSummary(instanceId: String): Pair<ImmichStatistics?, Int> = coroutineScope {
        val statistics = async { optional { caller.get(instanceId, "/api/server/statistics") } }
        val jobs = optional { jobs(instanceId) }.orEmpty()
        val stats = statistics.await()?.let(ImmichParser::statistics)
        if (stats == null && jobs.isEmpty()) caller.get(instanceId, "/api/users/me")
        stats to jobs.count { it.active > 0 }
    }

    suspend fun jobs(instanceId: String): List<ImmichJob> = try {
        ImmichParser.jobs(caller.get(instanceId, "/api/jobs"))
    } catch (e: ServiceHttpException) {
        if (e.code != 404) throw e
        ImmichParser.jobs(caller.get(instanceId, "/api/queues"))
    }

    /** Starting with [force] runs a queue for every asset, not only the missing ones. */
    suspend fun send(instanceId: String, job: String, command: ImmichJobCommand, force: Boolean = false) {
        caller.send(instanceId, "/api/jobs/$job", "PUT", """{"command":"${command.value}","force":$force}""")
    }

    private suspend fun version(instanceId: String): String? {
        optional { caller.get(instanceId, "/api/server/about") }?.let { text ->
            ImmichParser.obj(text).str("version")?.let { return it }
        }
        val row = optional { caller.get(instanceId, "/api/server/version") }?.let(ImmichParser::obj) ?: return null
        val major = row.int("major") ?: return null
        return "v$major.${row.int("minor") ?: 0}.${row.int("patch") ?: 0}"
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
}

/** Reads Immich's replies. */
object ImmichParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()
    fun obj(text: String): JsonObject = parse(text) as? JsonObject ?: JsonObject(emptyMap())

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.longOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull

    fun statistics(text: String): ImmichStatistics {
        val row = obj(text)
        val users = (row["usageByUser"] as? JsonArray).orEmpty().mapNotNull { element ->
            val user = element as? JsonObject ?: return@mapNotNull null
            val id = user.str("userId") ?: return@mapNotNull null
            ImmichUserUsage(
                id = id, name = user.str("userName") ?: id,
                photos = user.int("photos") ?: 0, videos = user.int("videos") ?: 0,
                usage = user.long("usage") ?: 0, quota = user.long("quotaSizeInBytes")
            )
        }
        return ImmichStatistics(
            photos = row.int("photos") ?: 0, videos = row.int("videos") ?: 0,
            usage = row.long("usage") ?: 0, users = users.sortedByDescending { it.usage }
        )
    }

    fun storage(text: String): ImmichStorage = obj(text).let { ImmichStorage(it.long("diskSizeRaw") ?: 0, it.long("diskUseRaw") ?: 0) }

    /** Reads `/api/jobs` (an object by queue name) and `/api/queues` (a list of queues). */
    fun jobs(text: String): List<ImmichJob> {
        val rows: List<Pair<String, JsonObject>> = when (val root = parse(text)) {
            is JsonObject -> root.mapNotNull { (key, value) -> (value as? JsonObject)?.let { key to it } }
            is JsonArray -> root.mapNotNull { element ->
                val row = element as? JsonObject ?: return@mapNotNull null
                row.str("name")?.let { it to row }
            }
            else -> emptyList()
        }
        return rows.map { (name, row) ->
            val counts = (row["jobCounts"] ?: row["statistics"]) as? JsonObject ?: JsonObject(emptyMap())
            val status = row["queueStatus"] as? JsonObject ?: row
            ImmichJob(
                id = name,
                active = counts.int("active") ?: 0, waiting = counts.int("waiting") ?: 0,
                failed = counts.int("failed") ?: 0, delayed = counts.int("delayed") ?: 0,
                isPaused = status.bool("isPaused") ?: false, isActive = status.bool("isActive") ?: false
            )
        }.sortedBy { it.title }
    }

    /** Compares versions such as `v1.2.3` and `1.10.0`. */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(text: String) = text.trim().trimStart('v', 'V').split('.').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (index in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(index) { 0 }
            val y = b.getOrElse(index) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
