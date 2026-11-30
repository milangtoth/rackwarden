package com.milangtoth.rackwarden.ui.arr

import com.milangtoth.rackwarden.data.repository.MediaArrRepository
import com.milangtoth.rackwarden.util.ServiceType
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

// Lidarr, Sonarr and Radarr share most of their API. Each adapter maps its app to the shared
// Servarr model, so the same screens work for all three.

fun arrManager(type: ServiceType, connection: MediaArrRepository.ArrConnection): ArrManager? = when (type) {
    ServiceType.LIDARR -> LidarrArrManager(connection)
    ServiceType.SONARR -> SonarrArrManager(connection)
    ServiceType.RADARR -> RadarrArrManager(connection)
    else -> null
}

/** Reading the JSON the three apps share. */
internal object ArrJson {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(text: String): JsonElement = runCatching { json.parseToJsonElement(text) }.getOrDefault(JsonObject(emptyMap()))

    fun objects(text: String): List<JsonObject> = when (val root = parse(text)) {
        is JsonArray -> root.mapNotNull { it as? JsonObject }
        is JsonObject -> (root["records"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        else -> emptyList()
    }

    fun obj(text: String): JsonObject = parse(text) as? JsonObject ?: JsonObject(emptyMap())

    fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
    fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    fun JsonObject.child(key: String): JsonObject? = this[key] as? JsonObject
    fun JsonObject.list(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()
    fun JsonObject.strings(key: String): List<String> = list(key).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    // `ArrJson.` is needed: a bare `date(text)` here would call this function again.
    fun JsonObject.date(key: String): Instant? = str(key)?.let { text -> ArrJson.date(text) }

    fun date(text: String): Instant? =
        runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(text) }.getOrNull()
            ?: runCatching { LocalDate.parse(text.take(10)).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()

    fun release(row: JsonObject): ArrRelease? {
        val guid = row.str("guid") ?: return null
        val indexerId = row.int("indexerId") ?: return null
        return ArrRelease(
            guid = guid,
            indexerId = indexerId,
            title = row.str("title") ?: guid,
            quality = row.child("quality")?.child("quality")?.str("name"),
            size = row.long("size") ?: 0,
            ageHours = row.double("ageHours"),
            indexer = row.str("indexer"),
            seeders = row.int("seeders"),
            leechers = row.int("leechers"),
            isTorrent = !row.str("protocol").equals("usenet", ignoreCase = true),
            rejections = row.list("rejections").mapNotNull { item ->
                (item as? JsonPrimitive)?.contentOrNull ?: (item as? JsonObject)?.str("reason")
            }
        )
    }

    fun queue(row: JsonObject, title: String?, itemKey: String): ArrQueueEntry? {
        val id = row.int("id") ?: return null
        val size = row.double("size") ?: 0.0
        val left = row.double("sizeleft") ?: 0.0
        val message = row.str("errorMessage") ?: row.list("statusMessages").firstNotNullOfOrNull { status ->
            (status as? JsonObject)?.strings("messages")?.firstOrNull()
        }
        return ArrQueueEntry(
            id = id,
            title = title ?: row.str("title") ?: "?",
            subtitle = if (title == null) null else row.str("title"),
            progress = if (size > 0) (1 - left / size).toFloat().coerceIn(0f, 1f) else 0f,
            timeLeft = row.str("timeleft"),
            status = row.str("trackedDownloadState") ?: row.str("status").orEmpty(),
            isWarning = row.str("trackedDownloadStatus").equals("warning", true) || row.str("status").equals("warning", true),
            message = message,
            itemId = row.int(itemKey)
        )
    }

    fun history(row: JsonObject, title: String?): ArrHistoryEntry? {
        val id = row.int("id") ?: return null
        return ArrHistoryEntry(
            id = id,
            title = title ?: row.str("sourceTitle") ?: "?",
            subtitle = if (title == null) null else row.str("sourceTitle"),
            event = row.str("eventType").orEmpty(),
            date = row.date("date")
        )
    }

    fun options(text: String): List<ArrOption> = objects(text).mapNotNull { row ->
        val label = row.str("name") ?: row.str("path") ?: return@mapNotNull null
        ArrOption(row.int("id"), row.str("path"), label)
    }

    fun encode(term: String): String = URLEncoder.encode(term, "UTF-8").replace("+", "%20")

    fun range(days: Long): String {
        val today = LocalDate.now(ZoneOffset.UTC)
        return "start=$today&end=${today.plusDays(days)}"
    }

    /** Copies [base] and sets the given fields. */
    fun withFields(base: JsonObject, vararg fields: Pair<String, Any?>): JsonObject = JsonObject(base + fields.associate { (key, value) ->
        key to element(value)
    })

    fun element(value: Any?): JsonElement = when (value) {
        null -> kotlinx.serialization.json.JsonNull
        is JsonElement -> value
        is String -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is List<*> -> JsonArray(value.map(::element))
        is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to element(v) })
        else -> JsonPrimitive(value.toString())
    }
}

/** The calls that work the same way in all three apps. */
internal class ArrCommon(private val connection: MediaArrRepository.ArrConnection, version: Int) {
    val base = "/api/v$version"

