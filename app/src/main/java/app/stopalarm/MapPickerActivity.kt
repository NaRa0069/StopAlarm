package app.stopalarm

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.util.Locale

class MapPickerActivity : Activity() {
    companion object {
        const val PICK_DESTINATION = 71
        const val LAT = "map_lat"
        const val LON = "map_lon"
        const val LABEL = "map_label"
        private const val STYLE = "https://tiles.openfreemap.org/styles/liberty"
    }

    private lateinit var palette: GlassTheme
    private var mapView: MapView? = null
    private var map: MapLibreMap? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var confirm: Button
    private var anchor: Destination? = null
    private var loading = false
    private var ready = false
    private var searchId = 0
    private val timeout = Runnable {
        if (!ready) {
            loading = false
            status.text = "The map hasn't loaded. Tap Reload map, or go back to use search or coordinates."
        }
    }

    override fun onCreate(state: Bundle?) {
        palette = GlassTheme.read(this)
        palette.applyNative(this)
        super.onCreate(state)
        val startLat = intent.getDoubleExtra(LAT, Double.NaN)
        val startLon = intent.getDoubleExtra(LON, Double.NaN)
        val validStart = startLat in -90.0..90.0 && startLon in -180.0..180.0
        val startPoint = if (validStart) LatLng(startLat.coerceIn(-85.0, 85.0), startLon) else LatLng(7.85, 80.7)
        val initial = state?.let { LatLng(it.getDouble(LAT, startPoint.latitude), it.getDouble(LON, startPoint.longitude)) } ?: startPoint
        val zoom = state?.getDouble("zoom", if (validStart) 16.0 else 7.0) ?: if (validStart) 16.0 else 7.0
        val initialLabel = intent.getStringExtra(LABEL)
        if (validStart && !initialLabel.isNullOrBlank()) anchor = Destination(initialLabel, TripLogic.Point(startLat, startLon))
        state?.getString("anchorName")?.let {
            anchor = Destination(it, TripLogic.Point(state.getDouble("anchorLat"), state.getDouble("anchorLon")))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = palette.backdrop()
        }
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val s = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(s.left, s.top, s.right, s.bottom)
                insets
            }
        } else root.fitsSystemWindows = true
        fun action(title: String, click: () -> Unit) = Button(this).apply {
            text = title
            isAllCaps = false
            setTextColor(palette.text)
            backgroundTintList = null
            background = palette.button(dp(15), dp(1), false)
            setOnClickListener { click() }
        }
        val nav = LinearLayout(this).apply { setPadding(dp(12), dp(8), dp(12), dp(4)) }
        nav.addView(action("Back") { finish() }, LinearLayout.LayoutParams(0, -2, 1f))
        nav.addView(action("Find a town") { findTown() }, LinearLayout.LayoutParams(0, -2, 2f))
        nav.addView(action("Reload map") { loadStyle() }, LinearLayout.LayoutParams(0, -2, 2f))
        root.addView(nav)
        status = TextView(this).apply {
            text = "Loading map…"
            textSize = 14f
            setTextColor(palette.subtle)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(status)
        val panel = FrameLayout(this)
        root.addView(panel, LinearLayout.LayoutParams(-1, 0, 1f))
        val credit = TextView(this).apply {
            text = "OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors"
            textSize = 11f
            setTextColor(palette.subtle)
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(5), dp(6), dp(5))
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.openstreetmap.org/copyright"))) }
                catch (_: android.content.ActivityNotFoundException) { }
            }
        }
        root.addView(credit)
        confirm = action("Confirm stop") { confirmPoint() }.apply {
            isEnabled = false
            setTextColor(palette.buttonText(true))
            backgroundTintList = null
            background = palette.button(dp(17), dp(1), true)
        }
        root.addView(confirm, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(12), 0, dp(12), dp(6))
        })
        setContentView(root)
        palette.applyBars(this, root)
        try {
            MapLibre.getInstance(applicationContext)
            val view = MapView(this)
            mapView = view
            panel.addView(view, FrameLayout.LayoutParams(-1, -1))
            panel.addView(Pin(), FrameLayout.LayoutParams(-1, -1))
            view.onCreate(state)
            view.addOnDidFailLoadingMapListener {
                loading = false
                if (!ready) {
                    confirm.isEnabled = false
                    status.text = "Map unavailable. Reload it or go back to search or enter coordinates."
                }
            }
            view.addOnDidFinishRenderingMapListener { fully ->
                if (fully && map?.style?.isFullyLoaded == true) {
                    loading = false
                    ready = true
                    handler.removeCallbacks(timeout)
                    confirm.isEnabled = true
                    showPoint()
                }
            }
            view.getMapAsync { m ->
                if (isFinishing || isDestroyed) return@getMapAsync
                map = m
                m.uiSettings.isTiltGesturesEnabled = false
                m.uiSettings.isRotateGesturesEnabled = false
                m.setMinZoomPreference(4.0)
                m.setMaxZoomPreference(19.0)
                m.moveCamera(CameraUpdateFactory.newLatLngZoom(initial, zoom))
                m.addOnCameraIdleListener { if (ready) showPoint() }
                loadStyle()
            }
        } catch (_: RuntimeException) {
            status.text = "This device couldn't open the map. Go back to search or use coordinates."
        } catch (_: LinkageError) {
            status.text = "This device couldn't open the map. Go back to search or use coordinates."
        }
    }

    private fun loadStyle() {
        val m = map ?: return
        if (loading) return
        loading = true
        ready = false
        confirm.isEnabled = false
        status.text = "Loading map…"
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, 14_000)
        m.setStyle(STYLE)
    }

    private fun showPoint() {
        val p = map?.cameraPosition?.target ?: return
        status.text = "Move the map until the pin sits on your stop.\n" +
            String.format(Locale.US, "%.5f, %.5f", p.latitude, p.longitude)
    }

    private fun confirmPoint() {
        if (!ready) return
        val p = map?.cameraPosition?.target ?: return
        val lon = ((p.longitude + 180) % 360 + 360) % 360 - 180
        val point = TripLogic.Point(p.latitude, lon)
        val label = anchor?.takeIf { TripLogic.meters(it.point, point) <= 30 }?.label
            ?: String.format(Locale.US, "Map pin (%.5f, %.5f)", point.lat, point.lon)
        setResult(RESULT_OK, Intent().putExtra(LAT, point.lat).putExtra(LON, point.lon).putExtra(LABEL, label))
        finish()
    }

    private fun findTown() {
        val input = EditText(this).apply { hint = "Town or stop name"; setSingleLine(true); setTextColor(palette.text); setHintTextColor(palette.subtle); setPadding(dp(14), dp(10), dp(14), dp(10)); background = palette.input(dp(14), dp(1)) }
        val dialog = AlertDialog.Builder(this).setTitle("Find a town").setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Search") { _, _ -> lookup(input.text.toString().trim()) }.show()
        palette.styleDialog(this, dialog)
    }

    private fun lookup(query: String) {
        if (query.length < 2 || map == null) return
        val id = ++searchId
        status.text = "Searching…"
        fun finishSearch(results: List<Destination>) {
            if (id != searchId || isDestroyed || isFinishing) return
            searchId++
            if (results.isEmpty()) {
                status.text = "No match for that name. Try a more specific name or move the map by hand."
                return
            }
            if (ready) showPoint()
            val dialog = AlertDialog.Builder(this).setTitle("Choose a place")
                .setItems(results.map { it.label }.toTypedArray()) { _, i ->
                    anchor = results[i]
                    val p = results[i].point
                    map?.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 16.0))
                }.setNegativeButton("Cancel", null).show()
            palette.styleDialog(this, dialog)
        }
        handler.postDelayed({ finishSearch(emptyList()) }, 12_000)
        Places.search(this, query) { results -> runOnUiThread { finishSearch(results) } }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()

    // The tip stays exactly at the viewport centre, where the camera target is.
    private inner class Pin : View(this@MapPickerActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outline = Path()
        override fun onDraw(c: Canvas) {
            val x = width / 2f
            val y = height / 2f
            val r = dp(13).toFloat()
            outline.reset()
            outline.moveTo(x, y)
            outline.cubicTo(x - r * .35f, y - r * .7f, x - r, y - r * 1.15f, x - r, y - r * 1.9f)
            outline.cubicTo(x - r, y - r * 3.14f, x + r, y - r * 3.14f, x + r, y - r * 1.9f)
            outline.cubicTo(x + r, y - r * 1.15f, x + r * .35f, y - r * .7f, x, y)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(3).toFloat()
            paint.color = Color.WHITE
            c.drawPath(outline, paint)
            paint.style = Paint.Style.FILL
            paint.color = palette.orange
            c.drawPath(outline, paint)
            paint.color = Color.WHITE
            c.drawCircle(x, y - r * 1.9f, r * .36f, paint)
        }
    }

    override fun onStart() { super.onStart(); mapView?.onStart() }
    override fun onResume() { super.onResume(); mapView?.onResume() }
    override fun onPause() { mapView?.onPause(); super.onPause() }
    override fun onStop() { mapView?.onStop(); super.onStop() }
    override fun onLowMemory() { super.onLowMemory(); mapView?.onLowMemory() }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        mapView?.onDestroy()
        super.onDestroy()
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        mapView?.onSaveInstanceState(out)
        map?.cameraPosition?.let { position ->
            position.target?.let { out.putDouble(LAT, it.latitude); out.putDouble(LON, it.longitude) }
            out.putDouble("zoom", position.zoom)
        }
        anchor?.let {
            out.putString("anchorName", it.label)
            out.putDouble("anchorLat", it.point.lat)
            out.putDouble("anchorLon", it.point.lon)
        }
    }
}
