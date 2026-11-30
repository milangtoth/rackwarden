package com.milangtoth.rackwarden.ui.arr

import com.milangtoth.rackwarden.data.repository.MediaArrRepository
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrManagersTest {
    /** A fake server: answers by "METHOD path" (with or without the query) and keeps what was sent. */
    private class Fake(private val routes: Map<String, String>) {
        val sent = mutableListOf<Pair<String, String?>>()
        val connection = MediaArrRepository.ArrConnection(
            request = { path, method, body ->
                sent += "$method $path" to body
                routes["$method $path"] ?: routes["$method ${path.substringBefore('?')}"] ?: error("No route for $method $path")
            },
            posters = { emptyList() }
        )

        fun body(route: String, index: Int = 0): JsonObject =
            Json.parseToJsonElement(sent.filter { it.first.substringBefore('?') == route }[index].second!!).jsonObject
    }

    private fun row(json: String) = Json.parseToJsonElement(json).jsonObject
    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(key: String) = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.ints(key: String) = this[key]!!.jsonArray.map { (it as JsonPrimitive).intOrNull }

    @Test
    fun `albums are grouped as Lidarr does`() {
        assertEquals("album", LidarrArrManager.group(row("""{"albumType":"Album","secondaryTypes":[]}""")))
        assertEquals("ep", LidarrArrManager.group(row("""{"albumType":"EP"}""")))
        assertEquals("single", LidarrArrManager.group(row("""{"albumType":"Single"}""")))
        assertEquals("other", LidarrArrManager.group(row("""{"albumType":"Album","secondaryTypes":["Live"]}""")))
        assertEquals("other", LidarrArrManager.group(row("""{"albumType":"Broadcast"}""")))
    }

    @Test
    fun `sections keep their order and progress`() = runTest {
        val fake = Fake(mapOf("GET /api/v1/album?artistId=1" to """
            [{"id":11,"title":"Old","albumType":"Album","monitored":true,"releaseDate":"2001-01-01T00:00:00Z","statistics":{"trackFileCount":10,"totalTrackCount":10}},
             {"id":12,"title":"New","albumType":"Album","monitored":false,"releaseDate":"2020-01-01T00:00:00Z","statistics":{"trackFileCount":2,"totalTrackCount":9}},
             {"id":13,"title":"Single","albumType":"Single","monitored":true},
             {"id":14,"title":"Live","albumType":"Album","secondaryTypes":["Live"]}]
        """))
        val sections = LidarrArrManager(fake.connection).sections(ArrItem(1, "A", "a", monitored = true, have = 0, total = 0))
        assertEquals(listOf("album", "single", "other"), sections.map { it.id })
        assertEquals(listOf("New", "Old"), sections[0].children.map { it.title })
        assertEquals(2, sections[0].children[0].have)
        assertEquals(9, sections[0].children[0].total)
        assertEquals("2020", sections[0].children[0].subtitle)
        assertFalse(sections[0].children[0].monitored)
    }

    @Test
    fun `releases put approved and better seeded first, and a grab sends the release`() = runTest {
        val fake = Fake(mapOf(
            "GET /api/v1/release?albumId=5" to """
                [{"guid":"a","indexerId":1,"title":"Rejected","seeders":90,"rejections":["Wrong quality"],"protocol":"torrent"},
                 {"guid":"b","indexerId":1,"title":"Few","seeders":2,"rejections":[],"protocol":"torrent","size":1000,"quality":{"quality":{"name":"FLAC"}}},
                 {"guid":"c","indexerId":2,"title":"Many","seeders":40,"protocol":"torrent"},
                 {"guid":"d","indexerId":3,"title":"News","protocol":"usenet"}]
            """,
            "POST /api/v1/release" to "{}"
        ))
        val manager = LidarrArrManager(fake.connection)
        val album = ArrChild(5, 1, "X", monitored = true, have = 0, total = 1)
        val releases = manager.releases(ArrTarget.Child(album))
        assertEquals(listOf("Many", "Few", "News", "Rejected"), releases.map { it.title })
        assertEquals("FLAC", releases[1].quality)
        assertFalse(releases[2].isTorrent)
        assertEquals(listOf("Wrong quality"), releases[3].rejections)
        manager.grab(releases[0])
        assertEquals("c", fake.body("POST /api/v1/release").str("guid"))
        assertEquals(2, fake.body("POST /api/v1/release").int("indexerId"))
    }

    @Test
    fun `monitoring and searching an album`() = runTest {
        val fake = Fake(mapOf("PUT /api/v1/album/monitor" to "[]", "POST /api/v1/command" to "{}"))
        val manager = LidarrArrManager(fake.connection)
        val album = ArrChild(7, 1, "X", monitored = false, have = 0, total = 1)
        manager.setMonitored(ArrTarget.Child(album), true)
        manager.search(ArrTarget.Child(album))
        assertEquals(listOf(7), fake.body("PUT /api/v1/album/monitor").ints("albumIds"))
        assertEquals(true, fake.body("PUT /api/v1/album/monitor").bool("monitored"))
        assertEquals("AlbumSearch", fake.body("POST /api/v1/command").str("name"))
        assertEquals(listOf(7), fake.body("POST /api/v1/command").ints("albumIds"))
    }

    @Test
    fun `adding one album monitors nothing else`() = runTest {
        val fake = Fake(mapOf(
            "GET /api/v1/qualityprofile" to """[{"id":3,"name":"Lossless"}]""",
            "GET /api/v1/rootfolder" to """[{"id":1,"path":"/music"}]""",
            "GET /api/v1/metadataprofile" to """[{"id":4,"name":"Standard"}]""",
            "POST /api/v1/album" to """{"id":9,"artistId":21}"""
        ))
        val payload = """{"title":"EP","foreignAlbumId":"x","artist":{"artistName":"A","foreignArtistId":"y"}}"""
        val lookup = ArrLookup("album-x", "EP", isAlbum = true, payload = payload)
        val id = LidarrArrManager(fake.connection).add(lookup, ArrAddChoice("all", true, null, null, null, null))
        assertEquals(21, id)
        val body = fake.body("POST /api/v1/album")
        assertEquals(true, body.bool("monitored"))
        assertEquals(true, body["addOptions"]!!.jsonObject.bool("searchForNewAlbum"))
        val artist = body["artist"]!!.jsonObject
        assertEquals("A", artist.str("artistName"))
        assertEquals("none", artist.str("monitorNewItems"))
        assertEquals("none", artist["addOptions"]!!.jsonObject.str("monitor"))
        assertEquals(3, artist.int("qualityProfileId"))
        assertEquals(4, artist.int("metadataProfileId"))
        assertEquals("/music", artist.str("rootFolderPath"))
    }

    @Test
    fun `monitoring a season changes only that season`() = runTest {
        val series = """{"id":2,"title":"S","monitored":true,"seasons":[{"seasonNumber":1,"monitored":true},{"seasonNumber":2,"monitored":true}]}"""
        val fake = Fake(mapOf("GET /api/v3/series/2" to series, "PUT /api/v3/series/2" to series))
        SonarrArrManager(fake.connection).setMonitored(ArrTarget.Child(ArrChild(2, 2, "2", monitored = true, have = 0, total = 1)), false)
        val sent = fake.body("PUT /api/v3/series/2")
        assertEquals("S", sent.str("title"))
        assertEquals(listOf(true, false), (sent["seasons"] as JsonArray).map { it.jsonObject.bool("monitored") })
    }

    @Test
    fun `season and episode searches`() = runTest {
        val fake = Fake(mapOf("POST /api/v3/command" to "{}"))
        val manager = SonarrArrManager(fake.connection)
        val season = ArrChild(3, 8, "3", monitored = true, have = 0, total = 1)
        val episode = ArrLeaf(40, "E", hasFile = false, monitored = true, isActionable = true)
        manager.search(ArrTarget.Child(season))
        manager.search(ArrTarget.Leaf(episode, season))
        val first = fake.body("POST /api/v3/command", 0)
        assertEquals("SeasonSearch", first.str("name"))
        assertEquals(8, first.int("seriesId"))
        assertEquals(3, first.int("seasonNumber"))
        val second = fake.body("POST /api/v3/command", 1)
        assertEquals("EpisodeSearch", second.str("name"))
        assertEquals(listOf(40), second.ints("episodeIds"))
        assertTrue(manager.canPickRelease(ArrTarget.Child(season)))
        assertFalse(manager.canPickRelease(ArrTarget.Item(ArrItem(8, "S", "s", monitored = true, have = 0, total = 0))))
    }

    @Test
    fun `wanted and upcoming episodes`() = runTest {
        val fake = Fake(mapOf(
            "GET /api/v3/wanted/missing" to """{"records":[{"id":5,"title":"Pilot","seasonNumber":1,"episodeNumber":1,"seriesId":2,"airDateUtc":"2020-01-01T00:00:00Z","series":{"title":"Show"}}]}""",
            "GET /api/v3/calendar" to """[{"id":6,"title":"Next","seasonNumber":1,"episodeNumber":2,"seriesId":2,"airDateUtc":"2099-01-01T00:00:00Z","hasFile":false,"series":{"title":"Show"}}]"""
        ))
        val manager = SonarrArrManager(fake.connection)
        val wanted = manager.wanted(false)
        assertEquals(listOf(5), wanted.map { it.id })
        assertEquals(2, wanted.first().itemId)
        assertNotNull(wanted.first().date)
        val upcoming = manager.upcoming()
        assertEquals(listOf(6), upcoming.map { it.id })
        assertFalse(upcoming[0].hasFile)
    }

    @Test
    fun `global commands use each app's names`() = runTest {
        val fake = Fake(mapOf("POST /api/v1/command" to "{}", "POST /api/v3/command" to "{}"))
        LidarrArrManager(fake.connection).run("searchMissing")
        SonarrArrManager(fake.connection).run("searchMissing")
        assertEquals("MissingAlbumSearch", fake.body("POST /api/v1/command").str("name"))
        assertEquals("MissingEpisodeSearch", fake.body("POST /api/v3/command").str("name"))
    }
}