    suspend fun get(path: String) = connection.request(path, "GET", null)
    suspend fun post(path: String, body: JsonElement) = connection.request(path, "POST", body.toString())
    suspend fun put(path: String, body: JsonElement) = connection.request(path, "PUT", body.toString())
    fun posters(row: JsonObject) = connection.posters(row.toString())

    suspend fun command(name: String, vararg fields: Pair<String, Any?>) {
        post("$base/command", ArrJson.withFields(JsonObject(emptyMap()), "name" to name, *fields))
    }

    suspend fun releases(query: String): List<ArrRelease> =
        ArrJson.objects(get("$base/release?$query")).mapNotNull(ArrJson::release)
            .sortedWith(compareByDescending<ArrRelease> { it.isApproved }.thenByDescending { it.seeders ?: 0 })

    suspend fun grab(release: ArrRelease) {
        post("$base/release", ArrJson.withFields(JsonObject(emptyMap()), "guid" to release.guid, "indexerId" to release.indexerId))
    }

    /** Fetches the item, changes it and sends it back, as the web interface does. */
    suspend fun update(path: String, change: (JsonObject) -> JsonObject) {
        put(path, change(ArrJson.obj(get(path))))
    }

    suspend fun version(): String? = runCatching { with(ArrJson) { obj(get("$base/system/status")).str("version") } }.getOrNull()

    suspend fun configuration(language: Boolean, metadata: Boolean) = ArrAddConfiguration(
        qualityProfiles = ArrJson.options(get("$base/qualityprofile")),
        rootFolders = ArrJson.options(get("$base/rootfolder")),
        // Language profiles are gone since Sonarr 4.
        languageProfiles = if (language) runCatching { ArrJson.options(get("$base/languageprofile")) }.getOrDefault(emptyList()) else emptyList(),
        metadataProfiles = if (metadata) ArrJson.options(get("$base/metadataprofile")) else emptyList()
    )

    fun profileFields(choice: ArrAddChoice, configuration: ArrAddConfiguration): Array<Pair<String, Any?>> = buildList {
        (choice.qualityProfile ?: configuration.qualityProfiles.firstOrNull())?.id?.let { add("qualityProfileId" to it) }
        (choice.metadataProfile ?: configuration.metadataProfiles.firstOrNull())?.id?.let { add("metadataProfileId" to it) }
        (choice.languageProfile ?: configuration.languageProfiles.firstOrNull())?.id?.let { add("languageProfileId" to it) }
        (choice.rootFolder ?: configuration.rootFolders.firstOrNull())?.path?.let { add("rootFolderPath" to it) }
    }.toTypedArray()

    suspend fun run(command: String, names: Map<String, String>) = command(names[command] ?: command)
}

private fun yearOf(date: Instant?): Int? = date?.atZone(ZoneOffset.UTC)?.year

// MARK: - Lidarr

class LidarrArrManager(connection: MediaArrRepository.ArrConnection) : ArrManager {
    private val common = ArrCommon(connection, 1)
    override val app = ArrApp.LIDARR

