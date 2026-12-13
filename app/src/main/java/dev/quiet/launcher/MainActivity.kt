package dev.quiet.launcher

import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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

    private var apps by mutableStateOf<List<LauncherApp>>(emptyList())
    private var favourites by mutableStateOf<List<String>>(emptyList())
    private var opened by mutableStateOf<Map<String, Long>>(emptyMap())
    private var background by mutableStateOf<ImageBitmap?>(null)
    private var homeSignal by mutableIntStateOf(0)
    private var hint by mutableStateOf(false)
    /** All apps are in the user's own order rather than A–Z. */
    private var customOrder by mutableStateOf(false)
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var sounds: UiSounds
    /** Test aid: `--ei quiet_demo N` repeats the app list N times to try scrolling with many apps. */
    private var demo = 1
    private var pausedAt = 0L
    private var launchedAt = 0L

    private val handler = Handler(Looper.getMainLooper())
    private val reloadSoon = Runnable { reload(prune = false) }

    /**
     * One install or update sends several broadcasts in a row (removed, added, replaced...), and
     * the Play Store often updates a few apps back to back: wait for a quiet second, then reload
     * once.
     */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handler.removeCallbacks(reloadSoon)
            handler.postDelayed(reloadSoon, 1_000L)
        }
    }

    /** Test mode (`quiet_demo`) shows made-up copies of apps; nothing about them is saved. */
    private val saving get() = demo <= 1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sounds = UiSounds(this)
        opened = Apps.openedTimes(this)
        hint = !Apps.menuUsed(this)
        demo = intent?.getIntExtra("quiet_demo", 1)?.coerceIn(1, 10) ?: 1

        setContent {
            QuietHome(
                apps = apps,
                favourites = favourites,
                opened = opened,
                background = background,
                homeSignal = homeSignal,
                hint = hint,
                customOrder = customOrder,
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

        // The apps come first: they load on the worker while the background is baked on a
        // thread of its own, so the tiles never wait for the background.
        reload(prune = true)
        val dm = resources.displayMetrics
        Thread({
            val bg = runCatching { bakeBackground(dm.widthPixels, dm.heightPixels) }.getOrNull()
            if (bg != null) runOnUiThread { if (!isDestroyed) background = bg.asImageBitmap() }
        }, "quiet-background").apply { priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already home: back to the top. Coming home from an app keeps your
        // place instead. With the Home switch, Google's home screen flashes up in between, so
        // "already home" also covers having been on screen a moment ago without opening an app.
        if (!intent.hasCategory(Intent.CATEGORY_HOME)) return
        val now = System.currentTimeMillis()
        val wasHome = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            (now - pausedAt < 2_500L && pausedAt - launchedAt > 1_000L)
        if (wasHome) homeSignal++
    }

    override fun onPause() {
        super.onPause()
        pausedAt = System.currentTimeMillis()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) HomeSwitchService.markShown(this)
    }

    override fun onDestroy() {
        handler.removeCallbacks(reloadSoon)
        unregisterReceiver(packageReceiver)
        executor.shutdown()
        sounds.release()
        super.onDestroy()
    }

    /**
     * Reads the installed apps on the worker. [prune] also forgets the history of apps that are
     * gone; only at start-up, never mid-update (an app is briefly missing while it updates).
     */
    private fun reload(prune: Boolean) {
        if (executor.isShutdown) return
        executor.execute {
            val real = runCatching { Apps.load(applicationContext) }.getOrNull() ?: return@execute
            val favs = Apps.favourites(applicationContext, real)
            if (prune && saving) Apps.pruneOpened(applicationContext, real.mapTo(HashSet()) { it.key })
            val arranged = Apps.hasOrder(applicationContext)
            val list = if (demo <= 1) Apps.arrange(applicationContext, real) else (0 until demo).flatMap { i ->
                real.map { if (i == 0) it else it.copy(key = it.key + "#" + i, label = it.label + " " + (i + 1)) }
            }.sortedWith(compareBy<LauncherApp>({ it.isSettings }, { it.label.lowercase() }))
            runOnUiThread {
                apps = list
                favourites = favs
                customOrder = arranged && demo <= 1
            }
        }
    }

    // ---- HomeActions -------------------------------------------------------------------------

    override fun tick() = sounds.tick()

    override fun menuOpened() {
        if (hint) {
            hint = false
            Apps.markMenuUsed(this)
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
        launchedAt = System.currentTimeMillis()
        if (start(app.intent, "Can't open ${app.label}", options)) {
            val now = System.currentTimeMillis()
            if (saving) Apps.markOpened(this, app.key, now)
            opened = opened + (app.key to now)
        }
    }

    override fun toggleFavourite(app: LauncherApp) {
        favourites = if (app.key in favourites) favourites - app.key else favourites + app.key
        if (saving) Apps.saveFavourites(this, favourites)
    }

    override fun reorder(favouritesRow: Boolean, keys: List<String>) {
        if (favouritesRow) {
            // Anything added while moving (can't happen from the remote, but be safe) stays.
            val list = keys.filter { it in favourites } + favourites.filter { it !in keys }
            favourites = list
            if (saving) Apps.saveFavourites(this, list)
        } else {
            val byKey = apps.associateBy { it.key }
            val placed = keys.mapNotNull { byKey[it] }
            val seen = placed.mapTo(HashSet()) { it.key }
            // An app installed mid-move goes at the end.
            apps = placed + apps.filter { it.key !in seen }
            if (saving) {
                Apps.saveOrder(this, apps.map { it.key })
                customOrder = true
            }
        }
    }

    override fun sortAz() {
        if (saving) Apps.saveOrder(this, null)
        customOrder = false
        apps = apps.sortedWith(compareBy<LauncherApp>({ it.isSettings }, { it.label.lowercase() }))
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

    private fun start(intent: Intent, error: String, options: Bundle? = null): Boolean = try {
        startActivity(intent, options)
        true
    } catch (e: Exception) {
        Toast.makeText(this, error, Toast.LENGTH_SHORT).show()
        false
    }
}
