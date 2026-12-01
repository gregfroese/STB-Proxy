package cc.selfhosters.stbproxy.ui.common

import androidx.media3.common.Player
import cc.selfhosters.stbproxy.data.AspectMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PipLogicTest {

    // ---- the window's shape ----

    @Test
    fun `an HD stream gives 16 by 9`() {
        assertEquals(PipAspect(16, 9), pipAspectRatio(1920, 1080, 1f, AspectMode.AUTO))
    }

    @Test
    fun `anamorphic SD uses its pixel shape`() {
        // 720x576 with 64:45 pixels is a 16:9 picture.
        assertEquals(PipAspect(16, 9), pipAspectRatio(720, 576, 64f / 45f, AspectMode.AUTO))
        assertEquals(PipAspect(5, 4), pipAspectRatio(720, 576, 1f, AspectMode.AUTO))
    }

    @Test
    fun `an unknown size gives 16 by 9`() {
        assertEquals(PipAspect(16, 9), pipAspectRatio(0, 0, 1f, AspectMode.AUTO))
        assertEquals(PipAspect(16, 9), pipAspectRatio(1920, 0, 1f, AspectMode.ZOOM))
    }

    @Test
    fun `a broken pixel ratio counts as square`() {
        assertEquals(PipAspect(16, 9), pipAspectRatio(1280, 720, 0f, AspectMode.AUTO))
        assertEquals(PipAspect(16, 9), pipAspectRatio(1280, 720, Float.NaN, AspectMode.AUTO))
    }

    @Test
    fun `a forced aspect wins over the stream's`() {
        assertEquals(PipAspect(16, 9), pipAspectRatio(720, 576, 1f, AspectMode.WIDE))
        assertEquals(PipAspect(4, 3), pipAspectRatio(1920, 1080, 1f, AspectMode.STANDARD))
    }

    @Test
    fun `zoom keeps the stream's own shape`() {
        assertEquals(PipAspect(16, 9), pipAspectRatio(1920, 1080, 1f, AspectMode.ZOOM))
    }

    @Test
    fun `shapes beyond Android's limits are clamped`() {
        assertEquals(PIP_WIDEST, pipAspectRatio(3840, 1080, 1f, AspectMode.AUTO))
        assertEquals(PIP_TALLEST, pipAspectRatio(1080, 3840, 1f, AspectMode.AUTO))
        assertEquals(PIP_WIDEST, pipAspectRatio(239, 100, 1f, AspectMode.AUTO))
    }

    @Test
    fun `a shape just inside a limit never rounds past it`() {
        // Just taller than Android's tallest (100/239 = 0.418410) once the pixel shape is applied.
        val tall = pipAspectRatio(4184, 10000, 1.00002f, AspectMode.AUTO)
        assertTrue("$tall", tall.numerator.toLong() * 239 >= 100L * tall.denominator)
        // Just inside the widest (2.39).
        val wide = pipAspectRatio(23899, 10000, 1f, AspectMode.AUTO)
        assertEquals(PipAspect(23899, 10000), wide)
        assertEquals(PIP_WIDEST, pipAspectRatio(23900, 10000, 1.00001f, AspectMode.AUTO))
    }

    @Test
    fun `every shape stays within Android's limits`() {
        for (width in listOf(1, 100, 333, 640, 720, 1000, 1920, 5000)) {
            for (height in listOf(1, 100, 333, 480, 576, 1080, 2160, 5000)) {
                val shape = pipAspectRatio(width, height, 1f, AspectMode.AUTO)
                val ratio = shape.numerator.toDouble() / shape.denominator
                assertTrue("$width x $height -> $shape", ratio <= 2.39 + 1e-9 && ratio >= 100.0 / 239 - 1e-9)
            }
        }
    }

    // ---- when leaving the app enters PiP ----

    @Test
    fun `leaving while the stream plays enters PiP`() {
        assertTrue(shouldAutoEnterPip(supported = true, allowed = true, playWhenReady = true, playbackState = Player.STATE_READY))
        assertTrue(shouldAutoEnterPip(supported = true, allowed = true, playWhenReady = true, playbackState = Player.STATE_BUFFERING))
    }

    @Test
    fun `paused, ended or stopped players stop as before`() {
        assertFalse(shouldAutoEnterPip(supported = true, allowed = true, playWhenReady = false, playbackState = Player.STATE_READY))
        assertFalse(shouldAutoEnterPip(supported = true, allowed = true, playWhenReady = true, playbackState = Player.STATE_ENDED))
        assertFalse(shouldAutoEnterPip(supported = true, allowed = true, playWhenReady = true, playbackState = Player.STATE_IDLE))
    }

    @Test
    fun `no PiP on a device without it, or with a message up`() {
        assertFalse(shouldAutoEnterPip(supported = false, allowed = true, playWhenReady = true, playbackState = Player.STATE_READY))
        assertFalse(shouldAutoEnterPip(supported = true, allowed = false, playWhenReady = true, playbackState = Player.STATE_READY))
    }

    // ---- the activity's one setting ----

    private class Recorder {
        val applied = mutableListOf<PipRequest?>()
        val entered = mutableListOf<PipRequest>()
        fun coordinator(supported: Boolean = true) = PipCoordinator(supported, { applied += it }, { entered += it })
    }

    private fun request(autoEnter: Boolean = true) = PipRequest(autoEnter, PipAspect(16, 9), PipRect(0, 0, 1080, 608))

    @Test
    fun `a player's request is applied once until it changes`() {
        val recorder = Recorder()
        val pip = recorder.coordinator()
        val owner = Any()
        pip.update(owner, request())
        pip.update(owner, request())
        pip.update(owner, request(autoEnter = false))
        assertEquals(listOf(request(), request(autoEnter = false)), recorder.applied)
    }

    @Test
    fun `leaving the player takes its request back`() {
        val recorder = Recorder()
        val pip = recorder.coordinator()
        val owner = Any()
        pip.update(owner, request())
        pip.release(owner)
        assertEquals(listOf(request(), null), recorder.applied)
        assertNull(pip.current)
        assertFalse(pip.onUserLeaveHint())
        assertFalse(pip.enterNow())
    }

    @Test
    fun `an old player leaving after a new one arrived keeps the new one's request`() {
        val recorder = Recorder()
        val pip = recorder.coordinator()
        val old = Any()
        val new = Any()
        pip.update(old, request(autoEnter = false))
        pip.update(new, request())
        pip.release(old)
        assertEquals(request(), pip.current)
        assertEquals(request(), recorder.applied.last())
    }

    @Test
    fun `the leave hint enters PiP only when the player asks for it`() {
        val recorder = Recorder()
        val pip = recorder.coordinator()
        val owner = Any()
        pip.update(owner, request(autoEnter = false))
        assertFalse(pip.onUserLeaveHint())
        pip.update(owner, request())
        assertTrue(pip.onUserLeaveHint())
        assertEquals(listOf(request()), recorder.entered)
    }

    @Test
    fun `the PiP button enters even while paused`() {
        val recorder = Recorder()
        val pip = recorder.coordinator()
        pip.update(Any(), request(autoEnter = false))
        assertTrue(pip.enterNow())
        assertEquals(listOf(request(autoEnter = false)), recorder.entered)
    }

    @Test
    fun `a device without PiP never touches the activity`() {
        val recorder = Recorder()
        val pip = recorder.coordinator(supported = false)
        val owner = Any()
        pip.update(owner, request())
        pip.release(owner)
        assertFalse(pip.onUserLeaveHint())
        assertTrue(recorder.applied.isEmpty())
        assertTrue(recorder.entered.isEmpty())
    }

    @Test
    fun `an empty rectangle is empty`() {
        assertTrue(PipRect(10, 10, 10, 50).isEmpty)
        assertFalse(PipRect(0, 0, 1, 1).isEmpty)
    }
}