    override suspend fun library() = ArrJson.objects(common.get("/api/v1/artist")).mapNotNull(::artist)

    override suspend fun item(id: Int) = artist(ArrJson.obj(common.get("/api/v1/artist/$id")))
        ?: throw IllegalStateException("Artist not found")

    private fun artist(row: JsonObject): ArrItem? = with(ArrJson) {
        val id = row.int("id") ?: return null
        val title = row.str("artistName") ?: return null
        val stats = row.child("statistics")
        ArrItem(
            id = id, title = title, sortTitle = row.str("sortName") ?: title,
            overview = row.str("overview"), genres = row.strings("genres"),
            detail = row.str("artistType"), statusText = row.str("status"), posters = common.posters(row),
            monitored = row.bool("monitored") ?: false,
            have = stats?.int("trackFileCount") ?: 0,
            total = stats?.int("trackCount") ?: stats?.int("totalTrackCount") ?: 0,
            sizeOnDisk = stats?.long("sizeOnDisk") ?: 0, added = row.date("added")
        )
    }

    override suspend fun sections(item: ArrItem): List<ArrSection> = with(ArrJson) {
        val groups = objects(common.get("/api/v1/album?artistId=${item.id}")).mapNotNull { row ->
            val id = row.int("id") ?: return@mapNotNull null
            val title = row.str("title") ?: return@mapNotNull null
            val stats = row.child("statistics")
            val date = row.date("releaseDate")
            group(row) to ArrChild(
                id = id, itemId = item.id, title = title, subtitle = yearOf(date)?.toString(),
                posters = common.posters(row), monitored = row.bool("monitored") ?: false,
                have = stats?.int("trackFileCount") ?: 0,
                total = stats?.int("totalTrackCount") ?: stats?.int("trackCount") ?: 0, date = date
            )
        }.groupBy({ it.first }, { it.second })
        listOf("album", "ep", "single", "other").mapNotNull { key ->
            groups[key]?.takeIf { it.isNotEmpty() }?.let { children ->
                ArrSection(key, children.sortedByDescending { it.date ?: Instant.MIN })
            }
        }
    }

    override suspend fun leaves(child: ArrChild): List<ArrLeaf> = with(ArrJson) {
        objects(common.get("/api/v1/track?albumId=${child.id}")).mapNotNull { row ->
            ArrLeaf(
                id = row.int("id") ?: return@mapNotNull null, title = row.str("title") ?: "?",
                number = row.str("absoluteTrackNumber") ?: row.str("trackNumber"),
                hasFile = row.bool("hasFile") ?: false
            )
        }.sortedBy { it.number?.toIntOrNull() ?: 0 }
    }

    override suspend fun setMonitored(target: ArrTarget, monitored: Boolean) {
        when (target) {
            is ArrTarget.Item -> common.update("/api/v1/artist/${target.item.id}") { ArrJson.withFields(it, "monitored" to monitored) }
            is ArrTarget.Child -> common.put(
                "/api/v1/album/monitor",
                ArrJson.element(mapOf("albumIds" to listOf(target.child.id), "monitored" to monitored))
            )
            is ArrTarget.Leaf -> Unit
        }
    }

    override suspend fun search(target: ArrTarget) {
        when (target) {
            is ArrTarget.Item -> common.command("ArtistSearch", "artistId" to target.item.id)
            is ArrTarget.Child -> common.command("AlbumSearch", "albumIds" to listOf(target.child.id))
            is ArrTarget.Leaf -> Unit
        }
    }

    override fun canPickRelease(target: ArrTarget) = target is ArrTarget.Child

    override suspend fun releases(target: ArrTarget) =
        if (target is ArrTarget.Child) common.releases("albumId=${target.child.id}") else emptyList()

    override suspend fun grab(release: ArrRelease) = common.grab(release)

    private fun title(row: JsonObject): String? = with(ArrJson) {
        listOfNotNull(row.child("artist")?.str("artistName"), row.child("album")?.str("title"))
            .takeIf { it.isNotEmpty() }?.joinToString(" – ")
    }

