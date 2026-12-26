package dev.quiet.launcher

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Makes the Home button open Quiet without touching Google TV's launcher.
 *
 * Google TV ignores the normal "default home app" setting, and disabling its launcher can make
 * the TV loop at boot. So Google's launcher stays enabled, and this service
 * watches for its home screen coming to the front (Home button, boot, leaving an app) and brings
 * Quiet up on top of it. The cost is a brief glimpse of Google's home screen.
 *
 * It only listens to window changes from Google's launcher package (res/xml/home_switch.xml) and
 * reads no screen content. If Quiet keeps failing to come up, it backs off so the TV is never
 * stuck in a loop: Google's home screen simply stays.
 *
 * Turned on in the TV's Accessibility settings, which Quiet points to on first run and from the
 * options of Settings (see HomeSwitchPanel), or with adb (see the README).
 */
class HomeSwitchService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (event.packageName?.toString() != GOOGLE_HOME_PKG) return
        // Only its main home screen; its other screens (deep links, panels) are left alone.
        if (event.className?.toString()?.endsWith(".home.HomeActivity") != true) return

        // Kept in preferences so it survives Quiet's process dying in a crash.
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val before = SwitchGuard(
            pending = prefs.getLong(KEY_PENDING, 0L),
            failures = prefs.getInt(KEY_FAILURES, 0),
            pausedUntil = prefs.getLong(KEY_PAUSED_UNTIL, 0L),
        )
        val now = System.currentTimeMillis()
        val after = before.onGoogleHome(now)
        if (after != before) {
            prefs.edit()
                .putLong(KEY_PENDING, after.pending)
                .putInt(KEY_FAILURES, after.failures)
                .putLong(KEY_PAUSED_UNTIL, after.pausedUntil)
                .commit()
        }
        if (after.isPaused(now)) return

        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        } catch (e: Exception) {
            // Nothing to do: Google's home screen just stays.
        }
    }

    override fun onInterrupt() = Unit

    companion object {
        private const val GOOGLE_HOME_PKG = "com.google.android.apps.tv.launcherx"
        private const val PREFS = "home_switch"
        private const val KEY_PENDING = "pending"
        private const val KEY_FAILURES = "failures"
        private const val KEY_PAUSED_UNTIL = "paused_until"

        /** Whether the switch is on; null if this TV doesn't use Google TV's home screen. */
        fun state(ctx: Context): Boolean? {
            val google = runCatching { ctx.packageManager.getApplicationInfo(GOOGLE_HOME_PKG, 0).enabled }.getOrDefault(false)
            if (!google) return null
            val cr = ctx.contentResolver
            if (Settings.Secure.getInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) return false
            val me = ComponentName(ctx, HomeSwitchService::class.java)
            return Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Called once Quiet has come up and stayed up: the last switch worked. */
        fun markShown(ctx: Context) {
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getLong(KEY_PENDING, 0L) != 0L || prefs.getInt(KEY_FAILURES, 0) != 0) {
                prefs.edit().putLong(KEY_PENDING, 0L).putInt(KEY_FAILURES, 0).apply()
            }
        }
    }
}

/**
 * The loop guard. It only counts real failures: a switch "failed" if Google's home screen comes
 * back while Quiet has still not reported that it came up ([pending] is when that switch began).
 *
 * Times are wall-clock, because they must outlive a reboot. A TV's clock can jump (many start with
 * a wrong date until they are online), so a time that makes no sense is ignored, never waited for.
 */
internal data class SwitchGuard(val pending: Long = 0L, val failures: Int = 0, val pausedUntil: Long = 0L) {

    fun isPaused(now: Long): Boolean = now >= pausedUntil - PAUSE_MS && now < pausedUntil

    /** The state after Google's home screen appears at [now]. Quiet is opened unless it is paused. */
    fun onGoogleHome(now: Long): SwitchGuard {
        if (isPaused(now)) return this
        val since = now - pending
        return when {
            pending == 0L || since < 0L || since >= FAIL_WINDOW_MS -> SwitchGuard(pending = now)
            // One appearance can send several events in a row: that is not Quiet failing.
            since < BURST_MS -> this
            failures + 1 >= MAX_FAILURES -> SwitchGuard(pausedUntil = now + PAUSE_MS)
            else -> SwitchGuard(pending = now, failures = failures + 1)
        }
    }

    companion object {
        const val MAX_FAILURES = 3
        const val BURST_MS = 1_500L
        const val FAIL_WINDOW_MS = 10_000L
        const val PAUSE_MS = 60_000L
    }
}
