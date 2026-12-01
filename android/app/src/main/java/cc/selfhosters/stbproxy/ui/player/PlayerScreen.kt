package cc.selfhosters.stbproxy.ui.player

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import cc.selfhosters.stbproxy.ui.common.focusLift
import cc.selfhosters.stbproxy.ui.common.isTvDevice
import cc.selfhosters.stbproxy.ui.theme.Tokens
import android.content.res.Configuration
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.text.style.TextOverflow
import cc.selfhosters.stbproxy.data.epg.Programme
import cc.selfhosters.stbproxy.data.epg.episodeLine
import cc.selfhosters.stbproxy.data.epg.resolvedFor
import cc.selfhosters.stbproxy.ui.common.EpisodeLine
import cc.selfhosters.stbproxy.data.model.Channel
import cc.selfhosters.stbproxy.ui.multiview.StallDetector
import java.time.ZoneId
import kotlinx.coroutines.delay
import cc.selfhosters.stbproxy.ui.common.removedFromRecentText
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import cc.selfhosters.stbproxy.data.AspectMode
import cc.selfhosters.stbproxy.data.ZapScope
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.common.ImmersiveEffect
import cc.selfhosters.stbproxy.ui.common.KeepScreenOnEffect
import cc.selfhosters.stbproxy.ui.common.VideoSurface
import cc.selfhosters.stbproxy.ui.common.ZapSwipeHint
import cc.selfhosters.stbproxy.ui.common.focusRing
import cc.selfhosters.stbproxy.ui.common.rememberAutoHideControls
import cc.selfhosters.stbproxy.ui.common.rememberZapSwipe
import kotlin.math.roundToInt
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import cc.selfhosters.stbproxy.ui.common.PipGlyph
import cc.selfhosters.stbproxy.ui.common.PipPicture
import cc.selfhosters.stbproxy.ui.common.pictureInPictureOffer
import cc.selfhosters.stbproxy.ui.common.rememberIsInPipMode

/**
 * The split player screen (spec 2.6): video plus a persistent now/next sidebar.
 * TV = video pane + right-hand sidebar; phone = video with the sidebar as a
 * bottom sheet, or full-screen in landscape. On-screen controls fade after a
 * few seconds and return on a tap or a remote key.
 */
