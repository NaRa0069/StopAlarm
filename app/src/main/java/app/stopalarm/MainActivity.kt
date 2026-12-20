package app.stopalarm

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.LocationManager
import android.os.*
import android.provider.Settings
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import java.util.concurrent.Future
import kotlin.math.roundToInt
import android.view.*
import android.widget.*

class MainActivity : Activity() {
    private lateinit var palette: GlassTheme
    private val text get() = palette.text
    private val subtle get() = palette.subtle
    private val green get() = palette.accent
    private lateinit var dest: EditText
    private lateinit var stopName: EditText
    private lateinit var boxes: List<CheckBox>
    private lateinit var search: Button
    private lateinit var mapButton: Button
    private lateinit var navButtons: List<TextView>
    private lateinit var pages: List<ScrollView>
    private lateinit var historyList: LinearLayout
    private lateinit var alertList: LinearLayout
    private lateinit var weatherTitle: TextView
    private lateinit var weatherLine: TextView
    private lateinit var weatherArt: GlassWeatherArt
    private var tab = 0
    private var alertHead = Long.MIN_VALUE
    private var weatherVersion = 0
    private var weatherJob: Future<*>? = null
    private var weatherPoint: TripLogic.Point? = null
    private var queuedWeather: Runnable? = null
    private lateinit var livePanel: LinearLayout
    private lateinit var silence: Button
    private var selected: Destination? = null
    private var lookup = 0
    private var searching = false
    private lateinit var begin: Button
    private lateinit var stop: Button
    private lateinit var statusText: TextView
    private lateinit var distanceText: TextView
    private lateinit var errorText: TextView
    private val radii = intArrayOf(300,500,1000,1500,2000,3000)
    private val handler = Handler(Looper.getMainLooper())
    private var nextAfterNotification = 0
    private var seenActive = false
    private var waitingStart = false
    private var startAt = 0L
    private val ticker = object : Runnable {
        override fun run() {
            renderStatus()
            handler.postDelayed(this, 700)
        }
    }
    private fun dp(n: Int): Int = (n * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = GlassTheme.read(this)
        palette.applyNative(this)
        super.onCreate(savedInstanceState)
        TripNotice.setup(this)
        val stage = FrameLayout(this)
        stage.background = palette.backdrop()
        val amber = View(this).apply { background = glow(palette.color(0x75BC754C, 0x66F1BE82), 310) }
        val teal = View(this).apply { background = glow(palette.color(0x656CAFC3, 0x8560BCCA), 310) }
        stage.addView(amber, FrameLayout.LayoutParams(dp(620), dp(620), Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = -dp(340); topMargin = -dp(330)
        })
        stage.addView(teal, FrameLayout.LayoutParams(dp(620), dp(620), Gravity.BOTTOM or Gravity.RIGHT).apply {
            rightMargin = -dp(270); bottomMargin = -dp(290)
        })
        val frame = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stage.addView(frame, FrameLayout.LayoutParams(-1, -1))
        if (Build.VERSION.SDK_INT >= 30) {
            frame.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
        } else frame.fitsSystemWindows = true
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(19), dp(6), dp(19), 0)
        }
        frame.addView(header, LinearLayout.LayoutParams(-1, -2))
        header.addView(TextView(this).apply {
            text = "STOP ALARM  /  TRIP ASSISTANT"
            textSize = 11f
            setTextColor(green)
            setTypeface(null, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val themeSwitch = palette.switchButton(this, ::dp) {
            GlassTheme.save(this, !palette.light)
            recreate()
        }
        header.addView(themeSwitch, LinearLayout.LayoutParams(dp(48), dp(48)))
        val panes = FrameLayout(this)
        frame.addView(panes, LinearLayout.LayoutParams(-1, 0, 1f))
        val content = (0..2).map {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(19), dp(5), dp(19), dp(12))
            }
        }
        pages = content.map { page ->
            ScrollView(this).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                addView(page)
                panes.addView(this, FrameLayout.LayoutParams(-1, -1))
            }
        }
        val nav = LinearLayout(this).apply {
            background = glass(32, palette.color(0x804B5F77, 0xF1FFFFFF), palette.color(0xE62A3549, 0xECD2E6F0))
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        frame.addView(nav, LinearLayout.LayoutParams(-1, dp(62)).apply {
            setMargins(dp(19), dp(3), dp(19), dp(9))
        })
        val icons = arrayOf("⌖", "◷", "♧")
        navButtons = listOf("Trip", "History", "Alerts").mapIndexed { index, title ->
            TextView(this).apply {
                text = icons[index] + "  " + title
                gravity = Gravity.CENTER
                textSize = 14f
                contentDescription = title
                isFocusable = true
                setTypeface(null, Typeface.BOLD)
                setOnClickListener { showTab(index) }
                nav.addView(this, LinearLayout.LayoutParams(0, -1, 1f))
            }
        }
        setContentView(stage)
        palette.applyBars(this, frame)

        val root = content[0]
        label(root, "Ride easy.", 36, text, true, 3)
        label(root, "Pick your stop. We’ll wake you when it’s close.", 14, subtle, false, 14)
        makeWeatherCard(root)
        livePanel = card(root)
        label(livePanel, "Trip status", 16, text, true, 4)
        distanceText = label(livePanel, "", 26, green, true, 2)
        statusText = label(livePanel, "", 14, subtle, false, 5)
        silence = button(livePanel, "Silence alarm", true) {
            if (TripService.status.ringing) startService(Intent(this, TripService::class.java).setAction(TripService.ACTION_SILENCE))
        }
        stop = button(livePanel, "Stop tracking", false) {
            stopService(Intent(this, TripService::class.java))
            waitingStart = false
            error(null)
        }

        val card = card(root)
        label(card, "Trip setup", 21, text, true, 7)
        label(card, "Destination", 15, text, true)
        dest = field(card, "Town, stop name or coordinates")
        val methods = LinearLayout(this)
        card.addView(methods)
        search = actionButton("Search places", false) { searchPlaces(false) }.also {
            methods.addView(it, LinearLayout.LayoutParams(0, dp(49), 1f).apply { marginEnd = dp(5) })
        }
        mapButton = actionButton("Pick on map", false) { openMap() }.also {
            methods.addView(it, LinearLayout.LayoutParams(0, dp(49), 1f))
        }
        label(card, "Choose a search result or paste latitude and longitude.", 13, subtle, false, 7)
        label(card, "Stop name (optional)", 15, text, true)
        stopName = field(card, "e.g. Main bus station")
        label(card, "Alert distances (select one or more)", 15, text, true, 4)
        val firstRow = LinearLayout(this)
        val secondRow = LinearLayout(this)
        card.addView(firstRow); card.addView(secondRow)
        boxes = radii.mapIndexed { index, meters ->
            CheckBox(this).also {
                it.text = formatMeters(meters)
                it.textSize = 13f
                it.setTextColor(text)
                it.buttonTintList = ColorStateList.valueOf(green)
                it.isChecked = meters == 1000 || meters == 300
                val row = if (index < 3) firstRow else secondRow
                row.addView(it, LinearLayout.LayoutParams(0, dp(47), 1f))
            }
        }
        begin = button(card,"Start trip",true) { startTrip(true) }
        errorText = label(card,"",14,palette.error,true)
        errorText.visibility = View.GONE
        val tools = card(root)
        label(tools,"Before you ride",21,text,true)
        label(tools,"Test with your screen locked on a short walk before relying on it. The alert uses straight-line distance; a nearby road may trigger it. Weak GPS, Android sound settings, or stopping the app can prevent alerts.",14,subtle,false,4)
        button(tools,"Test alert",false) { testAlert(true) }
        button(tools,"Android alert settings",false) { openAlertSettings() }
        if (Build.VERSION.SDK_INT >= 34) button(tools,"Lock-screen alarm access",false) { openFullScreenSettings() }
        label(root,"The map and weather need internet. GPS alarms still work offline.",13,subtle,false,5)
        historyList = content[1]
        alertList = content[2]
        if (savedInstanceState != null) {
            dest.setText(savedInstanceState.getString("dest",""))
            stopName.setText(savedInstanceState.getString("name",""))
            savedInstanceState.getIntArray("distances")?.let { saved ->
                boxes.forEachIndexed { index, box -> box.isChecked = radii[index] in saved }
            }
            savedInstanceState.getString("selectedLabel")?.let { value ->
                selected = Destination(value, TripLogic.Point(savedInstanceState.getDouble("selectedLat"), savedInstanceState.getDouble("selectedLon")))
            }
            nextAfterNotification = savedInstanceState.getInt("permissionAction")
            seenActive = savedInstanceState.getBoolean("seenActive")
            waitingStart = savedInstanceState.getBoolean("waitingStart")
            startAt = savedInstanceState.getLong("startAt")
            savedInstanceState.getString("formError")?.let {
                errorText.text = it
                errorText.visibility = View.VISIBLE
            }
        }
        dest.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { queueWeather() }
            override fun afterTextChanged(s: Editable?) {}
        })
        showTab(savedInstanceState?.getInt("tab", 0)?.coerceIn(0,2) ?: 0)
        savedInstanceState?.getIntArray("scroll")?.getOrNull(tab)?.let { y ->
            val currentPage = pages[tab]
            currentPage.post { currentPage.scrollTo(0, y) }
        }
        renderStatus()
        queueWeather()
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("dest",dest.text.toString());out.putString("name",stopName.text.toString())
        out.putInt("tab", tab)
        out.putIntArray("scroll", pages.map { it.scrollY }.toIntArray())
        out.putBoolean("seenActive", seenActive)
        out.putBoolean("waitingStart", waitingStart)
        out.putLong("startAt", startAt)
        if (errorText.visibility == View.VISIBLE) out.putString("formError", errorText.text.toString())
        out.putIntArray("distances", selectedRadii())
        selected?.let {
            out.putString("selectedLabel", it.label)
            out.putDouble("selectedLat", it.point.lat)
            out.putDouble("selectedLon", it.point.lon)
        }
        out.putInt("permissionAction",nextAfterNotification); super.onSaveInstanceState(out)
    }
    override fun onStart() { super.onStart(); handler.post(ticker) }
    override fun onStop() { handler.removeCallbacks(ticker); super.onStop() }
    override fun onDestroy() {
        weatherJob?.cancel(true)
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun renderStatus() {
        val s = TripService.status
        if (s.active) { seenActive = true; waitingStart = false }
        if (waitingStart && SystemClock.elapsedRealtime() - startAt > 4000L) waitingStart = false
        val inTrip = s.active || waitingStart
        begin.isEnabled = !inTrip && !searching
        dest.isEnabled = !inTrip; stopName.isEnabled = !inTrip
        boxes.forEach { it.isEnabled = !inTrip }
        search.isEnabled = !inTrip && !searching
        mapButton.isEnabled = !inTrip && !searching
        livePanel.visibility = if (inTrip || seenActive) View.VISIBLE else View.GONE
        if (tab == 2) refreshAlerts(false)
        silence.visibility = if (s.ringing) View.VISIBLE else View.GONE
        stop.visibility = if (s.active) View.VISIBLE else View.GONE
        distanceText.text = if (s.active) s.remaining?.let { formatMeters(it) + " to stop" } ?: "Trip active"
            else if (waitingStart) "Starting." else if (seenActive) "Trip ended" else "Ready"
        val extra = if (s.active && s.accuracy != null)
            "\nGPS accuracy estimate: ±" + s.accuracy + " m" + (s.fromStart?.let { "\nStraight-line distance from start: " + formatMeters(it) } ?: "")
            else ""
        statusText.text = (if (s.active) s.title + " · " else "") + s.detail + extra
    }

    private fun startTrip(ask: Boolean) {
        error(null)
        val query = dest.text.toString().trim()
        if (query.isBlank()) { error("Enter a town, stop name or coordinates."); return }
        val distances = selectedRadii()
        if (distances.isEmpty()) { error("Select at least one alert distance."); return }
        val found = selected?.takeIf { it.label == query }
        val target = found?.point ?: TripLogic.point(query) ?: run { searchPlaces(true); return }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (ask) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION),10)
            else error("Precise location is required. Grant it in Android settings or tap Start trip to try again.")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (ask) askNotice(1) else error("Allow notifications before starting a trip.")
            return
        }
        if (!TripNotice.alertsUsable(this)) {
            error("Turn on sound or vibration in Android alert settings, then run Test alert."); return
        }
        if (!getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            error("Turn on Location in Android settings, then retry."); return
        }
        val intent = Intent(this,TripService::class.java).putExtra("lat",target.lat).putExtra("lon",target.lon)
            .putExtra("name", stopName.text.toString().trim().ifBlank { found?.label ?: "Destination" })
            .putExtra("historyLabel", found?.label ?: stopName.text.toString().trim().ifBlank { query })
            .putExtra("distances", distances)
        try {
            startForegroundService(intent); waitingStart = true; startAt = SystemClock.elapsedRealtime()
            renderStatus()
            pages[0].smoothScrollTo(0, 0)
        } catch (_: RuntimeException) {
            waitingStart = false; error("Android could not start the trip. Keep Stop Alarm open and try again.")
        }
    }


    @Suppress("DEPRECATION")
    private fun openMap() {
        val query = dest.text.toString().trim()
        val existing = selected?.takeIf { it.label == query }
        val point = existing?.point ?: TripLogic.point(query)
        val i = Intent(this, MapPickerActivity::class.java)
        if (point != null) i.putExtra(MapPickerActivity.LAT, point.lat)
            .putExtra(MapPickerActivity.LON, point.lon).putExtra(MapPickerActivity.LABEL, existing?.label ?: query)
        startActivityForResult(i, MapPickerActivity.PICK_DESTINATION)
    }

    @Deprecated("Result callback for the platform Activity")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        if (request != MapPickerActivity.PICK_DESTINATION || result != RESULT_OK || data == null) return
        val lat = data.getDoubleExtra(MapPickerActivity.LAT, Double.NaN)
        val lon = data.getDoubleExtra(MapPickerActivity.LON, Double.NaN)
        if (lat in -90.0..90.0 && lon in -180.0..180.0) {
            choose(Destination(data.getStringExtra(MapPickerActivity.LABEL) ?: "Map pin", TripLogic.Point(lat, lon)))
        }
    }

    private fun selectedRadii() = radii.filterIndexed { index, _ -> boxes[index].isChecked }.toIntArray()

    private fun choose(place: Destination) {
        selected = place
        dest.setText(place.label)
        queueWeather()
        error(null)
    }

    private fun searchPlaces(startAfterPick: Boolean) {
        if (searching) return
        error(null)
        val query = dest.text.toString().trim()
        if (query.length < 2) { error("Enter a town or stop name first."); return }
        TripLogic.point(query)?.let { choose(Destination(query, it)); return }
        if (query.startsWith("https://") || query.startsWith("geo:")) {
            error("This link doesn't contain usable coordinates. Try the stop name or paste coordinates."); return
        }
        searching = true
        val id = ++lookup
        search.text = "Searching."
        renderStatus()
        fun finish(results: List<Destination>) {
            if (isFinishing || isDestroyed || id != lookup) return
            lookup++
            searching = false
            search.text = "Search places"
            renderStatus()
            if (dest.text.toString().trim() != query) return
            if (results.isEmpty()) {
                error("No place found. Check your connection, try a more specific name, or paste coordinates.")
                return
            }
            AlertDialog.Builder(this).setTitle("Choose your destination")
                .setItems(results.map { it.label }.toTypedArray()) { _, i ->
                    choose(results[i])
                    if (startAfterPick) startTrip(true)
                }.setNegativeButton("Cancel", null).show()
        }
        handler.postDelayed({ finish(emptyList()) }, 12_000)
        Places.search(this, query) { results -> runOnUiThread { finish(results) } }
    }

    private fun showTab(page: Int) {
        tab = page
        pages.forEachIndexed { i, view -> view.visibility = if (i == page) View.VISIBLE else View.GONE }
        navButtons.forEachIndexed { i, view ->
            val active = i == page
            view.isSelected = active
            view.setTextColor(if (active) text else subtle)
            view.background = if (active) glass(25, palette.color(0x467EE4DF, 0xE8B3E9DF), palette.color(0x544B7188, 0xD0B6DEEC)) else null
        }
        when (page) {
            1 -> refreshHistory()
            2 -> refreshAlerts(true)
        }
    }

    private fun refreshHistory() {
        historyList.removeAllViews()
        label(historyList, "HISTORY   /   ON THIS DEVICE", 11, green, true, 4)
        label(historyList, "Recent destinations", 31, text, true, 6)
        val recent = RecentStops.read(this)
        val panel = card(historyList)
        if (recent.isEmpty()) {
            label(panel, "No destinations yet", 19, text, true, 4)
            label(panel, "Start a trip and your stop will show up here.", 14, subtle, false)
        } else {
            label(panel, "Tap a stop to use it again.", 14, subtle, false, 6)
            recent.forEach { place ->
                button(panel, place.label, false) {
                    if (TripService.status.active || waitingStart) {
                        Toast.makeText(this,"Stop tracking before choosing another destination.",Toast.LENGTH_SHORT).show()
                    } else { choose(place); showTab(0); pages[0].smoothScrollTo(0, 0) }
                }
            }
            button(historyList, "Clear history", false) {
                AlertDialog.Builder(this).setTitle("Clear recent destinations?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Clear") { _, _ -> RecentStops.clear(this); refreshHistory() }.show()
            }
        }
    }

    private fun refreshAlerts(force: Boolean) {
        val recent = RecentAlerts.read(this)
        val head = recent.firstOrNull()?.time ?: 0L
        if (!force && alertHead == head) return
        alertHead = head
        alertList.removeAllViews()
        label(alertList, "ALERTS   /   ON THIS DEVICE", 11, green, true, 4)
        label(alertList, "Recent notifications", 31, text, true, 6)
        label(alertList, "Stop alarms generated by this app.", 14, subtle, false, 11)
        if (recent.isEmpty()) {
            val empty = card(alertList)
            label(empty, "No stop alarms yet", 19, text, true, 4)
            label(empty, "Trip alarms appear here after you cross a selected distance.", 14, subtle, false)
        }
        val formatter = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
        recent.forEach { item ->
            val panel = card(alertList)
            label(panel, formatter.format(java.util.Date(item.time)), 12, green, true, 5)
            label(panel, item.title, 19, text, true, 5)
            label(panel, item.detail, 14, subtle, false)
        }
        if (recent.isNotEmpty()) button(alertList, "Clear alerts", false) {
            AlertDialog.Builder(this).setTitle("Clear recent alerts?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear") { _, _ -> RecentAlerts.clear(this); refreshAlerts(true) }.show()
        }
    }

    private fun makeWeatherCard(parent: LinearLayout) {
        val hero = FrameLayout(this).apply {
            background = glass(26, palette.color(0x805E839E, 0xF2FFFFFF), palette.color(0x70313D52, 0xD5B5DCEF))
            clipToOutline = true
        }
        parent.addView(hero, LinearLayout.LayoutParams(-1, dp(188)).apply { bottomMargin = dp(12) })
        weatherArt = GlassWeatherArt(this, palette)
        hero.addView(weatherArt, FrameLayout.LayoutParams(-1, -1))
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15),dp(13),dp(12),dp(6))
        }
        hero.addView(details, FrameLayout.LayoutParams(-1,-1).apply { rightMargin = dp(104) })
        label(details, "DESTINATION WEATHER", 10, green, true, 4)
        weatherTitle = label(details, "Not selected", 27, text, true, 3)
        weatherTitle.maxLines = 1
        weatherLine = label(details, "Pick a stop for current conditions.", 13, subtle, false, 4)
        weatherLine.maxLines = 3
        val credit = label(details, "Open-Meteo", 11, green, false, 0)
        credit.contentDescription = "Weather data by Open-Meteo, license"
        credit.setOnClickListener {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/en/licence"))) }
            catch (_: android.content.ActivityNotFoundException) { }
        }
    }

    private fun queueWeather() {
        val input = dest.text.toString().trim()
        val point = selected?.takeIf { it.label == input }?.point ?: TripLogic.point(input)
        if (point == weatherPoint) return
        val version = ++weatherVersion
        weatherPoint = point
        weatherJob?.cancel(true)
        queuedWeather?.let { handler.removeCallbacks(it) }
        weatherArt.visual = WeatherVisual.UNKNOWN
        if (point == null) {
            weatherTitle.text = "Not selected"
            weatherLine.text = "Pick a stop for current conditions."
            return
        }
        weatherTitle.text = "Checking…"
        weatherLine.text = "Current conditions at your destination."
        queuedWeather = Runnable {
            weatherJob = DestinationWeather.fetch(point.lat, point.lon) { report ->
                runOnUiThread {
                    if (isDestroyed || isFinishing || version != weatherVersion) return@runOnUiThread
                    if (report == null) {
                        weatherTitle.text = "Unavailable"
                        weatherLine.text = "Weather needs internet. GPS alarms still work."
                        return@runOnUiThread
                    }
                    weatherArt.visual = report.visual
                    weatherTitle.text = report.temperatureC.roundToInt().toString() + "°C"
                    val time = report.localTime.substringAfter('T', "").take(5)
                    weatherLine.text = report.title + if (time.isBlank()) "  ·  Now" else "\nAs of " + time + " local"
                }
            }
        }.also { handler.postDelayed(it, 650) }
    }

    private fun openFullScreenSettings() {
        if (Build.VERSION.SDK_INT < 34) return
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + packageName)))
        } catch (_: RuntimeException) {
            error("Full-screen alarm settings are not available on this device.")
        }
    }

    private fun askNotice(next: Int) {
        if (Build.VERSION.SDK_INT >= 33) {
            nextAfterNotification = next
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),11)
        }
    }
    private fun testAlert(ask: Boolean) {
        error(null)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (ask) askNotice(2) else error("Allow notifications to test the alert.")
            return
        }
        if (!TripNotice.alertsUsable(this)) {
            error("Stop alerts are muted or disabled. Open Android alert settings.");return
        }
        val manager = TripNotice.manager(this)
        manager.cancel(TripNotice.PREVIEW_ID)
        TripNotice.alert(this,"Stop Alarm test","If you didn't feel or hear this, check your device's vibration, volume, and Do Not Disturb settings.",TripNotice.PREVIEW_ID)
        Toast.makeText(this,"Test alert sent",Toast.LENGTH_SHORT).show()
    }
    private fun openAlertSettings() {
        val i=Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE,packageName).putExtra(Settings.EXTRA_CHANNEL_ID,TripNotice.ALERT)
        startActivity(i)
    }
    override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if (requestCode == 10) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startTrip(true)
            else error("Select Precise location to start. Approximate location can miss your stop.")
        } else if (requestCode == 11) {
            val action = nextAfterNotification; nextAfterNotification = 0
            if (action == 1) startTrip(false) else if (action == 2) testAlert(false)
        }
    }
    private fun error(msg: String?) {
        errorText.text = msg.orEmpty()
        errorText.visibility = if (msg == null) View.GONE else View.VISIBLE
        if (msg != null) Toast.makeText(this,msg,Toast.LENGTH_SHORT).show()
    }

    private fun glow(color: Int, radius: Int) = GradientDrawable().apply {
        gradientType = GradientDrawable.RADIAL_GRADIENT
        gradientRadius = dp(radius).toFloat()
        colors = intArrayOf(color, color and 0xffffff)
    }

    private fun glass(radius: Int, top: Int, bottom: Int) = palette.glass(dp(radius), dp(1), top, bottom)

    private fun card(parent: LinearLayout): LinearLayout = LinearLayout(this).also {
        it.orientation = LinearLayout.VERTICAL
        it.background = glass(24, palette.color(0x704F718A, 0xEDFFFFFF), palette.color(0xD028374B, 0xD6E3F1F7))
        it.setPadding(dp(15),dp(13),dp(15),dp(12))
        parent.addView(it,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) })
    }
    private fun label(parent: LinearLayout, value: String, size:Int, color:Int, bold:Boolean, margin:Int=0): TextView =
        TextView(this).also {
            it.text=value; it.textSize=size.toFloat(); it.setTextColor(color)
            if (bold) it.setTypeface(null,Typeface.BOLD)
            parent.addView(it,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(margin) })
        }
    private fun field(parent: LinearLayout, hintText:String): EditText = EditText(this).also {
        it.hint=hintText;it.contentDescription=hintText;it.setSingleLine(true)
        it.inputType=InputType.TYPE_CLASS_TEXT;it.setTextColor(text);it.setHintTextColor(subtle)
        it.textSize=16f;it.setPadding(dp(11),0,dp(11),0);it.background=glass(13, palette.color(0xAE14243D, 0xFFFFFFFF), palette.color(0x88101D31, 0xEEDBE9F4))
        parent.addView(it,LinearLayout.LayoutParams(-1,dp(48)).apply { bottomMargin=dp(7) })
    }
    private fun actionButton(title: String, primary: Boolean, action: () -> Unit) =
        Button(this).apply {
            text = title
            isAllCaps = false
            textSize = 14f
            setPadding(dp(12), 0, dp(12), 0)
            background = if (primary) glass(17,0xFFD1FFF2.toInt(),0xFF88CCC7.toInt())
                else glass(15, palette.color(0x69486D8A, 0xF5FFFFFF), palette.color(0xAC263A54, 0xD1CCDFF0))
            setTextColor(if (primary) 0xFF10243C.toInt() else this@MainActivity.text)
            setOnClickListener { action() }
        }
    private fun button(parent: LinearLayout,title: String,primary: Boolean,action: () -> Unit): Button =
        actionButton(title, primary, action).also {
            parent.addView(it,LinearLayout.LayoutParams(-1,dp(47)).apply { bottomMargin = dp(5) })
        }
}
