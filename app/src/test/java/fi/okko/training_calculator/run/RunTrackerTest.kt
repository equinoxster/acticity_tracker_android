package fi.okko.training_calculator.run

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTrackerTest {

    private fun fix(lat: Double, lon: Double, tSec: Long, acc: Float = 5f) =
        RawFix(lat, lon, tSec * 1000, acc)

    @Test
    fun rejects_low_accuracy_fixes() {
        val tracker = RunTracker()
        assertFalse(tracker.offer(fix(60.0, 24.0, 0, acc = 30f)))
        assertTrue(tracker.points.isEmpty())
    }

    @Test
    fun first_good_fix_anchors_without_distance() {
        val tracker = RunTracker()
        assertTrue(tracker.offer(fix(60.0, 24.0, 0)))
        assertEquals(1, tracker.points.size)
        assertEquals(0.0, tracker.distanceM, 1e-9)
    }

    @Test
    fun accumulates_straight_line_distance() {
        val tracker = RunTracker()
        assertTrue(tracker.offer(fix(60.0000, 24.0, 0)))
        assertTrue(tracker.offer(fix(60.0002, 24.0, 10)))
        assertTrue(tracker.offer(fix(60.0004, 24.0, 20)))
        assertTrue(tracker.distanceM in 43.0..46.0)
        assertEquals(3, tracker.points.size)
    }

    @Test
    fun rejects_teleports() {
        val tracker = RunTracker()
        assertTrue(tracker.offer(fix(60.0, 24.0, 0)))
        // ~1112 m in 10 s = 111 m/s
        assertFalse(tracker.offer(fix(60.01, 24.0, 10)))
        assertEquals(0.0, tracker.distanceM, 1e-9)
    }

    @Test
    fun standstill_jitter_adds_nothing() {
        val tracker = RunTracker()
        assertTrue(tracker.offer(fix(60.0, 24.0, 0)))
        for (i in 1..5) {
            assertFalse(tracker.offer(fix(60.00002, 24.0, i * 10L)))
        }
        assertEquals(0.0, tracker.distanceM, 1e-9)
        assertEquals(1, tracker.points.size)
    }

    @Test
    fun pause_reset_prevents_distance_jump() {
        val tracker = RunTracker()
        assertTrue(tracker.offer(fix(60.0000, 24.0, 0)))
        assertTrue(tracker.offer(fix(60.0002, 24.0, 10)))
        val distanceBeforePause = tracker.distanceM
        tracker.resetAnchor()
        // 500+ m away after a 10-minute pause: accepted as a new anchor, no distance.
        assertTrue(tracker.offer(fix(60.0047, 24.0, 610)))
        assertEquals(distanceBeforePause, tracker.distanceM, 1e-9)
        assertNull(tracker.currentPaceSecPerKm(610_000))
    }

    @Test
    fun splits_interpolate_km_boundaries() {
        val tracker = RunTracker()
        // Constant ~3.0 m/s northward: 0.00027 deg lat (~30 m) every 10 s, 40 fixes ≈ 1.17 km.
        for (i in 0 until 40) {
            assertTrue(tracker.offer(fix(60.0 + i * 0.00027, 24.0, i * 10L)))
        }
        val splits = tracker.splits()
        assertEquals(1, splits.size)
        assertEquals(1, splits[0].km)
        assertTrue("split was ${splits[0].seconds}s", kotlin.math.abs(splits[0].seconds - 333) <= 5)
    }

    @Test
    fun current_pace_uses_rolling_window() {
        val tracker = RunTracker()
        for (i in 0 until 7) {
            assertTrue(tracker.offer(fix(60.0 + i * 0.00027, 24.0, i * 10L)))
        }
        val pace = tracker.currentPaceSecPerKm(60_000)
        assertTrue("pace was $pace", pace != null && pace in 320.0..347.0)
    }

    @Test
    fun seed_preloads_points_and_distance() {
        val tracker = RunTracker()
        tracker.seed(
            listOf(TrackPoint(60.0, 24.0, 0), TrackPoint(60.0002, 24.0, 10_000)),
            22.2
        )
        tracker.resetAnchor()
        assertEquals(2, tracker.points.size)
        assertEquals(22.2, tracker.distanceM, 1e-9)
        // Next fix far away is a fresh anchor: accepted, no distance jump.
        assertTrue(tracker.offer(fix(60.01, 24.0, 700)))
        assertEquals(22.2, tracker.distanceM, 1e-9)
    }

    @Test
    fun simplification_drops_collinear_points_keeps_corners() {
        val straight = RunTracker()
        for (i in 0 until 20) {
            assertTrue(straight.offer(fix(60.0 + i * 0.0002, 24.0, i * 10L)))
        }
        assertEquals(2, straight.simplified(5.0).size)

        val lShaped = RunTracker()
        var t = 0L
        for (i in 0 until 10) {
            assertTrue(lShaped.offer(fix(60.0 + i * 0.0002, 24.0, t)))
            t += 10
        }
        for (i in 1..10) {
            assertTrue(lShaped.offer(fix(60.0018, 24.0 + i * 0.0004, t)))
            t += 10
        }
        assertEquals(3, lShaped.simplified(5.0).size)
    }

    @Test
    fun tracks_max_observed_speed() {
        val tracker = RunTracker()
        assertTrue(tracker.offer(fix(60.0000, 24.0, 0)))
        assertTrue(tracker.offer(fix(60.0002, 24.0, 10)))  // ~2.2 m/s
        assertTrue(tracker.offer(fix(60.0006, 24.0, 20)))  // ~4.4 m/s
        assertTrue(tracker.maxObservedSpeedMps in 4.0..5.0)
    }
}
