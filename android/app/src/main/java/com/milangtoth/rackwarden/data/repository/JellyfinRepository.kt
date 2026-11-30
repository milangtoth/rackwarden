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
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.OffsetDateTime
import javax.inject.Inject
import javax.inject.Singleton

data class JellyfinSession(
    val id: String,
    val user: String,
    val device: String,
    val title: String,
    val subtitle: String? = null,
    val itemId: String? = null,
    /** 0..1, when the item's length is known. */
    val progress: Float? = null,
    val isPaused: Boolean = false,
    val isTranscoding: Boolean = false
)

data class JellyfinCounts(
    val movies: Int = 0, val series: Int = 0, val episodes: Int = 0,
    val albums: Int = 0, val songs: Int = 0, val books: Int = 0
)

data class JellyfinLibrary(val id: String, val name: String, val kind: String? = null)

data class JellyfinItem(val id: String, val title: String, val subtitle: String? = null, val added: Instant? = null)

data class JellyfinTask(
    val id: String,
    val name: String,
    val category: String? = null,
    val isRunning: Boolean = false,
    /** 0..1 while running. */
    val progress: Float? = null,
    val lastRun: Instant? = null,
    val lastFailed: Boolean = false
)

data class JellyfinOverview(
    val version: String?,
    val serverName: String?,
    val sessions: List<JellyfinSession>,
    val counts: JellyfinCounts,
    val libraries: List<JellyfinLibrary>,
    val recent: List<JellyfinItem>,
    val tasks: List<JellyfinTask>
)

@Singleton
class JellyfinRepository @Inject constructor(
    instances: ServiceInstancesRepository,
    clients: TlsClientSelector
) {
    private val caller = KeyedServiceCaller(instances, clients, "X-Emby-Token")

    /** Checks the address and a key from Dashboard → API Keys. */
    suspend fun validate(url: String, fallbackUrl: String?, apiKey: String, allowSelfSigned: Boolean) =
        caller.validate(url, fallbackUrl, apiKey, allowSelfSigned, "/System/Info")

    suspend fun getOverview(instanceId: String): JellyfinOverview = coroutineScope {
        val info = JellyfinParser.obj(caller.get(instanceId, "/System/Info"))
        val sessions = async { caller.get(instanceId, SESSIONS) }
        val counts = async { optional { caller.get(instanceId, "/Items/Counts") } }
        val libraries = async { optional { caller.get(instanceId, "/Library/VirtualFolders") } }
        val recent = async {
            optional {
                caller.get(instanceId, "/Items?SortBy=DateCreated&SortOrder=Descending&Recursive=true&IncludeItemTypes=Movie,Episode,MusicAlbum&Limit=20&Fields=DateCreated")
            }
        }
        val tasks = async { optional { caller.get(instanceId, "/ScheduledTasks?isHidden=false") } }
        JellyfinOverview(
            version = info.str("Version"),
            serverName = info.str("ServerName"),
            sessions = JellyfinParser.sessions(sessions.await()),
            counts = JellyfinParser.counts(counts.await()),
            libraries = JellyfinParser.libraries(libraries.await()),
            recent = JellyfinParser.items(recent.await()),
            tasks = JellyfinParser.tasks(tasks.await())
        )
    }

    /** How many are playing, and the library counts, for the Home card. */
    suspend fun getSummary(instanceId: String): Pair<Int, JellyfinCounts> = coroutineScope {
        val counts = async { optional { caller.get(instanceId, "/Items/Counts") } }
        JellyfinParser.sessions(caller.get(instanceId, SESSIONS)).size to JellyfinParser.counts(counts.await())
    }

    suspend fun runTask(instanceId: String, taskId: String) {
        caller.send(instanceId, "/ScheduledTasks/Running/$taskId", "POST")
    }

    suspend fun scanLibraries(instanceId: String) {
        caller.send(instanceId, "/Library/Refresh", "POST")
    }

    /** The start of artwork addresses; add an item id and "/Images/Primary". The key goes in the address for the image loader. */
    suspend fun imageBase(instanceId: String): Pair<String, String> {
        val instance = caller.instance(instanceId)
        return "${KeyedServiceCaller.cleanUrl(instance.url)}/Items/" to instance.apiKey.orEmpty()
    }

    private suspend fun optional(block: suspend () -> String): String = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        ""
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private companion object {
        const val SESSIONS = "/Sessions?activeWithinSeconds=960"
    }
}

