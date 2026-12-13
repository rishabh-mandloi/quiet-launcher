package dev.quiet.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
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
 * Turn on (adb): settings put secure enabled_accessibility_services
 * dev.quiet.launcher/.HomeSwitchService (merge with any existing value, ':'-separated), and
 * settings put secure accessibility_enabled 1.
 */
class HomeSwitchService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (event.packageName?.toString() != GOOGLE_HOME_PKG) return
        // Only its main home screen; its other screens (deep links, panels) are left alone.
        if (event.className?.toString()?.endsWith(".home.HomeActivity") != true) return

        // Loop guard that only counts real failures: a switch "failed" if Quiet never came on
        // screen after it. Kept in preferences so it survives Quiet's process dying in a crash.
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now < prefs.getLong(KEY_PAUSED_UNTIL, 0L)) return
        val pending = prefs.getLong(KEY_PENDING, 0L)
        var failures = prefs.getInt(KEY_FAILURES, 0)
        failures = if (pending != 0L && now - pending < FAIL_WINDOW_MS) failures + 1 else 0
        if (failures >= MAX_FAILURES) {
            prefs.edit().putLong(KEY_PAUSED_UNTIL, now + PAUSE_MS).putInt(KEY_FAILURES, 0).putLong(KEY_PENDING, 0L).commit()
            return
        }
        prefs.edit().putLong(KEY_PENDING, now).putInt(KEY_FAILURES, failures).commit()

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
        private const val MAX_FAILURES = 3
        private const val FAIL_WINDOW_MS = 10_000L
        private const val PAUSE_MS = 60_000L

        /** Called when Quiet is on screen: the last switch worked. */
        fun markShown(ctx: Context) {
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getLong(KEY_PENDING, 0L) != 0L || prefs.getInt(KEY_FAILURES, 0) != 0) {
                prefs.edit().putLong(KEY_PENDING, 0L).putInt(KEY_FAILURES, 0).apply()
            }
        }
    }
}
