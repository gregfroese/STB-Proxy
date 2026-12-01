package cc.selfhosters.stbproxy

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.StbProxyApp
import cc.selfhosters.stbproxy.ui.common.LocalPip
import cc.selfhosters.stbproxy.ui.common.PipCoordinator
import cc.selfhosters.stbproxy.ui.common.PipRequest
import cc.selfhosters.stbproxy.ui.theme.StbProxyTheme

/**
 * Single activity for phone and Android TV (spec 2.10). Declares both
 * LAUNCHER and LEANBACK_LAUNCHER in the manifest.
 *
 * Picture-in-picture (phones only): the player screens offer it through [LocalPip].
 * The activity is never recreated by entering or leaving it (manifest `configChanges`),
 * so the player, and its stream, carry on in the small window.
 */
class MainActivity : ComponentActivity() {

    private val pip by lazy {
        PipCoordinator(supported = deviceHasPip(), apply = ::applyPip, enter = ::enterPip)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark: light status/navigation icons whatever the system theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        ClockFormat.is24Hour = DateFormat.is24HourFormat(this)
        val container = (application as StbProxyApplication).container
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container, LocalPip provides pip) {
                StbProxyTheme {
                    StbProxyApp()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The 12/24-hour setting may have changed while the app was in the background.
        ClockFormat.is24Hour = DateFormat.is24HourFormat(this)
    }

    /** Android 8-11 (12+ enters by itself from the params' auto-enter). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) pip.onUserLeaveHint()
    }

    /** A phone or tablet with PiP: never a TV, whose behaviour stays as it was. */
    private fun deviceHasPip(): Boolean {
        val tv = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        return !tv && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    private fun applyPip(request: PipRequest?) {
        // Refused when the viewer has switched PiP off for the app: then leaving stops, as before.
        runCatching { setPictureInPictureParams(pipParams(request)) }
    }

    private fun enterPip(request: PipRequest) {
        runCatching { enterPictureInPictureMode(pipParams(request)) }
    }

    private fun pipParams(request: PipRequest?): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
        if (request != null) {
            builder.setAspectRatio(Rational(request.aspect.numerator, request.aspect.denominator))
            request.sourceRect?.let { builder.setSourceRectHint(Rect(it.left, it.top, it.right, it.bottom)) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(request?.autoEnter == true)
            // Video: resize the picture, don't cross-fade it.
            builder.setSeamlessResizeEnabled(false)
        }
        return builder.build()
    }
}
