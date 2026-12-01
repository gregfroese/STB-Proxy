package cc.selfhosters.stbproxy.data

import cc.selfhosters.stbproxy.data.network.ConnectionProbe
import cc.selfhosters.stbproxy.data.network.OPERATOR_LABEL
import cc.selfhosters.stbproxy.data.network.ProbeResult
import cc.selfhosters.stbproxy.data.network.REAUTH_MESSAGE
import cc.selfhosters.stbproxy.data.network.normaliseBaseUrl
import cc.selfhosters.stbproxy.data.network.probeMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-level authentication state gating the whole UI (spec 2.4). */
sealed interface SessionState {
    /** Auto-login in flight; nothing else is reachable yet. */
    data object Checking : SessionState

    /**
     * Not signed in. [message] explains why (wrong password / mid-session 401).
     * [keepPassword]: the form starts with the saved password filled in (the viewer
     * chose to edit the connection, not to change the password).
     */
    data class LoggedOut(val message: String? = null, val keepPassword: Boolean = false) : SessionState

    /**
     * Signed in on this device, but STB-Proxy can't be reached (no network, the server
     * restarting, a power cut). The app keeps trying on its own instead of asking for
     * the password again. [message] says what went wrong; [retrying] while a try runs.
     */
    data class Offline(val message: String, val retrying: Boolean = false) : SessionState

    /** Signed in. [accountLabel] is the account name or the operator label. */
    data class LoggedIn(
        val accountLabel: String,
        val credentialsUnverified: Boolean,
    ) : SessionState
}

/** Result of a user-initiated *Connect* attempt, for the login form. */
sealed interface ConnectOutcome {
    data object Connected : ConnectOutcome
    data class Failed(val message: String) : ConnectOutcome
}

/**
 * Owns login, the connection probe and the app-wide [SessionState]. The picker
 * reports a mid-session 401 here via [reportUnauthorized].
 */
class SessionController(
    private val store: AccountStore,
    private val probe: ConnectionProbe,
) {

    private val _state = MutableStateFlow<SessionState>(SessionState.Checking)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    /** Whether any account credentials are saved (used to label security-off sessions). */
    fun hasCredentials(): Boolean = store.activeCredentials() != null

    /**
     * On launch: probe with the stored active account. Only a wrong password (or no
     * saved account) goes to Login; a server that can't be reached is [SessionState.Offline].
     */
    suspend fun autoLogin() {
        val baseUrl = store.state.value.baseUrl
        val credentials = store.activeCredentials()
        if (baseUrl == null || credentials == null) {
            _state.value = SessionState.LoggedOut(null)
            return
        }
        _state.value = sessionAfterProbe(probe.probe(baseUrl, credentials.first, credentials.second))
    }

    /** The Offline screen's try again (on its own or by Retry): the same probe as on launch. */
    suspend fun retryConnection() {
        val current = _state.value as? SessionState.Offline ?: return
        if (current.retrying) return
        _state.value = current.copy(retrying = true)
        autoLogin()
    }

    /** The Offline screen's "Edit connection": Login, with the saved address, name and password filled in. */
    fun editConnection() {
        _state.value = SessionState.LoggedOut(null, keepPassword = true)
    }

    private fun sessionAfterProbe(result: ProbeResult): SessionState = when (result) {
        is ProbeResult.Connected -> result.toLoggedIn(credentialsEntered = true)
        ProbeResult.WrongCredentials -> SessionState.LoggedOut(REAUTH_MESSAGE)
        else -> SessionState.Offline(probeMessage(result))
    }

    /** The first-run / settings *Connect*: probe, then persist on success. */
    suspend fun connect(baseUrlInput: String, username: String, password: String): ConnectOutcome {
        val normalised = try {
            normaliseBaseUrl(baseUrlInput)
        } catch (e: IllegalArgumentException) {
            return ConnectOutcome.Failed(e.message ?: "Enter a proxy address")
        }
        return when (val result = probe.probe(normalised, username, password)) {
            is ProbeResult.Connected -> {
                store.setBaseUrl(normalised)
                store.addAccount(username, password)
                _state.value = result.toLoggedIn(credentialsEntered = username.isNotBlank())
                ConnectOutcome.Connected
            }
            else -> ConnectOutcome.Failed(probeMessage(result))
        }
    }

    /**
     * Switches to a saved account by re-probing it. A wrong password signs out; any
     * other failure (the server can't be reached) stays on the current account.
     */
    suspend fun switchTo(username: String): ConnectOutcome {
        val previous = store.state.value.activeUsername
        store.setActive(username)
        val baseUrl = store.state.value.baseUrl
        val credentials = store.activeCredentials()
        if (baseUrl == null || credentials == null) {
            _state.value = SessionState.LoggedOut(REAUTH_MESSAGE)
            return ConnectOutcome.Failed(REAUTH_MESSAGE)
        }
        return when (val result = probe.probe(baseUrl, credentials.first, credentials.second)) {
            is ProbeResult.Connected -> {
                _state.value = result.toLoggedIn(credentialsEntered = true)
                ConnectOutcome.Connected
            }
            ProbeResult.WrongCredentials -> {
                _state.value = SessionState.LoggedOut(REAUTH_MESSAGE)
                ConnectOutcome.Failed(REAUTH_MESSAGE)
            }
            else -> {
                previous?.let(store::setActive)
                ConnectOutcome.Failed(probeMessage(result))
            }
        }
    }

    /** A mid-session 401: drop to Login explaining the session is no longer valid. */
    fun reportUnauthorized() {
        _state.value = SessionState.LoggedOut(REAUTH_MESSAGE)
    }

    /** Ends the session but keeps saved accounts. */
    fun signOut() {
        store.signOut()
        _state.value = SessionState.LoggedOut(null)
    }

    private fun ProbeResult.Connected.toLoggedIn(credentialsEntered: Boolean): SessionState.LoggedIn =
        SessionState.LoggedIn(
            accountLabel = lineup.account ?: OPERATOR_LABEL,
            credentialsUnverified = lineup.account == null && credentialsEntered,
        )
}

/**
 * How long the Offline screen waits before its [attempt]-th automatic try (0-based):
 * 5 s, 10 s, 20 s, then every 30 s.
 */
fun offlineRetryDelayMs(attempt: Int): Long = (5_000L shl attempt.coerceIn(0, 3)).coerceAtMost(30_000L)
