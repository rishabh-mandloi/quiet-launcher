package dev.quiet.launcher

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class MainActivityTest {

    private val guard get() = RuntimeEnvironment.getApplication().getSharedPreferences("home_switch", 0)

    /** The real activity through its whole life, including a resolution change. */
    @Test
    fun survivesItsLifecycleAndAResolutionChange() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        RuntimeEnvironment.setQualifiers("+w1280dp-h720dp-hdpi")
        c.configurationChange()
        c.pause().stop().restart().start().resume().pause().stop().destroy()
    }

    private val ctx get() = RuntimeEnvironment.getApplication()
    private val me = "dev.quiet.launcher/.HomeSwitchService"

    private fun set(services: String?, enabled: Int) {
        Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, services)
        Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, enabled)
    }

    private fun makeGoogleTv() = shadowOf(ctx.packageManager).installPackage(
        PackageInfo().apply {
            packageName = "com.google.android.apps.tv.launcherx"
            applicationInfo = ApplicationInfo().apply { packageName = "com.google.android.apps.tv.launcherx" }
        },
    )

    /** Pressing Home for the first time starts a second Quiet, which has to know it is news. */
    @Test
    fun saysOnceThatHomeNowOpensQuietEvenFromANewStart() {
        makeGoogleTv()
        Robolectric.buildActivity(MainActivity::class.java).setup().pause()
        assertEquals(null, ShadowToast.getTextOfLatestToast())
        set(me, 1)
        Robolectric.buildActivity(MainActivity::class.java).setup().pause()
        assertEquals("The Home button now opens Quiet", ShadowToast.getTextOfLatestToast())
        ShadowToast.reset()
        Robolectric.buildActivity(MainActivity::class.java).setup().pause()
        assertEquals(null, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun knowsWhetherTheHomeSwitchIsOn() {
        set(me, 1)
        assertEquals("not a Google TV", null, HomeSwitchService.state(ctx))
        makeGoogleTv()
        assertEquals("short name, as adb writes it", true, HomeSwitchService.state(ctx))
        set("other.app/.Service:dev.quiet.launcher/dev.quiet.launcher.HomeSwitchService", 1)
        assertEquals("full name after another service, as Settings writes it", true, HomeSwitchService.state(ctx))
        set("other.app/.Service", 1)
        assertEquals(false, HomeSwitchService.state(ctx))
        set(me, 0)
        assertEquals("accessibility is off altogether", false, HomeSwitchService.state(ctx))
        set(null, 0)
        assertEquals(false, HomeSwitchService.state(ctx))
    }

    @Test
    fun theHomeSwitchIsToldOnlyOnceQuietHasLasted() {
        guard.edit().putLong("pending", 123L).commit()
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        c.windowFocusChanged(true)
        assertEquals("a crash now must still count as a failure", 123L, guard.getLong("pending", 0L))
        c.pause()
        assertEquals(0L, guard.getLong("pending", 0L))
        c.stop().destroy()
    }
}
