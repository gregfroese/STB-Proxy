package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.model.TunerStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class TunerAvailabilityTest {

    private var now = 1_000_000L
    private var account: String? = "viewer"
    private var calls = 0
    private var next: () -> TunerStatus? = { TunerStatus(total = 4, used = 1, free = 3) }

    private val tuners = TunerAvailability(
        fetch = {
            calls++
            next()
        },
        account = { account },
        clock = { now },
    )

    @Test
    fun `a read is shared while it is young`() = runBlocking {
        tuners.refresh(maxAgeMs = TUNER_REUSE_MS)
        now += 1_000
        tuners.refresh(maxAgeMs = TUNER_REUSE_MS)
        assertEquals(1, calls)
        now += TUNER_REUSE_MS
        tuners.refresh(maxAgeMs = TUNER_REUSE_MS)
        assertEquals(2, calls)
        assertEquals(3, tuners.status.value?.free)
    }

    @Test
    fun `another login starts from nothing`() = runBlocking {
        tuners.refresh()
        next = { throw IOException("down") }
        account = "other"
        tuners.refresh(maxAgeMs = TUNER_POLL_MS)
        // Read again at once (not reused), and the first login's status is gone.
        assertEquals(2, calls)
        assertNull(tuners.status.value)
    }

    @Test
    fun `a failed read keeps the last status until it is stale`() = runBlocking {
        tuners.refresh()
        next = { throw IOException("down") }
        now += TUNER_POLL_MS
        tuners.refresh()
        assertEquals(4, tuners.status.value?.total)
        now += TUNER_STALE_MS
        tuners.refresh()
        assertNull(tuners.status.value)
    }

    @Test
    fun `an older server leaves no status`() = runBlocking {
        next = { null }
        tuners.refresh()
        assertNull(tuners.status.value)
    }

    @Test
    fun `due and stale rules`() {
        assertTrue(tunerReadDue(null, 0, 10_000))
        assertFalse(tunerReadDue(1_000, 5_000, 10_000))
        assertTrue(tunerReadDue(1_000, 11_000, 10_000))
        assertTrue(tunerStatusStale(null, 0))
        assertFalse(tunerStatusStale(0, TUNER_STALE_MS - 1))
        assertTrue(tunerStatusStale(0, TUNER_STALE_MS))
    }
}
