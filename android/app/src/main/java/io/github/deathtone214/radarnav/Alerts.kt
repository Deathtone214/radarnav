package io.github.deathtone214.radarnav

import org.json.JSONObject
import java.util.Locale

data class WxAlert(
    val id: String,
    val event: String,
    val headline: String,
    val severity: String,
    val area: String,
    val description: String,
    val instruction: String,
    val onRoute: Boolean,
)

object Nws {
    fun at(p: LatLng): List<WxAlert> {
        val url = String.format(Locale.US, "https://api.weather.gov/alerts/active?status=actual&point=%.4f,%.4f", p.lat, p.lon)
        val fs = JSONObject(Net.get(url, "application/geo+json")).getJSONArray("features")
        return (0 until fs.length()).map {
            val pr = fs.getJSONObject(it).getJSONObject("properties")
            WxAlert(
                pr.optString("id"), pr.optString("event"), pr.optString("headline"), pr.optString("severity"),
                pr.optString("areaDesc"), pr.optString("description"), pr.optString("instruction"), false,
            )
        }
    }

    /** Alerts here plus at a few points ahead on the route. */
    fun forTrip(me: LatLng, route: Route?, along: Double): List<WxAlert> {
        val out = LinkedHashMap<String, WxAlert>()
        at(me).forEach { out[it.id] = it }
        if (route != null) {
            var d = along + 25000
            var n = 0
            while (d < route.total && n < 6) {
                val i = route.cum.indexOfFirst { it >= d }.takeIf { it >= 0 } ?: break
                try {
                    at(route.pts[i]).forEach { if (!out.containsKey(it.id)) out[it.id] = it.copy(onRoute = true) }
                } catch (e: Exception) { }
                d += 25000; n++
            }
            try {
                at(route.dest.pos).forEach { if (!out.containsKey(it.id)) out[it.id] = it.copy(onRoute = true) }
            } catch (e: Exception) { }
        }
        val rank = mapOf("Extreme" to 0, "Severe" to 1, "Moderate" to 2, "Minor" to 3)
        return out.values.sortedBy { rank[it.severity] ?: 4 }
    }
}
