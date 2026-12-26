package dev.quiet.launcher

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Quiet's palette: warm neutrals only. The page is a warm charcoal (never pure black, never a
 * colour taken from an app); the one bright surface is "paper", used for whatever has focus.
 * Colour on screen comes from the apps' own icons and nowhere else.
 */
object Palette {
    val Bg = Color(0xFF0F0E0D)
    /** Focused menu row. */
    val Paper = Color(0xFFEFEBE3)
    /** Primary text. */
    val Ink = Color(0xFFF3EFE8)
    /** Secondary text. */
    val Ink2 = Color(0xFFA9A398)
    /** Labels, date. */
    val Ink3 = Color(0xFF746E65)
    /** Text on paper. */
    val InkOnPaper = Color(0xFF151311)
    /** The options menu. */
    val Panel = Color(0xFF1A1816)
    /** Fine edge on panels. */
    val Hairline = Color(0x14FFFFFF)
}

/**
 * Quiet's type: Inter (open licence, assets/licenses/Inter-OFL.txt), one variable font whose
 * optical-size axis picks the cut drawn for each size. Large text is tightly tracked so it
 * reads as set type; small labels are spaced out and set in capitals.
 */
object QuietType {
    /** The focused app's name: the page's headline. */
    val Display = style(60f, FontWeight.SemiBold, tracking = -0.032f)
    /** The line under the headline. */
    val Meta = style(15f, FontWeight.Medium)
    /** Small capitals: date, section names. */
    val Eyebrow = style(11f, FontWeight.SemiBold, tracking = 0.16f)
    /** The time, with figures that don't shift as they change. */
    val Clock = style(15f, FontWeight.Medium, features = "tnum")
    val MenuTitle = style(19f, FontWeight.SemiBold)
    val MenuItem = style(15f, FontWeight.Medium)
    /** Sentences in a panel. */
    val Body = style(15f, FontWeight.Medium).copy(lineHeight = 21.sp)

    @OptIn(ExperimentalTextApi::class)
    private fun style(size: Float, weight: FontWeight, tracking: Float? = null, features: String? = null): TextStyle {
        val family = FontFamily(
            Font(
                R.font.inter,
                weight,
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(weight.weight),
                    FontVariation.Setting("opsz", size.coerceIn(14f, 32f)),
                ),
            ),
        )
        return TextStyle(
            fontFamily = family,
            fontWeight = weight,
            fontSize = size.sp,
            letterSpacing = (tracking ?: interTracking(size)).em,
            fontFeatureSettings = features,
        )
    }

    /** Inter's recommended tracking for a size, in em. */
    private fun interTracking(size: Float): Float = -0.0223f + 0.185f * exp(-0.1745f * size)
}

/**
 * The page background, baked once at screen size: warm charcoal, lit softly from the top left
 * (where the headline sits) like a lamp in a dark room, falling off into a gentle vignette, with
 * a fine monochrome grain. The grain is what keeps a dark screen from looking like flat digital
 * black, and it also dithers the gradient so it never bands. One image, drawn once per frame.
 */
fun bakeBackground(w: Int, h: Int): Bitmap {
    val px = IntArray(w * h)
    // Lamp: a wide soft pool of light above the top-left corner.
    val lx = w * 0.16f
    val ly = -h * 0.20f
    val lr = w * 1.0f
    // Vignette around a point a little above centre.
    val cx = w * 0.5f
    val cy = h * 0.42f
    val vr = sqrt(cx * cx + cy * cy)
    val base = floatArrayOf(15f, 14f, 13f)
    val lit = floatArrayOf(38f, 34f, 30f)
    var seed = 0x2545F491
    fun rnd(): Float {
        seed = seed xor (seed shl 13)
        seed = seed xor (seed ushr 17)
        seed = seed xor (seed shl 5)
        return (seed ushr 8) / 16777216f
    }
    for (y in 0 until h) {
        val dy = y - ly
        val vy = y - cy
        for (x in 0 until w) {
            val dx = x - lx
            var t = (1f - sqrt(dx * dx + dy * dy) / lr).coerceIn(0f, 1f)
            t = t * t * (3f - 2f * t)
            val vx = x - cx
            val dv = sqrt(vx * vx + vy * vy) / vr
            val e = ((dv - 0.55f) / 0.55f).coerceIn(0f, 1f)
            val v = 1f - 0.38f * e * e * (3f - 2f * e)
            // Grain: the same small random offset on all three channels (monochrome).
            val n = (rnd() - rnd()) * 2.6f
            val r = ((base[0] + (lit[0] - base[0]) * t) * v + n + 0.5f).toInt().coerceIn(0, 255)
            val g = ((base[1] + (lit[1] - base[1]) * t) * v + n + 0.5f).toInt().coerceIn(0, 255)
            val b = ((base[2] + (lit[2] - base[2]) * t) * v + n + 0.5f).toInt().coerceIn(0, 255)
            px[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).also { it.prepareToDraw() }
}

/**
 * A band of the background [h] pixels tall starting at [top], opaque at its top edge and clear
 * at its bottom. Drawn over the top of the scrolling tiles it makes them dissolve into the page,
 * pixel for pixel the same as fading the tiles out, but without drawing the whole grid through
 * an offscreen layer on every frame.
 */
fun fadeStrip(bg: Bitmap, top: Int, h: Int): Bitmap? {
    val w = bg.width
    val t = top.coerceIn(0, bg.height)
    val rows = h.coerceAtMost(bg.height - t)
    if (w <= 0 || rows <= 0) return null
    val px = IntArray(w * rows)
    bg.getPixels(px, 0, w, 0, t, w, rows)
    for (y in 0 until rows) {
        // Tiles show through by a smoothstep, not a straight ramp: the edges of a row that has
        // nearly gone don't linger as faint lines at the top of the band.
        val s = (y + 0.5f) / rows
        val a = ((1f - s * s * (3f - 2f * s)) * 255f + 0.5f).toInt().coerceIn(0, 255)
        val row = y * w
        for (x in 0 until w) px[row + x] = (a shl 24) or (px[row + x] and 0x00FFFFFF)
    }
    return Bitmap.createBitmap(px, w, rows, Bitmap.Config.ARGB_8888).also { it.prepareToDraw() }
}
