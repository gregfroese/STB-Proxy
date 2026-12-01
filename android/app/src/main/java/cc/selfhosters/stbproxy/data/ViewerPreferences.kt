package cc.selfhosters.stbproxy.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Per-device viewer preferences that aren't account credentials: the picker's
 * [GroupMode], per-channel [AspectMode] overrides, each screen's portal filter
 * ([PortalScreen]) and the players' audio / subtitle languages, persisted through
 * [AccountStorage] and exposed as [StateFlow]s so screens react to changes.
 */
class ViewerPreferences(
    private val storage: AccountStorage,
) {

    private val _groupMode = MutableStateFlow(readGroupMode())
    val groupMode: StateFlow<GroupMode> = _groupMode.asStateFlow()

    fun setGroupMode(mode: GroupMode) {
        storage.writeGroupMode(mode.name)
        _groupMode.value = mode
    }

    private val _aspectModes = MutableStateFlow(decodeAspectModes(storage.readAspectModes()))

    /** Channels (by `portal/channelId`) whose picture fit isn't [AspectMode.AUTO]. */
    val aspectModes: StateFlow<Map<String, AspectMode>> = _aspectModes.asStateFlow()

    fun setAspectMode(channelKey: String, mode: AspectMode) {
        val updated = if (mode == AspectMode.AUTO) {
            _aspectModes.value - channelKey
        } else {
            _aspectModes.value + (channelKey to mode)
        }
        storage.writeAspectModes(encodeAspectModes(updated))
        _aspectModes.value = updated
    }

    private val portalFilters: Map<PortalScreen, MutableStateFlow<String?>> =
        PortalScreen.entries.associateWith { MutableStateFlow(storage.readPortalFilter(it.key)) }

    /** The portal [screen]'s filter keeps to, as last chosen on this device; null for all portals. */
    fun portalFilter(screen: PortalScreen): StateFlow<String?> = portalFilters.getValue(screen).asStateFlow()

    fun setPortalFilter(screen: PortalScreen, portal: String?) {
        storage.writePortalFilter(screen.key, portal)
        portalFilters.getValue(screen).value = portal
    }

    /** [account]'s last Multiview grid on this device (encoded), or null. */
    fun multiviewGrid(account: String?): String? =
        storage.readMultiviewGrid(RecentChannels.accountKey(account))

    fun setMultiviewGrid(account: String?, encoded: String?) {
        storage.writeMultiviewGrid(RecentChannels.accountKey(account), encoded)
    }

    private val _audioPreference = MutableStateFlow(decodeTrackPreference(storage.readTrackPreference(AUDIO_KEY)))

    /** The audio language chosen last in a player on this device; null for the stream's default. */
    val audioPreference: StateFlow<TrackPreference?> = _audioPreference.asStateFlow()

    fun setAudioPreference(preference: TrackPreference?) {
        storage.writeTrackPreference(AUDIO_KEY, encodeTrackPreference(preference))
        _audioPreference.value = preference?.takeUnless { it.isEmpty }
    }

    private val _subtitlePreference = MutableStateFlow(decodeSubtitlePreference(storage.readTrackPreference(SUBTITLES_KEY)))

    /** Subtitles as chosen last in a player on this device: null until chosen, Off, or a language. */
    val subtitlePreference: StateFlow<SubtitlePreference?> = _subtitlePreference.asStateFlow()

    fun setSubtitlePreference(preference: SubtitlePreference?) {
        storage.writeTrackPreference(SUBTITLES_KEY, encodeSubtitlePreference(preference))
        _subtitlePreference.value = preference
    }

    private fun readGroupMode(): GroupMode =
        storage.readGroupMode()
            ?.let { stored -> GroupMode.entries.firstOrNull { it.name == stored } }
            ?: GroupMode.BLOCKS

    private companion object {
        const val AUDIO_KEY = "audio"
        const val SUBTITLES_KEY = "subtitles"
    }
}

/** The screens with a portal filter, each remembered on its own. */
enum class PortalScreen(val key: String) {
    LIVE("live"),
    ON_DEMAND("ondemand"),
    GUIDE("guide"),
}
