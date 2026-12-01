package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.model.OnDemandDownloads
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What the app last learned about this login's server downloads: whether it may ask for
 * more, and whether its list has anything. Fed by every read of the downloads list and
 * by every download asked for, wherever it happens (the title page, the Downloads screen);
 * it gates the Downloads nav entry (see [showDownloads]).
 */
class DownloadsAvailability {

    data class Known(val canDownload: Boolean = false, val hasItems: Boolean = false)

    private val _known = MutableStateFlow(Known())
    val known: StateFlow<Known> = _known.asStateFlow()

    /** A `GET /api/ondemand/downloads`. */
    fun onList(list: OnDemandDownloads) {
        _known.value = Known(canDownload = list.canDownload, hasItems = list.items.isNotEmpty())
    }

    /** A download was asked for (and accepted): the list has something now. */
    fun onRequested() {
        _known.update { it.copy(hasItems = true) }
    }

    /** Another login (or signed out): nothing is known about its downloads yet. */
    fun reset() {
        _known.value = Known()
    }
}

/**
 * The Downloads screen is offered when On Demand is on for this login and it may download,
 * or its list isn't empty (so finished ones can still be seen after downloads are switched off).
 */
fun showDownloads(onDemand: Boolean, known: DownloadsAvailability.Known): Boolean =
    onDemand && (known.canDownload || known.hasItems)
