package cc.selfhosters.stbproxy.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.text.CueGroup
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import cc.selfhosters.stbproxy.data.SubtitlePreference
import cc.selfhosters.stbproxy.data.ViewerPreferences

/**
 * The Audio / Subtitles / Quality menus of one player (live and On Demand): Media3's
 * track groups read into [TrackLogic]'s terms, the [menus] worth showing, and [choose]
 * applying a menu entry. The device's last audio and subtitle choice is preferred on
 * every stream that has a matching track (a zap, the next Episode, a quiet restart).
 */
class PlayerTracks internal constructor(
    private val player: Player,
    private val preferences: ViewerPreferences,
    /** See [TrackState.hideUnprovenCaptions] (the live player). */
    private val hideUnprovenCaptions: Boolean = false,
) {
    /** A closed-caption track has shown a caption since this stream started. */
    private var captionsSeen = false

    /** The menus with a real choice in them, Audio / Subtitles / Quality order; empty for none. */
    var menus: List<TrackMenu> by mutableStateOf(emptyList())
        private set

    private val listener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            honourPreferences()
            refresh()
        }

        override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) = refresh()

        override fun onVideoSizeChanged(videoSize: VideoSize) = refresh()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // A new stream (a zap, a restart) has to show its captions again.
            if (captionsSeen) {
                captionsSeen = false
                refresh()
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            if (captionsSeen || cueGroup.cues.isEmpty()) return
            val captionsOn = trackInfos(player.currentTracks.groups)
                .any { it.kind == TrackKind.TEXT && it.selected && isClosedCaptions(it.mimeType) }
            if (captionsOn) {
                captionsSeen = true
                refresh()
            }
        }
    }

    internal fun attach() {
        // Prefer the remembered languages from the first selection on, so a matching
        // track is picked straight away rather than switched to after the stream starts.
        val builder = player.trackSelectionParameters.buildUpon()
        preferences.audioPreference.value?.language?.let { builder.setPreferredAudioLanguage(it) }
        when (val subtitles = preferences.subtitlePreference.value) {
            SubtitlePreference.Off -> builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            is SubtitlePreference.On -> subtitles.preference.language?.let { builder.setPreferredTextLanguage(it) }
            null -> Unit
        }
        player.trackSelectionParameters = builder.build()
        player.addListener(listener)
        refresh()
    }

    internal fun detach() = player.removeListener(listener)

    /** Applies a menu entry and remembers an audio / subtitle choice for next time. */
    fun choose(choice: TrackChoice) {
        apply(choice)
        when (choice) {
            TrackChoice.DefaultAudio -> preferences.setAudioPreference(null)
            is TrackChoice.Audio -> preferences.setAudioPreference(preferenceFor(choice.track))
            TrackChoice.SubtitlesOff -> preferences.setSubtitlePreference(SubtitlePreference.Off)
            is TrackChoice.Subtitles ->
                preferences.setSubtitlePreference(preferenceFor(choice.track)?.let { SubtitlePreference.On(it) })
            TrackChoice.AutoQuality, is TrackChoice.Quality -> Unit
        }
        refresh()
    }

    private fun refresh() {
        menus = trackMenus(currentState())
    }

    /** Switches to the remembered languages' tracks where the stream picked others. */
    private fun honourPreferences() {
        val tracks = currentState().tracks
        if (tracks.isEmpty()) return
        preferredTrack(tracks, TrackKind.AUDIO, preferences.audioPreference.value)
            ?.let { apply(TrackChoice.Audio(it)) }
        val subtitles = preferences.subtitlePreference.value
        if (subtitles is SubtitlePreference.On) {
            preferredTrack(tracks, TrackKind.TEXT, subtitles.preference)?.let { apply(TrackChoice.Subtitles(it)) }
        }
    }

    private fun currentState(): TrackState {
        val groups = player.currentTracks.groups
        val parameters = player.trackSelectionParameters
        fun overridden(type: Int) = groups.any { it.type == type && parameters.overrides.containsKey(it.mediaTrackGroup) }
        return TrackState(
            tracks = trackInfos(groups),
            audioOverridden = overridden(C.TRACK_TYPE_AUDIO),
            audioPreferred = preferences.audioPreference.value != null,
            textDisabled = C.TRACK_TYPE_TEXT in parameters.disabledTrackTypes,
            videoOverridden = overridden(C.TRACK_TYPE_VIDEO),
            playingHeight = player.videoSize.height.takeIf { it > 0 },
            hideUnprovenCaptions = hideUnprovenCaptions,
            captionsSeen = captionsSeen,
        )
    }

    private fun apply(choice: TrackChoice) {
        val groups = player.currentTracks.groups
        val builder = player.trackSelectionParameters.buildUpon()
        fun override(track: TrackInfo): Boolean {
            val group = groups.getOrNull(track.groupIndex) ?: return false
            if (track.trackIndex >= group.length) return false
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, track.trackIndex))
            return true
        }
        when (choice) {
            TrackChoice.DefaultAudio -> builder
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setPreferredAudioLanguage(null)
            is TrackChoice.Audio -> {
                if (!override(choice.track)) return
                builder.setPreferredAudioLanguage(preferenceFor(choice.track)?.language)
            }
            TrackChoice.SubtitlesOff -> builder
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setPreferredTextLanguage(null)
            is TrackChoice.Subtitles -> {
                if (!override(choice.track)) return
                builder
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(preferenceFor(choice.track)?.language)
            }
            TrackChoice.AutoQuality -> builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            is TrackChoice.Quality -> if (!override(choice.track)) return
        }
        player.trackSelectionParameters = builder.build()
    }
}

/** The [PlayerTracks] of [player], listening for as long as it's composed. */
@Composable
fun rememberPlayerTracks(
    player: Player,
    preferences: ViewerPreferences,
    /** Live: no Subtitles menu for closed-caption tracks that haven't shown a caption yet. */
    hideUnprovenCaptions: Boolean = false,
): PlayerTracks {
    val tracks = remember(player) { PlayerTracks(player, preferences, hideUnprovenCaptions) }
    DisposableEffect(tracks) {
        tracks.attach()
        onDispose { tracks.detach() }
    }
    return tracks
}

/** Media3's audio, text and video groups as [TrackInfo]s (other kinds left out). */
internal fun trackInfos(groups: List<Tracks.Group>): List<TrackInfo> =
    groups.flatMapIndexed { groupIndex, group ->
        val kind = when (group.type) {
            C.TRACK_TYPE_AUDIO -> TrackKind.AUDIO
            C.TRACK_TYPE_TEXT -> TrackKind.TEXT
            C.TRACK_TYPE_VIDEO -> TrackKind.VIDEO
            else -> return@flatMapIndexed emptyList()
        }
        (0 until group.length).map { i ->
            val format = group.getTrackFormat(i)
            TrackInfo(
                kind = kind,
                groupIndex = groupIndex,
                trackIndex = i,
                language = format.language,
                label = format.label,
                channels = format.channelCount.takeIf { it != Format.NO_VALUE },
                height = format.height.takeIf { it != Format.NO_VALUE && it > 0 },
                bitrate = format.bitrate.takeIf { it != Format.NO_VALUE && it > 0 },
                mimeType = format.sampleMimeType,
                selected = group.isTrackSelected(i),
                supported = group.isTrackSupported(i),
                forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0,
            )
        }
    }