    override suspend fun queue() = ArrJson.objects(common.get("/api/v1/queue?page=1&pageSize=100&includeArtist=true&includeAlbum=true"))
        .mapNotNull { ArrJson.queue(it, title(it), "artistId") }

    override suspend fun history() =
        ArrJson.objects(common.get("/api/v1/history?page=1&pageSize=50&sortKey=date&sortDirection=descending&includeArtist=true&includeAlbum=true"))
            .mapNotNull { ArrJson.history(it, title(it)) }

    private fun entry(row: JsonObject): ArrEntry? = with(ArrJson) {
        val stats = row.child("statistics")
        val have = stats?.int("trackFileCount") ?: 0
        val total = stats?.int("trackCount") ?: 0
        ArrEntry(
            id = row.int("id") ?: return null, title = row.str("title") ?: return null,
            subtitle = row.child("artist")?.str("artistName"), date = row.date("releaseDate"),
            hasFile = total > 0 && have >= total, itemId = row.int("artistId")
        )
    }

    override suspend fun wanted(cutoff: Boolean) =
        ArrJson.objects(common.get("/api/v1/wanted/${if (cutoff) "cutoff" else "missing"}?page=1&pageSize=100&sortKey=releaseDate&sortDirection=descending&includeArtist=true"))
            .mapNotNull(::entry)

    override suspend fun search(entries: List<ArrEntry>) = common.command("AlbumSearch", "albumIds" to entries.map { it.id })

    override suspend fun upcoming() = ArrJson.objects(common.get("/api/v1/calendar?${ArrJson.range(30)}&includeArtist=true"))
        .mapNotNull(::entry).sortedBy { it.date ?: Instant.MAX }

    override suspend fun lookup(term: String): List<ArrLookup> = coroutineScope {
        val query = ArrJson.encode(term)
        val artists = async { common.get("/api/v1/artist/lookup?term=$query") }
        val albums = async { runCatching { common.get("/api/v1/album/lookup?term=$query") }.getOrDefault("[]") }
        with(ArrJson) {
            objects(artists.await()).take(15).mapNotNull { row ->
                val title = row.str("artistName") ?: return@mapNotNull null
                ArrLookup(
                    id = "artist-${row.str("foreignArtistId") ?: title}", title = title,
                    subtitle = listOfNotNull(row.str("disambiguation"), row.str("artistType")).joinToString(" · "),
                    overview = row.str("overview"), posters = common.posters(row),
                    existingId = row.int("id")?.takeIf { it > 0 }, payload = row.toString()
                )
            } + objects(albums.await()).take(15).mapNotNull { row ->
                val title = row.str("title") ?: return@mapNotNull null
                ArrLookup(
                    id = "album-${row.str("foreignAlbumId") ?: title}", title = title,
                    subtitle = listOfNotNull(row.child("artist")?.str("artistName"), row.str("albumType")).joinToString(" · "),
                    year = yearOf(row.date("releaseDate")), overview = row.str("overview"), posters = common.posters(row),
                    isAlbum = true, existingId = row.int("id")?.takeIf { it > 0 }?.let { row.int("artistId") },
                    payload = row.toString()
                )
            }
        }
    }

    override fun monitorOptions(lookup: ArrLookup) =
        if (lookup.isAlbum) emptyList() else listOf("all", "future", "missing", "existing", "latest", "first", "none")

    override suspend fun addConfiguration() = common.configuration(language = false, metadata = true)

