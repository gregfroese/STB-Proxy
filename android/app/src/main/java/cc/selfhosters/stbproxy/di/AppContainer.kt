package cc.selfhosters.stbproxy.di

import android.content.Context
import android.util.Xml
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import cc.selfhosters.stbproxy.BuildConfig
import cc.selfhosters.stbproxy.data.AccountStore
import cc.selfhosters.stbproxy.data.AccountStorage
import cc.selfhosters.stbproxy.data.AndroidAccountStorage
import cc.selfhosters.stbproxy.data.DownloadsAvailability
import cc.selfhosters.stbproxy.data.TunerAvailability
import cc.selfhosters.stbproxy.data.OnDemandAvailability
import cc.selfhosters.stbproxy.data.OnDemandChanges
import cc.selfhosters.stbproxy.data.RecentChannels
import cc.selfhosters.stbproxy.data.RecentSearches
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.ViewerPreferences
import cc.selfhosters.stbproxy.data.ZapScopeStore
import cc.selfhosters.stbproxy.data.epg.EpgRepository
import cc.selfhosters.stbproxy.data.epg.XmltvParser
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.BasicAuthInterceptor
import cc.selfhosters.stbproxy.data.network.ConnectionProbe
import cc.selfhosters.stbproxy.data.network.sameOriginAs
import cc.selfhosters.stbproxy.data.update.AndroidApkInstaller
import cc.selfhosters.stbproxy.data.update.ApkInstaller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Hand-written dependency container (manual DI, no Hilt).
 *
 * The single instance lives on [cc.selfhosters.stbproxy.StbProxyApplication] and is
 * exposed to Compose through [LocalAppContainer]. The [accountStore] is a
 * constructor parameter so tests can inject a fake-backed one.
 */
class AppContainer(
    context: Context,
    storage: AccountStorage = AndroidAccountStorage(context.applicationContext),
    val accountStore: AccountStore = AccountStore(storage),
) {

    /** Per-device viewer preferences (the picker's grouping taxonomy). */
    val viewerPreferences: ViewerPreferences = ViewerPreferences(storage)

    /** Each Account's recently watched channels on this device. */
    val recentChannels: RecentChannels = RecentChannels(storage)
    val recentSearches: RecentSearches = RecentSearches(storage)

    /** Holds list zap scopes the player route carries by token (ticket 07). */
    val zapScopeStore: ZapScopeStore = ZapScopeStore()

    private val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    /** Client for the app's reads; carries the active account's Basic on every call. */
    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .addInterceptor(BasicAuthInterceptor { accountStore.activeCredentials() })
        .build()

    /** Dedicated ~10s probe client with its own credentials attached per request. */
    private val probeClient: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    val connectionProbe: ConnectionProbe = ConnectionProbe(client = probeClient, json = json)

    val sessionController: SessionController = SessionController(accountStore, connectionProbe)

    /** Whether this login gets On Demand: the lineup's flag, dropped on any `on_demand_off`. */
    val onDemandAvailability: OnDemandAvailability = OnDemandAvailability()

    /** A title's viewer state changed (left the player, Mark watched): screens refetch it. */
    val onDemandChanges: OnDemandChanges = OnDemandChanges()

    /**
     * For fire-and-forget calls that must outlive the screen making them: ending an
     * On Demand session and its last progress report as the player closes.
     */
    val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Whether this login may download On Demand titles, or has any: gates the Downloads entry. */
    val downloadsAvailability: DownloadsAvailability = DownloadsAvailability()

    val apiClient: ApiClient = ApiClient(
        client = okHttpClient,
        json = json,
        baseUrlProvider = { accountStore.state.value.baseUrl },
        onDemandAvailability = onDemandAvailability,
        downloadsAvailability = downloadsAvailability,
    )

    /** Free Tuners and this viewer's own channels, polled while Home, Live TV or Multiview shows. */
    val tunerAvailability: TunerAvailability = TunerAvailability(
        fetch = apiClient::fetchTuners,
        account = { accountStore.state.value.let { "${it.baseUrl}|${it.activeUsername}" } },
    )

    /**
     * The image loader's client (see StbProxyApplication): On Demand posters are served
     * by STB-Proxy and need the login, but channel logos come straight from portals, so
     * Basic is attached only to requests for the proxy itself.
     */
    val imageHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor(
            BasicAuthInterceptor(
                credentialsProvider = { accountStore.activeCredentials() },
                appliesTo = sameOriginAs { accountStore.state.value.baseUrl },
            ),
        )
        .build()

    /**
     * Where Settings' Update downloads the server's Companion APK; shared with the
     * system installer through the `.updates` FileProvider (`res/xml/update_paths.xml`).
     */
    val updatesDir: File = File(context.cacheDir, "updates")

    /** Hands a downloaded APK to the system installer. */
    val apkInstaller: ApkInstaller = AndroidApkInstaller(context)

    /** Best-effort now/next source for the picker teaser and the player (spec 2.8). */
    val epgRepository: EpgRepository = EpgRepository(
        client = okHttpClient,
        baseUrlProvider = { accountStore.state.value.baseUrl },
        parser = XmltvParser { Xml.newPullParser() },
    )

    /**
     * ExoPlayer's data source (spec 2.9): the shared OkHttp client so the account
     * Basic rides along, with cross-protocol redirects left disabled (spec 2.6).
     * Streaming reads get a longer timeout than the API reads.
     */
    val playerDataSourceFactory: DataSource.Factory = OkHttpDataSource.Factory(
        okHttpClient.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build(),
    ).setUserAgent("STBProxy/${BuildConfig.VERSION_NAME}")
}
