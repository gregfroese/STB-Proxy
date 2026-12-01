package cc.selfhosters.stbproxy.ui.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException

/**
 * Builds the single live-stream player (spec 2.9): progressive-live MPEG-TS over
 * HTTP with **no** `LiveConfiguration`, decoder fallback enabled and **no** FFmpeg
 * extension in v1. The stream is fed by the app's OkHttp data source (so the
 * account Basic rides along); cross-protocol redirects are left disabled by the
 * client (spec 2.6/2.9).
 */
fun buildStreamPlayer(
    context: Context,
    dataSourceFactory: DataSource.Factory,
    handleAudioFocus: Boolean = true,
): ExoPlayer {
    val renderersFactory = DefaultRenderersFactory(context)
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
    val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        .setLoadErrorHandlingPolicy(StreamLoadErrorPolicy())
    val player = ExoPlayer.Builder(context, renderersFactory)
        .setMediaSourceFactory(mediaSourceFactory)
        .build()
    // Multiview runs several players at once: they must not fight over audio
    // focus (the loser is paused and looks "frozen"). There, audio is managed by
    // per-tile volume instead.
    player.setAudioAttributes(AudioAttributes.DEFAULT, handleAudioFocus)
    return player
}

/**
 * The media item for `/play`. The MIME type is intentionally left unset so
 * ExoPlayer sniffs the `0x47` MPEG-TS sync byte (spec 2.9); `.setMimeType(
 * MimeTypes.VIDEO_MP2T)` is a valid determinism knob but would break any
 * HLS-answered stream.
 */
fun mediaItemFor(url: String): MediaItem = MediaItem.Builder()
    .setUri(url)
    .build()

/**
 * The media item for an On Demand session's master playlist: always HLS (ADR 0005),
 * so the MIME type is set and Media3's HLS module takes it whatever the URL says.
 */
fun onDemandMediaItem(url: String): MediaItem = MediaItem.Builder()
    .setUri(url)
    .setMimeType(MimeTypes.APPLICATION_M3U8)
    .build()

/**
 * A playback error's HTTP answer, when it was one: the status and the body Media3
 * kept (an On Demand 410's `{reason}` is in it). Both are null for anything else.
 */
fun httpFailureOf(error: PlaybackException): Pair<Int?, ByteArray?> {
    var cause: Throwable? = (error as? ExoPlaybackException)?.sourceException ?: error.cause
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) return cause.responseCode to cause.responseBody
        cause = cause.cause
    }
    return null to null
}

/**
 * Surfaces a 503 immediately instead of letting the default policy retry it
 * (spec 2.6). Every other error delegates to the default policy.
 */
class StreamLoadErrorPolicy(
    private val delegate: LoadErrorHandlingPolicy = DefaultLoadErrorHandlingPolicy(),
) : LoadErrorHandlingPolicy {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        delegate.getMinimumLoadableRetryCount(dataType)

    override fun getRetryDelayMsFor(
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): Long = if (responseCodeOf(loadErrorInfo.exception) == 503) {
        C.TIME_UNSET
    } else {
        delegate.getRetryDelayMsFor(loadErrorInfo)
    }

    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? =
        delegate.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)
}

/**
 * Distils a Media3 [PlaybackException] into the pure [SourceErrorInfo] the
 * classifier consumes: the HTTP status (if any), a `Location` header for the
 * 302 diagnostic, and Media3's error code (decoder / format failures).
 */
fun classifyPlaybackException(error: PlaybackException): PlaybackError {
    val exo = error as? ExoPlaybackException
    var cause: Throwable? = if (exo?.type == ExoPlaybackException.TYPE_SOURCE) exo.sourceException else error.cause
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            val location = cause.headerFields["Location"]?.firstOrNull()
            return classifySourceError(
                SourceErrorInfo(
                    isHttpResponse = true,
                    responseCode = cause.responseCode,
                    location = location,
                    body = cause.responseBody.takeIf { it.isNotEmpty() }?.toString(Charsets.UTF_8),
                ),
            )
        }
        cause = cause.cause
    }
    return classifySourceError(SourceErrorInfo(errorCode = error.errorCode))
}

private fun responseCodeOf(exception: IOException): Int? {
    var cause: Throwable? = exception
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) return cause.responseCode
        cause = cause.cause
    }
    return null
}