/** Reads Jellyfin's replies. */
object JellyfinParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()
    fun obj(text: String): JsonObject = parse(text) as? JsonObject ?: JsonObject(emptyMap())
    private fun list(text: String): List<JsonObject> = (parse(text) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.double(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.child(key: String) = this[key] as? JsonObject

    fun date(text: String?): Instant? = text?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

    /** Only sessions that are playing something. */
    fun sessions(text: String): List<JellyfinSession> = list(text).mapNotNull { row ->
        val id = row.str("Id") ?: return@mapNotNull null
        val item = row.child("NowPlayingItem") ?: return@mapNotNull null
        val play = row.child("PlayState")
        val length = item.double("RunTimeTicks") ?: 0.0
        val position = play?.double("PositionTicks") ?: 0.0
        val series = item.str("SeriesName")
        val name = item.str("Name") ?: "?"
        val season = item.int("ParentIndexNumber")
        val episode = item.int("IndexNumber")
        val subtitle = when {
            series != null && season != null && episode != null -> "S%02dE%02d · %s".format(season, episode, name)
            else -> item.str("AlbumArtist")
        }
        JellyfinSession(
            id = id,
            user = row.str("UserName") ?: "?",
            device = listOfNotNull(row.str("DeviceName"), row.str("Client")).joinToString(" · "),
            title = series ?: name,
            subtitle = subtitle,
            itemId = item.str("SeriesId") ?: item.str("Id"),
            progress = if (length > 0) (position / length).coerceIn(0.0, 1.0).toFloat() else null,
            isPaused = play?.bool("IsPaused") ?: false,
            isTranscoding = row["TranscodingInfo"] is JsonObject || play?.str("PlayMethod") == "Transcode"
        )
    }

    fun counts(text: String): JellyfinCounts = obj(text).let {
        JellyfinCounts(
            movies = it.int("MovieCount") ?: 0, series = it.int("SeriesCount") ?: 0,
            episodes = it.int("EpisodeCount") ?: 0, albums = it.int("AlbumCount") ?: 0,
            songs = it.int("SongCount") ?: 0, books = it.int("BookCount") ?: 0
        )
    }

    fun libraries(text: String): List<JellyfinLibrary> = list(text).mapNotNull { row ->
        JellyfinLibrary(row.str("ItemId") ?: return@mapNotNull null, row.str("Name") ?: return@mapNotNull null, row.str("CollectionType"))
    }

    fun items(text: String): List<JellyfinItem> = (obj(text)["Items"] as? JsonArray ?: (parse(text) as? JsonArray))
        .orEmpty().mapNotNull { element ->
            val row = element as? JsonObject ?: return@mapNotNull null
            val id = row.str("Id") ?: return@mapNotNull null
            val name = row.str("Name") ?: return@mapNotNull null
            val series = row.str("SeriesName")
            JellyfinItem(
                id = id,
                title = series ?: name,
                subtitle = if (series != null) name else row.str("AlbumArtist") ?: row.int("ProductionYear")?.toString(),
                added = date(row.str("DateCreated"))
            )
        }

    fun tasks(text: String): List<JellyfinTask> = list(text).mapNotNull { row ->
        val last = row.child("LastExecutionResult")
        val running = row.str("State") == "Running"
        JellyfinTask(
            id = row.str("Id") ?: return@mapNotNull null,
            name = row.str("Name") ?: return@mapNotNull null,
            category = row.str("Category"),
            isRunning = running,
            progress = if (running) row.double("CurrentProgressPercentage")?.let { (it / 100).toFloat() } else null,
            lastRun = date(last?.str("EndTimeUtc")),
            lastFailed = last?.str("Status") in setOf("Failed", "Aborted")
        )
    }.sortedWith(compareBy({ it.category.orEmpty() }, { it.name }))
}
