package cc.selfhosters.stbproxy.data.network

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class GuideGridApiTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    private lateinit var server: MockWebServer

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
    )

    @Test
    fun `the grid decodes each channel's programmes`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"from": 1000, "to": 22600, "loadedAt": 99.5,
                   "channels": [{"portal": "p1", "channelId": "9",
                                 "programmes": [{"start": 1000, "stop": 2800, "title": "News", "desc": "Today"},
                                                {"start": 2800, "stop": 4600, "title": "Sport"}]}]}""",
            ),
        )
        val grid = api().fetchGuideGrid(1000, 22600, listOf("p1:9", "p1:10"))

        val path = server.takeRequest().path.orEmpty()
        assertEquals("/api/guide/grid?from=1000&to=22600&channels=p1%3A9%2Cp1%3A10", path)
        assertEquals(1000L, grid.from)
        assertEquals(22600L, grid.to)
        assertEquals(1, grid.channels.size)
        assertEquals(listOf("News", "Sport"), grid.channels[0].programmes.map { it.title })
        assertEquals("", grid.channels[0].programmes[1].desc)
    }

    @Test
    fun `a programme carries TVmaze's episode data when the server matched it`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"from": 1000, "to": 22600,
                   "channels": [{"portal": "p1", "channelId": "9",
                                 "programmes": [{"start": 1000, "stop": 2800, "title": "Crime Show",
                                                 "season": 24, "number": 7, "episodeTitle": "Lucky Shot",
                                                 "isNew": true, "showImage": "https://img.test/s.jpg",
                                                 "tvmazeId": 60, "genres": ["Drama", "Crime"]},
                                                {"start": 2800, "stop": 4600, "title": "News"}]}]}""",
            ),
        )
        val (matched, plain) = api().fetchGuideGrid(1000, 22600, listOf("p1:9")).channels[0].programmes

        assertEquals(24, matched.season)
        assertEquals(7, matched.number)
        assertEquals("Lucky Shot", matched.episodeTitle)
        assertEquals(true, matched.isNew)
        assertEquals("https://img.test/s.jpg", matched.showImage)
        assertEquals(60, matched.tvmazeId)
        assertEquals(listOf("Drama", "Crime"), matched.genres)
        assertNull(plain.season)
        assertNull(plain.tvmazeId)
        assertEquals(false, plain.isNew)
    }

    @Test
    fun `a window left to the server sends no from or to, and no channels means all`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"from": 1, "to": 2, "channels": []}"""))
        val grid = api().fetchGuideGrid(null, null, emptyList())

        assertEquals("/api/guide/grid", server.takeRequest().path)
        assertNull(grid.loadedAt)
        assertEquals(0, grid.channels.size)
    }
}