@Composable
fun PlayerScreen(
    portal: String,
    channelId: String,
    scope: ZapScope,
    onOpenSettings: () -> Unit,
    /** Multiview, seeded with [Channel] playing (null before the lineup names it). */
    onOpenMultiview: (Channel?) -> Unit,
    /** The remote's GUIDE key. */
    onOpenGuide: () -> Unit = {},
    viewModel: PlayerViewModel = viewModel(
        factory = PlayerViewModel.factory(
            apiClient = LocalAppContainer.current.apiClient,
            epgRepository = LocalAppContainer.current.epgRepository,
            session = LocalAppContainer.current.sessionController,
            viewerPreferences = LocalAppContainer.current.viewerPreferences,
            portal = portal,
            channelId = channelId,
            scope = scope,
            recentChannels = LocalAppContainer.current.recentChannels,
            account = LocalAppContainer.current.accountStore.let { store -> { store.state.value.activeUsername } },
        ),
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isTv = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
        Configuration.UI_MODE_TYPE_TELEVISION
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val player = remember { buildStreamPlayer(context, container.playerDataSourceFactory) }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                playing = playbackState == Player.STATE_READY
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (isPlaying) viewModel.onPlaying()
            }

            override fun onPlayerError(error: PlaybackException) {
                viewModel.onPlayerError(classifyPlaybackException(error))
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(state.streamUrl, state.prepareNonce) {
        val url = state.streamUrl
        if (url == null) {
            // The channel started early turned out not to be in the lineup.
            if (player.playbackState != Player.STATE_IDLE) player.stop()
            return@LaunchedEffect
        }
        player.setMediaItem(mediaItemFor(url))
        player.prepare()
        player.playWhenReady = true
    }

    // A picture that stops while it should be playing (a stuck decoder, a stream that
    // stopped arriving) gets a quiet restart, as Multiview's tiles do. Channels with no
    // video (radio) are left alone: their frame count never moves.
    LaunchedEffect(player, state.streamUrl, state.prepareNonce) {
        if (state.streamUrl == null) return@LaunchedEffect
        val detector = StallDetector()
        detector.reset(SystemClock.elapsedRealtime())
        while (true) {
            delay(1_000)
            if (player.videoFormat == null) {
                detector.reset(SystemClock.elapsedRealtime())
                continue
            }
            val counters = player.videoDecoderCounters
            counters?.ensureUpdated()
            val frames = counters?.renderedOutputBufferCount?.toLong() ?: 0L
            val shouldPlay = player.playWhenReady &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            if (detector.check(SystemClock.elapsedRealtime(), frames, shouldPlay)) {
                viewModel.onStalled()
                return@LaunchedEffect  // a restart re-runs this effect (new prepareNonce)
            }
        }
    }

    // In the background the stream stops, so its tuner is free for another device at
    // once; coming back starts the channel again. Picture-in-picture is the exception:
    // the activity is only paused there, so the stream plays on, and closing the PiP
    // window stops the activity, which lands here like any other leave.
    var stoppedInBackground by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if (player.playbackState != Player.STATE_IDLE) {
            player.stop()
            stoppedInBackground = true
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        viewModel.onForeground()
        if (stoppedInBackground) {
            stoppedInBackground = false
            player.prepare()
            player.playWhenReady = true
        }
    }

    KeepScreenOnEffect()
    var immersive by remember { mutableStateOf(shouldAutoFullscreen(isTv, isLandscape)) }
    var guideVisible by remember { mutableStateOf(false) }
    LaunchedEffect(isTv, isLandscape) {
        if (!isTv) immersive = shouldAutoFullscreen(isTv, isLandscape)
    }
    ImmersiveEffect(enabled = immersive)

    val controls = rememberAutoHideControls()

    // Audio / Subtitles / Quality: a menu from the controls row, or the remote's audio
    // and captions keys straight to their section.
    val tracks = rememberPlayerTracks(player, container.viewerPreferences, hideUnprovenCaptions = true)
    var trackMenuOpen by remember { mutableStateOf(false) }
    var trackMenuFocus by remember { mutableStateOf<TrackKind?>(null) }
    val openTracks = { kind: TrackKind? ->
        val missing = noTrackChoiceText(tracks.menus, kind)
        if (missing != null) {
            Toast.makeText(context, missing, Toast.LENGTH_SHORT).show()
        } else {
            trackMenuFocus = kind
            trackMenuOpen = true
        }
    }
    val closeTracks = {
        trackMenuOpen = false
        controls.show()
    }
    // A zap to a stream with nothing to choose closes it.
    LaunchedEffect(tracks.menus.isEmpty()) { if (tracks.menus.isEmpty()) trackMenuOpen = false }
    // The controls stay up while it is open, so focus goes back to its button.
    val controlsShown = controls.visible || trackMenuOpen
    if (trackMenuOpen && tracks.menus.isNotEmpty()) {
        TrackMenuDialog(
            menus = tracks.menus,
            focusKind = trackMenuFocus,
            onChoose = { choice ->
                tracks.choose(choice)
                closeTracks()
            },
            onDismiss = closeTracks,
        )
    }
    val tracksLabel = tracksButtonLabel(tracks.menus)

    // Picture fit, remembered per channel.
    val aspectModes by container.viewerPreferences.aspectModes.collectAsStateWithLifecycle()
    val channelKey = state.channel?.let { "${it.portal}/${it.channelId}" }
    val aspect = channelKey?.let { aspectModes[it] } ?: AspectMode.AUTO
    val onCycleAspect = { channelKey?.let { container.viewerPreferences.setAspectMode(it, aspect.next()) }; Unit }

    // Picture-in-picture (phone): leaving the app while the channel plays, or the PiP
    // button, shrinks it to a small window showing only the picture.
    val inPip = rememberIsInPipMode()
    var videoBounds by remember { mutableStateOf<Rect?>(null) }
    val onVideoBounds = { bounds: Rect -> videoBounds = bounds }
    val enterPip = pictureInPictureOffer(
        player = player,
        aspect = aspect,
        videoBounds = videoBounds,
        allowed = state.streamUrl != null && state.playbackError == null && !state.waitingForTuner,
    )
    LaunchedEffect(inPip) {
        if (inPip) trackMenuOpen = false else controls.show()
    }

    // Media keys and the PiP window's controls see the channel and what's on; live has
    // no pause, so they get none.
    val nowTitle = state.channel?.let { state.nowNext.resolvedFor(it.epgId, state.now)?.now?.title }
    val sessionInfo = state.channel?.let { liveSessionInfo(it.name, it.number, nowTitle, it.logo) }
    PlayerMediaSessionEffect(player, sessionInfo, transport = null)
    val zapTargetName = { delta: Int -> state.channel?.let { zapWithin(state.zapList, it, delta)?.name } }
    val recentFocus = remember { FocusRequester() }
    val recent = RecentStripActions(
        channels = state.recents,
        onPrevious = viewModel::previous,
        onPick = viewModel::jumpTo,
        onClear = viewModel::clearRecents,
        onRemove = { channel ->
            viewModel.removeFromRecents(channel)
            Toast.makeText(context, removedFromRecentText(channel.name), Toast.LENGTH_SHORT).show()
        },
        focus = recentFocus,
    )

    // Multiview starts with the channel playing in its first Tile.
    val openMultiview = { onOpenMultiview(state.channel) }

    // The remote's INFO key: what's on now and next, with descriptions (TV). Up/Down
    // scroll a description too long for the panel.
    var infoVisible by remember { mutableStateOf(false) }
    val infoScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val infoStep = with(LocalDensity.current) { 120.dp.toPx() }
    LaunchedEffect(infoVisible) { if (infoVisible) infoScroll.scrollTo(0) }

    // Back closes the guide (or the programme info) first; a second Back leaves the player.
    BackHandler(enabled = guideVisible) { guideVisible = false }
    BackHandler(enabled = infoVisible && !guideVisible) { infoVisible = false }

    // Compose for TV needs something focused for the D-pad. Focus the first action
    // button while the controls are up, and the screen itself once they fade, so any
    // key still reaches the app and brings the controls back.
    val screenFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    // An error (or the wait for a tuner) puts its buttons on screen: on TV the first of
    // them takes focus, and keeps it when the other controls fade, so OK presses it.
    val errorFocus = remember { FocusRequester() }
    val messageKey = playerMessageKey(state)
    val messageShown = messageKey != null
    // Only when a message appears or changes: every key press brings the controls back,
    // and refocusing then would pull focus back to the first button after each Left/Right.
    LaunchedEffect(isTv, guideVisible, messageKey) {
        if (isTv && !guideVisible && messageShown) runCatching { errorFocus.requestFocus() }
    }
    LaunchedEffect(isTv, controls.visible, guideVisible, messageShown) {
        // The track menu is its own window: focus comes back to its button when it closes.
        if (!isTv || guideVisible || messageShown || trackMenuOpen) return@LaunchedEffect
        runCatching {
            if (controls.visible) actionFocus.requestFocus() else screenFocus.requestFocus()
        }
    }

    val interactions = Modifier
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) {
                false
            } else {
                val controlsWereVisible = controls.visible
                controls.show()
                val digit = digitForKeyCode(event.key.nativeKeyCode)
                val trackKey = trackKindForKeyCode(event.key.nativeKeyCode)
                // The remote's audio / captions keys open that part of the track menu.
                if (trackKey != null) {
                    openTracks(trackKey); true
                } else if (event.key == Key.LastChannel) {
                    // The remote's LAST button flips back to the previous channel (Back stays Back).
                    viewModel.previous(); true
                } else if (digit != null) {
                    // Digits type a channel number, tuned after a pause (or OK).
                    viewModel.typeDigit(digit); true
                } else if (state.numberEntry != null && event.key in OkKeys) {
                    viewModel.commitNumber(); true
                } else if (event.key == Key.Guide) {
                    onOpenGuide(); true
                } else if (event.key == Key.Info) {
                    infoVisible = !infoVisible; true
                } else if (
                    infoVisible && !guideVisible && infoScroll.maxValue in 1 until Int.MAX_VALUE &&
                    (event.key == Key.DirectionUp || event.key == Key.DirectionDown)
                ) {
                    // A long description: Up/Down read it instead of zapping (CH+/- still zap).
                    val by = if (event.key == Key.DirectionDown) infoStep else -infoStep
                    scope.launch { infoScroll.animateScrollBy(by) }
                    true
                } else if (guideVisible) {
                    // While the guide is open the D-pad navigates its list instead of zapping.
                    false
                } else if (isTv && playerMessageShown(state)) {
                    // An error's buttons are up: the D-pad moves between them (and OK
                    // presses one). The remote's channel keys still change channel.
                    when (event.key) {
                        Key.ChannelUp -> { viewModel.zap(1); true }
                        Key.ChannelDown -> { viewModel.zap(-1); true }
                        else -> false
                    }
                } else {
                    when (event.key) {
                        Key.DirectionUp, Key.ChannelUp -> {
                            viewModel.zap(1); true
                        }
                        Key.DirectionDown, Key.ChannelDown -> {
                            viewModel.zap(-1); true
                        }
                        // On TV, OK while the buttons are hidden opens the guide; once
                        // they show, OK presses the focused one.
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            val open = isTv && !controlsWereVisible
                            if (open) guideVisible = true
                            open
                        }
                        else -> false
                    }
                }
            }
        }
        .pointerInput(Unit) { detectTapGestures { controls.show() } }

    if (inPip) {
        // Only the picture: no controls, strips, guide or messages in the small window.
        PipPicture(player = player, aspect = aspect, showVideo = state.streamUrl != null)
    } else if (isTv) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .then(interactions)
                .focusRequester(screenFocus)
                .focusable(),
        ) {
            VideoPane(
                state = state,
                player = player,
                playing = playing,
                buffering = buffering,
                controlsVisible = controlsShown,
                onOpenSettings = onOpenSettings,
                onRetry = viewModel::retry,
                onWaitForTuner = viewModel::waitForTuner,
                onCancelWait = viewModel::cancelWait,
                errorFocus = errorFocus,
                onTryNext = { viewModel.zap(1) },
                onOpenMultiview = openMultiview,
                onToggleFullscreen = null,
                immersive = false,
                onToggleGuide = { guideVisible = !guideVisible },
                guideVisible = guideVisible,
                multiviewFocusRequester = actionFocus,
                aspect = aspect,
                onCycleAspect = onCycleAspect,
                tracksLabel = tracksLabel,
                onOpenTracks = { openTracks(null) },
                recent = recent.takeUnless { guideVisible || infoVisible },
                modifier = Modifier.fillMaxSize(),
            )
            if (guideVisible) {
                ChannelStrip(
                    state = state,
                    onSelectChannel = viewModel::selectChannel,
                    modifier = Modifier.align(Alignment.BottomStart),
                    // The recent strip hides while the guide is open: its channels lead the guide.
                    recent = recent,
                )
            } else if (infoVisible) {
                ProgrammeInfoPanel(state, infoScroll, modifier = Modifier.align(Alignment.BottomStart))
            }
        }
    } else if (immersive) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black).then(interactions)) {
            VideoPane(
                state = state,
                player = player,
                playing = playing,
                buffering = buffering,
                controlsVisible = controlsShown,
                onOpenSettings = onOpenSettings,
                onRetry = viewModel::retry,
                onWaitForTuner = viewModel::waitForTuner,
                onCancelWait = viewModel::cancelWait,
                errorFocus = errorFocus,
                onTryNext = { viewModel.zap(1) },
                onOpenMultiview = openMultiview,
                onToggleFullscreen = { immersive = false },
                immersive = true,
                onToggleGuide = { guideVisible = !guideVisible },
                guideVisible = guideVisible,
                onZap = if (!guideVisible) viewModel::zap else null,
                zapTargetName = zapTargetName,
                aspect = aspect,
                onCycleAspect = onCycleAspect,
                tracksLabel = tracksLabel,
                onOpenTracks = { openTracks(null) },
                onEnterPip = enterPip,
                onVideoBounds = onVideoBounds,
                recent = recent.takeUnless { guideVisible },
                modifier = Modifier.fillMaxSize(),
            )
            if (guideVisible) {
                ChannelStrip(
                    state = state,
                    onSelectChannel = viewModel::selectChannel,
                    modifier = Modifier.align(Alignment.BottomStart),
                    // The recent strip hides while the guide is open: its channels lead the guide.
                    recent = recent,
                )
            }
        }
    } else {
        PhonePlayerLayout(
            state = state,
            player = player,
            playing = playing,
            buffering = buffering,
            controlsVisible = controlsShown,
            onOpenSettings = onOpenSettings,
            onRetry = viewModel::retry,
            onWaitForTuner = viewModel::waitForTuner,
            onCancelWait = viewModel::cancelWait,
            onTryNext = { viewModel.zap(1) },
            onSelectChannel = viewModel::selectChannel,
            onOpenMultiview = openMultiview,
            onToggleFullscreen = { immersive = true },
            onZap = viewModel::zap,
            zapTargetName = zapTargetName,
            aspect = aspect,
            onCycleAspect = onCycleAspect,
            tracksLabel = tracksLabel,
            onOpenTracks = { openTracks(null) },
            onEnterPip = enterPip,
            onVideoBounds = onVideoBounds,
            recent = recent,
            modifier = interactions,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhonePlayerLayout(
    state: PlayerUiState,
    player: Player,
    playing: Boolean,
    buffering: Boolean,
    controlsVisible: Boolean,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    onWaitForTuner: () -> Unit,
    onCancelWait: () -> Unit,
    onTryNext: () -> Unit,
    onSelectChannel: (Int) -> Unit,
    onOpenMultiview: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onZap: (Int) -> Unit,
    zapTargetName: (Int) -> String?,
    aspect: AspectMode,
    onCycleAspect: () -> Unit,
    tracksLabel: String?,
    onOpenTracks: () -> Unit,
    onEnterPip: (() -> Unit)?,
    onVideoBounds: (Rect) -> Unit,
    recent: RecentStripActions,
    modifier: Modifier = Modifier,
) {
    val sheetPeek = 300.dp
    val sheetState = rememberBottomSheetScaffoldState()
    BottomSheetScaffold(
        scaffoldState = sheetState,
        sheetPeekHeight = sheetPeek,
        sheetContainerColor = MaterialTheme.colorScheme.surface,
        containerColor = Color.Black,
        sheetContent = {
            PlayerSidebar(
                state = state,
                isTv = false,
                onSelectChannel = onSelectChannel,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        modifier = modifier,
    ) { padding ->
        VideoPane(
            state = state,
            player = player,
            playing = playing,
            buffering = buffering,
            controlsVisible = controlsVisible,
            onOpenSettings = onOpenSettings,
            onRetry = onRetry,
            onWaitForTuner = onWaitForTuner,
            onCancelWait = onCancelWait,
            onTryNext = onTryNext,
            onOpenMultiview = onOpenMultiview,
            onToggleFullscreen = onToggleFullscreen,
            immersive = false,
            onToggleGuide = null,
            guideVisible = false,
            onZap = onZap,
            zapTargetName = zapTargetName,
            aspect = aspect,
            onCycleAspect = onCycleAspect,
            tracksLabel = tracksLabel,
            onOpenTracks = onOpenTracks,
            onEnterPip = onEnterPip,
            onVideoBounds = onVideoBounds,
            recent = recent,
            compact = true,
            // Edge-to-edge: keep the picture and its buttons clear of the status bar
            // and the camera cutout.
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(bottom = sheetPeek)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        )
    }
}

@Composable
private fun VideoPane(
    state: PlayerUiState,
    player: Player,
    playing: Boolean,
    buffering: Boolean,
    controlsVisible: Boolean,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    onWaitForTuner: () -> Unit,
    onCancelWait: () -> Unit = {},
    errorFocus: FocusRequester? = null,
    onTryNext: () -> Unit,
    onOpenMultiview: () -> Unit,
    onToggleFullscreen: (() -> Unit)?,
    immersive: Boolean,
    onToggleGuide: (() -> Unit)?,
    guideVisible: Boolean,
    multiviewFocusRequester: FocusRequester? = null,
    onZap: ((Int) -> Unit)? = null,
    zapTargetName: (Int) -> String? = { null },
    aspect: AspectMode = AspectMode.AUTO,
    onCycleAspect: () -> Unit = {},
    /** The Audio / Subtitles / Quality button's text; null hides it (nothing to choose). */
    tracksLabel: String? = null,
    onOpenTracks: () -> Unit = {},
    /** The PiP button; null hides it (TV, or a phone without PiP). */
    onEnterPip: (() -> Unit)? = null,
    onVideoBounds: ((Rect) -> Unit)? = null,
    recent: RecentStripActions? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val hasRecent = recent != null && recent.channels.isNotEmpty()
    val message = lineupBlocksPicture(state) || state.waitingForTuner || state.playbackError != null
    // A portrait phone has no room for a message and the strip together: the message wins.
    val stripShown = controlsVisible && hasRecent && !(compact && message)
    // Elsewhere messages sit above the strip, so its tiles never cover their buttons.
    val overlayBottom = if (stripShown) RecentStripHeight else 0.dp
    // Phone: a vertical stage swipe moves channel (up = next), ticket 08, with a hint
    // showing which way. Suppressed while the guide overlay is open (onZap is null
    // then). TV keeps its D-pad.
    val swipe = rememberZapSwipe(onZap, zapTargetName)
    Box(modifier = modifier.then(swipe.modifier).background(Color.Black)) {
        if (state.streamUrl != null) {
            VideoSurface(
                player = player,
                aspect = aspect,
                showSubtitles = true,
                onVideoBounds = onVideoBounds,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (lineupBlocksPicture(state)) {
            Overlay(bottom = overlayBottom) {
                if (state.loading) {
                    CircularProgressIndicator()
                } else {
                    ErrorCopy(
                        title = "Channel unavailable",
                        body = state.lineupError.orEmpty(),
                    )
                    Button(onClick = onRetry, modifier = Modifier.primaryAction(errorFocus)) { Text("Retry") }
                }
            }
        } else if (state.waitingForTuner) {
            Overlay(bottom = overlayBottom) {
                ErrorCopy(
                    title = "Waiting for a free tuner",
                    body = tunerWaitText(),
                )
                ActionRow {
                    Button(onClick = onRetry, modifier = Modifier.primaryAction(errorFocus)) { Text("Retry now") }
                    OutlinedButton(onClick = onCancelWait) { Text("Cancel") }
                }
            }
        } else if (state.playbackError != null) {
            Overlay(bottom = overlayBottom) {
                ErrorBody(
                    error = state.playbackError!!,
                    gaveUpWaiting = state.tunerWaitGaveUp,
                    primaryFocus = errorFocus,
                    onRetry = onRetry,
                    onOpenSettings = onOpenSettings,
                    onWaitForTuner = onWaitForTuner,
                    onTryNext = onTryNext,
                )
            }
        } else {
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopStart),
            ) {
                PlayerInfoBar(
                    state = state,
                    playing = playing,
                    buffering = buffering,
                    compact = compact,
                    endInset = if (compact) 16.dp else 420.dp,
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Row(
                modifier = Modifier.padding(if (isTvDevice()) 28.dp else 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // On TV, Left from here reaches the recent-channels strip along the bottom.
                OverlayButton(
                    "Multiview",
                    onOpenMultiview,
                    focusRequester = multiviewFocusRequester,
                    left = if (hasRecent) recent?.focus else null,
                )
                OverlayButton("Aspect: ${aspect.label}", onCycleAspect)
                // A portrait phone has little room in this row: the gear opens the same menu.
                tracksLabel?.let { OverlayButton(if (compact) "⚙" else it, onOpenTracks) }
                onToggleGuide?.let { OverlayButton(if (guideVisible) "Hide channels" else "Channels", it) }
                // Picture-in-picture (phone): just its glyph, as the row is already full.
                onEnterPip?.let { enter ->
                    OverlayButton("", enter, contentDescription = "Picture-in-picture") {
                        PipGlyph(size = 16.dp)
                    }
                }
                onToggleFullscreen?.let {
                    // Portrait: ⛶ alone, as in the On Demand player, so the PiP button fits.
                    OverlayButton(if (immersive) "Exit full" else if (compact && onEnterPip != null) "⛶" else "Full screen", it)
                }
            }
        }

        if (recent != null) {
            AnimatedVisibility(
                visible = stripShown,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomStart),
            ) {
                RecentStrip(recent, backTo = multiviewFocusRequester)
            }
        }

        ZapSwipeHint(swipe.hint, modifier = Modifier.align(Alignment.Center))

        // The stream starts before the lineup names the channel: a spinner until it shows.
        if (!lineupBlocksPicture(state) && state.channel == null && !playing && !message) {
            Box(Modifier.align(Alignment.Center)) { CircularProgressIndicator() }
        }

        ChannelNumberBadge(state, modifier = Modifier.align(Alignment.TopEnd).padding(top = if (compact) 64.dp else 90.dp, end = 28.dp))
    }
}

/** "CH 12_" while a number is typed on the remote; "No channel 12" when it matched nothing. */
@Composable
private fun ChannelNumberBadge(state: PlayerUiState, modifier: Modifier = Modifier) {
    val text = state.numberEntry?.let { "CH ${it}_" } ?: state.numberMiss?.let { "No channel $it" } ?: return
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.78f))
            .border(1.dp, Tokens.Line2, RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(
            text,
            color = if (state.numberEntry != null) Tokens.Text1 else Tokens.Text2,
            fontSize = if (state.numberEntry != null) 34.sp else 20.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
        )
    }
}

/**
 * The remote's INFO key (TV): what's on now and next on the channel playing, with their
 * times and descriptions. INFO again, or Back, closes it.
 */
@Composable
private fun ProgrammeInfoPanel(state: PlayerUiState, scroll: ScrollState, modifier: Modifier = Modifier) {
    val channel = state.channel ?: return
    val nowNext = state.nowNext.resolvedFor(channel.epgId, state.now)
    val zone = ZoneId.systemDefault()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.86f), Color.Black.copy(alpha = 0.95f))))
            .padding(start = 40.dp, end = 40.dp, top = 48.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            listOfNotNull(channel.number?.let { "CH $it" }, channel.name).joinToString("  ·  "),
            color = Tokens.Text2,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (nowNext?.now == null && nowNext?.next == null) {
            Text("No guide data for this channel.", color = Tokens.Text3, fontSize = 15.sp)
        }
        // Full descriptions: a long one scrolls (Up/Down) rather than being cut off.
        Column(
            modifier = Modifier.heightIn(max = 320.dp).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            nowNext?.now?.let { ProgrammeInfo("On now", it, zone) }
            nowNext?.next?.let { ProgrammeInfo("Next", it, zone) }
        }
        if (scroll.maxValue in 1 until Int.MAX_VALUE) {
            Text(
                if (scroll.value < scroll.maxValue) "▼ More · Up/Down to read" else "▲ Up to go back",
                color = Tokens.Text3,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun ProgrammeInfo(label: String, programme: Programme, zone: ZoneId) {
    Column(Modifier.widthIn(max = 900.dp)) {
        Text(
            "$label · ${programme.timeRange(zone)}",
            color = Tokens.Text3,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            programme.title,
            color = Tokens.Text1,
            fontSize = 24.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        EpisodeLine(
            programme.isNew,
            programme.episodeLine,
            Tokens.Text1,
            16.sp,
            Modifier.padding(top = 4.dp),
            fontWeight = FontWeight.SemiBold,
        )
        programme.description?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                color = Tokens.Text2,
                fontSize = 15.sp,
                lineHeight = 21.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

private val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

@Composable
private fun OverlayButton(
    text: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    left: FocusRequester? = null,
    /** For a button that is only a glyph. */
    contentDescription: String? = null,
    /** A glyph before [text]. */
    leading: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(if (left != null) Modifier.focusProperties { this.left = left } else Modifier)
            .focusLift(CircleShape, scale = 1.06f)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .border(1.dp, Tokens.Line2, CircleShape)
            .clickable(onClick = onClick)
            .then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)
            .padding(horizontal = if (text.isEmpty()) 12.dp else 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // As tall as a label's line (the body style's), so a glyph-only button matches its neighbours.
        val line = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.takeIf { it.isSp }?.toDp() ?: 24.dp }
        leading?.let { Box(Modifier.height(line), contentAlignment = Alignment.Center) { it() } }
        if (text.isNotEmpty()) {
            Text(text = text, color = Tokens.Text1, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun ErrorBody(
    error: PlaybackError,
    gaveUpWaiting: Boolean,
    primaryFocus: FocusRequester?,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onWaitForTuner: () -> Unit,
    onTryNext: () -> Unit,
) {
    val text = playbackErrorText(error)
    val primary = Modifier.primaryAction(primaryFocus)
    when (error) {
        is PlaybackError.AllTunersBusy -> {
            ErrorCopy(
                title = text.title,
                body = if (gaveUpWaiting) "${text.body} Still no free tuner after ${TUNER_WAIT_LIMIT_SECONDS / 60} minutes." else text.body,
            )
            ActionRow {
                Button(onClick = onRetry, modifier = primary) { Text("Retry") }
                OutlinedButton(onClick = onWaitForTuner) { Text("Wait for a free tuner") }
                OutlinedButton(onClick = onTryNext) { Text("Try next channel") }
            }
        }
        is PlaybackError.RedirectingToPortal -> {
            ErrorCopy(title = text.title, body = text.body)
            error.target?.let { target ->
                Text(
                    text = target,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x66000000))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            ActionRow {
                Button(onClick = onRetry, modifier = primary) { Text("Retry") }
                OutlinedButton(onClick = onTryNext) { Text("Try next channel") }
            }
        }
        PlaybackError.CantPlay -> {
            // Trying again won't change the format: the next channel comes first.
            ErrorCopy(title = text.title, body = text.body)
            ActionRow {
                Button(onClick = onTryNext, modifier = primary) { Text("Try next channel") }
                OutlinedButton(onClick = onRetry) { Text("Retry") }
            }
        }
        PlaybackError.Unreachable, is PlaybackError.Refused -> {
            ErrorCopy(title = text.title, body = text.body)
            ActionRow {
                Button(onClick = onRetry, modifier = primary) { Text("Retry") }
                OutlinedButton(onClick = onOpenSettings) { Text("Open Settings") }
                OutlinedButton(onClick = onTryNext) { Text("Try next channel") }
            }
        }
        PlaybackError.ChannelGone, is PlaybackError.ServerFailed, PlaybackError.KeepsFreezing -> {
            ErrorCopy(title = text.title, body = text.body)
            ActionRow {
                Button(onClick = onRetry, modifier = primary) { Text("Retry") }
                OutlinedButton(onClick = onTryNext) { Text("Try next channel") }
            }
        }
    }
}

/** The first button of an error: the one D-pad focus lands on (TV). */
private fun Modifier.primaryAction(focus: FocusRequester?): Modifier =
    if (focus != null) focusRequester(focus) else this

@Composable
private fun ActionRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

@Composable
private fun ErrorCopy(title: String, body: String) {
    Text(
        text = title,
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        text = body,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun Overlay(bottom: Dp = 0.dp, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Bg.copy(alpha = 0.92f))
            .padding(bottom = bottom),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}
