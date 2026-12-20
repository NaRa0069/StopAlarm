package app.stopalarm

import kotlin.math.*

object TripLogic {
    data class Point(val lat: Double, val lon: Double)
    private val coords = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*[,; ]\s*([+-]?\d+(?:\.\d+)?)\s*$""")
    private val explicitMapPoint = Regex("""(?:[?&]q=|[?&]query=|[?&]ll=|geo:)([+-]?\d+(?:\.\d+)?),([+-]?\d+(?:\.\d+)?)(?:$|[?&#])""", RegexOption.IGNORE_CASE)
    private val mapPlacePoint = Regex("""!3d([+-]?\d+(?:\.\d+)?)!4d([+-]?\d+(?:\.\d+)?)(?:$|[!?#&])""")

    fun point(s: String): Point? {
        val input = s.trim().replace("%2C", ",", ignoreCase = true)
        val m = coords.matchEntire(input)
            ?: if (input.startsWith("https://") || input.startsWith("geo:")) {
                (mapPlacePoint.find(input) ?: explicitMapPoint.find(input))
            } else null
        return m?.let {
            val lat = it.groupValues[1].toDoubleOrNull()
            val lon = it.groupValues[2].toDoubleOrNull()
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) Point(lat, lon) else null
        }
    }

    fun meters(a: Point, b: Point): Double {
        val r = PI / 180
        val dLat = (b.lat - a.lat) * r
        val dLon = (b.lon - a.lon) * r
        val h = sin(dLat/2).pow(2) + cos(a.lat*r) * cos(b.lat*r) * sin(dLon/2).pow(2)
        return 12742000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    data class Fix(val point: Point, val accuracyM: Float, val timeMs: Long)

    // Returns every newly reached selected distance, largest first.
    class Alarm(private val target: Point, radii: IntArray) {
        private val distances = radii.filter { it in 200..5000 }.distinct().sortedDescending()
        private val counts = mutableMapOf<Int, Int>()
        private val sent = mutableSetOf<Int>()
        private val pending = mutableSetOf<Int>()
        private var lastSeen = -1L
        private var lastGood = -1L
        val allSent: Boolean get() = sent.size == distances.size
        fun sentRadii(): Set<Int> = sent.toSet()
        fun pendingRadii(): Set<Int> = pending.toSet()
        fun restore(sentRadii: Set<Int>, pendingRadii: Set<Int>) {
            sent.addAll(sentRadii.filter { it in distances })
            pending.addAll(pendingRadii.filter { it in distances && it !in sent })
        }
        fun markSent(radii: List<Int>) {
            sent.addAll(radii)
            pending.removeAll(radii.toSet())
        }


        fun accept(fix: Fix, nowMs: Long): List<Int> {
            if (allSent || fix.timeMs <= lastSeen) return emptyList()
            val age = nowMs - fix.timeMs
            if (age < 0) {
                counts.clear()
                return emptyList()
            }
            lastSeen = fix.timeMs
            if (age > 12_000 || !fix.accuracyM.isFinite() ||
                fix.accuracyM <= 0 || fix.accuracyM > 65) {
                counts.clear()
                return emptyList()
            }
            if (lastGood >= 0 && fix.timeMs - lastGood > 15_000) counts.clear()
            lastGood = fix.timeMs
            val distance = meters(target, fix.point)
            val reached = distances.filter { it in pending }.toMutableList()
            for (radius in distances) {
                if (radius in sent || radius in pending) continue
                val count = if (distance <= radius) (counts[radius] ?: 0) + 1 else 0
                counts[radius] = count
                if (count >= 2) {
                    pending.add(radius)
                    reached.add(radius)
                }
            }
            return reached
        }
    }
}
