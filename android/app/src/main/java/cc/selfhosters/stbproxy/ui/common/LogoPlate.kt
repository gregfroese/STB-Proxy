package cc.selfhosters.stbproxy.ui.common

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * The background a channel's logo sits on in a [LogoThumb]. Portal logos are drawn for one
 * or the other: a dark wordmark on a transparent background vanishes on the app's dark
 * surface, a white one on a light plate.
 */
enum class LogoPlate { DARK, LIGHT }

/** Below this share of see-through pixels a logo brings its own background: keep it dark. */
internal const val OWN_BACKGROUND_SHARE = 0.15

/** A pixel this opaque or more counts as the logo's ink. */
private const val INK_ALPHA = 128

/** The two plates' luminance, for the contrast check (#1C1C24 and about #E6E6EA). */
private const val DARK_PLATE_LUMINANCE = 0.0118
private const val LIGHT_PLATE_LUMINANCE = 0.79

/**
 * How much more contrast the light plate must give before a logo leaves the dark one: a
 * coloured logo reads on either, and a row of light plates would glare on the dark app.
 */
internal const val LIGHT_PLATE_MARGIN = 1.5

/**
 * Picks the plate for a logo from its pixels (ARGB, e.g. a small scaled copy): a logo with
 * its own background, or nothing to go on, stays on the dark plate; so does one whose ink
 * (the mostly opaque pixels) reads about as well there. Only ink that is clearly better on
 * light (by the WCAG contrast ratio, [LIGHT_PLATE_MARGIN] times) gets the light plate.
 */
fun logoPlate(pixels: IntArray): LogoPlate {
    if (pixels.isEmpty()) return LogoPlate.DARK
    var ink = 0
    var luminance = 0.0
    for (p in pixels) {
        if ((p ushr 24) and 0xFF < INK_ALPHA) continue
        ink++
        luminance += relativeLuminance(p)
    }
    if (ink == 0) return LogoPlate.DARK
    val seeThrough = 1.0 - ink.toDouble() / pixels.size
    if (seeThrough < OWN_BACKGROUND_SHARE) return LogoPlate.DARK
    val mean = luminance / ink
    return if (contrast(mean, LIGHT_PLATE_LUMINANCE) > LIGHT_PLATE_MARGIN * contrast(mean, DARK_PLATE_LUMINANCE)) LogoPlate.LIGHT else LogoPlate.DARK
}

/** WCAG relative luminance of an ARGB colour (0 black .. 1 white). */
internal fun relativeLuminance(argb: Int): Double {
    fun channel(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel((argb shr 16) and 0xFF) + 0.7152 * channel((argb shr 8) and 0xFF) + 0.0722 * channel(argb and 0xFF)
}

internal fun contrast(a: Double, b: Double): Double = (max(a, b) + 0.05) / (min(a, b) + 0.05)

/** Each logo's plate once it has been looked at, by address, for the life of the app. */
object LogoPlates {
    private val known = java.util.concurrent.ConcurrentHashMap<String, LogoPlate>()
    fun get(url: String): LogoPlate? = known[url]
    fun put(url: String, plate: LogoPlate) {
        known[url] = plate
    }
}
