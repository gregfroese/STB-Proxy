package cc.selfhosters.stbproxy.ui.player

import cc.selfhosters.stbproxy.data.SubtitlePreference
import cc.selfhosters.stbproxy.data.TrackPreference
import cc.selfhosters.stbproxy.data.decodeSubtitlePreference
import cc.selfhosters.stbproxy.data.decodeTrackPreference
import cc.selfhosters.stbproxy.data.encodeSubtitlePreference
import cc.selfhosters.stbproxy.data.encodeTrackPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TrackLogicTest {

    private val en = Locale.ENGLISH

    private fun audio(i: Int, language: String?, label: String? = null, channels: Int? = 2, selected: Boolean = false, mime: String? = "audio/mp4a-latm", supported: Boolean = true) =
        TrackInfo(TrackKind.AUDIO, groupIndex = i, trackIndex = 0, language = language, label = label, channels = channels, mimeType = mime, selected = selected, supported = supported)

    private fun text(i: Int, language: String?, label: String? = null, selected: Boolean = false, mime: String? = "text/vtt", forced: Boolean = false) =
        TrackInfo(TrackKind.TEXT, groupIndex = i, trackIndex = 0, language = language, label = label, mimeType = mime, selected = selected, forced = forced)

    private fun video(t: Int, height: Int, bitrate: Int?, selected: Boolean = true, supported: Boolean = true) =
        TrackInfo(TrackKind.VIDEO, groupIndex = 0, trackIndex = t, height = height, bitrate = bitrate, selected = selected, supported = supported)

    // ---- which menus show ----

    @Test
    fun `a stream with one audio track, no subtitles and one quality offers no menu`() {
        val state = TrackState(listOf(video(0, 720, null), audio(1, "en", selected = true)))
        assertTrue(trackMenus(state, en).isEmpty())
        assertNull(tracksButtonLabel(trackMenus(state, en)))
    }

    @Test
    fun `tracks the device can't play don't count towards a choice`() {
        val state = TrackState(listOf(audio(0, "en", selected = true), audio(1, "fr", mime = "audio/ac3", supported = false)))
        assertTrue(trackMenus(state, en).isEmpty())
    }

    @Test
    fun `two audio languages give an Audio menu with Default first`() {
        val state = TrackState(listOf(audio(0, "eng", selected = true), audio(1, "fre", channels = 6, mime = "audio/ac3")))
        val menus = trackMenus(state, en)
        assertEquals(listOf(TrackKind.AUDIO), menus.map { it.kind })
        val entries = menus[0].entries
        assertEquals(listOf("Default", "English", "French"), entries.map { it.label })
        // Nothing chosen on this device: Default is ticked and names what plays.
        assertEquals(listOf(true, false, false), entries.map { it.selected })
        assertEquals("English", entries[0].detail)
        assertEquals("Stereo", entries[1].detail)
        assertEquals("5.1 · Dolby Digital", entries[2].detail)
        assertEquals("Audio", tracksButtonLabel(menus))
    }

    @Test
    fun `a chosen audio track is ticked instead of Default`() {
        val state = TrackState(
            listOf(audio(0, "en"), audio(1, "de", selected = true)),
            audioOverridden = true,
        )
        val entries = trackMenus(state, en)[0].entries
        assertEquals(listOf(false, false, true), entries.map { it.selected })
        assertNull(entries[0].detail)
    }

    @Test
    fun `a remembered language counts as a choice even when the selector picked it`() {
        val state = TrackState(listOf(audio(0, "en"), audio(1, "de", selected = true)), audioPreferred = true)
        assertEquals(listOf(false, false, true), trackMenus(state, en)[0].entries.map { it.selected })
    }

    @Test
    fun `same-language tracks are told apart by label, then by number`() {
        val state = TrackState(
            listOf(
                audio(0, "en", label = "English", selected = true),
                audio(1, "en", label = "Commentary"),
                audio(2, "en", label = "English"),
            ),
        )
        val entries = trackMenus(state, en)[0].entries.drop(1)
        assertEquals(listOf("English", "English", "English (2)"), entries.map { it.label })
        assertEquals(listOf("Stereo", "Commentary · Stereo", "Stereo"), entries.map { it.detail })
    }

    @Test
    fun `made-up labels like stream_5 aren't shown`() {
        val state = TrackState(listOf(audio(0, "en", label = "stream_5", selected = true), audio(1, "de", label = "stream_4"), audio(2, null, label = "Track 3")))
        val entries = trackMenus(state, en)[0].entries.drop(1)
        assertEquals(listOf("English", "German", "Track 3"), entries.map { it.label })
        assertEquals(listOf("Stereo", "Stereo", "Stereo"), entries.map { it.detail })
    }

    @Test
    fun `a track with no language uses its label, else a number`() {
        val state = TrackState(listOf(audio(0, null, label = "Main", selected = true), audio(1, "und")))
        assertEquals(listOf("Default", "Main", "Track 2"), trackMenus(state, en)[0].entries.map { it.label })
    }

    @Test
    fun `one subtitle track is a choice (Off or on)`() {
        val state = TrackState(listOf(audio(0, "en", selected = true), text(1, "en")))
        val menus = trackMenus(state, en)
        assertEquals(listOf(TrackKind.TEXT), menus.map { it.kind })
        assertEquals(listOf("Off", "English"), menus[0].entries.map { it.label })
        assertEquals(listOf(true, false), menus[0].entries.map { it.selected })
        assertEquals("Subtitles", tracksButtonLabel(menus))
    }

    @Test
    fun `subtitles on tick their track, and switched off tick Off`() {
        val on = TrackState(listOf(text(0, "en"), text(1, "es", selected = true)))
        assertEquals(listOf(false, false, true), trackMenus(on, en)[0].entries.map { it.selected })
        val off = on.copy(textDisabled = true)
        assertEquals(listOf(true, false, false), trackMenus(off, en)[0].entries.map { it.selected })
    }

    @Test
    fun `closed captions and forced subtitles say so`() {
        val state = TrackState(listOf(text(0, null, mime = "application/cea-608"), text(1, "fr", forced = true)))
        val entries = trackMenus(state, en)[0].entries
        assertEquals(listOf("Off", "Closed captions", "French"), entries.map { it.label })
        assertEquals("Forced", entries[2].detail)
    }

    @Test
    fun `live hides closed captions that haven't shown a caption yet`() {
        val cc = text(1, null, mime = "application/cea-608")
        val live = TrackState(listOf(audio(0, "en", selected = true), cc), hideUnprovenCaptions = true)
        // Only an unproven captions track: no Subtitles menu, so no menu at all.
        assertTrue(trackMenus(live, en).isEmpty())
        // Once it has produced a cue, it's a real choice.
        assertEquals(listOf("Off", "Closed captions"), trackMenus(live.copy(captionsSeen = true), en).single().entries.map { it.label })
        // Real subtitle tracks still show, without the unproven captions.
        val withSubs = live.copy(tracks = live.tracks + text(2, "fr"))
        assertEquals(listOf("Off", "French"), trackMenus(withSubs, en).single().entries.map { it.label })
        // On Demand doesn't hide them.
        assertEquals(listOf("Off", "Closed captions"), trackMenus(live.copy(hideUnprovenCaptions = false), en).single().entries.map { it.label })
    }

    @Test
    fun `quality lists each height, highest first, after Auto`() {
        val state = TrackState(
            listOf(video(0, 480, 900_000), video(1, 1080, 5_000_000), video(2, 720, 3_200_000), video(3, 720, 3_200_000)),
            playingHeight = 720,
        )
        val menu = trackMenus(state, en).single()
        assertEquals(TrackKind.VIDEO, menu.kind)
        assertEquals(listOf("Auto", "1080p", "720p", "480p"), menu.entries.map { it.label })
        assertEquals(listOf("720p", "5.0 Mbps", "3.2 Mbps", "900 kbps"), menu.entries.map { it.detail })
        assertEquals(listOf(true, false, false, false), menu.entries.map { it.selected })
    }

    @Test
    fun `a fixed quality ticks that height, not Auto`() {
        val state = TrackState(
            listOf(video(0, 1080, 5_000_000, selected = false), video(1, 720, 3_000_000, selected = true)),
            videoOverridden = true,
            playingHeight = 720,
        )
        val entries = trackMenus(state, en).single().entries
        assertEquals(listOf(false, false, true), entries.map { it.selected })
        assertNull(entries[0].detail)
    }

    @Test
    fun `the button names the menus there are`() {
        val all = TrackState(
            listOf(audio(0, "en", selected = true), audio(1, "fr"), text(2, "en"), video(0, 1080, 5_000_000), video(1, 720, 3_000_000)),
        )
        assertEquals(listOf(TrackKind.AUDIO, TrackKind.TEXT, TrackKind.VIDEO), trackMenus(all, en).map { it.kind })
        assertEquals("Audio & subtitles", tracksButtonLabel(trackMenus(all, en)))
        val two = all.copy(tracks = all.tracks.filter { it.kind != TrackKind.TEXT })
        assertEquals("Audio & quality", tracksButtonLabel(trackMenus(two, en)))
    }

    // ---- languages ----

    @Test
    fun `language codes reduce to one form`() {
        assertEquals("en", normalizeLanguage("eng"))
        assertEquals("en", normalizeLanguage("en-US"))
        assertEquals("en", normalizeLanguage("EN"))
        assertEquals("de", normalizeLanguage("ger"))
        assertEquals("de", normalizeLanguage("deu"))
        assertEquals("fr", normalizeLanguage("fre"))
        assertEquals("zh", normalizeLanguage("chi"))
        assertNull(normalizeLanguage("und"))
        assertNull(normalizeLanguage("qaa"))
        assertNull(normalizeLanguage(""))
        assertNull(normalizeLanguage(null))
    }

    @Test
    fun `language names are in the display language`() {
        assertEquals("German", languageName("ger", en))
        assertEquals("Allemand", languageName("de", Locale.FRENCH))
        assertNull(languageName("und", en))
    }

    // ---- the device's preference ----

    @Test
    fun `picking a track remembers its language, or its label without one`() {
        assertEquals(TrackPreference("fr", "VF"), preferenceFor(audio(0, "fre", label = "VF")))
        assertEquals(TrackPreference(null, "Main"), preferenceFor(audio(0, null, label = "Main")))
        assertNull(preferenceFor(audio(0, "und")))
    }

    @Test
    fun `the remembered language is switched to when the stream picked another`() {
        val tracks = listOf(audio(0, "eng", selected = true), audio(1, "deu"))
        assertEquals(1, preferredTrack(tracks, TrackKind.AUDIO, TrackPreference("de"))?.groupIndex)
    }

    @Test
    fun `nothing changes when a matching track already plays, none matches, or nothing is remembered`() {
        val tracks = listOf(audio(0, "en", selected = true), audio(1, "en", label = "Commentary"), audio(2, "fr"))
        assertNull(preferredTrack(tracks, TrackKind.AUDIO, TrackPreference("en", "Commentary")))
        assertNull(preferredTrack(tracks, TrackKind.AUDIO, TrackPreference("es")))
        assertNull(preferredTrack(tracks, TrackKind.AUDIO, null))
    }

    @Test
    fun `among matches the same label wins, and forced subtitles come last`() {
        val tracks = listOf(audio(0, "fr", selected = true), audio(1, "en"), audio(2, "en", label = "Commentary"))
        assertEquals(2, preferredTrack(tracks, TrackKind.AUDIO, TrackPreference("en", "Commentary"))?.groupIndex)
        val subs = listOf(text(0, "en", forced = true), text(1, "en"))
        assertEquals(1, preferredTrack(subs, TrackKind.TEXT, TrackPreference("en"))?.groupIndex)
    }

    @Test
    fun `a label-only preference matches by label`() {
        val tracks = listOf(audio(0, null, label = "Original", selected = true), audio(1, null, label = "Dubbed"))
        assertEquals(1, preferredTrack(tracks, TrackKind.AUDIO, TrackPreference(null, "dubbed"))?.groupIndex)
    }

    @Test
    fun `preferences survive storage`() {
        val audio = TrackPreference("en", "Commentary")
        assertEquals(audio, decodeTrackPreference(encodeTrackPreference(audio)))
        assertEquals(TrackPreference(null, "Main"), decodeTrackPreference(encodeTrackPreference(TrackPreference(null, "Main"))))
        assertNull(encodeTrackPreference(TrackPreference(null, null)))
        assertNull(decodeTrackPreference(null))

        assertEquals(SubtitlePreference.Off, decodeSubtitlePreference(encodeSubtitlePreference(SubtitlePreference.Off)))
        val on = SubtitlePreference.On(TrackPreference("es"))
        assertEquals(on, decodeSubtitlePreference(encodeSubtitlePreference(on)))
        assertNull(decodeSubtitlePreference(encodeSubtitlePreference(null)))
    }

    // ---- remote keys ----

    @Test
    fun `the remote's audio and captions keys open their section, or say there's nothing`() {
        assertEquals(TrackKind.AUDIO, trackKindForKeyCode(KEYCODE_MEDIA_AUDIO_TRACK))
        assertEquals(TrackKind.TEXT, trackKindForKeyCode(KEYCODE_CAPTIONS))
        assertNull(trackKindForKeyCode(19))

        val menus = trackMenus(TrackState(listOf(audio(0, "en", selected = true), audio(1, "fr"))), en)
        assertNull(noTrackChoiceText(menus, TrackKind.AUDIO))
        assertNull(noTrackChoiceText(menus, null))
        assertEquals("This stream has no subtitles", noTrackChoiceText(menus, TrackKind.TEXT))
        assertEquals("This stream has one audio track", noTrackChoiceText(emptyList(), TrackKind.AUDIO))
        assertEquals("Nothing to choose on this stream", noTrackChoiceText(emptyList(), null))
    }
}
