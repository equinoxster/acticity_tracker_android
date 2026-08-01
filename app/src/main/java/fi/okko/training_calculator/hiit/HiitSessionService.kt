package fi.okko.training_calculator.hiit

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import fi.okko.training_calculator.MainActivity
import fi.okko.training_calculator.R
import fi.okko.training_calculator.TrainingApp
import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.WorkoutRepository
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

/**
 * Foreground service that owns a running HIIT session. The ViewModel only validates
 * and sends intents; this service creates the DB row, ticks the engine on the
 * monotonic clock, fires cues, keeps the notification current, and records the
 * completed workout even when the Activity is long gone.
 */
class HiitSessionService : Service() {

    companion object {
        private const val ACTION_START = "fi.okko.training_calculator.hiit.action.START"
        private const val ACTION_FINISH_EARLY = "fi.okko.training_calculator.hiit.action.FINISH_EARLY"
        private const val ACTION_CANCEL = "fi.okko.training_calculator.hiit.action.CANCEL"
        private const val ACTION_STOP_SILENT = "fi.okko.training_calculator.hiit.action.STOP_SILENT"
        private const val EXTRA_TEMPLATE_ID = "template_id"
        private const val CHANNEL_ID = "hiit_session"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TAG = "training_calculator:hiit_session"
        private const val WAKE_LOCK_SLACK_MILLIS = 5 * 60 * 1000L

        fun start(context: Context, templateId: Long) {
            val intent = Intent(context, HiitSessionService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_TEMPLATE_ID, templateId)
            ContextCompat.startForegroundService(context, intent)
        }

        fun finishEarly(context: Context) = sendCommand(context, ACTION_FINISH_EARLY)
        fun cancel(context: Context) = sendCommand(context, ACTION_CANCEL)
        fun stopSilent(context: Context) = sendCommand(context, ACTION_STOP_SILENT)

        private fun sendCommand(context: Context, action: String) {
            context.startService(Intent(context, HiitSessionService::class.java).setAction(action))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: HiitSessionEngine? = null
    private var tickJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var cuePlayer: HiitCuePlayer? = null
    private val heartRateSamples = mutableListOf<HeartRateSample>()

    private val workoutRepository get() = (application as TrainingApp).workoutRepository
    private val regimeRepository get() = (application as TrainingApp).regimeRepository
    private val restApiSyncService get() = (application as TrainingApp).restApiSyncService
    private val heartRateMonitor get() = (application as TrainingApp).heartRateMonitor

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        cuePlayer = HiitCuePlayer(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                // startForegroundService demands a startForeground call within seconds;
                // post a placeholder before any DB work.
                startForegroundCompat(buildStartingNotification())
                val templateId = intent.getLongExtra(EXTRA_TEMPLATE_ID, -1L)
                val redelivered = flags and START_FLAG_REDELIVERY != 0
                if (engine == null && templateId > 0) {
                    startSession(templateId, redelivered)
                } else if (engine == null) {
                    stopSession()
                }
            }
            ACTION_FINISH_EARLY -> {
                val e = engine
                if (e != null) scope.launch { finishSession(e, e.elapsedPhasePlans()) }
            }
            ACTION_CANCEL -> {
                val e = engine
                if (e != null) scope.launch { cancelSession(e) }
            }
            ACTION_STOP_SILENT -> {
                tickJob?.cancel()
                HiitSessionHolder.state = null
                stopSession()
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun startSession(templateId: Long, redelivered: Boolean) {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val template = workoutRepository.getHiitTemplates().firstOrNull { it.id == templateId }
                val rounds = workoutRepository.getHiitTemplateRounds(templateId)
                if (template == null || rounds.isEmpty()) return@withContext null
                val adopted = if (redelivered) {
                    workoutRepository.findOpenHiitWorkout()?.takeIf { it.templateId == templateId }
                } else {
                    null
                }
                if (redelivered && adopted == null) return@withContext null
                val workoutId = adopted?.workoutId ?: workoutRepository.startHiitWorkout(templateId)
                val startedAt = adopted?.startedAtMillis
                    ?: workoutRepository.getHiitWorkoutStartMillis(workoutId)
                    ?: System.currentTimeMillis()
                SessionSeed(
                    workoutId = workoutId,
                    startedAtMillis = startedAt,
                    templateName = template.name,
                    phases = buildHiitPhasePlans(template.warmupSeconds, rounds, template.cooldownSeconds)
                )
            }
            if (loaded == null || loaded.phases.isEmpty()) {
                stopSession()
                return@launch
            }
            heartRateSamples.clear()
            val newEngine = HiitSessionEngine(
                workoutId = loaded.workoutId,
                templateId = templateId,
                templateName = loaded.templateName,
                startedAtMillis = loaded.startedAtMillis,
                phases = loaded.phases
            )
            if (redelivered) {
                newEngine.fastForward(
                    HiitTimer.elapsedWholeSeconds(loaded.startedAtMillis, System.currentTimeMillis())
                )
            }
            engine = newEngine
            if (newEngine.isFinished) {
                // The whole plan elapsed while the process was dead.
                finishSession(newEngine, newEngine.fullPhasePlans())
                return@launch
            }
            acquireWakeLock(newEngine.totalPlannedSeconds)
            val sessionState = newEngine.state().copy(currentHeartRateBpm = heartRateMonitor.state.value.currentHeartRateBpm)
            HiitSessionHolder.state = sessionState
            updateNotification(sessionState)
            startTicking(newEngine)
        }
    }

    private data class SessionSeed(
        val workoutId: Long,
        val startedAtMillis: Long,
        val templateName: String,
        val phases: List<HiitPhasePlan>
    )

    private fun startTicking(e: HiitSessionEngine) {
        tickJob?.cancel()
        tickJob = scope.launch {
            // Anchor to the monotonic clock: delay(1000) overshoots slightly and stops
            // in Doze; ticking by whole elapsed seconds keeps timing honest and
            // catches up after throttling.
            var anchor = SystemClock.elapsedRealtime()
            while (!e.isFinished) {
                delay(1000)
                val ticks = HiitTimer.elapsedWholeSeconds(anchor, SystemClock.elapsedRealtime())
                anchor += ticks * 1000L
                if (ticks == 0) continue
                var lastCues: List<HiitCueEvent> = emptyList()
                var phaseChanged = false
                repeat(ticks) {
                    if (!e.isFinished) {
                        sampleHeartRate()
                        val cues = e.tick()
                        if (cues.isNotEmpty()) lastCues = cues
                        if (cues.any { it != HiitCueEvent.CountdownTick }) phaseChanged = true
                    }
                }
                // After a catch-up burst only the final tick's cues play — a
                // machine-gun replay of missed beeps helps nobody.
                lastCues.forEach { cue -> cuePlayer?.play(cue, scope) }
                if (e.isFinished) {
                    finishSession(e, e.fullPhasePlans())
                    return@launch
                }
                val sessionState = e.state().copy(currentHeartRateBpm = heartRateMonitor.state.value.currentHeartRateBpm)
                HiitSessionHolder.state = sessionState
                if (phaseChanged) updateNotification(sessionState)
            }
        }
    }

    private suspend fun finishSession(e: HiitSessionEngine, phases: List<HiitPhasePlan>) {
        tickJob?.cancel()
        val records = phases.mapIndexed { index, phase ->
            WorkoutRepository.HiitWorkoutPhaseRecord(
                phaseIndex = index + 1,
                phaseType = phase.phaseType,
                roundIndex = phase.roundIndex,
                moveId = phase.moveId,
                durationSeconds = phase.durationSeconds
            )
        }
        // A session can outlive its plan (doze catch-up, process-death recovery, or a
        // forgotten finish): the recorded end never exceeds warmup + rounds + cooldown.
        val plannedEndMillis = e.startedAtMillis + e.totalPlannedSeconds * 1000L
        val endedAt = minOf(System.currentTimeMillis(), plannedEndMillis)
        val heartRateStats = computeHeartRateStatsFromSamples(heartRateSamples)
        withContext(Dispatchers.IO) {
            workoutRepository.completeHiitWorkout(
                workoutId = e.workoutId,
                templateId = e.templateId,
                startedAtMillis = e.startedAtMillis,
                endedAtMillis = endedAt,
                phases = records,
                avgHeartRateBpm = heartRateStats.avgBpm,
                maxHeartRateBpm = heartRateStats.maxBpm,
                heartRateSamples = heartRateSamples
            )
            // Advance the regime here, not only via the UI's version-counter path: with
            // the app swiped away there is no Activity to relay completion, and startup
            // reconciliation would then cancel the armed slot as stale. The repository
            // call is idempotent, so the UI path repeating it is a no-op.
            regimeRepository.onHiitWorkoutCompleted(e.workoutId, endedAt)
            restApiSyncService.uploadHiitWorkout(e.workoutId)
        }
        HiitSessionHolder.state = e.state(HiitSessionStatus.FINISHED).copy(
            currentHeartRateBpm = heartRateMonitor.state.value.currentHeartRateBpm
        )
        stopSession()
    }

    private suspend fun cancelSession(e: HiitSessionEngine) {
        tickJob?.cancel()
        withContext(Dispatchers.IO) {
            workoutRepository.deleteHiitWorkout(e.workoutId)
        }
        HiitSessionHolder.state = e.state(HiitSessionStatus.CANCELLED)
        stopSession()
    }

    private fun stopSession() {
        engine = null
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun sampleHeartRate() {
        val state = heartRateMonitor.state.value
        val bpm = state.currentHeartRateBpm
        if (state.isConnected && bpm != null && bpm > 0) {
            heartRateSamples += HeartRateSample(
                recordedAtMillis = System.currentTimeMillis(),
                bpm = bpm
            )
        }
    }

    override fun onDestroy() {
        tickJob?.cancel()
        scope.cancel()
        releaseWakeLock()
        cuePlayer?.release()
        cuePlayer = null
        super.onDestroy()
    }

    // --- wake lock ---

    private fun acquireWakeLock(totalPlannedSeconds: Int) {
        releaseWakeLock()
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        wakeLock = try {
            powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                acquire(totalPlannedSeconds * 1000L + WAKE_LOCK_SLACK_MILLIS)
            }
        } catch (e: RuntimeException) {
            null // Non-fatal: monotonic catch-up still keeps timing honest.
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
                "HIIT session",
                NotificationManager.IMPORTANCE_LOW
            )
            channel.description = "Live phase and countdown for a running HIIT workout"
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun baseNotificationBuilder(): NotificationCompat.Builder {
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
    }

    private fun buildStartingNotification(): android.app.Notification =
        baseNotificationBuilder()
            .setContentTitle("Starting HIIT workout…")
            .build()

    private fun updateNotification(state: HiitSessionState) {
        val notification = baseNotificationBuilder()
            .setContentTitle(notificationTitle(state))
            .setContentText(notificationText(state))
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis() + state.phaseRemainingSeconds * 1000L)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
    }

    private fun notificationTitle(state: HiitSessionState): String {
        val phaseLabel = phaseLabel(state.phaseType, state.moveName)
        val round = state.roundIndex?.let { " · Round $it/${state.roundCount}" } ?: ""
        return phaseLabel + round
    }

    private fun notificationText(state: HiitSessionState): String {
        val nextType = state.nextPhaseType ?: return "Last phase"
        val label = phaseLabel(nextType, state.nextPhaseMoveName)
        return "Next: $label (${state.nextPhaseDurationSeconds} s)"
    }

    private fun phaseLabel(type: HiitPhaseType?, moveName: String?): String = when (type) {
        HiitPhaseType.WARMUP -> "Warmup"
        HiitPhaseType.WORK -> if (moveName != null) "Work — $moveName" else "Work"
        HiitPhaseType.REST -> "Rest"
        HiitPhaseType.COOLDOWN -> "Cooldown"
        null -> "HIIT workout"
    }
}
