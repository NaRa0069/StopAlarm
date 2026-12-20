package app.stopalarm

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

data class Destination(val label: String, val point: TripLogic.Point)

object Places {
    fun search(context: Context, query: String, done: (List<Destination>) -> Unit) {
        if (!Geocoder.isPresent()) { done(emptyList()); return }
        val geocoder = Geocoder(context.applicationContext, Locale.getDefault())
        fun deliver(addresses: List<Address>) {
            done(addresses.filter { it.hasLatitude() && it.hasLongitude() }.map {
                val point = TripLogic.Point(it.latitude, it.longitude)
                val label = it.getAddressLine(0) ?: it.featureName ?: it.locality ?: query
                Destination(label, point)
            }.distinctBy { it.point })
        }
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                geocoder.getFromLocationName(query, 6, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) = deliver(addresses)
                    override fun onError(errorMessage: String?) = done(emptyList())
                })
            } catch (_: RuntimeException) { done(emptyList()) }
        } else {
            Thread {
                @Suppress("DEPRECATION")
                val found = try {
                    geocoder.getFromLocationName(query, 6).orEmpty()
                } catch (_: IOException) { emptyList() }
                catch (_: RuntimeException) { emptyList() }
                deliver(found)
            }.start()
        }
    }
}

object RecentStops {
    private fun prefs(c: Context) = c.getSharedPreferences("recent_stops", Context.MODE_PRIVATE)
    fun read(c: Context): List<Destination> {
        val arr = try { JSONArray(prefs(c).getString("items", "[]")) }
            catch (_: org.json.JSONException) { JSONArray() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val lat = o.optDouble("lat")
            val lon = o.optDouble("lon")
            if (lat in -90.0..90.0 && lon in -180.0..180.0)
                Destination(o.optString("name", "Destination"), TripLogic.Point(lat, lon))
            else null
        }
    }
    fun remember(c: Context, dest: Destination) {
        val arr = JSONArray()
        (listOf(dest) + read(c).filter { it.point != dest.point }).take(12).forEach {
            arr.put(JSONObject().put("name", it.label).put("lat", it.point.lat).put("lon", it.point.lon))
        }
        prefs(c).edit().putString("items", arr.toString()).apply()
    }
    fun clear(c: Context) { prefs(c).edit().remove("items").apply() }
}
