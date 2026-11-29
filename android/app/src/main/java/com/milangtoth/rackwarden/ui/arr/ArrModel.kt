package com.milangtoth.rackwarden.ui.arr

import java.time.Instant

/** Which Servarr app a screen is for, for the words it uses. */
enum class ArrApp { LIDARR, SONARR, RADARR }

/** An artist, a series or a movie in the library. */
data class ArrItem(
    val id: Int,
    val title: String,
    val sortTitle: String,
    val year: Int? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    /** Network for series, studio for movies, artist type for artists. */
    val detail: String? = null,
    val statusText: String? = null,
    val posters: List<String> = emptyList(),
    val monitored: Boolean,
    /** Tracks, episodes or (for a movie) 1 when its file is there. */
    val have: Int,
    val total: Int,
    val sizeOnDisk: Long = 0,
    val added: Instant? = null,
    /** The movie's quality, for Radarr. */
    val quality: String? = null
) {
    val missing: Int get() = (total - have).coerceAtLeast(0)
    val isComplete: Boolean get() = total > 0 && have >= total
}

/** An album, EP or single of an artist, or a season of a series. */
data class ArrChild(
    /** The album's id, or the season number. */
    val id: Int,
    val itemId: Int,
    val title: String,
    val subtitle: String? = null,
    val posters: List<String> = emptyList(),
    val monitored: Boolean,
    val have: Int,
    val total: Int,
    val date: Instant? = null
)

/** [id] is "album", "ep", "single", "other" or "seasons". */
data class ArrSection(val id: String, val children: List<ArrChild>)

/** A track of an album or an episode of a season. */
data class ArrLeaf(
    val id: Int,
    val title: String,
    val number: String? = null,
    val date: Instant? = null,
    val hasFile: Boolean,
    val monitored: Boolean? = null,
    /** Tracks cannot be monitored or searched one by one; episodes can. */
    val isActionable: Boolean = false
)

/** What a search, a release list or a monitor switch is for. */
sealed interface ArrTarget {
    data class Item(val item: ArrItem) : ArrTarget
    data class Child(val child: ArrChild) : ArrTarget
    data class Leaf(val leaf: ArrLeaf, val child: ArrChild) : ArrTarget
}

/** A release an indexer offers, as in Interactive Search. */
data class ArrRelease(
    val guid: String,
    val indexerId: Int,
    val title: String,
    val quality: String? = null,
    val size: Long = 0,
    val ageHours: Double? = null,
    val indexer: String? = null,
    val seeders: Int? = null,
    val leechers: Int? = null,
    val isTorrent: Boolean = true,
    val rejections: List<String> = emptyList()
) {
    val id: String get() = "$indexerId|$guid"
    val isApproved: Boolean get() = rejections.isEmpty()
}

data class ArrQueueEntry(
    val id: Int,
    val title: String,
    val subtitle: String? = null,
    val progress: Float,
    val timeLeft: String? = null,
    val status: String,
    val isWarning: Boolean = false,
    val message: String? = null,
    val itemId: Int? = null
)

data class ArrHistoryEntry(
    val id: Int,
    val title: String,
    val subtitle: String? = null,
    val event: String,
    val date: Instant? = null
) {
    val isFailure: Boolean get() = "fail" in event.lowercase()
}

/** A missing or not-yet-good-enough album, episode or movie, or an upcoming one. */
data class ArrEntry(
    /** The album, episode or movie id. */
    val id: Int,
    val title: String,
    val subtitle: String? = null,
    val date: Instant? = null,
    val hasFile: Boolean = false,
    val itemId: Int? = null
)

/** A search result to add, with the server's own description of it for adding it as it is. */
data class ArrLookup(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val year: Int? = null,
    val overview: String? = null,
    val posters: List<String> = emptyList(),
    /** An album found on its own, in Lidarr. */
    val isAlbum: Boolean = false,
    /** Already in the library. */
    val existingId: Int? = null,
    val payload: String
)

/** [id] is the value the server expects; the title comes from the screens. */
data class ArrOption(val id: Int?, val path: String?, val label: String)

data class ArrAddConfiguration(
    val qualityProfiles: List<ArrOption>,
    val rootFolders: List<ArrOption>,
    val languageProfiles: List<ArrOption> = emptyList(),
    val metadataProfiles: List<ArrOption> = emptyList()
)

data class ArrAddChoice(
    val monitor: String,
    val search: Boolean,
    val qualityProfile: ArrOption?,
    val rootFolder: ArrOption?,
    val languageProfile: ArrOption?,
    val metadataProfile: ArrOption?
)

/** The global commands, as "searchMissing", "rssSync", "refresh", "rescan", "downloadedScan" and "healthCheck". */
val ARR_COMMANDS = listOf("searchMissing", "rssSync", "refresh", "rescan", "downloadedScan", "healthCheck")

/** One Servarr app, as the shared screens see it. */
interface ArrManager {
    val app: ArrApp

    suspend fun library(): List<ArrItem>
    suspend fun item(id: Int): ArrItem
    /** Albums grouped by type, or seasons. Empty for movies. */
    suspend fun sections(item: ArrItem): List<ArrSection>
    suspend fun leaves(child: ArrChild): List<ArrLeaf>

    suspend fun setMonitored(target: ArrTarget, monitored: Boolean)
    suspend fun search(target: ArrTarget)
    fun canPickRelease(target: ArrTarget): Boolean
    suspend fun releases(target: ArrTarget): List<ArrRelease>
    suspend fun grab(release: ArrRelease)

    suspend fun queue(): List<ArrQueueEntry>
    suspend fun history(): List<ArrHistoryEntry>
    suspend fun wanted(cutoff: Boolean): List<ArrEntry>
    suspend fun search(entries: List<ArrEntry>)
    suspend fun upcoming(): List<ArrEntry>

    suspend fun lookup(term: String): List<ArrLookup>
    /** The monitor choices' server values; empty when there is nothing to choose. */
    fun monitorOptions(lookup: ArrLookup): List<String>
    suspend fun addConfiguration(): ArrAddConfiguration
    /** Returns the new item's id. */
    suspend fun add(lookup: ArrLookup, choice: ArrAddChoice): Int?

    suspend fun run(command: String)
    suspend fun version(): String?
}
