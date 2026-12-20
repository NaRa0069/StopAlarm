package app.stopalarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RecordedAlert(val title: String, val detail: String, val time: Long)

object RecentAlerts {
    private fun prefs(c: Context) = c.getSharedPreferences("recent_stop_alerts", Context.MODE_PRIVATE)
    fun read(c: Context): List<RecordedAlert> {
        val arr = try { JSONArray(prefs(c).getString("items", "[]")) }
            catch (_: org.json.JSONException) { JSONArray() }
        return (0 until arr.length()).mapNotNull { index ->
            val o = arr.optJSONObject(index) ?: return@mapNotNull null
            val time = o.optLong("time")
            if (time <= 0L) null else RecordedAlert(o.optString("title"), o.optString("detail"), time)
        }
    }
    fun remember(c: Context, title: String, detail: String) {
        val arr = JSONArray()
        (listOf(RecordedAlert(title, detail, System.currentTimeMillis())) + read(c)).take(30).forEach {
            arr.put(JSONObject().put("title", it.title).put("detail", it.detail).put("time", it.time))
        }
        prefs(c).edit().putString("items", arr.toString()).apply()
    }
    fun clear(c: Context) { prefs(c).edit().remove("items").apply() }
}
