package app.stopalarm

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.location.*
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.*
import kotlin.math.roundToInt

object TripNotice {
    const val TRIP = "trip_status_v1"
    const val ALERT = "stop_alarms_v2"
    const val TRIP_ID = 801
    const val PREVIEW_ID = 802
    const val APPROACH_ID = 803
    fun manager(c: Context): NotificationManager = c.getSystemService(NotificationManager::class.java)
    fun setup(c: Context) {
        val m = manager(c)
        m.createNotificationChannel(NotificationChannel(TRIP, "Active trip", NotificationManager.IMPORTANCE_LOW))
        m.createNotificationChannel(NotificationChannel(ALERT, "Stop alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            description = "Urgent stop alarms. Repeating vibration is managed by Stop Alarm."
        })
    }
    fun open(c: Context): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun alertsUsable(c: Context): Boolean {
        val m = manager(c)
        val ch = m.getNotificationChannel(ALERT) ?: return false
        return m.areNotificationsEnabled() && ch.importance >= NotificationManager.IMPORTANCE_DEFAULT
    }
    fun alert(c: Context, title: String, detail: String, id: Int = APPROACH_ID) {
        val preview = id == PREVIEW_ID
        val screen = PendingIntent.getActivity(c, 7,
            Intent(c, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val publicAlert = Notification.Builder(c, ALERT)
            .setSmallIcon(R.drawable.ic_stop).setContentTitle("Stop Alarm")
            .setContentText("Your stop is near").setCategory(Notification.CATEGORY_ALARM).build()
        val builder = Notification.Builder(c, ALERT)
            .setSmallIcon(R.drawable.ic_stop).setContentTitle(title).setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail)).setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(publicAlert)
            .setContentIntent(if (preview) open(c) else screen).setAutoCancel(preview)
        if (!preview) {
            val silence = PendingIntent.getService(c, 8,
                Intent(c, TripService::class.java).setAction(TripService.ACTION_SILENCE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            builder.setFullScreenIntent(screen, true).setOngoing(true)
                .addAction(Notification.Action.Builder(null, "Silence alarm", silence).build())
        }
        manager(c).notify(id, builder.build())
        if (preview && !TripService.status.ringing) vibrate(c, false)
    }

    @Suppress("DEPRECATION")
    fun vibrator(c: Context): Vibrator =
        if (Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java).defaultVibrator
        else c.getSystemService(Vibrator::class.java)

    @Suppress("DEPRECATION")
    fun vibrate(c: Context, repeat: Boolean): Boolean {
        val device = vibrator(c)
        if (!device.hasVibrator()) return false
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 650, 350, 650, 350), if (repeat) 0 else -1)
        if (Build.VERSION.SDK_INT >= 33) {
            device.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            device.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
        // This confirms the request, not physical vibration (DND and system
        // settings can still suppress it).
        return true
    }
}

class TripService : Service(), LocationListener {
    data class Status(val active: Boolean = false, val title: String = "",
        val detail: String = "Choose a destination and start a trip.",
        val remaining: Int? = null, val accuracy: Int? = null, val fromStart: Int? = null,
        val ringing: Boolean = false)
    companion object {
        @Volatile var status = Status()
            private set
        const val ACTION_END = "app.stopalarm.END"
        const val ACTION_SILENCE = "app.stopalarm.SILENCE"
    }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var lm: LocationManager
    private lateinit var target: TripLogic.Point
    private lateinit var alarm: TripLogic.Alarm
    private var origin: TripLogic.Point? = null
    private var lastGood = 0L
    private var began = 0L
    private var name = "Destination"
    private var noticeAt = 0L
    private var endedDetail = "Trip stopped. Location tracking is off."
    private var tracking = false
    private var ringing = false
    private var vibrationRequested = false
    private var tripWakeLock: PowerManager.WakeLock? = null
    private var wakeLockAt = 0L

    // Keep the CPU, not the display, awake during a user-started trip while alerts
    // are still due. A renewable timeout protects against a leaked lock. Android
    // Doze and OEM battery restrictions still apply unless the user allows access.
    private fun maintainTripWakeLock() {
        if (!tracking || (alarm.allSent && !ringing)) {
            releaseTripWakeLock()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val lock = tripWakeLock ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StopAlarm:activeTrip").apply {
                setReferenceCounted(false)
                tripWakeLock = this
            }
        // With a non-reference-counted lock, acquire renews its timeout.
        if (!lock.isHeld || now - wakeLockAt >= 5 * 60_000L) {
            lock.acquire(10 * 60_000L)
            wakeLockAt = now
        }
    }

