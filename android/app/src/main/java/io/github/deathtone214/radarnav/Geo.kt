package io.github.deathtone214.radarnav

import kotlin.math.*

data class LatLng(val lat: Double, val lon: Double)

data class Place(val name: String, val detail: String, val pos: LatLng)

object Geo {
    private const val R = 6371008.8

    fun dist(a: LatLng, b: LatLng): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(min(1.0, sqrt(h)))
    }

    fun bearing(a: LatLng, b: LatLng): Double {
        val p1 = Math.toRadians(a.lat); val p2 = Math.toRadians(b.lat)
        val dl = Math.toRadians(b.lon - a.lon)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    /** Web Mercator world pixel coordinates (256 px tiles) at zoom z. */
    fun worldX(lon: Double, z: Int): Double = (lon + 180.0) / 360.0 * 256.0 * (1 shl z)

    fun worldY(lat: Double, z: Int): Double {
        val s = sin(Math.toRadians(lat.coerceIn(-85.0, 85.0)))
        return (0.5 - ln((1 + s) / (1 - s)) / (4 * PI)) * 256.0 * (1 shl z)
    }

    fun lonFromX(x: Double, z: Int): Double = x / (256.0 * (1 shl z)) * 360.0 - 180.0

    fun latFromY(y: Double, z: Int): Double {
        val n = PI - 2.0 * PI * y / (256.0 * (1 shl z))
        return Math.toDegrees(atan(sinh(n)))
    }

    /** Projects p onto segment a-b. Returns (distance in m, fraction 0..1 along the segment). */
    fun project(p: LatLng, a: LatLng, b: LatLng): Pair<Double, Double> {
        val k = cos(Math.toRadians(p.lat)) * 111320.0
        val ax = (a.lon - p.lon) * k; val ay = (a.lat - p.lat) * 110540.0
        val bx = (b.lon - p.lon) * k; val by = (b.lat - p.lat) * 110540.0
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        val t = if (len2 < 1e-6) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
        val cx = ax + t * dx; val cy = ay + t * dy
        return Pair(sqrt(cx * cx + cy * cy), t)
    }

    /** US style distance text for speech: "500 feet", "1.2 miles". */
    fun spoken(m: Double): String {
        val ft = m * 3.28084
        return when {
            ft < 1000 -> "${(ft / 100).roundToInt().coerceAtLeast(1) * 100} feet"
            m < 1609.344 * 0.75 -> "half a mile"
            m < 1609.344 * 1.2 -> "1 mile"
            else -> String.format("%.1f miles", m / 1609.344).replace(".0 ", " ")
        }
    }

    fun short(m: Double): String {
        val mi = m / 1609.344
        return if (mi < 0.1) "${((m * 3.28084) / 50).roundToInt() * 50} ft" else String.format("%.1f mi", mi)
    }
}
