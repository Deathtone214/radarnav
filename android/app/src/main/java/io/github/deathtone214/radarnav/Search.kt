package io.github.deathtone214.radarnav

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object Search {
    /** Type-ahead suggestions (Photon), biased to the current location. */
    fun photon(q: String, near: LatLng?): List<Place> {
        val bias = if (near != null) String.format(Locale.US, "&lat=%.4f&lon=%.4f", near.lat, near.lon) else ""
        val j = JSONObject(Net.get("https://photon.komoot.io/api/?q=${Net.enc(q)}&limit=8&lang=en$bias"))
        val fs = j.getJSONArray("features")
        val out = ArrayList<Place>()
        for (i in 0 until fs.length()) {
            val f = fs.getJSONObject(i)
            val p = f.getJSONObject("properties")
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val cc = p.optString("countrycode")
            if (cc.isNotEmpty() && cc != "US") continue
            val street = listOf(p.optString("housenumber"), p.optString("street")).filter { it.isNotBlank() }.joinToString(" ")
            val nm = p.optString("name")
            val title = when {
                nm.isNotBlank() -> nm
                street.isNotBlank() -> street
                else -> p.optString("city")
            }
            val detail = listOf(if (nm.isNotBlank()) street else "", p.optString("city"), p.optString("state"))
                .filter { it.isNotBlank() && it != title }.joinToString(", ")
            if (title.isBlank()) continue
            out.add(Place(title, detail, LatLng(c.getDouble(1), c.getDouble(0))))
        }
        return out.take(6)
    }

    /** Full address search on submit (Nominatim). */
    fun nominatim(q: String, near: LatLng?): List<Place> {
        val vb = if (near != null) String.format(Locale.US, "&viewbox=%.3f,%.3f,%.3f,%.3f", near.lon - 1, near.lat + 1, near.lon + 1, near.lat - 1) else ""
        val a = JSONArray(Net.get("https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1&limit=6&countrycodes=us$vb&q=${Net.enc(q)}"))
        val out = ArrayList<Place>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val ad = o.optJSONObject("address") ?: JSONObject()
            val street = listOf(ad.optString("house_number"), ad.optString("road")).filter { it.isNotBlank() }.joinToString(" ")
            val nm = o.optString("name")
            val city = listOf("city", "town", "village", "hamlet", "suburb").map { ad.optString(it) }.firstOrNull { it.isNotBlank() } ?: ""
            val title = when {
                nm.isNotBlank() -> nm
                street.isNotBlank() -> street
                else -> o.optString("display_name").substringBefore(",")
            }
            val detail = listOf(if (nm.isNotBlank()) street else "", city, ad.optString("state")).filter { it.isNotBlank() && it != title }.joinToString(", ")
            out.add(Place(title, detail, LatLng(o.getString("lat").toDouble(), o.getString("lon").toDouble())))
        }
        return out
    }
}

object Recents {
    private const val KEY = "recents"

    fun load(ctx: Context): List<Place> {
        val s = ctx.getSharedPreferences("radarnav", Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        return try {
            val a = JSONArray(s)
            (0 until a.length()).map {
                val o = a.getJSONObject(it)
                Place(o.getString("n"), o.optString("d"), LatLng(o.getDouble("lat"), o.getDouble("lon")))
            }
        } catch (e: Exception) { emptyList() }
    }

    fun add(ctx: Context, p: Place) {
        val list = (listOf(p) + load(ctx).filter { Geo.dist(it.pos, p.pos) > 30 }).take(8)
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("n", it.name).put("d", it.detail).put("lat", it.pos.lat).put("lon", it.pos.lon)) }
        ctx.getSharedPreferences("radarnav", Context.MODE_PRIVATE).edit().putString(KEY, a.toString()).apply()
    }
}
