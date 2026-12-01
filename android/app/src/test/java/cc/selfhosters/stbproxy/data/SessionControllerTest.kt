package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.network.ConnectionProbe
import cc.selfhosters.stbproxy.data.network.REAUTH_MESSAGE
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class SessionControllerTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val lineupBody = """
        {"account": "katie", "blocks": [], "channels": [
          {"portal": "1", "channelId": "1", "name": "One", "url": "/play/1/1"}
        ], "failedPortals": []}
    """.trimIndent()

    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()

    @Before
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun base() = server.url("/").toString().trimEnd('/')

    /** A store signed in as katie (and with a second account, sam) on [baseUrl]. */
    private fun store(baseUrl: String): AccountStore = AccountStore(FakeAccountStorage()).apply {
        setBaseUrl(baseUrl)
        addAccount("sam", "pw2")
        addAccount("katie", "s3cret")
    }

    /** A port nothing listens on: the connection is refused at once. */
    private val deadBase = "http://127.0.0.1:1"

    @Test
    fun `an unreachable server at launch keeps the account and goes offline, not to login`() = runBlocking {
        val store = store(deadBase)
        val session = SessionController(store, ConnectionProbe(client, json))
        session.autoLogin()
        assertTrue(session.state.value is SessionState.Offline)
        assertEquals("katie", store.state.value.activeUsername)
    }

    @Test
    fun `a server error at launch is offline too`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(502))
        val session = SessionController(store(base()), ConnectionProbe(client, json))
        session.autoLogin()
        assertTrue(session.state.value is SessionState.Offline)
    }

    @Test
    fun `a wrong password at launch still goes to login`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        val session = SessionController(store(base()), ConnectionProbe(client, json))
        session.autoLogin()
        assertEquals(SessionState.LoggedOut(REAUTH_MESSAGE), session.state.value)
    }

    @Test
    fun `retrying once the server is back signs in`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(MockResponse().setResponseCode(200).setBody(lineupBody))
        val session = SessionController(store(base()), ConnectionProbe(client, json))
        session.autoLogin()
        assertTrue(session.state.value is SessionState.Offline)
        session.retryConnection()
        assertTrue(session.state.value is SessionState.LoggedIn)
    }

    @Test
    fun `edit connection opens login with the saved password kept`() = runBlocking {
        val session = SessionController(store(deadBase), ConnectionProbe(client, json))
        session.autoLogin()
        session.editConnection()
        assertEquals(SessionState.LoggedOut(null, keepPassword = true), session.state.value)
    }

    @Test
    fun `switching account while the server is down stays on the current account`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody(lineupBody))
        val store = store(base())
        val session = SessionController(store, ConnectionProbe(client, json))
        session.autoLogin()
        val signedIn = session.state.value
        assertTrue(signedIn is SessionState.LoggedIn)

        server.enqueue(MockResponse().setResponseCode(502))
        val outcome = session.switchTo("sam")
        assertTrue(outcome is ConnectOutcome.Failed)
        assertEquals(signedIn, session.state.value)
        assertEquals("katie", store.state.value.activeUsername)
    }

    @Test
    fun `offline retries back off from 5 s to every 30 s`() {
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 30_000L, 30_000L), (0..4).map(::offlineRetryDelayMs))
    }
}
