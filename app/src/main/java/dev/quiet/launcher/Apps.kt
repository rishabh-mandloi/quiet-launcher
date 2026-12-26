package dev.quiet.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.util.DisplayMetrics
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.text.Collator
import kotlin.math.min
import kotlin.math.roundToInt

/** One launchable app, or an input of the TV. [key] is its package name, or the input's id. */
data class LauncherApp(
    val key: String,
    val label: String,
    val intent: Intent,
    /**
     * The app's icon baked at exactly its size on screen, always in the shared rounded-square
     * shape (banner-only TV apps get their banner set into that shape).
     */
    val art: ImageBitmap,
    /** "Video", "Game"... from the app's own declared category, if it gives one. */
    val category: String?,
    val isSystem: Boolean,
    val isSettings: Boolean,
    /** One of the TV's inputs (HDMI 1...) rather than an app. */
    val isInput: Boolean = false,
)

/** Icon size on screen at rest, in dp. */
const val ICON_DP = 88f
/**
 * How much bigger the focused icon is. Art is baked at the focused size, so the icon you're on
 * is drawn 1:1 and sharp; at rest it is drawn scaled down (which stays crisp).
 */
const val FOCUS_SCALE = 1.35f
/** Corner radius of the shared icon shape, as a fraction of its size. */
const val ICON_RADIUS = 0.25f

object Apps {
    private const val PREFS = "quiet"
    private const val KEY_FAVOURITES = "favourites"
    private const val KEY_OPENED = "opened:"
    private const val KEY_ORDER = "order"
    private const val KEY_HIDDEN = "hidden"
    private const val KEY_MENU_USED = "menu_used"
    private const val KEY_HOME_OFFERED = "home_switch_offered"
    private const val KEY_HOME_SEEN = "home_switch_seen"
    private const val SETTINGS_KEY = "quiet.settings"

    /** Seed for Favourites on a fresh install: the usual streaming apps, if present. */
    private val preferred = listOf(
        "com.google.android.youtube.tv",
        "com.netflix.ninja",
        "com.amazon.amazonvideo.livingroom",
        "in.startv.hotstar",
        "com.apple.atve.androidtv.appletv",
        "com.spotify.tv.android",
        "com.liskovsoft.smarttubetv",
        "com.google.android.youtube.tvmusic",
    )

    private class Art(val image: ImageBitmap, val stamp: String)

    /**
     * Baked art from earlier loads, by activity. Baking every icon is the slow part of a load on
     * the TV, and the list is reloaded whenever any app is installed or updated, so an icon is
     * only baked again when its app's files change (an update moves them) or the screen does.
     */
    private val artCache = HashMap<String, Art>()

