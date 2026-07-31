package fi.okko.training_calculator.run

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class RawFix(val latDeg: Double, val lonDeg: Double, val epochMs: Long, val accuracyM: Float)

data class TrackPoint(val latDeg: Double, val lonDeg: Double, val epochMs: Long)

data class RunSplit(val km: Int, val seconds: Int)

/**
 * Pure GPS-noise-filtering engine for run/walk tracking. No Android dependencies: the
 * service feeds it fixes; it owns acceptance rules, distance, pace, splits and route
 * simplification. Pauses are handled by the caller via [resetAnchor] — the engine never
 * bridges a gap with distance.
 */
class RunTracker(
    private val maxAccuracyM: Float = 25f,
    private val maxSpeedMps: Double = 10.0,
    private val minMoveFloorM: Double = 5.0
) {
    private val _points = mutableListOf<TrackPoint>()
    val points: List<TrackPoint> get() = _points

    var distanceM: Double = 0.0
        private set
    var maxObservedSpeedMps: Double = 0.0
        private set

    private data class Segment(val meters: Double, val millis: Long, val endEpochMs: Long)

    private val segments = mutableListOf<Segment>()
    private var anchorReset = false

    /** Recovery: preload previously accepted points and their accumulated distance. */
    fun seed(existing: List<TrackPoint>, existingDistanceM: Double) {
        _points.clear()
        segments.clear()
        _points.addAll(existing)
        distanceM = existingDistanceM
        anchorReset = true
    }

    /** After a pause or recovery: the next fix starts a new segment without adding distance. */
    fun resetAnchor() {
        anchorReset = true
    }

    /** Offers a raw fix; returns true when it was accepted as a new track point. */
    fun offer(fix: RawFix): Boolean {
        if (fix.accuracyM > maxAccuracyM) return false
        val last = _points.lastOrNull()
        if (last == null || anchorReset) {
            _points += TrackPoint(fix.latDeg, fix.lonDeg, fix.epochMs)
            anchorReset = false
            return true
        }
        val meters = haversineM(last.latDeg, last.lonDeg, fix.latDeg, fix.lonDeg)
        val millis = fix.epochMs - last.epochMs
        if (millis > 0 && meters / (millis / 1000.0) > maxSpeedMps) return false
        if (meters < maxOf(minMoveFloorM, fix.accuracyM / 2.0)) return false
        _points += TrackPoint(fix.latDeg, fix.lonDeg, fix.epochMs)
        distanceM += meters
        if (millis > 0) {
            val speed = meters / (millis / 1000.0)
            if (speed > maxObservedSpeedMps) maxObservedSpeedMps = speed
            segments += Segment(meters, millis, fix.epochMs)
        }
        return true
    }

    /** Moving pace over segments that ended within the last 30 s; null without movement. */
    fun currentPaceSecPerKm(nowMs: Long): Double? {
        var meters = 0.0
        var millis = 0L
        for (seg in segments) {
            if (seg.endEpochMs >= nowMs - 30_000) {
                meters += seg.meters
                millis += seg.millis
            }
        }
        if (meters <= 0.0) return null
        return (millis / 1000.0) / (meters / 1000.0)
    }

    /** Moving-time seconds per completed kilometer, boundaries linearly interpolated. */
    fun splits(): List<RunSplit> {
        val result = mutableListOf<RunSplit>()
        var cumMeters = 0.0
        var cumMillis = 0.0
        var lastBoundaryMillis = 0.0
        var nextKm = 1
        for (seg in segments) {
            val segEndMeters = cumMeters + seg.meters
            while (segEndMeters >= nextKm * 1000.0) {
                val fraction = (nextKm * 1000.0 - cumMeters) / seg.meters
                val boundaryMillis = cumMillis + seg.millis * fraction
                result += RunSplit(nextKm, Math.round((boundaryMillis - lastBoundaryMillis) / 1000.0).toInt())
                lastBoundaryMillis = boundaryMillis
                nextKm++
            }
            cumMeters = segEndMeters
            cumMillis += seg.millis
        }
        return result
    }

    /** Douglas-Peucker route simplification over the accepted points. */
    fun simplified(toleranceM: Double = 5.0): List<TrackPoint> {
        if (_points.size <= 2) return _points.toList()
        val keep = BooleanArray(_points.size)
        keep[0] = true
        keep[_points.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to _points.size - 1)
        while (stack.isNotEmpty()) {
            val (first, last) = stack.removeLast()
            var maxDist = 0.0
            var index = -1
            for (i in first + 1 until last) {
                val d = perpendicularDistanceM(_points[i], _points[first], _points[last])
                if (d > maxDist) {
                    maxDist = d
                    index = i
                }
            }
            if (index != -1 && maxDist > toleranceM) {
                keep[index] = true
                stack.addLast(first to index)
                stack.addLast(index to last)
            }
        }
        return _points.filterIndexed { i, _ -> keep[i] }
    }

    private fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Point-to-segment distance in meters via a local equirectangular projection. */
    private fun perpendicularDistanceM(p: TrackPoint, a: TrackPoint, b: TrackPoint): Double {
        val mPerDegLat = 110_540.0
        val mPerDegLon = 111_320.0 * cos(Math.toRadians(a.latDeg))
        val bx = (b.lonDeg - a.lonDeg) * mPerDegLon
        val by = (b.latDeg - a.latDeg) * mPerDegLat
        val px = (p.lonDeg - a.lonDeg) * mPerDegLon
        val py = (p.latDeg - a.latDeg) * mPerDegLat
        val segLen2 = bx * bx + by * by
        if (segLen2 == 0.0) return sqrt(px * px + py * py)
        val t = ((px * bx + py * by) / segLen2).coerceIn(0.0, 1.0)
        val dx = px - t * bx
        val dy = py - t * by
        return sqrt(dx * dx + dy * dy)
    }
}