    private fun releaseTripWakeLock() {
        tripWakeLock?.let { if (it.isHeld) it.release() }
        tripWakeLock = null
        wakeLockAt = 0L
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!tracking) return
            maintainTripWakeLock()
            val now = SystemClock.elapsedRealtime()
            if (ringing) {
                // A weak or missing GPS fix must not hide an active alarm.
                handler.postDelayed(this, 3000)
                return
            }
            if (lastGood != 0L && now - lastGood > 16_000) {
                update("GPS signal is weak or lost. Waiting for a fresh fix.")
            } else if (lastGood == 0L && now - began > 20_000) {
                update("Still waiting for accurate GPS. Try near a window.")
            }
            handler.postDelayed(this, 3000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(LocationManager::class.java)
        TripNotice.setup(this)
    }
    override fun onBind(intent: Intent?): IBinder? = null
    private fun tripPrefs() = getSharedPreferences("active_trip", MODE_PRIVATE)
    private fun savedDouble(key: String) = Double.fromBits(tripPrefs().getLong(key, Double.NaN.toBits()))
    private fun savedNumbers(key: String): Set<Int> = tripPrefs().getString(key, "").orEmpty().split(",").mapNotNull { it.toIntOrNull() }.toSet()
    private fun saveAlarmState() = tripPrefs().edit().putString("sent", alarm.sentRadii().joinToString(",")).putString("pending", alarm.pendingRadii().joinToString(",")).commit()

    // Keep an unacknowledged alarm across an OS process restart.
    private fun saveRinging(detail: String, remaining: Int, radii: List<Int>) = tripPrefs().edit()
        .putBoolean("ringing", true).putString("ringingDetail", detail)
        .putInt("ringingRemaining", remaining)
        .putString("ringingRadii", radii.joinToString(",")).commit()

    private fun clearRinging() = tripPrefs().edit().remove("ringing")
        .remove("ringingDetail").remove("ringingRemaining").remove("ringingRadii").commit()

    private fun resumeRinging() {
        if (!tripPrefs().getBoolean("ringing", false)) return
        val detail = tripPrefs().getString("ringingDetail", "Your stop is near.").orEmpty()
        val remaining = tripPrefs().getInt("ringingRemaining", -1).takeIf { it >= 0 }
        ringing = true
        update("Stop alarm active. Tap Silence alarm to stop vibration.", remaining)
        // Repost the alarm, since the previous process may have died while ringing.
        var posted = false
        try {
            TripNotice.alert(this, "Your stop is close", detail)
            posted = TripNotice.alertsUsable(this)
        } catch (_: RuntimeException) {}
        try { vibrationRequested = TripNotice.vibrate(this, true) } catch (_: RuntimeException) {}
        if (posted || vibrationRequested) {
            alarm.markSent(alarm.pendingRadii().intersect(savedNumbers("ringingRadii")).toList())
            saveAlarmState()
        }
        maintainTripWakeLock()
    }
    private fun saveTrip(lat: Double, lon: Double, startLat: Double, startLon: Double, name: String, historyName: String, distances: IntArray) = tripPrefs().edit().clear().putBoolean("active", true).putLong("lat", lat.toBits()).putLong("lon", lon.toBits()).putLong("startLat", startLat.toBits()).putLong("startLon", startLon.toBits()).putString("name", name).putString("historyLabel", historyName).putString("distances", distances.joinToString(",")).commit()
    private fun restoreTripIntent(): Intent? = if (!tripPrefs().getBoolean("active", false)) null else Intent(this, TripService::class.java).putExtra("lat", savedDouble("lat")).putExtra("lon", savedDouble("lon")).putExtra("startLat", savedDouble("startLat")).putExtra("startLon", savedDouble("startLon")).putExtra("name", tripPrefs().getString("name", "Destination")).putExtra("historyLabel", tripPrefs().getString("historyLabel", "Destination")).putExtra("distances", savedNumbers("distances").toIntArray())

