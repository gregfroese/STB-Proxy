package cc.selfhosters.stbproxy

import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import cc.selfhosters.stbproxy.data.epg.ClockFormat
import cc.selfhosters.stbproxy.di.LocalAppContainer
import cc.selfhosters.stbproxy.ui.StbProxyApp
import cc.selfhosters.stbproxy.ui.theme.StbProxyTheme

/**
 * Single activity for phone and Android TV (spec 2.10). Declares both
 * LAUNCHER and LEANBACK_LAUNCHER in the manifest.
 */
class MainActivity : ComponentActivity() {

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
            CompositionLocalProvider(LocalAppContainer provides container) {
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
}
