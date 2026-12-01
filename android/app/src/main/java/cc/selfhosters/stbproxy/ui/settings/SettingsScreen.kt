package cc.selfhosters.stbproxy.ui.settings

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import cc.selfhosters.stbproxy.ui.theme.Tokens
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.selfhosters.stbproxy.BuildConfig
import cc.selfhosters.stbproxy.data.GroupMode
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.AppTextField
import cc.selfhosters.stbproxy.ui.common.ScreenGutter
import cc.selfhosters.stbproxy.ui.common.ScreenHeader
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.common.isTvDevice

/**
 * Settings (spec 2.4): edit the proxy URL, add/switch/remove accounts, sign out.
 * Adding an account reuses the same *Connect* probe as the login form.
 */
@Composable
fun SettingsScreen(
    /** Phone: "‹ Home" back to where Home's gear opened this (null on TV, whose rail has it). */
    onBack: (() -> Unit)? = null,
) {
    val container = LocalAppContainer.current
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            container.sessionController,
            container.accountStore,
            container.viewerPreferences,
            container.apiClient,
            container.onDemandChanges,
            container.updatesDir,
            container.apkInstaller,
        ),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    val update by viewModel.update.collectAsStateWithLifecycle()
    val onDemand by container.onDemandAvailability.enabled.collectAsStateWithLifecycle()
    var clearing by remember { mutableStateOf(ClearHistory.IDLE) }
    val scope = rememberCoroutineScope()
    if (clearing == ClearHistory.ASKING) {
        AlertDialog(
            onDismissRequest = { clearing = ClearHistory.IDLE },
            title = { Text("Clear all watch history?") },
            text = {
                Text(
                    "Continue watching empties, and every Movie and Episode forgets where you " +
                        "stopped and that you watched it. This can't be undone.",
                )
            },
            confirmButton = {
                val confirm = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { confirm.requestFocus() } }
                Button(
                    onClick = {
                        clearing = ClearHistory.BUSY
                        scope.launch {
                            clearing = try {
                                viewModel.clearWatchHistory()
                                ClearHistory.DONE
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                ClearHistory.FAILED
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.focusRequester(confirm).focusRing(),
                ) { Text("Clear all") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { clearing = ClearHistory.IDLE },
                    modifier = Modifier.focusRing(),
                ) { Text("Cancel") }
            },
        )
    }

    // The App section asks the server for a newer Companion each time Settings opens.
    LaunchedEffect(Unit) { viewModel.checkForUpdate() }

    // TV: start on the first setting rather than leaving focus in the nav rail.
    val isTv = isTvDevice()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (isTv) runCatching { firstFocus.requestFocus() } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        if (onBack != null) {
            Text(
                "‹ Home",
                color = Tokens.Text2,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clickable(onClick = onBack)
                    .padding(horizontal = ScreenGutter, vertical = 14.dp),
            )
        }
        ScreenHeader(
            title = "Settings",
            subtitle = "STB Proxy ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ScreenGutter, vertical = 8.dp)
                .widthIn(max = 720.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsSection("Proxy", "The STB-Proxy server this app streams from.") {
                AppTextField(
                    value = state.baseUrl,
                    onValueChange = viewModel::onBaseUrlChange,
                    label = "Proxy address",
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    modifier = Modifier.focusRequester(firstFocus),
                )
                Button(onClick = viewModel::saveBaseUrl, modifier = Modifier.focusRing()) {
                    Text("Save address")
                }
            }

            SettingsSection(
                "Channel grouping",
                "How Channels and the Guide arrange their rail. Blocks win when the account " +
                    "has any; otherwise channels are grouped by the portal's Genres either way.",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupMode.entries.forEach { option ->
                        if (option == state.groupMode) {
                            Button(
                                onClick = { viewModel.setGroupMode(option) },
                                modifier = Modifier.focusRing(),
                            ) { Text(option.label) }
                        } else {
                            OutlinedButton(
                                onClick = { viewModel.setGroupMode(option) },
                                modifier = Modifier.focusRing(),
                            ) { Text(option.label) }
                        }
                    }
                }
            }

            SettingsSection("Accounts", "Viewer accounts saved on this device.") {
                if (state.accounts.isEmpty()) {
                    Text(
                        text = "No accounts saved.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    state.accounts.forEach { username ->
                        AccountRow(
                            username = username,
                            active = username == state.activeUsername,
                            enabled = !state.busy,
                            onSwitch = { viewModel.switchTo(username) },
                            onRemove = { viewModel.remove(username) },
                        )
                    }
                }
                HorizontalDivider()
                Text("Add account", style = MaterialTheme.typography.titleSmall)
                AppTextField(
                    value = state.addUsername,
                    onValueChange = viewModel::onAddUsernameChange,
                    label = "Username",
                )
                AppTextField(
                    value = state.addPassword,
                    onValueChange = viewModel::onAddPasswordChange,
                    label = "Password",
                    password = true,
                    imeAction = ImeAction.Done,
                )
                Button(
                    onClick = viewModel::addAccount,
                    enabled = !state.busy,
                    modifier = Modifier.focusRing(),
                ) { Text(if (state.busy) "Checking…" else "Add account") }

                state.message?.let {
                    Text(text = it, color = MaterialTheme.colorScheme.primary)
                }
                state.error?.let {
                    Text(text = it, color = MaterialTheme.colorScheme.error)
                }
            }

            if (onDemand) {
                SettingsSection(
                    "On Demand watch history",
                    "Where you stopped in each Movie and Episode, what you watched, and each " +
                        "Series' Up next. The server keeps it for this account on every device.",
                ) {
                    OutlinedButton(
                        // Stays enabled while clearing so TV focus stays on it.
                        onClick = { if (clearing != ClearHistory.BUSY) clearing = ClearHistory.ASKING },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier.focusRing(),
                    ) { Text(if (clearing == ClearHistory.BUSY) "Clearing…" else "Clear all watch history…") }
                    when (clearing) {
                        ClearHistory.DONE -> Text("Cleared.", color = MaterialTheme.colorScheme.primary)
                        ClearHistory.FAILED -> Text(
                            "Couldn't clear it. Try again.",
                            color = MaterialTheme.colorScheme.error,
                        )
                        else -> Unit
                    }
                }
            }

            SettingsSection("Sign out", "Forget the active account on this device.") {
                OutlinedButton(
                    onClick = viewModel::signOut,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.focusRing(),
                ) { Text("Sign out") }
            }

            SettingsSection("App", "Updates come from the server this app connects to.") {
                Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
                AppUpdate(
                    state = update,
                    onCheck = viewModel::checkForUpdate,
                    onUpdate = viewModel::installUpdate,
                )
            }
        }
    }
}