    @Synchronized
    fun load(ctx: Context): List<LauncherApp> {
        val pm = ctx.packageManager
        val density = ctx.resources.displayMetrics.density
        val iconPx = (ICON_DP * FOCUS_SCALE * density).roundToInt()
        val seen = HashSet<String>()
        val result = ArrayList<LauncherApp>()
        val live = HashSet<String>()

        fun bake(ri: ResolveInfo, ai: ActivityInfo): Art {
            val id = ai.packageName + "/" + ai.name
            val stamp = ai.applicationInfo.sourceDir + "@" + iconPx
            live += id
            artCache[id]?.takeIf { it.stamp == stamp }?.let { return it }
            // Icons are other people's files: one that can't be read or drawn (broken, or far too
            // big) gets the standard icon, rather than taking the whole home screen down with it.
            val own = runCatching {
                val icon = if (ai.iconResource != 0 || ai.applicationInfo.icon != 0) bestIcon(pm, ai) ?: ri.loadIcon(pm) else null
                val banner = if (icon == null) bestBanner(pm, ai) else null
                when {
                    icon != null -> bakeIcon(icon, iconPx)
                    banner != null -> bakeBanner(banner, iconPx)
                    else -> null
                }
            }
            val bmp = own.getOrNull() ?: bakeIcon(pm.defaultActivityIcon, iconPx)
            val art = Art(bmp.asImageBitmap(), stamp)
            // Not kept after a failure, so the next load tries again.
            if (own.isSuccess) artCache[id] = art
            return art
        }

        fun add(ri: ResolveInfo, intent: Intent, settings: Boolean) {
            val ai = ri.activityInfo ?: return
            if (ai.packageName == ctx.packageName) return
            if (!seen.add(ai.packageName)) return
            val app = ai.applicationInfo
            val art = bake(ri, ai)
            result += LauncherApp(
                key = if (settings) SETTINGS_KEY else ai.packageName,
                label = if (settings) "Settings" else ri.loadLabel(pm).toString(),
                intent = intent,
                art = art.image,
                category = categoryName(app.category),
                isSystem = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                isSettings = settings,
            )
        }

        val settingsIntent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        pm.resolveActivity(settingsIntent, 0)?.let { runCatching { add(it, settingsIntent, settings = true) } }

        for (category in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).forEach { ri ->
                val intent = Intent(Intent.ACTION_MAIN)
                    .addCategory(category)
                    .setComponent(ComponentName(ri.activityInfo.packageName, ri.activityInfo.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                // An app that fails outright is left out; the others still show.
                runCatching { add(ri, intent, settings = false) }
            }
        }

        // A TV that can't list its inputs still shows its apps.
        for (port in runCatching { Inputs.load(ctx) }.getOrDefault(emptyList())) {
            val id = "input:" + port.number
            live += id
            val art = artCache[id]?.takeIf { it.stamp == "$iconPx" }
                ?: Art(bakeIcon(InputIcon(port.number), iconPx).asImageBitmap(), "$iconPx").also { artCache[id] = it }
            result += LauncherApp(
                key = "input:" + port.id,
                label = port.label,
                intent = Inputs.intent(port),
                art = art.image,
                category = "Input",
                isSystem = true,
                isSettings = false,
                isInput = true,
            )
        }

        artCache.keys.retainAll(live)
        return result.sortedWith(aToZ())
    }

    /** A–Z as the TV's language sorts it (É with E, not after Z), Settings last. */
    fun aToZ(): Comparator<LauncherApp> =
        compareBy<LauncherApp> { it.isSettings }.thenBy(Collator.getInstance()) { it.label }

    // ---- Favourites and history (small, so plain SharedPreferences) -------------------------

    fun favourites(ctx: Context, apps: List<LauncherApp>, save: Boolean): List<String> {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val installed = apps.mapTo(HashSet()) { it.key }
        val saved = prefs.getString(KEY_FAVOURITES, null)
        if (saved != null) return saved.split("\n").filter { it in installed }
        if (apps.isEmpty()) return emptyList()
        // First run: the usual streaming apps, topped up from A–Z to a short row.
        val seed = preferred.filter { it in installed }.toMutableList()
        for (a in apps) {
            if (seed.size >= 5) break
            if (!a.isSettings && !a.isInput && a.key !in seed) seed += a.key
        }
        if (save) saveFavourites(ctx, seed, installed)
        return seed
    }

    fun saveFavourites(ctx: Context, keys: List<String>, installed: Set<String>) =
        saveKeys(ctx, KEY_FAVOURITES, keys, installed)

    private fun saveKeys(ctx: Context, name: String, keys: List<String>, installed: Set<String>) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getString(name, null).orEmpty().split("\n").filter { it.isNotEmpty() }
        prefs.edit().putString(name, keepMissing(saved, keys, installed).joinToString("\n")).apply()
    }

