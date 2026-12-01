package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.model.TunerStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How often the Tuner count is read while a screen that shows it is on screen. */
const val TUNER_POLL_MS = 20_000L

/**
 * A second read this long after a screen opens: a stream this device just left (the
 * player closed) stays open a few seconds for a quick return, and would otherwise be
 * marked "Playing on another screen" until the next poll.
 */
const val TUNER_SETTLE_MS = 7_000L

/** A read younger than this is reused when a screen opens (moving between screens). */
const val TUNER_REUSE_MS = 3_000L

/** A failed read keeps what was shown until it is this old; then nothing is shown. */
const val TUNER_STALE_MS = 60_000L

/**
 * The app's one view of `GET /api/tuners`, shared by Home, Live TV and Multiview: each
 * runs [keepFresh] while it is on screen (resumed), so the count is read on opening (and
 * on coming back to the app) and every [TUNER_POLL_MS] after. [status] is null until the
 * first read, on a server without the endpoint, and once a read is [TUNER_STALE_MS] stale.
 * It belongs to the signed-in [account]: switching clears it.
 */
class TunerAvailability(
    private val fetch: suspend () -> TunerStatus?,
    private val account: () -> String?,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    private val _status = MutableStateFlow<TunerStatus?>(null)
    val status: StateFlow<TunerStatus?> = _status.asStateFlow()

    private val mutex = Mutex()
    private var fetchedAt: Long? = null
    private var lastSuccess: Long? = null
    private var statusAccount: String? = null

    /** Reads now and then every [TUNER_POLL_MS] until cancelled (the screen goes away). */
    suspend fun keepFresh() {
        refresh(maxAgeMs = TUNER_REUSE_MS)
        delay(TUNER_SETTLE_MS)
        refresh(maxAgeMs = TUNER_SETTLE_MS / 2)
        while (true) {
            delay(TUNER_POLL_MS)
            refresh(maxAgeMs = TUNER_POLL_MS / 2)
        }
    }

    /**
     * Reads the count unless the last read is younger than [maxAgeMs] (two screens
     * polling at once share it). A failure keeps the last status until it goes stale.
     */
    suspend fun refresh(maxAgeMs: Long = 0) = mutex.withLock {
        val who = account()
        if (who != statusAccount) {
            _status.value = null
            fetchedAt = null
            lastSuccess = null
            statusAccount = who
        }
        val now = clock()
        if (!tunerReadDue(fetchedAt, now, maxAgeMs)) return@withLock
        fetchedAt = now
        try {
            _status.value = fetch()
            lastSuccess = now
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (tunerStatusStale(lastSuccess, now)) _status.value = null
        }
    }
}

/** A read is due when there has been none, or the last is at least [maxAgeMs] old. */
fun tunerReadDue(fetchedAt: Long?, now: Long, maxAgeMs: Long): Boolean =
    fetchedAt == null || now - fetchedAt >= maxAgeMs

/** The last good read is too old to show after a failed one. */
fun tunerStatusStale(lastSuccess: Long?, now: Long): Boolean =
    lastSuccess == null || now - lastSuccess >= TUNER_STALE_MS
