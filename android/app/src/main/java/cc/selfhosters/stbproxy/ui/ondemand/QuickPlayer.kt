package cc.selfhosters.stbproxy.ui.ondemand

import cc.selfhosters.stbproxy.data.model.OnDemandItem
import cc.selfhosters.stbproxy.data.network.ApiClient
import cc.selfhosters.stbproxy.data.network.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * One-tap Continue watching (Home and On Demand): plays a card's title straight from
 * where the viewer is ([quickPlayChoice]) without its title page. [starts] hands the
 * started session to the player; [errors] says why one didn't start (the web's wording).
 */
class QuickPlayer(
    private val api: ApiClient,
    private val scope: CoroutineScope,
    private val onUnauthorized: () -> Unit,
) {
    private val _starts = Channel<OnDemandPlayStart>(Channel.BUFFERED)
    private val _errors = Channel<String>(Channel.BUFFERED)
    private var job: Job? = null

    val starts: Flow<OnDemandPlayStart> = _starts.receiveAsFlow()
    val errors: Flow<String> = _errors.receiveAsFlow()

    /**
     * Starts [item] from where the viewer is. False when it can't be started from the
     * card (the caller opens its title page instead); a second tap while one is starting
     * is ignored.
     */
    fun play(item: OnDemandItem): Boolean {
        val choice = quickPlayChoice(item) ?: return false
        if (job?.isActive == true) return true
        job = scope.launch {
            try {
                _starts.send(OnDemandPlayStart(choice, api.playOnDemand(choice.key)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiException && e.code == 401) onUnauthorized()
                _errors.send(playErrorText(e))
            }
        }
        return true
    }
}
