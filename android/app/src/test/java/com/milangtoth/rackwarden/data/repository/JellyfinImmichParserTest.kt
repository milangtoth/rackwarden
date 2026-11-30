package com.milangtoth.rackwarden.data.repository

import com.milangtoth.rackwarden.data.model.Bookmark
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinImmichParserTest {

    @Test
    fun `only playing Jellyfin sessions are shown`() {
        val sessions = JellyfinParser.sessions("""
            [{"Id":"a","UserName":"Ann","DeviceName":"TV","Client":"Jellyfin Web",
              "NowPlayingItem":{"Id":"e1","Name":"Pilot","SeriesName":"Show","SeriesId":"s1","ParentIndexNumber":1,"IndexNumber":2,"RunTimeTicks":1000},
              "PlayState":{"PositionTicks":250,"IsPaused":true,"PlayMethod":"Transcode"}},
             {"Id":"b","UserName":"Bob"}]
        """)
        assertEquals(1, sessions.size)
        val session = sessions[0]
        assertEquals("Show", session.title)
        assertEquals("S01E02 · Pilot", session.subtitle)
        assertEquals("s1", session.itemId)
        assertEquals("TV · Jellyfin Web", session.device)
        assertEquals(0.25f, session.progress!!, 0.001f)
        assertTrue(session.isPaused)
        assertTrue(session.isTranscoding)
    }

    @Test
    fun `Jellyfin counts, libraries, items and tasks`() {
        val counts = JellyfinParser.counts("""{"MovieCount":12,"SeriesCount":3,"EpisodeCount":40}""")
        assertEquals(12, counts.movies)
        assertEquals(40, counts.episodes)

        assertEquals(listOf("Movies"), JellyfinParser.libraries("""[{"ItemId":"l1","Name":"Movies"},{"Name":"No id"}]""").map { it.name })

        val items = JellyfinParser.items("""{"Items":[{"Id":"e","Name":"Pilot","SeriesName":"Show"},{"Id":"m","Name":"Film","ProductionYear":2024}]}""")
        assertEquals(listOf("Show", "Film"), items.map { it.title })
        assertEquals(listOf("Pilot", "2024"), items.map { it.subtitle })

        val tasks = JellyfinParser.tasks("""
            [{"Id":"2","Name":"Scan","Category":"Library","State":"Running","CurrentProgressPercentage":40},
             {"Id":"1","Name":"Clean","Category":"Application","State":"Idle","LastExecutionResult":{"EndTimeUtc":"2026-01-02T03:04:05.1234567Z","Status":"Failed"}}]
        """)
        assertEquals(listOf("1", "2"), tasks.map { it.id })
        assertTrue(tasks[0].lastFailed)
        assertNotNull(tasks[0].lastRun)
        assertEquals(0.4f, tasks[1].progress!!, 0.001f)
    }

    @Test
    fun `Immich jobs from both reply shapes`() {
        val old = ImmichParser.jobs("""
            {"thumbnailGeneration":{"jobCounts":{"active":2,"waiting":5,"failed":1},"queueStatus":{"isActive":true,"isPaused":false}},
             "backgroundTask":{"jobCounts":{"active":0,"waiting":0},"queueStatus":{"isPaused":true}}}
        """)
        assertEquals(listOf("backgroundTask", "thumbnailGeneration"), old.map { it.id })
        assertEquals("Thumbnail generation", old[1].title)
        assertEquals(2, old[1].active)
        assertEquals(1, old[1].failed)
        assertTrue(old[1].canStart)
        assertTrue(old[0].isPaused)
        assertFalse(old[0].canStart)

        val new = ImmichParser.jobs("""[{"name":"smartSearch","isPaused":false,"statistics":{"active":1,"waiting":3}}]""")
        assertEquals("smartSearch", new.first().id)
        assertEquals(3, new.first().waiting)
    }

    @Test
    fun `Immich statistics, storage and versions`() {
        val stats = ImmichParser.statistics("""
            {"photos":10,"videos":2,"usage":300,"usageByUser":[{"userId":"a","userName":"Ann","usage":100},{"userId":"b","userName":"Bob","usage":200,"quotaSizeInBytes":1000}]}
        """)
        assertEquals(10, stats.photos)
        assertEquals(listOf("Bob", "Ann"), stats.users.map { it.name })
        assertEquals(1000L, stats.users[0].quota)
        assertEquals(0.25f, ImmichParser.storage("""{"diskSizeRaw":1000,"diskUseRaw":250}""").fraction, 0.001f)

        assertTrue(ImmichParser.isNewer("v1.10.0", "v1.9.3"))
        assertFalse(ImmichParser.isNewer("v1.9.3", "1.9.3"))
        assertFalse(ImmichParser.isNewer("v1.9.0", "v1.10.0"))
    }

    @Test
    fun `bookmark status rule and addresses`() {
        assertEquals(BookmarkStatus.Up(200, 5), BookmarkStatus.of(200, 5))
        assertEquals(BookmarkStatus.Up(302, 5), BookmarkStatus.of(302, 5))
        assertEquals(BookmarkStatus.Up(401, 5), BookmarkStatus.of(401, 5))
        assertEquals(BookmarkStatus.Down(502), BookmarkStatus.of(502, 5))

        assertEquals("https://example.com", BookmarkStatusChecker.normalized("example.com"))
        assertEquals("http://nas.local:8080", BookmarkStatusChecker.normalized(" http://nas.local:8080 "))
        assertNull(BookmarkStatusChecker.normalized("ftp://example.com"))
        assertNull(BookmarkStatusChecker.normalized(""))
    }

    @Test
    fun `old bookmarks load with the check off`() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString(Bookmark.serializer(), """{"id":"1","categoryId":"c","title":"A","url":"example.com"}""")
        assertFalse(old.checksStatus)
        val again = json.decodeFromString(Bookmark.serializer(), json.encodeToString(Bookmark.serializer(), old.copy(checksStatus = true)))
        assertTrue(again.checksStatus)
    }
}