    override suspend fun add(lookup: ArrLookup, choice: ArrAddChoice): Int? = with(ArrJson) {
        val configuration = addConfiguration()
        val profiles = common.profileFields(choice, configuration)
        val row = obj(lookup.payload)
        if (lookup.isAlbum) {
            // The artist comes along with nothing else monitored, so only this release is downloaded.
            val artist = withFields(
                row.child("artist") ?: JsonObject(emptyMap()), *profiles,
                "monitored" to true, "monitorNewItems" to "none",
                "addOptions" to mapOf("monitor" to "none", "searchForMissingAlbums" to false)
            )
            val album = withFields(row, "artist" to artist, "monitored" to true, "addOptions" to mapOf("searchForNewAlbum" to choice.search))
            return obj(common.post("/api/v1/album", album)).int("artistId")
        }
        val artist = withFields(
            row, *profiles,
            "monitored" to (choice.monitor != "none"),
            "monitorNewItems" to if (choice.monitor == "all" || choice.monitor == "future") "all" else "none",
            "addOptions" to mapOf("monitor" to choice.monitor, "searchForMissingAlbums" to choice.search)
        )
        obj(common.post("/api/v1/artist", artist)).int("id")
    }

    override suspend fun run(command: String) = common.run(command, mapOf(
        "searchMissing" to "MissingAlbumSearch", "rssSync" to "RssSync", "refresh" to "RefreshArtist",
        "rescan" to "RescanFolders", "downloadedScan" to "DownloadedAlbumsScan", "healthCheck" to "CheckHealth"
    ))

    override suspend fun version() = common.version()

    companion object {
        /** Albums, EPs and singles; live albums, compilations and the like go to Other, as in Lidarr. */
        fun group(row: JsonObject): String = with(ArrJson) {
            val secondary = row.list("secondaryTypes").mapNotNull { (it as? JsonPrimitive)?.contentOrNull ?: (it as? JsonObject)?.str("name") }
            if (secondary.isNotEmpty()) return "other"
            when (row.str("albumType")?.lowercase()) {
                "album" -> "album"
                "ep" -> "ep"
                "single" -> "single"
                else -> "other"
            }
        }
    }
}

// MARK: - Sonarr

class SonarrArrManager(connection: MediaArrRepository.ArrConnection) : ArrManager {
    private val common = ArrCommon(connection, 3)
    override val app = ArrApp.SONARR

    override suspend fun library() = ArrJson.objects(common.get("/api/v3/series")).mapNotNull(::series)

    override suspend fun item(id: Int) = series(ArrJson.obj(common.get("/api/v3/series/$id")))
        ?: throw IllegalStateException("Series not found")

    private fun series(row: JsonObject): ArrItem? = with(ArrJson) {
        val id = row.int("id") ?: return null
        val title = row.str("title") ?: return null
        val stats = row.child("statistics")
        ArrItem(
            id = id, title = title, sortTitle = row.str("sortTitle") ?: title, year = row.int("year"),
            overview = row.str("overview"), genres = row.strings("genres"),
            detail = row.str("network"), statusText = row.str("status"), posters = common.posters(row),
            monitored = row.bool("monitored") ?: false,
            have = stats?.int("episodeFileCount") ?: 0, total = stats?.int("episodeCount") ?: 0,
            sizeOnDisk = stats?.long("sizeOnDisk") ?: 0, added = row.date("added")
        )
    }

    override suspend fun sections(item: ArrItem): List<ArrSection> = with(ArrJson) {
        val seasons = obj(common.get("/api/v3/series/${item.id}")).list("seasons").mapNotNull { element ->
            val season = element as? JsonObject ?: return@mapNotNull null
            val number = season.int("seasonNumber") ?: return@mapNotNull null
            val stats = season.child("statistics")
            ArrChild(
                id = number, itemId = item.id, title = "$number", monitored = season.bool("monitored") ?: false,
                have = stats?.int("episodeFileCount") ?: 0,
                total = stats?.int("episodeCount") ?: stats?.int("totalEpisodeCount") ?: 0
            )
        }
        // Newest first, specials last.
        val sorted = seasons.sortedByDescending { if (it.id == 0) -1 else it.id }
        if (sorted.isEmpty()) emptyList() else listOf(ArrSection("seasons", sorted))
    }

