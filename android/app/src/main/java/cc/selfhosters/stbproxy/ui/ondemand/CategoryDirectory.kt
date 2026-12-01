package cc.selfhosters.stbproxy.ui.ondemand

import cc.selfhosters.stbproxy.data.model.OnDemandCategory
import cc.selfhosters.stbproxy.data.network.ApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The On Demand categories seen so far this run (On Demand's overview, or fetched by a
 * title page opened before it), so a title page can name its category chips without
 * asking the server each time. A title's detail names its categories by merged id only.
 */
object CategoryDirectory {
    private val _categories = MutableStateFlow<List<OnDemandCategory>>(emptyList())
    val categories: StateFlow<List<OnDemandCategory>> = _categories.asStateFlow()

    /** Adds (or renames) [found]; a portal-filtered list keeps the others. */
    fun remember(found: List<OnDemandCategory>) {
        if (found.isEmpty()) return
        _categories.update { known ->
            val fresh = found.associateBy { it.id }
            known.filterNot { it.id in fresh } + found
        }
    }

    /** Fetches every category once when none are known yet; failures are quiet (no chips). */
    suspend fun ensureLoaded(api: ApiClient) {
        if (_categories.value.isNotEmpty()) return
        try {
            remember(api.fetchOnDemandCategories().categories)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No names, no chips.
        }
    }
}
