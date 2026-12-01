package cc.selfhosters.stbproxy.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cc.selfhosters.stbproxy.data.SessionController
import cc.selfhosters.stbproxy.data.SessionState
import cc.selfhosters.stbproxy.data.offlineRetryDelayMs
import cc.selfhosters.stbproxy.ui.common.focusRing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * STB-Proxy can't be reached at launch (a power cut, the server restarting, Wi-Fi not
 * up yet). The account stays signed in: this screen tries again on its own (5 s, 10 s,
 * 20 s, then every 30 s while the app is in front) and on Retry, and "Edit connection"
 * opens Login with everything filled in, the saved password included.
 */
@Composable
fun OfflineScreen(state: SessionState.Offline, session: SessionController) {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Bumped by Retry: restarts the schedule from the shortest wait.
    var restart by remember { mutableIntStateOf(0) }
    var secondsLeft by remember { mutableLongStateOf(0L) }

    LaunchedEffect(restart, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var attempt = 0
            while (true) {
                var wait = offlineRetryDelayMs(attempt)
                while (wait > 0) {
                    secondsLeft = (wait + 999) / 1000
                    delay(minOf(1_000L, wait))
                    wait -= 1_000L
                }
                secondsLeft = 0
                session.retryConnection()
                attempt++
            }
        }
    }

    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { retryFocus.requestFocus() } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(24.dp)
            .wrapContentWidth()
            .widthIn(max = 560.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = "Can't reach STB-Proxy", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = offlineStatusLine(state.retrying, secondsLeft),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
            Button(
                onClick = {
                    scope.launch { session.retryConnection() }
                    restart++
                },
                // Never disabled: on TV a disabled button drops the D-pad focus.
                modifier = Modifier.focusRequester(retryFocus).focusRing(),
            ) { Text("Retry now") }
            OutlinedButton(
                onClick = session::editConnection,
                modifier = Modifier.focusRing(),
            ) { Text("Edit connection") }
        }
    }
}

/** The line under the reason: "Trying again…" or "Trying again in 12 s". */
fun offlineStatusLine(retrying: Boolean, secondsLeft: Long): String =
    if (retrying || secondsLeft <= 0) "Trying again…" else "Trying again in $secondsLeft s"