    override suspend fun leaves(child: ArrChild): List<ArrLeaf> = with(ArrJson) {
        objects(common.get("/api/v3/episode?seriesId=${child.itemId}&seasonNumber=${child.id}")).mapNotNull { row ->
            if (row.int("seasonNumber") != child.id) return@mapNotNull null
            ArrLeaf(
                id = row.int("id") ?: return@mapNotNull null, title = row.str("title") ?: "?",
                number = row.str("episodeNumber"), date = row.date("airDateUtc") ?: row.date("airDate"),
                hasFile = row.bool("hasFile") ?: false, monitored = row.bool("monitored"), isActionable = true
            )
        }.sortedBy { it.number?.toIntOrNull() ?: 0 }
    }

    override suspend fun setMonitored(target: ArrTarget, monitored: Boolean) {
        when (target) {
            is ArrTarget.Item -> common.update("/api/v3/series/${target.item.id}") { ArrJson.withFields(it, "monitored" to monitored) }
            is ArrTarget.Child -> common.update("/api/v3/series/${target.child.itemId}") { series ->
                val seasons = (series["seasons"] as? JsonArray).orEmpty().map { element ->
                    val season = element as? JsonObject ?: return@map element
                    val number = (season["seasonNumber"] as? JsonPrimitive)?.intOrNull
                    if (number == target.child.id) ArrJson.withFields(season, "monitored" to monitored) else season
                }
                ArrJson.withFields(series, "seasons" to JsonArray(seasons))
            }
            is ArrTarget.Leaf -> common.put(
                "/api/v3/episode/monitor",
                ArrJson.element(mapOf("episodeIds" to listOf(target.leaf.id), "monitored" to monitored))
            )
        }
    }

    override suspend fun search(target: ArrTarget) {
        when (target) {
            is ArrTarget.Item -> common.command("SeriesSearch", "seriesId" to target.item.id)
            is ArrTarget.Child -> common.command("SeasonSearch", "seriesId" to target.child.itemId, "seasonNumber" to target.child.id)
            is ArrTarget.Leaf -> common.command("EpisodeSearch", "episodeIds" to listOf(target.leaf.id))
        }
    }

    override fun canPickRelease(target: ArrTarget) = target !is ArrTarget.Item

    override suspend fun releases(target: ArrTarget) = when (target) {
        is ArrTarget.Item -> emptyList()
        is ArrTarget.Child -> common.releases("seriesId=${target.child.itemId}&seasonNumber=${target.child.id}")
        is ArrTarget.Leaf -> common.releases("episodeId=${target.leaf.id}")
    }

    override suspend fun grab(release: ArrRelease) = common.grab(release)

    private fun code(row: JsonObject?): String? = with(ArrJson) {
        val season = row?.int("seasonNumber") ?: return null
        val number = row.int("episodeNumber") ?: return null
        "S%02dE%02d".format(season, number)
    }

