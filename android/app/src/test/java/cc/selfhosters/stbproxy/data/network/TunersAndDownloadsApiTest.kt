package cc.selfhosters.stbproxy.data.network

import cc.selfhosters.stbproxy.data.DownloadsAvailability
import cc.selfhosters.stbproxy.data.model.OnDemandDownloadWaiting
import cc.selfhosters.stbproxy.data.model.OnDemandKey
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class TunersAndDownloadsApiTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private lateinit var server: MockWebServer
    private val downloads = DownloadsAvailability()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun api(): ApiClient = ApiClient(
        client = OkHttpClient(),
        json = json,
        baseUrlProvider = { server.url("/").toString().trimEnd('/') },
        retryDelaysMs = listOf(0L, 0L),
        downloadsAvailability = downloads,
    )

    private fun respond(code: Int, body: String = "") {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    @Test
    fun `tuners decode the counts, the portals and the viewer's own channels`() = runBlocking {
        respond(
            200,
            """{"total": 4, "used": 2, "free": 2,
               "portals": [{"portal": "p1", "name": "Main", "free": 1}],
               "mine": [{"portal": "p1", "channelId": "12"}]}""",
        )
        val status = api().fetchTuners()

        assertEquals("/api/tuners", server.takeRequest().path)
        assertEquals(4, status?.total)
        assertEquals(2, status?.used)
        assertEquals(2, status?.free)
        assertEquals("Main", status?.portals?.single()?.name)
        assertEquals(1, status?.portals?.single()?.free)
        assertEquals("12", status?.mine?.single()?.channelId)
    }

    @Test
    fun `a server without the endpoint gives no status`() = runBlocking {
        respond(404, """{"error": "Not found"}""")
        assertNull(api().fetchTuners())
    }

    @Test
    fun `tuners are read once, not retried`() = runBlocking {
        respond(503)
        try {
            api().fetchTuners()
            fail("expected a failure")
        } catch (e: ApiException) {
            assertEquals(503, e.code)
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `downloads decode why one waits, and tell the nav what there is`() = runBlocking {
        respond(
            200,
            """{"canDownload": false, "items": [
                 {"id": "d1", "kind": "movie", "item": {"portal": "p1", "id": "m1"}, "title": "A Movie",
                  "status": "queued", "progress": 0, "mine": true,
                  "waiting": {"reason": "retry", "retryAt": 1764619500}},
                 {"id": "d2", "kind": "movie", "item": {"portal": "p1", "id": "m2"}, "title": "Another",
                  "status": "done", "progress": 100, "waiting": null}]}""",
        )
        val list = api().fetchOnDemandDownloads()

        val waiting = list.items.first().waiting
        assertEquals(OnDemandDownloadWaiting.RETRY, waiting?.reason)
        assertEquals(1764619500.0, waiting?.retryAt)
        assertNull(list.items[1].waiting)
        assertFalse(downloads.known.value.canDownload)
        assertTrue(downloads.known.value.hasItems)
    }

    @Test
    fun `asking for a download marks the list as having something`() = runBlocking {
        respond(202, """{"items": [{"id": "d1", "item": {"portal": "p1", "id": "m1"}, "title": "A Movie"}]}""")
        api().requestOnDemandDownload(OnDemandKey.Movie("p1", "m1"))
        assertTrue(downloads.known.value.hasItems)
    }

    @Test
    fun `remove from list is a DELETE of the download`() = runBlocking {
        respond(204)
        api().cancelOnDemandDownload("d1")
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/ondemand/downloads/d1", request.path)
    }
}
