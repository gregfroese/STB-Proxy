package cc.selfhosters.stbproxy.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.model.OnDemandDownload
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import cc.selfhosters.stbproxy.ui.ondemand.downloadErrorText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The Downloads screen: this login's downloads, and the portal names its lines use. */
data class DownloadsUiState(
    val loading: Boolean = true,
    /** The list couldn't be read (and there is nothing to show). */
    val error: String? = null,
    val canDownload: Boolean = false,
    val items: List<OnDemandDownload> = emptyList(),
    /** Portal id to name, for "Waits until nobody is watching on Main". */
    val portalNames: Map<String, String> = emptyMap(),
    /** Downloads with a Try again in flight. */
    val retrying: Set<String> = emptySet(),
) {
    val sections: List<DownloadGroup> get() = downloadSections(items)
}

/**
 * Reads `GET /api/ondemand/downloads` (again every [DOWNLOADS_POLL_MS] while the screen
 * shows and anything is unfinished), asks for a failed one again, and takes one off the
 * list (`DELETE`: cancels it if unfinished; a finished file stays on the server).
 */
class DownloadsViewModel(
    private val api: ApiClient,
    private val session: SessionController,
) : ViewModel() {

    private val _state = MutableStateFlow(DownloadsUiState())
    val state: StateFlow<DownloadsUiState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** One-off messages for a toast (a Try again the server refused). */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        refresh(quiet = false)
        loadPortalNames()
    }

    /** Reads the list; [quiet] (the poll, after an action) keeps what's shown on a failure. */
    fun refresh(quiet: Boolean = true) {
        if (!quiet) _state.update { it.copy(loading = it.items.isEmpty(), error = null) }
        viewModelScope.launch { load(quiet) }
    }

    private suspend fun load(quiet: Boolean) {
        try {
            val list = api.fetchOnDemandDownloads()
            _state.update { it.copy(loading = false, error = null, canDownload = list.canDownload, items = list.items) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ApiException && e.code == 401) session.reportUnauthorized()
            _state.update {
                if (quiet && it.items.isNotEmpty()) it.copy(loading = false)
                else it.copy(loading = false, error = listErrorText(e))
            }
        }
    }

    /** While the screen shows: looks again every [DOWNLOADS_POLL_MS] when anything is unfinished. */
    suspend fun keepFresh() {
        // Back from a title page (or the app): what changed meanwhile shows at once.
        if (!_state.value.loading) load(quiet = true)
        while (true) {
            delay(DOWNLOADS_POLL_MS)
            if (hasUnfinished(_state.value.items)) load(quiet = true)
        }
    }

    /** Try again: asks for a failed download once more (the server reuses its record). */
    fun retry(download: OnDemandDownload) {
        val key = download.item.key ?: return
        if (download.id in _state.value.retrying) return
        _state.update { it.copy(retrying = it.retrying + download.id) }
        viewModelScope.launch {
            try {
                api.requestOnDemandDownload(key)
                load(quiet = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.code == 401) session.reportUnauthorized()
                _messages.tryEmit(downloadErrorText(e))
            } finally {
                _state.update { it.copy(retrying = it.retrying - download.id) }
            }
        }
    }

    /**
     * Cancel / Remove from list (confirmed first). Throws on a failure, for the dialog to
     * show; on success the download leaves the list at once.
     */
    suspend fun remove(download: OnDemandDownload) {
        try {
            api.cancelOnDemandDownload(download.id)
        } catch (e: ApiException) {
            when (e.code) {
                401 -> session.reportUnauthorized()
                // Already gone (cancelled elsewhere, or no longer on this list).
                404 -> Unit
                else -> throw e
            }
        }
        _state.update { it.copy(items = it.items.filterNot { d -> d.id == download.id }) }
        viewModelScope.launch { load(quiet = true) }
    }

    /** Best effort: the portals' names from On Demand's categories; ids are shown without. */
    private fun loadPortalNames() {
        viewModelScope.launch {
            val portals = runCatching { api.fetchOnDemandCategories().portals }.getOrNull() ?: return@launch
            _state.update { it.copy(portalNames = portals.associate { p -> p.portal to p.name }) }
        }
    }

    companion object {
        fun factory(api: ApiClient, session: SessionController): ViewModelProvider.Factory = viewModelFactory {
            initializer { DownloadsViewModel(api, session) }
        }
    }
}

/** Why the list couldn't be read. */
internal fun listErrorText(error: Exception): String = when (error) {
    is ApiException -> error.serverMessage ?: "Couldn't load your downloads (HTTP ${error.code})"
    else -> "Couldn't reach the server"
}

/** What the confirm dialog shows when a Cancel or Remove from list fails. */
internal fun removeErrorText(error: Exception): String = when (error) {
    is ApiException -> error.serverMessage ?: "Couldn't change your list (HTTP ${error.code})"
    else -> "Couldn't reach the server"
}