/**
 * The App section's update status and its one button. The button stays the same
 * composable through every state (only its style and label change), so TV focus
 * stays on it while it goes Check again → Checking… → Update → Downloading….
 */
@Composable
private fun AppUpdate(
    state: AppUpdateState,
    onCheck: () -> Unit,
    onUpdate: () -> Unit,
) {
    val status: String
    val label: String
    val primary: Boolean
    val onClick: () -> Unit
    when (state) {
        AppUpdateState.Checking -> {
            // A status line in every state keeps the button from jumping (and TV scroll steady).
            status = "Checking for updates…"
            label = "Checking…"
            primary = false
            onClick = {}
        }
        AppUpdateState.UpToDate -> {
            status = "Up to date"
            label = "Check again"
            primary = false
            onClick = onCheck
        }
        AppUpdateState.CheckFailed -> {
            status = "Couldn't check for updates"
            label = "Check again"
            primary = false
            onClick = onCheck
        }
        is AppUpdateState.Available -> {
            status = "Version ${state.release.versionName} is available"
            label = "Update to ${state.release.versionName}"
            primary = true
            onClick = onUpdate
        }
        is AppUpdateState.Downloading -> {
            status = "Version ${state.release.versionName} is available"
            label = state.percent?.let { "Downloading… $it%" } ?: "Downloading…"
            primary = true
            onClick = {}
        }
    }

    Text(
        text = status,
        color = if (state == AppUpdateState.CheckFailed) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
    Button(
        onClick = onClick,
        colors = if (primary) ButtonDefaults.buttonColors() else ButtonDefaults.outlinedButtonColors(),
        border = if (primary) null else ButtonDefaults.outlinedButtonBorder(),
        elevation = if (primary) ButtonDefaults.buttonElevation() else null,
        modifier = Modifier.focusRing(),
    ) { Text(label) }

    if (state is AppUpdateState.Downloading) {
        // Below the focused button at the end of the page: scroll it into view once.
        val requester = remember { BringIntoViewRequester() }
        LaunchedEffect(Unit) { runCatching { requester.bringIntoView() } }
        val modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester)
        val percent = state.percent
        if (percent != null) {
            LinearProgressIndicator(progress = { percent / 100f }, modifier = modifier)
        } else {
            LinearProgressIndicator(modifier = modifier)
        }
    }
    if (state is AppUpdateState.Available) {
        state.message?.let { UpdateNote(it, MaterialTheme.colorScheme.primary) }
        state.error?.let { UpdateNote(it, MaterialTheme.colorScheme.error) }
    }
}

/**
 * A line under the Update button. It is the last thing on the page and focus stays on
 * the button above it, so it scrolls itself into view rather than appearing off-screen.
 */
@Composable
private fun UpdateNote(text: String, color: Color) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(text) { runCatching { requester.bringIntoView() } }
    Text(text = text, color = color, modifier = Modifier.bringIntoViewRequester(requester))
}

/** A titled card grouping related settings. */
@Composable
private fun SettingsSection(
    title: String,
    description: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            description?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        content()
    }
}

@Composable
private fun AccountRow(
    username: String,
    active: Boolean,
    enabled: Boolean,
    onSwitch: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(username, style = MaterialTheme.typography.bodyLarge)
            if (active) {
                Text(
                    text = "Active",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!active) {
                TextButton(onClick = onSwitch, enabled = enabled, modifier = Modifier.focusRing()) {
                    Text("Switch")
                }
            }
            TextButton(onClick = onRemove, enabled = enabled, modifier = Modifier.focusRing()) {
                Text("Remove")
            }
        }
    }
}

/** Settings' Clear all watch history: idle, confirming, in flight, done or failed. */
private enum class ClearHistory { IDLE, ASKING, BUSY, DONE, FAILED }