    private fun title(row: JsonObject): String? = with(ArrJson) {
        listOfNotNull(row.child("series")?.str("title"), code(row.child("episode"))).takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    override suspend fun queue() = ArrJson.objects(common.get("/api/v3/queue?page=1&pageSize=100&includeSeries=true&includeEpisode=true"))
        .mapNotNull { ArrJson.queue(it, title(it), "seriesId") }

    override suspend fun history() =
        ArrJson.objects(common.get("/api/v3/history?page=1&pageSize=50&sortKey=date&sortDirection=descending&includeSeries=true&includeEpisode=true"))
            .mapNotNull { ArrJson.history(it, title(it)) }

    private fun entry(row: JsonObject): ArrEntry? = with(ArrJson) {
        ArrEntry(
            id = row.int("id") ?: return null,
            title = row.child("series")?.str("title") ?: row.str("title") ?: "?",
            subtitle = listOfNotNull(code(row), row.str("title")).joinToString(" · "),
            date = row.date("airDateUtc") ?: row.date("airDate"),
            hasFile = row.bool("hasFile") ?: false, itemId = row.int("seriesId")
        )
    }

    override suspend fun wanted(cutoff: Boolean) =
        ArrJson.objects(common.get("/api/v3/wanted/${if (cutoff) "cutoff" else "missing"}?page=1&pageSize=100&sortKey=airDateUtc&sortDirection=descending&includeSeries=true"))
            .mapNotNull(::entry)

    override suspend fun search(entries: List<ArrEntry>) = common.command("EpisodeSearch", "episodeIds" to entries.map { it.id })

    override suspend fun upcoming() = ArrJson.objects(common.get("/api/v3/calendar?${ArrJson.range(30)}&includeSeries=true"))
        .mapNotNull(::entry).sortedBy { it.date ?: Instant.MAX }

    override suspend fun lookup(term: String) = with(ArrJson) {
        objects(common.get("/api/v3/series/lookup?term=${encode(term)}")).take(20).mapNotNull { row ->
            val title = row.str("title") ?: return@mapNotNull null
            ArrLookup(
                id = "series-${row.str("tvdbId") ?: title}", title = title,
                subtitle = listOfNotNull(row.str("network"), row.str("status")).joinToString(" · "),
                year = row.int("year"), overview = row.str("overview"), posters = common.posters(row),
                existingId = row.int("id")?.takeIf { it > 0 }, payload = row.toString()
            )
        }
    }

    override fun monitorOptions(lookup: ArrLookup) =
        listOf("all", "future", "missing", "existing", "pilot", "firstSeason", "lastSeason", "none")

    override suspend fun addConfiguration() = common.configuration(language = true, metadata = false)

    override suspend fun add(lookup: ArrLookup, choice: ArrAddChoice): Int? = with(ArrJson) {
        val series = withFields(
            obj(lookup.payload), *common.profileFields(choice, addConfiguration()),
            "monitored" to (choice.monitor != "none"), "seasonFolder" to true,
            "addOptions" to mapOf(
                "monitor" to choice.monitor, "searchForMissingEpisodes" to choice.search, "searchForCutoffUnmetEpisodes" to false
            )
        )
        obj(common.post("/api/v3/series", series)).int("id")
    }

    override suspend fun run(command: String) = common.run(command, mapOf(
        "searchMissing" to "MissingEpisodeSearch", "rssSync" to "RssSync", "refresh" to "RefreshSeries",
        "rescan" to "RescanSeries", "downloadedScan" to "DownloadedEpisodesScan", "healthCheck" to "CheckHealth"
    ))

    override suspend fun version() = common.version()
}

// MARK: - Radarr

class RadarrArrManager(connection: MediaArrRepository.ArrConnection) : ArrManager {
    private val common = ArrCommon(connection, 3)
    override val app = ArrApp.RADARR

    override suspend fun library() = ArrJson.objects(common.get("/api/v3/movie")).mapNotNull(::movie)

    override suspend fun item(id: Int) = movie(ArrJson.obj(common.get("/api/v3/movie/$id")))
        ?: throw IllegalStateException("Movie not found")

    private fun movie(row: JsonObject): ArrItem? = with(ArrJson) {
        val id = row.int("id") ?: return null
        val title = row.str("title") ?: return null
        val file = row.child("movieFile")
        val hasFile = row.bool("hasFile") ?: (file != null)
        ArrItem(
            id = id, title = title, sortTitle = row.str("sortTitle") ?: title, year = row.int("year"),
            overview = row.str("overview"), genres = row.strings("genres"),
            detail = row.str("studio"), statusText = row.str("status"), posters = common.posters(row),
            monitored = row.bool("monitored") ?: false, have = if (hasFile) 1 else 0, total = 1,
            sizeOnDisk = row.long("sizeOnDisk") ?: 0, added = row.date("added"),
            quality = file?.child("quality")?.child("quality")?.str("name")
        )
    }

    override suspend fun sections(item: ArrItem) = emptyList<ArrSection>()
    override suspend fun leaves(child: ArrChild) = emptyList<ArrLeaf>()

    override suspend fun setMonitored(target: ArrTarget, monitored: Boolean) {
        if (target is ArrTarget.Item) common.update("/api/v3/movie/${target.item.id}") { ArrJson.withFields(it, "monitored" to monitored) }
    }

    override suspend fun search(target: ArrTarget) {
        if (target is ArrTarget.Item) common.command("MoviesSearch", "movieIds" to listOf(target.item.id))
    }

    override fun canPickRelease(target: ArrTarget) = target is ArrTarget.Item

