package cc.selfhosters.stbproxy.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackPreferenceTest {

    @Test
    fun `nothing is remembered on a new device`() {
        val prefs = ViewerPreferences(FakeAccountStorage())
        assertNull(prefs.audioPreference.value)
        assertNull(prefs.subtitlePreference.value)
    }

    @Test
    fun `the audio and subtitle choices persist on the device`() {
        val storage = FakeAccountStorage()
        val prefs = ViewerPreferences(storage)
        prefs.setAudioPreference(TrackPreference("fr", "VF"))
        prefs.setSubtitlePreference(SubtitlePreference.Off)

        val reopened = ViewerPreferences(storage)
        assertEquals(TrackPreference("fr", "VF"), reopened.audioPreference.value)
        assertEquals(SubtitlePreference.Off, reopened.subtitlePreference.value)
    }

    @Test
    fun `Default audio forgets the language`() {
        val storage = FakeAccountStorage()
        val prefs = ViewerPreferences(storage)
        prefs.setAudioPreference(TrackPreference("de"))
        prefs.setAudioPreference(null)
        assertNull(prefs.audioPreference.value)
        assertNull(ViewerPreferences(storage).audioPreference.value)
    }

    @Test
    fun `a subtitle language replaces Off`() {
        val storage = FakeAccountStorage()
        val prefs = ViewerPreferences(storage)
        prefs.setSubtitlePreference(SubtitlePreference.Off)
        prefs.setSubtitlePreference(SubtitlePreference.On(TrackPreference("en")))
        assertEquals(SubtitlePreference.On(TrackPreference("en")), ViewerPreferences(storage).subtitlePreference.value)
    }
}
