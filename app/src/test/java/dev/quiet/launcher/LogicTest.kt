package dev.quiet.launcher

import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {

    // ---- "Opened ..." ------------------------------------------------------------------------

    private fun at(day: Int, hour: Int, minute: Int = 0) =
        ZonedDateTime.of(2026, 1, day, hour, minute, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun ago(from: Long, to: Long) = ago(from, to, ZoneOffset.UTC)

    @Test
    fun agoReadsNaturally() {
        assertEquals("just now", ago(at(5, 10), at(5, 10)))
        assertEquals("59 min ago", ago(at(5, 10), at(5, 10, 59)))
        assertEquals("23 h ago", ago(at(5, 10), at(6, 9, 30)))
        assertEquals("yesterday", ago(at(5, 10), at(6, 10)))
        // 47 hours, but two calendar days.
        assertEquals("2 days ago", ago(at(5, 22), at(7, 21)))
        // The clock was put back.
        assertEquals("just now", ago(at(5, 10), at(4, 10)))
    }

    // ---- Home switch loop guard --------------------------------------------------------------

    private val t0 = 1_800_000_000_000L

    @Test
    fun repeatedFailuresPauseThenRecover() {
        var g = SwitchGuard()
        var now = t0
        repeat(SwitchGuard.MAX_FAILURES) {
            g = g.onGoogleHome(now)
            assertFalse(g.isPaused(now))
            now += 2_000L
        }
        g = g.onGoogleHome(now)
        assertTrue(g.isPaused(now))
        now += SwitchGuard.PAUSE_MS
        assertFalse(g.onGoogleHome(now).isPaused(now))
    }

    @Test
    fun aBurstOfEventsIsNotFailure() {
        var g = SwitchGuard()
        for (i in 0 until 10) g = g.onGoogleHome(t0 + i * 50L)
        assertEquals(SwitchGuard(pending = t0), g)
    }

    @Test
    fun aFastCrashLoopStillPauses() {
        var g = SwitchGuard()
        var now = t0
        while (!g.isPaused(now) && now < t0 + 30_000L) {
            now += 400L
            g = g.onGoogleHome(now)
        }
        assertTrue(g.isPaused(now))
    }

    @Test
    fun aClockThatJumpsBackDoesNotKeepItPaused() {
        val yearAhead = SwitchGuard(pausedUntil = t0 + 365L * 86_400_000L)
        assertFalse(yearAhead.onGoogleHome(t0).isPaused(t0))
        val pendingAhead = SwitchGuard(pending = t0 + 86_400_000L, failures = 2)
        assertEquals(SwitchGuard(pending = t0), pendingAhead.onGoogleHome(t0))
    }

    // ---- Saved lists -------------------------------------------------------------------------

    @Test
    fun missingAppsKeepTheirPlace() {
        val installed = setOf("a", "c", "d")
        // b and x are updating; the user removes c and adds d.
        assertEquals(
            listOf("a", "b", "x", "d"),
            Apps.keepMissing(listOf("a", "b", "x", "c"), listOf("a", "d"), installed),
        )
        assertEquals(listOf("b", "a"), Apps.keepMissing(listOf("b", "a"), listOf("a"), installed))
        assertEquals(emptyList<String>(), Apps.keepMissing(listOf("a"), emptyList(), installed))
    }
}