    override suspend fun releases(target: ArrTarget) =
        if (target is ArrTarget.Item) common.releases("movieId=${target.item.id}") else emptyList()

    override suspend fun grab(release: ArrRelease) = common.grab(release)

    private fun title(row: JsonObject): String? = with(ArrJson) { row.child("movie")?.str("title") }

    override suspend fun queue() = ArrJson.objects(common.get("/api/v3/queue?page=1&pageSize=100&includeMovie=true"))
        .mapNotNull { ArrJson.queue(it, title(it), "movieId") }

    override suspend fun history() =
        ArrJson.objects(common.get("/api/v3/history?page=1&pageSize=50&sortKey=date&sortDirection=descending&includeMovie=true"))
            .mapNotNull { ArrJson.history(it, title(it)) }

    private fun entry(row: JsonObject): ArrEntry? = with(ArrJson) {
        val id = row.int("id") ?: return null
        ArrEntry(
            id = id, title = row.str("title") ?: return null, subtitle = row.str("year"),
            date = row.date("digitalRelease") ?: row.date("physicalRelease") ?: row.date("inCinemas"),
            hasFile = row.bool("hasFile") ?: false, itemId = id
        )
    }

    override suspend fun wanted(cutoff: Boolean): List<ArrEntry> = with(ArrJson) {
        try {
            objects(common.get("/api/v3/wanted/${if (cutoff) "cutoff" else "missing"}?page=1&pageSize=100&monitored=true")).mapNotNull(::entry)
        } catch (error: Exception) {
            if (cutoff) throw error
            // Older versions have no missing list; it is the monitored movies without a file.
            objects(common.get("/api/v3/movie"))
                .filter { it.bool("monitored") == true && it.bool("hasFile") == false && it.bool("isAvailable") != false }
                .mapNotNull(::entry)
        }
    }

    override suspend fun search(entries: List<ArrEntry>) = common.command("MoviesSearch", "movieIds" to entries.map { it.id })

    override suspend fun upcoming() = ArrJson.objects(common.get("/api/v3/calendar?${ArrJson.range(60)}"))
        .mapNotNull(::entry).sortedBy { it.date ?: Instant.MAX }

    override suspend fun lookup(term: String) = with(ArrJson) {
        objects(common.get("/api/v3/movie/lookup?term=${encode(term)}")).take(20).mapNotNull { row ->
            val title = row.str("title") ?: return@mapNotNull null
            ArrLookup(
                id = "movie-${row.str("tmdbId") ?: title}", title = title, subtitle = row.str("studio"),
                year = row.int("year"), overview = row.str("overview"), posters = common.posters(row),
                existingId = row.int("id")?.takeIf { it > 0 }, payload = row.toString()
            )
        }
    }

    override fun monitorOptions(lookup: ArrLookup) = listOf("movieOnly", "none")

    override suspend fun addConfiguration() = common.configuration(language = false, metadata = false)

    override suspend fun add(lookup: ArrLookup, choice: ArrAddChoice): Int? = with(ArrJson) {
        val row = obj(lookup.payload)
        val movie = withFields(
            row, *common.profileFields(choice, addConfiguration()),
            "monitored" to (choice.monitor != "none"),
            "minimumAvailability" to (row.str("minimumAvailability") ?: "released"),
            "addOptions" to mapOf("monitor" to choice.monitor, "searchForMovie" to choice.search)
        )
        obj(common.post("/api/v3/movie", movie)).int("id")
    }

    override suspend fun run(command: String) = common.run(command, mapOf(
        "searchMissing" to "MissingMoviesSearch", "rssSync" to "RssSync", "refresh" to "RefreshMovie",
        "rescan" to "RescanMovie", "downloadedScan" to "DownloadedMoviesScan", "healthCheck" to "CheckHealth"
    ))

    override suspend fun version() = common.version()
}

/** Kept for building requests in tests. */
internal fun arrBody(vararg fields: Pair<String, Any?>): JsonObject = buildJsonObject {
    fields.forEach { (key, value) -> put(key, ArrJson.element(value)) }
}
