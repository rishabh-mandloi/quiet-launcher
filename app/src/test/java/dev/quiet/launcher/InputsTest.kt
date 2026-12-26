package dev.quiet.launcher

import android.content.Intent
import dev.quiet.launcher.Inputs.Listed
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InputsTest {

    @Test
    fun aConsoleNamesItsSocketWhichKeepsItsOwnId() {
        val ports = Inputs.ports(
            listOf(
                Listed("tv/.Hdmi/HW1", null, "HDMI 1"),
                Listed("tv/.Hdmi/HW2", null, "HDMI 2"),
                Listed("tv/.Hdmi/HDMI2", "tv/.Hdmi/HW2", "PlayStation 5"),
                Listed("tv/.Av/HW3", null, "AV"),
                Listed("tv/.Av/HW4", null, null),
            ),
        )
        assertEquals(
            listOf(
                TvPort("tv/.Hdmi/HW1", "HDMI 1", "1"),
                TvPort("tv/.Hdmi/HW2", "PlayStation 5", "2"),
                TvPort("tv/.Av/HW3", "AV", null),
                TvPort("tv/.Av/HW4", "Input", null),
            ),
            ports,
        )
    }

    /** Behind a soundbar there can be several devices: none of them is "the" one. */
    @Test
    fun severalDevicesOnOneSocketLeaveItsNameAlone() {
        val ports = Inputs.ports(
            listOf(Listed("a", null, "HDMI 1"), Listed("b", "a", "Xbox"), Listed("c", "a", "Blu-ray"), Listed("d", "gone", "Box")),
        )
        assertEquals(listOf(TvPort("a", "HDMI 1", "1"), TvPort("d", "Box", null)), ports)
    }

    @Test
    fun openingAnInputAsksTheTvForThatSocket() {
        val intent = Inputs.intent(TvPort("com.tv/.Hdmi/HW1", "HDMI 1", "1"))
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("content://android.media.tv/passthrough/com.tv%2F.Hdmi%2FHW1", intent.dataString)
    }

    @Test
    fun aTvWithoutInputsShowsNone() {
        assertEquals(emptyList<TvPort>(), Inputs.load(RuntimeEnvironment.getApplication()))
    }
}
