package org.familymap.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.familymap.app.MainActivity
import org.familymap.app.R
import org.familymap.app.data.Drive
import org.familymap.app.data.FamilyEvent
import org.familymap.app.data.MPS_TO_MPH
import org.familymap.app.data.MemberLocation
import org.familymap.app.data.Repo
import org.familymap.app.data.distanceM
import org.familymap.app.ui.AlertActivity
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Runs in the background with a visible notification. It reads this phone's
 * location, works out arrivals/departures and drives, shares the result with
 * the family (encrypted), and listens for the family's alerts.
 */
class TrackerService : Service(), SensorEventListener {

    private lateinit var repo: Repo
    private lateinit var fused: FusedLocationProviderClient
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())

    private enum class Mode { STILL, MOVING, DRIVING }
    private var mode: Mode? = null
    private var updatesOn = false

    // state used to decide when to publish
    private var lastPublished: MemberLocation? = null
    private var lastFix: Location? = null
    private var battery = -1
    private var charging = false

    // drive tracking
    private var fastFixes = 0
    private var driveStart = 0L
    private var driveDist = 0.0
    private var driveTop = 0f
    private var driveBrakes = 0
    private var driveAccels = 0
    private var driveSpeedingMs = 0L
    private var lastFastTs = 0L
    private var lastSpeedAlertTs = 0L

    // crash detection (only while driving)
    private var sensorOn = false
    private var crashPending = false
    private var lastSpike = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        repo = Repo.get(this)
        fused = LocationServices.getFusedLocationProviderClient(this)
        if (!goForeground()) {
            stopSelf()
            return
        }
        repo.start()
        battery = readBattery()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        scope.launch {
            combine(repo.sharing, repo.connected, repo.paired) { s, c, p -> Triple(s, c, p) }.collect { (sharing, _, paired) ->
                if (!paired) { stopSelf(); return@collect }
                updateNotification()
                if (sharing) setMode(mode ?: Mode.STILL, force = true) else stopUpdates()
            }
        }
        handler.postDelayed(dailyTask, 60_000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> repo.setSharing(false)
            ACTION_RESUME -> repo.setSharing(true)
            ACTION_CRASH_OK -> cancelCrashCheck()
            ACTION_CRASH_HELP -> sendCrashAlert()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopUpdates()
        stopSensor()
        runCatching { unregisterReceiver(batteryReceiver) }
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        repo.flushHistory()
        super.onDestroy()
    }

    // ---------------- foreground notification ----------------

    private fun goForeground(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return false
        return try {
            ServiceCompat.startForeground(this, Notifier.ID_TRACKING, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not start foreground", e)
            false
        }
    }

    private fun buildNotification(): Notification {
        val sharing = repo.sharing.value
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val toggle = PendingIntent.getService(this, 1,
            Intent(this, TrackerService::class.java).setAction(if (sharing) ACTION_PAUSE else ACTION_RESUME),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = when {
            !sharing -> "Sharing is paused. Your family can't see where you are."
            mode == Mode.DRIVING -> "Sharing your location with your family · driving"
            else -> "Sharing your location with your family"
        }
        return NotificationCompat.Builder(this, Notifier.CH_TRACKING)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (sharing) "Location sharing is on" else "Location sharing is paused")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, if (sharing) "Pause sharing" else "Resume sharing", toggle)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification() {
        try {
            NotificationManagerCompat.from(this).notify(Notifier.ID_TRACKING, buildNotification())
        } catch (_: SecurityException) {}
    }

    // ---------------- location ----------------

    @SuppressLint("MissingPermission")
    private fun setMode(m: Mode, force: Boolean = false) {
        if (!repo.sharing.value) return
        if (m == mode && updatesOn && !force) return
        mode = m
        val req = when (m) {
            // Sitting still is most of the day. A fix every few minutes lets the GPS chip power
            // down between fixes (at 60 s it stays warm the whole time) and still beats the
            // 5-minute heartbeat in shouldPublish().
            Mode.STILL -> LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, STILL_INTERVAL_MS)
                .setMinUpdateIntervalMillis(STILL_MIN_INTERVAL_MS).build()
            Mode.MOVING -> LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 30_000)
                .setMinUpdateIntervalMillis(15_000).build()
            Mode.DRIVING -> LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000)
                .setMinUpdateIntervalMillis(3_000).build()
        }
        try {
            fused.removeLocationUpdates(callback)
            fused.requestLocationUpdates(req, callback, Looper.getMainLooper())
            updatesOn = true
        } catch (e: SecurityException) {
            Log.w(TAG, "no location permission", e)
        }
        if (m == Mode.DRIVING && repo.prefs.crashDetection) startSensor() else stopSensor()
        updateNotification()
    }

    private fun stopUpdates() {
        if (updatesOn) fused.removeLocationUpdates(callback)
        updatesOn = false
        mode = null
        stopSensor()
        if (driveStart != 0L) endDrive(System.currentTimeMillis())
    }

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { onFix(it) }
        }
    }

    private fun onFix(loc: Location) {
        if (!repo.sharing.value) return
        if (loc.hasAccuracy() && loc.accuracy > 500) return
        val prev = lastFix
        val speed = when {
            // A GPS speed no bigger than its own error bar is jitter, not movement.
            loc.hasSpeed() -> if (loc.hasSpeedAccuracy() && loc.speedAccuracyMetersPerSecond >= loc.speed) 0f else loc.speed
            prev != null && loc.time > prev.time -> {
                // Two fixes of a phone sitting on a desk can be tens of metres apart. Only count
                // the distance that is more than both fixes' accuracy combined.
                val noise = (if (loc.hasAccuracy()) loc.accuracy else 50f) + (if (prev.hasAccuracy()) prev.accuracy else 50f)
                maxOf(0f, prev.distanceTo(loc) - noise) / ((loc.time - prev.time) / 1000f)
            }
            else -> 0f
        }
        trackDrive(loc, speed, prev)
        lastFix = loc

        val placeState = evaluatePlaces(loc)
        val now = System.currentTimeMillis()
        val current = MemberLocation(
            memberId = repo.me, ts = now, lat = loc.latitude, lon = loc.longitude,
            accuracy = if (loc.hasAccuracy()) loc.accuracy else 50f, speed = speed,
            battery = battery, charging = charging, driving = driveStart != 0L, paused = false,
            placeId = placeState?.first, placeSince = placeState?.second ?: 0L, sos = repo.sosActive.value,
        )
        if (shouldPublish(current)) {
            repo.publishLocation(current)
            lastPublished = current
        } else {
            // keep the on-screen dot fresh without uploading
        }

        // movement mode
        val newMode = when {
            driveStart != 0L -> Mode.DRIVING
            speed > 1.2f -> Mode.MOVING
            else -> if (mode == Mode.MOVING && now - lastMovingTs < 120_000) Mode.MOVING else Mode.STILL
        }
        if (speed > 1.2f) lastMovingTs = now
        if (newMode != mode) setMode(newMode)
    }

    private var lastMovingTs = 0L

    private fun shouldPublish(c: MemberLocation): Boolean {
        val p = lastPublished ?: return true
        val age = c.ts - p.ts
        val moved = distanceM(p.lat ?: 0.0, p.lon ?: 0.0, c.lat ?: 0.0, c.lon ?: 0.0)
        return when {
            p.placeId != c.placeId || p.driving != c.driving || p.sos != c.sos || p.paused -> true
            p.charging != c.charging || abs(p.battery - c.battery) >= 5 -> true
            c.driving -> age >= 15_000 || moved > 250
            moved > maxOf(40.0, c.accuracy.toDouble()) && age >= 10_000 -> true
            else -> age >= 5 * 60_000 // heartbeat so the family sees "updated just now"
        }
    }

    // ---------------- places ----------------

    /** Returns (placeId, since) for the place we're in now, and sends arrive/leave events. */
    private fun evaluatePlaces(loc: Location): Pair<String, Long>? {
        val places = repo.places.value
        val inside = repo.prefs.insidePlaces.toMutableMap()
        inside.keys.retainAll(places.map { it.id }.toSet())
        val acc = if (loc.hasAccuracy()) loc.accuracy.toDouble() else 50.0
        for (p in places) {
            val d = distanceM(loc.latitude, loc.longitude, p.lat, p.lon)
            val wasIn = inside.containsKey(p.id)
            if (!wasIn && d <= p.radius && acc <= maxOf(p.radius, 100.0)) {
                inside[p.id] = System.currentTimeMillis()
                repo.sendEvent(FamilyEvent.ARRIVE, "arrived at ${p.name}", p.id, loc.latitude, loc.longitude,
                    JSONObject().put("placeName", p.name))
            } else if (wasIn && d > p.radius + 60 + minOf(acc, 100.0) && acc < 150) {
                inside.remove(p.id)
                repo.sendEvent(FamilyEvent.LEAVE, "left ${p.name}", p.id, loc.latitude, loc.longitude,
                    JSONObject().put("placeName", p.name))
            }
        }
        repo.prefs.insidePlaces = inside
        return inside.minByOrNull { it.value }?.toPair()
    }

    // ---------------- driving ----------------

    private fun trackDrive(loc: Location, speed: Float, prev: Location?) {
        val now = loc.time
        val goodFix = !loc.hasAccuracy() || loc.accuracy < 60
        if (driveStart == 0L) {
            fastFixes = if (goodFix && speed >= DRIVE_START_MPS) fastFixes + 1 else 0
            if (fastFixes >= 2) {
                driveStart = now; driveDist = 0.0; driveTop = speed; driveBrakes = 0; driveAccels = 0
                driveSpeedingMs = 0; lastFastTs = now
            }
            return
        }
        if (prev != null && goodFix) {
            val dt = (now - prev.time) / 1000.0
            if (dt in 0.5..12.0) {
                driveDist += prev.distanceTo(loc)
                val prevSpeed = if (prev.hasSpeed()) prev.speed else speed
                val a = (speed - prevSpeed) / dt
                if (a < -HARD_BRAKE_MPS2) driveBrakes++
                if (a > RAPID_ACCEL_MPS2) driveAccels++
                val limit = repo.prefs.speedAlertMph / MPS_TO_MPH
                if (speed > limit) {
                    driveSpeedingMs += (dt * 1000).toLong()
                }
            }
        }
        if (speed > driveTop) driveTop = speed
        if (speed >= 3f) lastFastTs = now
        if (now - lastFastTs > DRIVE_END_STILL_MS) endDrive(lastFastTs)
    }

    private fun endDrive(end: Long) {
        val start = driveStart
        driveStart = 0L
        fastFixes = 0
        stopSensor()
        if (driveDist < 500 || end - start < 60_000) return
        repo.recordDrive(Drive(UUID.randomUUID().toString(), repo.me, start, end, driveDist, driveTop,
            driveBrakes, driveAccels, (driveSpeedingMs / 1000).toInt()))
        repo.flushHistory()
    }

    // ---------------- crash detection ----------------

    private fun startSensor() {
        if (sensorOn) return
        val sm = getSystemService(SensorManager::class.java)
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorOn = sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME)
    }

    private fun stopSensor() {
        if (!sensorOn) return
        getSystemService(SensorManager::class.java).unregisterListener(this)
        sensorOn = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / 9.81f
        if (g < CRASH_G || crashPending) return
        val now = System.currentTimeMillis()
        if (now - lastSpike < 30_000) return
        lastSpike = now
        val speedBefore = lastFix?.speed ?: 0f
        if (speedBefore < 6f) return
        // Confirm a few seconds later: a real crash leaves the car (nearly) stopped.
        handler.postDelayed({
            val v = lastFix?.speed ?: 0f
            if (v < 3f) startCrashCheck()
        }, 8_000)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun startCrashCheck() {
        if (crashPending) return
        crashPending = true
        val full = PendingIntent.getActivity(this, 5,
            Intent(this, AlertActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(AlertActivity.EXTRA_MODE, AlertActivity.MODE_CRASH_CHECK)
                .putExtra(AlertActivity.EXTRA_DEADLINE, System.currentTimeMillis() + CRASH_COUNTDOWN_MS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val ok = PendingIntent.getService(this, 6, Intent(this, TrackerService::class.java).setAction(ACTION_CRASH_OK),
            PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, Notifier.CH_SOS)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Were you in a crash?")
            .setContentText("Your family will be alerted in 60 seconds unless you tap I'm OK.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .addAction(0, "I'm OK", ok)
            .setOngoing(true)
            .build()
        try { NotificationManagerCompat.from(this).notify(Notifier.ID_CRASH, n) } catch (_: SecurityException) {}
        handler.postDelayed(crashTimeout, CRASH_COUNTDOWN_MS)
    }

    private val crashTimeout = Runnable { sendCrashAlert() }

    private fun cancelCrashCheck() {
        crashPending = false
        handler.removeCallbacks(crashTimeout)
        NotificationManagerCompat.from(this).cancel(Notifier.ID_CRASH)
    }

    private fun sendCrashAlert() {
        if (!crashPending) return
        cancelCrashCheck()
        repo.triggerSos("may have been in a car crash and didn't respond", FamilyEvent.CRASH)
    }

    // ---------------- battery & housekeeping ----------------

    private fun readBattery(): Int {
        val bm = getSystemService(BatteryManager::class.java)
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            if (level >= 0) battery = level * 100 / scale
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            if (!repo.sharing.value) return
            if (battery in 0..LOW_BATTERY && !charging && !repo.prefs.lowBatterySent) {
                repo.prefs.lowBatterySent = true
                repo.sendEvent(FamilyEvent.LOW_BATTERY, "Battery is at $battery%")
                lastPublished?.let { repo.publishLocation(it.copy(ts = System.currentTimeMillis(), battery = battery)) }
            } else if (battery > LOW_BATTERY + 5 || charging) {
                repo.prefs.lowBatterySent = false
            }
        }
    }

    private val dailyTask = object : Runnable {
        override fun run() {
            repo.prune()
            handler.postDelayed(this, 6 * 3_600_000L)
        }
    }

    companion object {
        private const val TAG = "Tracker"
        const val ACTION_PAUSE = "org.familymap.PAUSE"
        const val ACTION_RESUME = "org.familymap.RESUME"
        const val ACTION_CRASH_OK = "org.familymap.CRASH_OK"
        const val ACTION_CRASH_HELP = "org.familymap.CRASH_HELP"

        const val DRIVE_START_MPS = 6.7f          // ~15 mph
        const val DRIVE_END_STILL_MS = 4 * 60_000L
        const val HARD_BRAKE_MPS2 = 3.9            // ~8.7 mph per second
        const val RAPID_ACCEL_MPS2 = 3.5
        const val CRASH_G = 4.0f
        const val CRASH_COUNTDOWN_MS = 60_000L
        const val LOW_BATTERY = 15
        const val STILL_INTERVAL_MS = 4 * 60_000L
        const val STILL_MIN_INTERVAL_MS = 2 * 60_000L

        fun start(context: Context) {
            val repo = Repo.get(context)
            if (!repo.paired.value) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, TrackerService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "could not start service", e)
            }
        }

        fun send(context: Context, action: String) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, TrackerService::class.java).setAction(action))
            } catch (e: Exception) {
                Log.w(TAG, "could not reach service", e)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (Repo.get(context).prefs.onboarded) TrackerService.start(context)
        }
    }
}