    override fun onStartCommand(incoming: Intent?, flags: Int, startId: Int): Int {
        if (incoming?.action == ACTION_END) { finishTrip("Trip stopped. Location tracking is off."); return START_NOT_STICKY }
        if (incoming?.action == ACTION_SILENCE && tracking) { silenceAlarm(); return START_STICKY }
        if (tracking) return START_STICKY
        val recovering = incoming == null || incoming.action == ACTION_SILENCE
        // A user may acknowledge the notification after the process died but
        // before the persisted threshold was marked sent. Preserve that choice.
        val acknowledged = if (incoming?.action == ACTION_SILENCE) savedNumbers("ringingRadii") else emptySet()
        if (incoming?.action == ACTION_SILENCE) silenceAlarm()
        val intent = if (recovering) restoreTripIntent() ?: run {
            stopSelf()
            return START_NOT_STICKY
        } else incoming
        val lat = intent?.getDoubleExtra("lat", Double.NaN) ?: Double.NaN
        val lon = intent?.getDoubleExtra("lon", Double.NaN) ?: Double.NaN
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            finishTrip("No usable destination was supplied.")
            return START_NOT_STICKY
        }
        name = intent?.getStringExtra("name")?.take(48)?.ifBlank { "Destination" } ?: "Destination"
        val startLat = intent?.getDoubleExtra("startLat", Double.NaN) ?: Double.NaN
        val startLon = intent?.getDoubleExtra("startLon", Double.NaN) ?: Double.NaN
        origin = if (startLat in -90.0..90.0 && startLon in -180.0..180.0) TripLogic.Point(startLat, startLon) else null
        target = TripLogic.Point(lat, lon)
        val distances = intent?.getIntArrayExtra("distances") ?: intArrayOf(1000, 300)
        alarm = TripLogic.Alarm(target, distances)
        val historyName = intent?.getStringExtra("historyLabel")?.take(200)?.ifBlank { name } ?: name
        began = SystemClock.elapsedRealtime()
        val starting = "Finding your GPS location."
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) { finishTrip("Could not start location tracking. Check precise location permission and GPS, then retry."); return START_NOT_STICKY }
        try {
            if (recovering) {
                alarm.restore(savedNumbers("sent"), savedNumbers("pending"))
                if (acknowledged.isNotEmpty()) {
                    alarm.markSent(alarm.pendingRadii().intersect(acknowledged).toList())
                    saveAlarmState()
                }
            } else saveTrip(lat, lon, startLat, startLon, name, historyName, distances)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(TripNotice.TRIP_ID, ongoing(starting), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            } else startForeground(TripNotice.TRIP_ID, ongoing(starting))
            tracking = true
            status = Status(true, name, starting)
            // A location service is not by itself a promise to keep the CPU awake.
            // Hold the lock before requesting fixes, including when the display is off.
            maintainTripWakeLock()
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 0f, this, Looper.getMainLooper())
            if (recovering && incoming?.action != ACTION_SILENCE) resumeRinging()
            handler.post(tick)
            RecentStops.remember(this, Destination(historyName, target))
        } catch (e: RuntimeException) {
            finishTrip("Could not start location tracking. Check precise location permission and GPS, then retry.")
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onLocationChanged(l: Location) {
        if (!tracking) return
        val now = SystemClock.elapsedRealtime()
        val fix = TripLogic.Fix(TripLogic.Point(l.latitude,l.longitude), l.accuracy, l.elapsedRealtimeNanos/1_000_000)
        val reached = alarm.accept(if (l.hasAccuracy()) fix else fix.copy(accuracyM = Float.NaN), now)
        if (!l.hasAccuracy() || !l.accuracy.isFinite() || l.accuracy <= 0 || l.accuracy > 65 ||
            now - fix.timeMs !in 0..12_000) {
            if (!ringing && (lastGood == 0L || now - lastGood > 12_000)) update("Waiting for a more accurate GPS fix.")
            return
        }
        lastGood = now
        if (origin == null) origin = fix.point
        val m = TripLogic.meters(target, fix.point).roundToInt()
        val traveled = origin?.let { TripLogic.meters(it, fix.point).roundToInt() }
        val newAlarm = reached.isNotEmpty() && !ringing
        if (reached.isNotEmpty()) ringing = true
        val info = when {
            ringing -> "Stop alarm active. Tap Silence alarm to stop vibration."
            alarm.allSent -> "All selected alerts sent. Stop tracking when you get off."
            else -> "Tracking this trip."
        }
        if (reached.isNotEmpty()) saveAlarmState()
        try { update(info, m, l.accuracy.roundToInt(), traveled) } catch (_: RuntimeException) {}
        if (reached.isNotEmpty()) {
            val thresholds = reached.joinToString(", ", transform = ::formatMeters)
            val description = "About " + formatMeters(m) + " from " + name + ". Alert distance: " + thresholds + "."
            // Save the intention before notifying so an interrupted delivery can
            // resume after process death.
            saveRinging(description, m, reached)
            maintainTripWakeLock()
            var posted = false
            try {
                TripNotice.alert(this, "Your stop is close", description)
                posted = TripNotice.alertsUsable(this)
            } catch (_: RuntimeException) {}
            // Independently try vibration even if notification posting failed.
            try {
                if (!vibrationRequested) vibrationRequested = TripNotice.vibrate(this, true)
            } catch (_: RuntimeException) {}
            if (posted || vibrationRequested) {
                alarm.markSent(reached)
                saveAlarmState()
                try { RecentAlerts.remember(this, "Your stop is close", description) } catch (_: RuntimeException) {}
            } else {
                // Leave reached thresholds pending. Reattempt on the next fresh fix.
                if (newAlarm) silenceAlarm()
                try { update("Alert failed; retrying on next GPS fix.", m, l.accuracy.roundToInt(), traveled) } catch (_: RuntimeException) {}
            }
        }
    }

    override fun onProviderDisabled(provider: String) { if (tracking && !ringing) update("GPS has been turned off. Alerts are paused.") }
    override fun onProviderEnabled(provider: String) { if (tracking && !ringing) update("GPS enabled. Waiting for a fresh fix.") }
    @Deprecated("Legacy provider callback")
    override fun onStatusChanged(provider: String?, state: Int, extras: Bundle?) {}

    private fun update(detail: String, remaining: Int? = null, accuracy: Int? = null, travel: Int? = null) {
        val n = SystemClock.elapsedRealtime()
        val important = detail != status.detail
        status = Status(true, name, detail, remaining, accuracy, travel, ringing)
        if (important || n - noticeAt > 8000) {
            noticeAt = n
            val summary = remaining?.let { formatMeters(it) + " from your stop" } ?: detail
            TripNotice.manager(this).notify(TRIP_ID_SAFE, ongoing(summary))
        }
    }

    private fun ongoing(detail: String): Notification {
        val stop = PendingIntent.getService(this, 1, Intent(this, TripService::class.java).setAction(ACTION_END),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, TripNotice.TRIP)
            .setSmallIcon(R.drawable.ic_stop).setContentTitle("Stop Alarm � " + name).setContentText(detail)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(TripNotice.open(this))
            .addAction(Notification.Action.Builder(null, "Stop tracking", stop).build())
            .build()
    }
    private val TRIP_ID_SAFE get() = TripNotice.TRIP_ID
    private fun silenceAlarm(persist: Boolean = true) {
        ringing = false
        vibrationRequested = false
        if (persist) clearRinging()
        try { TripNotice.vibrator(this).cancel() } catch (_: RuntimeException) {}
        TripNotice.manager(this).cancel(TripNotice.APPROACH_ID)
        if (tracking) {
            val s = status
            update(if (alarm.allSent) "All selected alerts sent. Stop tracking when you get off." else
                "Alarm silenced. Watching for the next selected distance.", s.remaining, s.accuracy, s.fromStart)
            maintainTripWakeLock()
        }
    }
    private fun finishTrip(detail: String) {
        tripPrefs().edit().clear().commit()
        endedDetail = detail
        status = Status(detail = detail)
        tracking = false
        releaseTripWakeLock()
        stopSelf()
    }
    override fun onDestroy() {
        tracking = false
        // An OS-driven destruction must not erase an unacknowledged alert. Explicit
        // stop/end already clears the persisted trip before stopping the service.
        silenceAlarm(persist = false)
        handler.removeCallbacks(tick)
        releaseTripWakeLock()
        try { lm.removeUpdates(this) } catch (_: Exception) {}
        stopForeground(STOP_FOREGROUND_REMOVE)
        status = Status(detail = endedDetail)
        super.onDestroy()
    }
}

fun formatMeters(m: Int): String =
    if (m >= 1000) String.format(java.util.Locale.getDefault(),"%.1f km", m/1000.0) else "" + m + " m"
