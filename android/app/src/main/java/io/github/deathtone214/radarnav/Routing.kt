package io.github.deathtone214.radarnav

import org.json.JSONObject
import java.util.Locale

data class RStep(
    val type: String,
    val modifier: String?,
    val name: String,
    val exit: Int?,
    val loc: LatLng,
    val distance: Double,
    val text: String,
)

class Route(
    val pts: List<LatLng>,
    val steps: List<RStep>,
    val distance: Double,
    val duration: Double,
    val dest: Place,
) {
    /** Distance along the line at each point. */
    val cum: DoubleArray = DoubleArray(pts.size).also {
        for (i in 1 until pts.size) it[i] = it[i - 1] + Geo.dist(pts[i - 1], pts[i])
    }

    /** Distance along the line of each step's maneuver. */
    val stepAlong: DoubleArray = DoubleArray(steps.size).also { arr ->
        var from = 0
        for ((si, s) in steps.withIndex()) {
            var best = from; var bestD = Double.MAX_VALUE
            val end = if (si == steps.size - 1) pts.size - 1 else minOf(pts.size - 1, from + 4000)
            for (i in from..end) {
                val d = Geo.dist(pts[i], s.loc)
                if (d < bestD) { bestD = d; best = i }
                if (bestD < 1.0) break
            }
            arr[si] = cum[best]
            from = best
        }
    }

    val total: Double get() = cum.lastOrNull() ?: 0.0
}

object Routing {
    fun osrm(from: LatLng, dest: Place): Route {
        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
            from.lon, from.lat, dest.pos.lon, dest.pos.lat,
        )
        val j = JSONObject(Net.get(url))
        if (j.optString("code") != "Ok") throw IllegalStateException(j.optString("message", "No route"))
        val r = j.getJSONArray("routes").getJSONObject(0)
        val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = ArrayList<LatLng>(coords.length())
        for (i in 0 until coords.length()) {
            val c = coords.getJSONArray(i)
            pts.add(LatLng(c.getDouble(1), c.getDouble(0)))
        }
        val steps = ArrayList<RStep>()
        val legs = r.getJSONArray("legs")
        for (l in 0 until legs.length()) {
            val ss = legs.getJSONObject(l).getJSONArray("steps")
            for (i in 0 until ss.length()) {
                val s = ss.getJSONObject(i)
                val m = s.getJSONObject("maneuver")
                val loc = m.getJSONArray("location")
                val type = m.optString("type")
                val mod = if (m.has("modifier")) m.getString("modifier") else null
                val exit = if (m.has("exit")) m.getInt("exit") else null
                val name = s.optString("name").ifBlank { s.optString("ref") }
                steps.add(RStep(type, mod, name, exit, LatLng(loc.getDouble(1), loc.getDouble(0)), s.optDouble("distance"),
                    instruction(type, mod, name, exit, dest.name)))
            }
        }
        return Route(pts, steps, r.optDouble("distance"), r.optDouble("duration"), dest)
    }

    fun instruction(type: String, mod: String?, name: String, exit: Int?, destName: String): String {
        val onto = if (name.isNotBlank()) " onto $name" else ""
        val dir = when (mod) {
            "uturn" -> "Make a U-turn"
            "sharp right" -> "Turn sharp right"
            "right" -> "Turn right"
            "slight right" -> "Bear right"
            "straight" -> "Continue straight"
            "slight left" -> "Bear left"
            "left" -> "Turn left"
            "sharp left" -> "Turn sharp left"
            else -> "Continue"
        }
        val side = when (mod) { "right", "slight right", "sharp right" -> "right"; "left", "slight left", "sharp left" -> "left"; else -> null }
        return when (type) {
            "depart" -> if (name.isNotBlank()) "Head out on $name" else "Start driving"
            "arrive" -> if (side != null) "Arrive at $destName, on the $side" else "Arrive at $destName"
            "roundabout", "rotary" -> if (exit != null) "At the roundabout, take exit $exit$onto" else "Enter the roundabout$onto"
            "exit roundabout", "exit rotary" -> "Exit the roundabout$onto"
            "merge" -> "Merge${if (side != null) " $side" else ""}$onto"
            "on ramp" -> "Take the ramp${if (side != null) " on the $side" else ""}$onto"
            "off ramp" -> "Take the exit${if (side != null) " on the $side" else ""}$onto"
            "fork" -> "Keep ${side ?: "straight"} at the fork$onto"
            "end of road" -> "$dir at the end of the road$onto"
            "new name", "continue" -> if (mod == null || mod == "straight") "Continue$onto" else "$dir$onto"
            else -> "$dir$onto"
        }
    }
}
