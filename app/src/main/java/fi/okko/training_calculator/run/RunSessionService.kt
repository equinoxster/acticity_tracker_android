package fi.okko.training_calculator.run

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import fi.okko.training_calculator.MainActivity
import fi.okko.training_calculator.R
import fi.okko.training_calculator.TrainingApp
import fi.okko.training_calculator.heartrate.HeartRateSample
import fi.okko.training_calculator.heartrate.computeHeartRateStatsFromSamples
import fi.okko.training_calculator.workout.HiitTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Location foreground service owning a run/walk tracking session, mirroring
 * HiitSessionService: survives screen-off and swipe-away, recovers after process death
 * via START_REDELIVER_INTENT + the persisted open run, and publishes UI state through
 * RunSessionHolder.
 */
class RunSessionService : Service() {

    companion object {
        private const val ACTION_START = "fi.okko.training_calculator.run.action.START"
        private const val ACTION_PAUSE = "fi.okko.training_calculator.run.action.PAUSE"
        private const val ACTION_RESUME = "fi.okko.training_calculator.run.action.RESUME"
        private const val ACTION_FINISH = "fi.okko.training_calculator.run.action.FINISH"
        private const val ACTION_DISCARD = "fi.okko.training_calculator.run.action.DISCARD"
        private const val EXTRA_ACTIVITY_TYPE = "activity_type"
        private const val EXTRA_ROUTE_TAG = "route_tag"
        private const val CHANNEL_ID = "run_session"
        private const val NOTIFICATION_ID = 1002
        private const val WAKE_LOCK_TAG = "training_calculator:run_session"
        private const val WAKE_LOCK_TIMEOUT_MILLIS = 4 * 60 * 60 * 1000L
        private const val START_COUNTDOWN_SECONDS = 5
        private const val FLUSH_EVERY_SECONDS = 10
        private const val NOTIFY_EVERY_SECONDS = 15

        fun start(context: Context, activityType: String, routeTag: String) {
            val intent = Intent(context, RunSessionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ACTIVITY_TYPE, activityType)
                .putExtra(EXTRA_ROUTE_TAG, routeTag)
            ContextCompat.startForegroundService(context, intent)
        }

        fun pause(context: Context) = sendCommand(context, ACTION_PAUSE)
        fun resume(context: Context) = sendCommand(context, ACTION_RESUME)
        fun finish(context: Context) = sendCommand(context, ACTION_FINISH)
        fun discard(context: Context) = sendCommand(context, ACTION_DISCARD)

        private fun sendCommand(context: Context, action: String) {
            context.startService(Intent(context, RunSessionService::class.java).setAction(action))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tracker: RunTracker? = null
    private var runId: Long = -1L
    private var startedAtMillis: Long = 0L
    private var activityType: String = "running"
    private val isTreadmill get() = activityType == "treadmill"
    private var routeTag: String = ""
    private var activeSeconds: Long = 0L
    private var paused: Boolean = false
    private var lastPersistedSeq: Int = 0
    private var tickerJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var locationUpdatesActive = false
    private var countdownSecondsRemaining: Int? = null
    private val heartRateSamples = mutableListOf<HeartRateSample>()

    private val runRepository get() = (application as TrainingApp).runRepository
    private val restApiSyncService get() = (application as TrainingApp).restApiSyncService
    private val heartRateMonitor get() = (application as TrainingApp).heartRateMonitor

    private lateinit var fusedClient: FusedLocationProviderClient

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val t = tracker ?: return
            if (paused) return
            for (location in result.locations) {
                t.offer(RawFix(location.latitude, location.longitude, location.time, location.accuracy))
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        fusedClient = LocationServices.getFusedLocationProviderClient(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val type = intent.getStringExtra(EXTRA_ACTIVITY_TYPE) ?: "running"
                startForegroundCompat(
                    buildNotification("Starting run tracking…", ""),
                    treadmill = type == "treadmill"
                )
                if (tracker == null) {
                    val tag = intent.getStringExtra(EXTRA_ROUTE_TAG) ?: ""
                    startSession(type, tag)
                }
            }
            ACTION_PAUSE -> if (tracker != null && !paused && countdownSecondsRemaining == null) {
                paused = true
                stopLocationUpdates()
                publishState(RunSessionStatus.PAUSED)
            }
            ACTION_RESUME -> if (tracker != null && paused && countdownSecondsRemaining == null) {
                paused = false
                tracker?.resetAnchor()
                requestLocationUpdates()   // no-op on treadmill
                publishState(RunSessionStatus.RUNNING)
            }
            ACTION_FINISH -> {
                val t = tracker
                if (t != null) scope.launch { finishSession(t) }
            }
            ACTION_DISCARD -> {
                val id = runId
                if (tracker != null) {
                    scope.launch {
                        tickerJob?.cancel()
                        stopLocationUpdates()
                        withContext(Dispatchers.IO) { runRepository.discardRun(id) }
                        publishState(RunSessionStatus.DISCARDED)
                        stopSession()
                    }
                }
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun startSession(type: String, tag: String) {
        scope.launch {
            val adopted = withContext(Dispatchers.IO) {
                val open = runRepository.findOpenRun()
                if (open != null) {
                    val points = runRepository.loadPoints(open.id)
                    Triple(open, points, pathDistanceM(points))
                } else {
                    null
                }
            }
            if (adopted != null) {
                val (open, points, seededDistance) = adopted
                runId = open.id
                startedAtMillis = open.startedAtMillis
                activityType = open.activityType
                routeTag = open.routeTag
                activeSeconds = open.durationS
                tracker = RunTracker().apply {
                    seed(points, seededDistance)
                    resetAnchor()
                }
                lastPersistedSeq = points.size
            } else {
                activityType = type
                routeTag = tag.trim()
                startedAtMillis = System.currentTimeMillis()
                runId = withContext(Dispatchers.IO) { runRepository.startRun(activityType, routeTag, startedAtMillis) }
                tracker = RunTracker()
                lastPersistedSeq = 0
            }
            heartRateSamples.clear()
            paused = false
            acquireWakeLock()
            if (adopted == null) {
                runStartCountdown()
            }
            if (tracker == null) return@launch
            requestLocationUpdates()
            startTicker()
            publishState(RunSessionStatus.RUNNING)
        }
    }

    private suspend fun runStartCountdown() {
        for (remaining in START_COUNTDOWN_SECONDS downTo 1) {
            countdownSecondsRemaining = remaining
            publishState(RunSessionStatus.COUNTDOWN)
            updateNotification()
            delay(1000)
            if (tracker == null) return
        }
        countdownSecondsRemaining = null
    }

    @SuppressLint("MissingPermission")
    private fun requestLocationUpdates() {
        if (isTreadmill) return
        if (locationUpdatesActive) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L).build()
        try {
            fusedClient.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            locationUpdatesActive = true
        } catch (_: SecurityException) {
            // Permission revoked mid-session: end the run rather than record nothing.
            scope.launch {
                tickerJob?.cancel()
                withContext(Dispatchers.IO) { if (runId > 0) runRepository.discardRun(runId) }
                publishState(RunSessionStatus.DISCARDED)
                stopSession()
            }
        }
    }

    private fun stopLocationUpdates() {
        if (!locationUpdatesActive) return
        fusedClient.removeLocationUpdates(locationCallback)
        locationUpdatesActive = false
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var anchor = SystemClock.elapsedRealtime()
            var secondsSinceFlush = 0
            var secondsSinceNotify = NOTIFY_EVERY_SECONDS
            while (true) {
                delay(250)
                val now = SystemClock.elapsedRealtime()
                val elapsed = HiitTimer.elapsedWholeSeconds(anchor, now)
                if (elapsed <= 0) continue
                anchor += elapsed * 1000L
                if (paused) continue
                sampleHeartRate()
                activeSeconds += elapsed
                secondsSinceFlush += elapsed
                secondsSinceNotify += elapsed
                publishState(RunSessionStatus.RUNNING)
                if (secondsSinceFlush >= FLUSH_EVERY_SECONDS) {
                    secondsSinceFlush = 0
                    val t = tracker ?: continue
                    val points = t.points
                    val distance = t.distanceM
                    val fromSeq = lastPersistedSeq
                    val id = runId
                    val seconds = activeSeconds
                    lastPersistedSeq = points.size
                    withContext(Dispatchers.IO) {
                        runRepository.appendPoints(id, points, fromSeq)
                        runRepository.flushProgress(id, seconds, distance)
                    }
                }
                if (secondsSinceNotify >= NOTIFY_EVERY_SECONDS) {
                    secondsSinceNotify = 0
                    updateNotification()
                }
            }
        }
    }

    private suspend fun finishSession(t: RunTracker) {
        tickerJob?.cancel()
        stopLocationUpdates()
        val endedAt = System.currentTimeMillis()
        val distance = t.distanceM
        val heartRateStats = computeHeartRateStatsFromSamples(heartRateSamples)
        val avgPace = if (distance > 0) activeSeconds / (distance / 1000.0) else null
        val splitsJson = JSONArray().also { arr ->
            t.splits().forEach { split ->
                arr.put(JSONObject().apply {
                    put("km", split.km)
                    put("seconds", split.seconds)
                })
            }
        }.toString()
        withContext(Dispatchers.IO) {
            runRepository.finishRun(
                runId = runId,
                endedAtMillis = endedAt,
                routeTag = routeTag,
                distanceM = distance,
                durationS = activeSeconds,
                avgPaceSPerKm = avgPace,
                maxSpeedMps = t.maxObservedSpeedMps,
                avgHeartRateBpm = heartRateStats.avgBpm,
                maxHeartRateBpm = heartRateStats.maxBpm,
                splitsJson = splitsJson,
                simplifiedPoints = t.simplified(5.0),
                heartRateSamples = heartRateSamples
            )
            // Best-time check happens at finish (running only; no-op for walks/treadmill).
            runRepository.updateRecordsAfterRun(runId)
            try {
                restApiSyncService.syncAll()
            } catch (_: Exception) {
                // Best effort; the launch sync will catch up.
            }
        }
        publishState(RunSessionStatus.FINISHED)
        stopSession()
    }

    private fun publishState(status: RunSessionStatus) {
        val t = tracker ?: return
        val distance = t.distanceM
        RunSessionHolder.state = RunSessionState(
            runId = runId,
            activityType = activityType,
            routeTag = routeTag,
            startedAtMillis = startedAtMillis,
            status = status,
            countdownSecondsRemaining = countdownSecondsRemaining,
            activeSeconds = activeSeconds,
            distanceM = distance,
            currentPaceSecPerKm = t.currentPaceSecPerKm(System.currentTimeMillis()),
            avgPaceSecPerKm = if (distance > 0) activeSeconds / (distance / 1000.0) else null,
            currentHeartRateBpm = heartRateMonitor.state.value.currentHeartRateBpm
        )
    }

    private fun sampleHeartRate() {
        val heartState = heartRateMonitor.state.value
        val bpm = heartState.currentHeartRateBpm
        if (heartState.isConnected && bpm != null && bpm > 0) {
            heartRateSamples += HeartRateSample(
                recordedAtMillis = System.currentTimeMillis(),
                bpm = bpm
            )
        }
    }

    private fun stopSession() {
        countdownSecondsRemaining = null
        tracker = null
        stopLocationUpdates()
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        scope.cancel()
        stopLocationUpdates()
        releaseWakeLock()
        super.onDestroy()
    }

    // --- wake lock ---

    private fun acquireWakeLock() {
        releaseWakeLock()
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = try {
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                acquire(WAKE_LOCK_TIMEOUT_MILLIS)
            }
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    // --- notification ---

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Run tracking",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = "Live distance and pace for an active run or walk"
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification, treadmill: Boolean = isTreadmill) {
        when {
            // Treadmill needs no location permission, so it must not use the location FGS
            // type; specialUse (and its constant) exists from API 34.
            treadmill && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            !treadmill && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else -> startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(title: String, text: String): android.app.Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.icon)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(title)
            .setContentText(text)
            .build()
    }

    private fun updateNotification() {
        val t = tracker ?: return
        countdownSecondsRemaining?.let { remaining ->
            val label = when (activityType) {
                "walking" -> "Walk"
                "treadmill" -> "Treadmill"
                else -> "Run"
            }
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification("$label starts in $remaining", "Get ready"))
            return
        }
        if (isTreadmill) {
            getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, buildNotification("Treadmill", formatElapsed(activeSeconds)))
            return
        }
        val km = t.distanceM / 1000.0
        val label = if (activityType == "walking") "Walking" else "Running"
        val title = String.format(Locale.US, "%s — %.2f km", label, km)
        val avg = if (t.distanceM > 0) activeSeconds / (t.distanceM / 1000.0) else null
        val text = "${formatElapsed(activeSeconds)} · ${formatPace(avg)}"
        getSystemService(NotificationManager::class.java)
            ?.notify(NOTIFICATION_ID, buildNotification(title, text))
    }

    private fun formatElapsed(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun formatPace(secPerKm: Double?): String {
        if (secPerKm == null || secPerKm.isNaN() || secPerKm.isInfinite()) return "–:–– /km"
        val total = Math.round(secPerKm)
        return String.format(Locale.US, "%d:%02d /km", total / 60, total % 60)
    }

    private fun pathDistanceM(points: List<TrackPoint>): Double {
        var sum = 0.0
        for (i in 1 until points.size) {
            sum += haversineM(
                points[i - 1].latDeg, points[i - 1].lonDeg,
                points[i].latDeg, points[i].lonDeg
            )
        }
        return sum
    }

    private fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}