    /**
     * [keys] plus the [saved] ones whose app isn't [installed] right now, each kept after the app
     * it followed. An app is missing for a while when it is updating or on a drive that is
     * unplugged; saving some other change just then mustn't lose its place.
     */
    internal fun keepMissing(saved: List<String>, keys: List<String>, installed: Set<String>): List<String> {
        val out = keys.toMutableList()
        saved.forEachIndexed { i, key ->
            if (key !in installed && key !in out) {
                val before = saved.subList(0, i).lastOrNull { it in out }
                out.add(if (before == null) 0 else out.indexOf(before) + 1, key)
            }
        }
        return out
    }

    /**
     * All apps in the order the user arranged them, if they have; otherwise as loaded (A–Z).
     * Apps installed since then go at the end, like a new app on a phone.
     */
    fun arrange(ctx: Context, apps: List<LauncherApp>): List<LauncherApp> {
        val saved = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ORDER, null) ?: return apps
        val byKey = apps.associateBy { it.key }
        val ordered = saved.split("\n").mapNotNull { byKey[it] }.distinctBy { it.key }
        val placed = ordered.mapTo(HashSet()) { it.key }
        return ordered + apps.filter { it.key !in placed }
    }

    fun hasOrder(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_ORDER)

    /** Saves the arranged order of All apps. */
    fun saveOrder(ctx: Context, keys: List<String>, installed: Set<String>) =
        saveKeys(ctx, KEY_ORDER, keys, installed)

    /** Back to A–Z. */
    fun clearOrder(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ORDER).apply()
    }

    /** Apps the user has put away: installed, but not shown. */
    fun hidden(ctx: Context): Set<String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_HIDDEN, null).orEmpty()
            .split("\n").filterTo(LinkedHashSet()) { it.isNotEmpty() }

    fun saveHidden(ctx: Context, keys: Set<String>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_HIDDEN, keys.joinToString("\n")).apply()
    }

    fun openedTimes(ctx: Context): Map<String, Long> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
            .filterKeys { it.startsWith(KEY_OPENED) }
            .mapNotNull { (k, v) -> (v as? Long)?.let { k.removePrefix(KEY_OPENED) to it } }
            .toMap()

    fun markOpened(ctx: Context, key: String, at: Long) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_OPENED + key, at).apply()
    }

    /** Forgets when apps that are no longer installed were last opened. */
    fun pruneOpened(ctx: Context, installed: Set<String>) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stale = prefs.all.keys.filter { it.startsWith(KEY_OPENED) && it.removePrefix(KEY_OPENED) !in installed }
        if (stale.isNotEmpty()) prefs.edit().apply { stale.forEach { remove(it) } }.apply()
    }

    fun menuUsed(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_MENU_USED, false)

    fun markMenuUsed(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_MENU_USED, true).apply()
    }

    fun homeSwitchOffered(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HOME_OFFERED, false)

    fun markHomeSwitchOffered(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HOME_OFFERED, true).apply()
    }

    /** Whether the Home switch was on when last looked at; null if never. */
    fun homeSwitchSeen(ctx: Context): Boolean? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.contains(KEY_HOME_SEEN)) prefs.getBoolean(KEY_HOME_SEEN, false) else null
    }

    fun markHomeSwitchSeen(ctx: Context, on: Boolean) {
        if (homeSwitchSeen(ctx) != on) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_HOME_SEEN, on).apply()
        }
    }

    fun packageOf(app: LauncherApp): String? = app.intent.component?.packageName

    // ---- Art ---------------------------------------------------------------------------------

    private fun categoryName(c: Int): String? = when (c) {
        ApplicationInfo.CATEGORY_VIDEO -> "Video"
        ApplicationInfo.CATEGORY_AUDIO -> "Music & audio"
        ApplicationInfo.CATEGORY_GAME -> "Game"
        ApplicationInfo.CATEGORY_IMAGE -> "Photos"
        ApplicationInfo.CATEGORY_SOCIAL -> "Social"
        ApplicationInfo.CATEGORY_NEWS -> "News"
        ApplicationInfo.CATEGORY_MAPS -> "Maps"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
        else -> null
    }

    /** The app's icon at the highest density it ships, so baking down keeps it sharp. */
    private fun bestIcon(pm: PackageManager, ai: ActivityInfo): Drawable? = try {
        val id = ai.iconResource
        if (id == 0) null
        else pm.getResourcesForApplication(ai.applicationInfo)
            .getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null)?.mutate()
    } catch (e: Exception) {
        null
    }

    private fun bestBanner(pm: PackageManager, ai: ActivityInfo): Drawable? = try {
        val id = if (ai.banner != 0) ai.banner else ai.applicationInfo.banner
        if (id == 0) null
        else pm.getResourcesForApplication(ai.applicationInfo)
            .getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null)?.mutate()
    } catch (e: Exception) {
        null
    }

    /**
     * The icon drawn at exactly [px] pixels, so it is shown 1:1 and stays crisp. Every icon ends
     * up in one shared shape, a soft rounded square, so the grid reads as one set of objects:
     * - adaptive icons (most apps) are cut to it;
     * - old icons that fill their square (perhaps with their own corners or a margin) have the
     *   gaps filled with their own background colour, then are cut to it;
     * - round or irregular old icons are set on a light plate of that shape, the way Android
     *   itself shows them.
     */
    private fun bakeIcon(d: Drawable, px: Int): Bitmap {
        val flat = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flat)
        if (d is AdaptiveIconDrawable) {
            // Layers are 108 units with the visible icon the middle 72: 1.5x the icon's size.
            val inset = px / 4
            d.background?.let { it.setBounds(-inset, -inset, px + inset, px + inset); it.draw(canvas) }
            d.foreground?.let { it.setBounds(-inset, -inset, px + inset, px + inset); it.draw(canvas) }
            return shaped(flat)
        }
        drawFitted(d, canvas, 0, 0, px, px)
        // Points a little in from each corner: inside any rounded square (even one with a
        // margin), outside a circle.
        val k = (px * 0.13f).roundToInt()
        val probes = intArrayOf(
            flat.getPixel(k, k), flat.getPixel(px - 1 - k, k),
            flat.getPixel(k, px - 1 - k), flat.getPixel(px - 1 - k, px - 1 - k),
        )
        val plate = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val pc = Canvas(plate)
        if (probes.all { (it ushr 24) > 200 }) {
            pc.drawColor(average(probes))
            pc.drawBitmap(flat, 0f, 0f, null)
        } else {
            pc.drawColor(PLATE)
            val inner = (px * 0.70f).roundToInt()
            val o = (px - inner) / 2
            drawFitted(d, pc, o, o, inner, inner)
        }
        flat.recycle()
        return shaped(plate)
    }

    /**
     * A TV app with no icon, only a wide banner: the banner across the middle of the shared
     * shape, on its own background colour (taken from its left and right edges), so it reads
     * as an icon like the rest.
     */
    private fun bakeBanner(d: Drawable, px: Int): Bitmap {
        val bh = (px * 9f / 16f).roundToInt()
        val flat = Bitmap.createBitmap(px, bh, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, px, bh)
        d.draw(Canvas(flat))
        val i = (px / 40).coerceAtLeast(2)
        val edge = IntArray(10) { n ->
            val y = bh * (n % 5 + 1) / 6
            flat.getPixel(if (n < 5) i else px - 1 - i, y)
        }.filter { (it ushr 24) > 200 }.toIntArray()
        val plate = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val pc = Canvas(plate)
        pc.drawColor(if (edge.isNotEmpty()) average(edge) else PLATE)
        pc.drawBitmap(flat, 0f, ((px - bh) / 2).toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        flat.recycle()
        return shaped(plate)
    }

    /** Light plate for old round icons (a touch warm, like the "paper" of the palette). */
    private const val PLATE = 0xFFF4F1EC.toInt()

    private fun drawFitted(d: Drawable, c: Canvas, x: Int, y: Int, w: Int, h: Int) {
        val iw = d.intrinsicWidth.takeIf { it > 0 } ?: w
        val ih = d.intrinsicHeight.takeIf { it > 0 } ?: h
        val s = min(w / iw.toFloat(), h / ih.toFloat())
        val dw = (iw * s).roundToInt()
        val dh = (ih * s).roundToInt()
        val l = x + (w - dw) / 2
        val t = y + (h - dh) / 2
        d.setBounds(l, t, l + dw, t + dh)
        d.draw(c)
    }

    private fun average(colours: IntArray): Int {
        var r = 0; var g = 0; var b = 0
        for (c in colours) { r += (c shr 16) and 255; g += (c shr 8) and 255; b += c and 255 }
        val n = colours.size
        return (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
    }

    /** [src] cut to the shared rounded square and given its raised look ([src] is recycled). */
    private fun shaped(src: Bitmap): Bitmap {
        val px = src.width
        val r = px * ICON_RADIUS
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(out).drawRoundRect(0f, 0f, px.toFloat(), px.toFloat(), r, r, paint)
        src.recycle()
        outlineIfDark(out, r)
        raise(out, r)
        out.prepareToDraw()
        return out
    }

    /**
     * Makes a flat icon read as a raised object, lit from above: the
     * face is a touch brighter at the top and shaded towards the bottom, and the rim catches
     * light along the top edge and falls into shadow along the bottom, like a bevel. Drawn only
     * on the icon's own pixels, baked once, so it costs nothing to draw.
     */
    private fun raise(b: Bitmap, r: Float) {
        val s = b.width.toFloat()
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
        // Light on the face.
        p.shader = LinearGradient(
            0f, 0f, 0f, s,
            intArrayOf(0x2EFFFFFF, 0x0AFFFFFF, 0x00000000, 0x26000000),
            floatArrayOf(0f, 0.35f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, 0f, s, s, p)
        // The rim: a fine bright edge on top, a fine dark edge underneath.
        val sw = (s * 0.016f).coerceAtLeast(1.5f)
        p.style = Paint.Style.STROKE
        p.strokeWidth = sw
        p.shader = LinearGradient(
            0f, 0f, 0f, s,
            intArrayOf(0x70FFFFFF, 0x14FFFFFF, 0x00000000, 0x38000000),
            floatArrayOf(0f, 0.22f, 0.7f, 1f),
            Shader.TileMode.CLAMP,
        )
        val o = sw / 2f
        c.drawRoundRect(o, o, s - o, s - o, r - o, r - o, p)
    }

    /**
     * Icons whose rim is near black (Netflix's, for one) would sink into the dark page and lose
     * their shape. Those get a faint light hairline just inside the edge.
     */
    private fun outlineIfDark(b: Bitmap, radius: Float) {
        val w = b.width
        val h = b.height
        val i = 3
        val points = listOf(
            w / 4 to i, w / 2 to i, 3 * w / 4 to i,
            w / 4 to h - 1 - i, w / 2 to h - 1 - i, 3 * w / 4 to h - 1 - i,
            i to h / 4, i to h / 2, i to 3 * h / 4,
            w - 1 - i to h / 4, w - 1 - i to h / 2, w - 1 - i to 3 * h / 4,
        )
        val dark = points.count { (x, y) ->
            val c = b.getPixel(x, y)
            val lum = 0.2126f * ((c shr 16) and 255) + 0.7152f * ((c shr 8) and 255) + 0.0722f * (c and 255)
            (c ushr 24) > 200 && lum < 40f
        }
        if (dark < points.size * 2 / 3) return
        val sw = (w / 90f).coerceAtLeast(1f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = sw
            color = Color.argb(40, 255, 255, 255)
        }
        val o = sw / 2f
        Canvas(b).drawRoundRect(o, o, w - o, h - o, radius - o, radius - o, paint)
    }
}
