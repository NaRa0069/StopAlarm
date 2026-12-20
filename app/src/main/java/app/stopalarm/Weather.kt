package app.stopalarm

import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future
import javax.net.ssl.HttpsURLConnection

enum class WeatherVisual { SUN, NIGHT, CLOUD, FOG, RAIN, SNOW, THUNDER, UNKNOWN }
data class WeatherSnapshot(val temperatureC: Double, val localTime: String, val title: String, val visual: WeatherVisual)

object DestinationWeather {
    private const val CACHE_MS = 12 * 60 * 1000L
    private const val MAX_BYTES = 16 * 1024
    private val worker = Executors.newSingleThreadExecutor()
    private data class Entry(val at: Long, val snapshot: WeatherSnapshot)
    private val cache = LinkedHashMap<String, Entry>(16, 0.75f, true)

    fun fetch(lat: Double, lon: Double, done: (WeatherSnapshot?) -> Unit): Future<*> = worker.submit {
        val value = if (lat in -90.0..90.0 && lon in -180.0..180.0) {
            val key = String.format(Locale.US, "latitude=%.3f&longitude=%.3f", lat, lon)
            val cached = cache[key]
            if (cached != null && SystemClock.elapsedRealtime() - cached.at < CACHE_MS) cached.snapshot
            else try {
                request(key)?.also {
                    cache[key] = Entry(SystemClock.elapsedRealtime(), it)
                    if (cache.size > 24) cache.remove(cache.keys.first())
                }
            } catch (_: Exception) { null }
        } else null
        if (!Thread.currentThread().isInterrupted) done(value)
    }

    private fun request(key: String): WeatherSnapshot? {
        val url = URL("https://api.open-meteo.com/v1/forecast?$key&current=temperature_2m,is_day,weather_code&timezone=auto")
        val connection = url.openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 6000
            connection.readTimeout = 6000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode != 200 || connection.contentLength > MAX_BYTES) return null
            val out = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val chunk = ByteArray(2048)
                while (true) {
                    if (Thread.currentThread().isInterrupted) return null
                    val count = input.read(chunk)
                    if (count < 0) break
                    if (out.size() + count > MAX_BYTES) return null
                    out.write(chunk, 0, count)
                }
            }
            return decode(out.toString("UTF-8"))
        } finally { connection.disconnect() }
    }

    internal fun decode(body: String): WeatherSnapshot? {
        val current = JSONObject(body).optJSONObject("current") ?: return null
        val temp = current.optDouble("temperature_2m")
        if (!temp.isFinite()) return null
        val day = current.optInt("is_day", 1) == 1
        val (title, visual) = when (current.optInt("weather_code", -1)) {
            0 -> if (day) "Clear sky" to WeatherVisual.SUN else "Clear night" to WeatherVisual.NIGHT
            1, 2 -> "Partly cloudy" to WeatherVisual.CLOUD
            3 -> "Overcast" to WeatherVisual.CLOUD
            45, 48 -> "Fog" to WeatherVisual.FOG
            51, 53, 55 -> "Drizzle" to WeatherVisual.RAIN
            56, 57, 66, 67 -> "Freezing rain" to WeatherVisual.RAIN
            61, 63, 65 -> "Rain" to WeatherVisual.RAIN
            80, 81, 82 -> "Rain showers" to WeatherVisual.RAIN
            71, 73, 75, 77, 85, 86 -> "Snow" to WeatherVisual.SNOW
            95, 96, 97, 99 -> "Thunderstorm" to WeatherVisual.THUNDER
            else -> "Current conditions" to WeatherVisual.UNKNOWN
        }
        return WeatherSnapshot(temp, current.optString("time", ""), title, visual)
    }
}
