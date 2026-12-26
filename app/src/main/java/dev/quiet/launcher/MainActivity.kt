package dev.quiet.launcher

import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : ComponentActivity(), HomeActions {

    /** Everything installed, as last loaded; [apps] is what is shown of it. */
    private var loaded: List<LauncherApp> = emptyList()
    private var hiddenKeys: Set<String> = emptySet()
    private var apps by mutableStateOf<List<LauncherApp>>(emptyList())
    private var hiddenApps by mutableStateOf<List<LauncherApp>>(emptyList())
    private var favourites by mutableStateOf<List<String>>(emptyList())
    private var opened by mutableStateOf<Map<String, Long>>(emptyMap())
    private var background by mutableStateOf<ImageBitmap?>(null)
    private var homeSignal by mutableIntStateOf(0)
    private var hint by mutableStateOf(false)
    /** Whether the Home button opens Quiet; null if this TV has no Google TV home screen. */
    private var homeSwitch by mutableStateOf<Boolean?>(null)
    private var homeOffered by mutableStateOf(true)
    /** All apps are in the user's own order rather than A–Z. */
    private var customOrder by mutableStateOf(false)
    /** The time shown on screen (the clock, "Opened 5 min ago"): kept current while visible. */
    private var now by mutableLongStateOf(System.currentTimeMillis())
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var sounds: UiSounds
    /** Test aid: `--ei quiet_demo N` repeats the app list N times to try scrolling with many apps. */
    private var demo = 1
    /** Since boot, not wall-clock: a TV's clock can jump when it gets the time from the network. */
    private var pausedAt = 0L
    private var launchedAt = 0L
    /** The screen the art and background were last baked for. */
    private var bakedWidth = 0
    private var bakedHeight = 0
    private var bakedDensity = 0f

    private val handler = Handler(Looper.getMainLooper())
    private val reloadSoon = Runnable { reload(prune = false) }

    /** On screen, but not for long enough yet to call the Home switch a success. */
    private var settling = false
    private val settled = Runnable { reportShown() }

    /**
     * One install or update sends several broadcasts in a row (removed, added, replaced...), and
     * the Play Store often updates a few apps back to back: wait for a quiet second, then reload
     * once.
     */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Uninstalled, not updating: if it is ever installed again, it should be seen.
            val gone = intent?.data?.schemeSpecificPart
            if (intent?.action == Intent.ACTION_PACKAGE_REMOVED && !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false) &&
                gone in hiddenKeys
            ) {
                hiddenKeys = hiddenKeys - gone!!
                if (saving) Apps.saveHidden(this@MainActivity, hiddenKeys)
            }
            reloadShortly()
        }
    }

    /** A console plugged in or renamed, an input added or hidden: the TV reports these itself. */
    private val inputCallback = object : TvInputManager.TvInputCallback() {
        override fun onInputAdded(inputId: String?) = reloadShortly()
        override fun onInputRemoved(inputId: String?) = reloadShortly()
        override fun onInputUpdated(inputId: String?) = reloadShortly()
        override fun onTvInputInfoUpdated(inputInfo: TvInputInfo?) = reloadShortly()
    }

    private fun reloadShortly() {
        handler.removeCallbacks(reloadSoon)
        handler.postDelayed(reloadSoon, 1_000L)
    }

    /** Every minute, and when the clock, time zone or 12/24-hour setting changes. */
    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            now = System.currentTimeMillis()
        }
    }

    /** Test mode (`quiet_demo`) shows made-up copies of apps; nothing about them is saved. */
    private val saving get() = demo <= 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sounds = UiSounds(this)
        opened = Apps.openedTimes(this)
        hiddenKeys = Apps.hidden(this)
        hint = !Apps.menuUsed(this)
        demo = intent?.getIntExtra("quiet_demo", 1)?.coerceIn(1, 10) ?: 1
        homeSwitch = HomeSwitchService.state(this)
        homeOffered = !saving || Apps.homeSwitchOffered(this)

        setContent {
            QuietHome(
                apps = apps,
                hidden = hiddenApps,
                favourites = favourites,
                opened = opened,
                background = background,
                homeSignal = homeSignal,
                hint = hint,
                customOrder = customOrder,
                homeSwitch = homeSwitch,
                offerHomeSwitch = homeSwitch == false && !homeOffered,
                now = { now },
                actions = this,
            )
        }

        // A launcher has nowhere to go back to: Back returns to the first tile instead.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                homeSignal++
            }
        })

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, packageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        runCatching { getSystemService(TvInputManager::class.java)?.registerCallback(inputCallback, handler) }

        // The apps come first: they load on the worker while the background is baked on a
        // thread of its own, so the tiles never wait for the background.
        bakedDensity = resources.displayMetrics.density
        reload(prune = true)
        bakeBackgroundForScreen()
    }

    /** The TV switched resolution (720p, 1080p, 4K): what was baked for the old screen is wrong. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val density = resources.displayMetrics.density
        if (density != bakedDensity) {
            bakedDensity = density
            reload(prune = false)
        }
        bakeBackgroundForScreen()
    }

    private fun bakeBackgroundForScreen() {
        val w = resources.displayMetrics.widthPixels
        val h = resources.displayMetrics.heightPixels
        if (w == bakedWidth && h == bakedHeight) return
        bakedWidth = w
        bakedHeight = h
        background = null
        Thread({
            val bg = runCatching { bakeBackground(w, h) }.getOrNull()
            if (bg != null) runOnUiThread {
                // Unless the screen changed again meanwhile.
                if (!isDestroyed && w == bakedWidth && h == bakedHeight) background = bg.asImageBitmap()
            }
        }, "quiet-background").apply { priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    override fun onStart() {
        super.onStart()
        now = System.currentTimeMillis()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, timeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Back from the TV's settings, perhaps with the Home switch turned on or off. */
    override fun onResume() {
        super.onResume()
        val on = HomeSwitchService.state(this)
        homeSwitch = on
        // Compared with what was last seen by any run of Quiet: the first press of Home after
        // turning it on starts a new one, as the first was opened as an ordinary app.
        if (on == true && Apps.homeSwitchSeen(this) == false) {
            Toast.makeText(this, "The Home button now opens Quiet", Toast.LENGTH_LONG).show()
        }
        if (on != null) Apps.markHomeSwitchSeen(this, on)
    }

    override fun onStop() {
        unregisterReceiver(timeReceiver)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already home: back to the top. Coming home from an app keeps your
        // place instead. With the Home switch, Google's home screen flashes up in between, so
        // "already home" also covers having been on screen a moment ago without opening an app.
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        val now = SystemClock.elapsedRealtime()
        val wasHome = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            (now - pausedAt < 2_500L && pausedAt - launchedAt > 1_000L)
        if (wasHome) homeSignal++
    }

    override fun onPause() {
        super.onPause()
        pausedAt = SystemClock.elapsedRealtime()
        // Leaving in good order: Quiet did come up. (A crash never gets here.)
        if (settling) reportShown()
    }

    /**
     * Tells the Home switch that Quiet came up, but only once it has lasted a few seconds. If it
     * were told at once, a Quiet that shows and then crashes would count as a success every time,
     * and the switch would reopen it for ever.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !settling) {
            settling = true
            handler.postDelayed(settled, 5_000L)
        }
    }

    private fun reportShown() {
        settling = false
        handler.removeCallbacks(settled)
        HomeSwitchService.markShown(this)
    }

    override fun onDestroy() {
        handler.removeCallbacks(settled)
        handler.removeCallbacks(reloadSoon)
        unregisterReceiver(packageReceiver)
        runCatching { getSystemService(TvInputManager::class.java)?.unregisterCallback(inputCallback) }
        executor.shutdown()
        sounds.release()
        super.onDestroy()
    }

    /**
     * Reads the installed apps on the worker. [prune] also forgets the history of apps that are
     * gone; only at start-up, never mid-update (an app is briefly missing while it updates).
     *
     * Favourites and order are read back on the main thread, where they are also changed, so a
     * slow load can't put back what was there before a change made while it ran.
     */
    private fun reload(prune: Boolean) {
        if (executor.isShutdown) return
        executor.execute {
            val real = runCatching { Apps.load(applicationContext) }.getOrNull()
            runOnUiThread {
                if (!isDestroyed) {
                    if (real != null) show(real, prune)
                    // Nothing on screen yet: a home screen can't stay blank, so try again.
                    else if (apps.isEmpty()) handler.postDelayed(reloadSoon, 3_000L)
                }
            }
        }
    }

    private fun show(real: List<LauncherApp>, prune: Boolean) {
        if (prune && saving) {
            val keys = real.mapTo(HashSet()) { it.key }
            Apps.pruneOpened(this, keys)
            // Uninstalled while Quiet wasn't running. Inputs can be slow to turn up after a start.
            val kept = hiddenKeys.filterTo(LinkedHashSet()) { it in keys || it.startsWith("input:") }
            if (kept != hiddenKeys) {
                hiddenKeys = kept
                Apps.saveHidden(this, kept)
            }
        }
        loaded = real
        // Settings is the way back to hidden apps, so it is never one of them.
        val (away, here) = real.partition { it.key in hiddenKeys && !it.isSettings }
        hiddenApps = away
        favourites = Apps.favourites(this, here, save = saving)
        customOrder = saving && Apps.hasOrder(this)
        apps = if (saving) Apps.arrange(this, here) else (0 until demo).flatMap { i ->
            here.map { if (i == 0) it else it.copy(key = it.key + "#" + i, label = it.label + " " + (i + 1)) }
        }.sortedWith(Apps.aToZ())
    }

    /** What is on screen. Hidden apps count as missing, so their places are kept for their return. */
    private fun installed(): Set<String> = apps.mapTo(HashSet()) { it.key }

    // ---- HomeActions -------------------------------------------------------------------------

    override fun tick() = sounds.tick()

    override fun menuOpened() {
        if (hint) {
            hint = false
            if (saving) Apps.markMenuUsed(this)
        }
    }

    override fun homeSwitchOffered() {
        homeOffered = true
        if (saving) Apps.markHomeSwitchOffered(this)
    }

    override fun openHomeSwitchSettings() {
        fun page(action: String) = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Some TVs have no direct way to that page: the front of Settings is the next best.
        if (!start(page(Settings.ACTION_ACCESSIBILITY_SETTINGS), error = null)) {
            start(page(Settings.ACTION_SETTINGS), "Can't open Settings")
        }
    }

    override fun launch(app: LauncherApp, from: Rect?) {
        sounds.select()
        // The app opens out of its tile.
        val options = from?.takeIf { it.width >= 1f && it.height >= 1f }?.let {
            ActivityOptions.makeScaleUpAnimation(
                window.decorView,
                it.left.roundToInt(),
                it.top.roundToInt(),
                it.width.roundToInt(),
                it.height.roundToInt(),
            ).toBundle()
        }
        if (start(app.intent, "Can't open ${app.label}", options)) {
            val now = System.currentTimeMillis()
            if (saving) Apps.markOpened(this, app.key, now)
            opened = opened + (app.key to now)
        }
    }

    override fun toggleFavourite(app: LauncherApp) {
        favourites = if (app.key in favourites) favourites - app.key else favourites + app.key
        if (saving) Apps.saveFavourites(this, favourites, installed())
    }

    override fun hide(app: LauncherApp) {
        setHidden(hiddenKeys + app.key)
        Toast.makeText(this, "${app.label} is hidden. To bring it back, hold OK on Settings.", Toast.LENGTH_LONG).show()
    }

    override fun unhide(app: LauncherApp) = setHidden(hiddenKeys - app.key)

    private fun setHidden(keys: Set<String>) {
        hiddenKeys = keys
        if (saving) Apps.saveHidden(this, keys)
        show(loaded, prune = false)
    }

    override fun reorder(favouritesRow: Boolean, keys: List<String>) {
        if (favouritesRow) {
            // Anything added while moving (can't happen from the remote, but be safe) stays.
            val list = keys.filter { it in favourites } + favourites.filter { it !in keys }
            favourites = list
            if (saving) Apps.saveFavourites(this, list, installed())
        } else {
            val byKey = apps.associateBy { it.key }
            val placed = keys.mapNotNull { byKey[it] }
            val seen = placed.mapTo(HashSet()) { it.key }
            // An app installed mid-move goes at the end.
            apps = placed + apps.filter { it.key !in seen }
            if (saving) {
                Apps.saveOrder(this, apps.map { it.key }, installed())
                customOrder = true
            }
        }
    }

    override fun sortAz() {
        if (saving) Apps.clearOrder(this)
        customOrder = false
        apps = apps.sortedWith(Apps.aToZ())
    }

    override fun appInfo(app: LauncherApp) {
        val pkg = Apps.packageOf(app) ?: return
        start(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            "App info isn't available",
        )
    }

    override fun uninstall(app: LauncherApp) {
        val pkg = Apps.packageOf(app) ?: return
        start(
            Intent(Intent.ACTION_DELETE, Uri.fromParts("package", pkg, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            "Can't uninstall ${app.label}",
        )
    }

    private fun start(intent: Intent, error: String?, options: Bundle? = null): Boolean = try {
        startActivity(intent, options)
        launchedAt = SystemClock.elapsedRealtime()
        true
    } catch (e: Exception) {
        if (error != null) Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
        false
    }
}
