package ca.rspcunningham.ororo

import okhttp3.Credentials
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class CoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val account = Account("test@example.invalid", "test-only")

    @Test fun searchRanksAndNormalizes() {
        val c = Catalog(listOf(Title(1, "Grey’s Anatomy"), Title(2, "House of Cards")),
            listOf(Title(1, "Amélie"), Title(2, "House"), Title(3, "The House")))
        assertEquals("m1", c.search("amelie").single().key)
        assertEquals("s1", c.search("greys ana").single().key)
        assertEquals(listOf("m2", "s2", "m3"), c.search("house").map { it.key })
        assertEquals("s2", c.search("car hou").single().key)
        assertTrue(c.search("  ").isEmpty())
    }

    @Test fun resumeAndCredits() {
        fun watch(ms: Long) = Watch("m1", "m1", ms, 1_000_000)
        assertEquals(0L, watch(14999).resume)
        assertEquals(10000L, watch(15000).resume)
        assertFalse(watch(919999).done)
        assertTrue(watch(920000).done)
        assertTrue(Watch("e1","s1", 250001, 300000).done)
        assertEquals(0L, watch(999999).resume)
    }

    @Test fun nextAcrossSeasons() {
        val episodes = listOf(Episode(3,2,"1",null), Episode(2,1,"10",null), Episode(1,1,"2",null)).ordered()
        assertEquals(listOf(1,2,3), episodes.map { it.id })
        assertEquals(1, episodes.upNext(null)?.id)
        assertEquals(2, episodes.upNext(Watch("e2","s1",25_000,200_000))?.id)
        assertEquals(3, episodes.upNext(Watch("e2","s1",200_000,200_000))?.id)
        assertNull(episodes.upNext(Watch("e3","s1",200_000,200_000)))
    }

    @Test fun subtitlesOverlapSeekAndStop() {
        val c = Captions("\uFEFFWEBVTT\r\n\r\n1\n00:00:01.250 --> 00:01:12.000 align:start\n<i>Tom &amp; Ann</i>\n\n" +
            "00:39,000 --> 00:41,500\nHello\nworld\n\nNOTE ignore\n00:01.000 --> 00:59.000\ncomment")
        assertEquals("", c.at(1249))
        assertEquals("Tom & Ann\nHello\nworld", c.at(41000))
        assertEquals("Tom & Ann", c.at(41500))
        assertEquals("", c.at(72000))
        assertEquals("Tom & Ann", c.at(1250))
    }

    @Test fun validatesAccountAndReusesEtag() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setHeader("ETag", "W/\"123\"").setBody(
                """{"shows":[{"id":8,"name":"Series","array_genres":["Drama"],"imdb_rating":8.2,"newest_video":7}]}"""))
            server.enqueue(MockResponse().setResponseCode(304))
            val api = OroroApi(account, tmp.newFolder(), listOf(server.url("/api/v2/")))
            api.verify()
            val first = api.titles("shows").single()
            assertEquals(8.2, first.rating!!, .001)
            assertEquals(first, api.titles("shows").single())
            assertEquals("/api/v2/shows/0", server.takeRequest().path)
            assertEquals(Credentials.basic(account.email, account.password), server.takeRequest().getHeader("Authorization"))
            assertEquals("W/\"123\"", server.takeRequest().getHeader("If-None-Match"))
        }
    }

    @Test fun fallbackAuthAndDailyLimit() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(503))
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setResponseCode(402))
            val api = OroroApi(account, tmp.newFolder(), listOf(server.url("/a/"), server.url("/b/")))
            assertEquals(401, assertThrows(ApiError::class.java) { api.verify() }.code)
            assertEquals(402, assertThrows(ApiError::class.java) { api.episodes(4) }.code)
            assertEquals("/a/shows/0", server.takeRequest().path)
            assertEquals("/b/shows/0", server.takeRequest().path)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun streamIsFreshAndUsesEpisodeId() {
        MockWebServer().use { server ->
            val api = OroroApi(account, tmp.newFolder(), listOf(server.url("/")))
            val item = Playing(Selection(Title(5, "Sample")), Episode(10,1,"2",null), 0)
            for (i in 1..2) {
                server.enqueue(MockResponse().setBody(
                    """{"url":"https://media.example.invalid/file.m3u8?sig=$i","subtitles":[{"lang":"uk","url":"https://example.invalid/s.vtt"}]}"""))
                val stream = api.playback(item)
                assertTrue(stream.url!!.endsWith("=$i"))
                assertEquals("uk", stream.subtitles!!.single().lang)
                assertEquals("/episodes/10", server.takeRequest().path)
            }
        }
    }

    @Test fun neverForwardsSignInOnRedirect() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302)
                .setHeader("Location", server.url("/other/")))
            server.enqueue(MockResponse().setResponseCode(200))
            val api = OroroApi(account, tmp.newFolder(), listOf(server.url("/api/")))
            assertEquals(302, assertThrows(ApiError::class.java) { api.verify() }.code)
            assertEquals(1, server.requestCount)
        }
    }
}
