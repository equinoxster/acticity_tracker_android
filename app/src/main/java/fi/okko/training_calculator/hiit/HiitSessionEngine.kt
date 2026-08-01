package fi.okko.training_calculator.hiit

import fi.okko.training_calculator.data.HiitPhaseType
import fi.okko.training_calculator.data.HiitTemplateRound

/** One planned phase of a HIIT session. Moved from WorkoutViewModel.HiitPhasePlan. */
data class HiitPhasePlan(
    val phaseType: HiitPhaseType,
    val roundIndex: Int?,
    val moveId: Long?,
    val moveName: String?,
    val durationSeconds: Int
)

fun buildHiitPhasePlans(
    warmupSeconds: Int,
    rounds: List<HiitTemplateRound>,
    cooldownSeconds: Int
): List<HiitPhasePlan> {
    val phases = mutableListOf<HiitPhasePlan>()
    if (warmupSeconds > 0) {
        phases += HiitPhasePlan(
            phaseType = HiitPhaseType.WARMUP,
            roundIndex = null,
            moveId = null,
            moveName = "Warmup",
            durationSeconds = warmupSeconds
        )
    }
    rounds.forEach { round ->
        phases += HiitPhasePlan(
            phaseType = HiitPhaseType.WORK,
            roundIndex = round.roundIndex,
            moveId = round.moveId,
            moveName = round.moveName,
            durationSeconds = round.activitySeconds
        )
        if (round.restSeconds > 0) {
            phases += HiitPhasePlan(
                phaseType = HiitPhaseType.REST,
                roundIndex = round.roundIndex,
                moveId = round.moveId,
                moveName = round.moveName,
                durationSeconds = round.restSeconds
            )
        }
    }
    if (cooldownSeconds > 0) {
        phases += HiitPhasePlan(
            phaseType = HiitPhaseType.COOLDOWN,
            roundIndex = null,
            moveId = null,
            moveName = "Cooldown",
            durationSeconds = cooldownSeconds
        )
    }
    return phases
}

enum class HiitSessionStatus { RUNNING, FINISHED, CANCELLED }

/** Cues the service turns into vibration + sound. The 3-2-1-0 pattern: three
 *  CountdownTicks, then PhaseChange (or Finished on the last boundary) IS the 0. */
sealed interface HiitCueEvent {
    data object CountdownTick : HiitCueEvent
    data object PhaseChange : HiitCueEvent
    data object Finished : HiitCueEvent
}

data class HiitSessionState(
    val status: HiitSessionStatus,
    val workoutId: Long,
    val templateId: Long,
    val templateName: String,
    val startedAtMillis: Long,
    val phaseType: HiitPhaseType?,
    val moveName: String?,
    val nextMoveName: String?,
    val nextPhaseType: HiitPhaseType?,
    val nextPhaseMoveName: String?,
    val nextPhaseDurationSeconds: Int?,
    val roundIndex: Int?,
    val roundCount: Int,
    val phaseRemainingSeconds: Int,
    val totalRemainingSeconds: Int,
    val currentHeartRateBpm: Int? = null
)

/**
 * Owns a running HIIT session: phase list, current index, remaining seconds.
 * Pure Kotlin so phase timing and cue emission are unit-testable; the service
 * supplies the clock (one tick() per elapsed whole second) and the side effects.
 */
class HiitSessionEngine(
    val workoutId: Long,
    val templateId: Long,
    val templateName: String,
    val startedAtMillis: Long,
    private val phases: List<HiitPhasePlan>
) {
    init {
        require(phases.isNotEmpty()) { "HIIT session needs at least one phase." }
    }

    val totalPlannedSeconds: Int = phases.sumOf { it.durationSeconds }

    private val roundCount: Int = phases.mapNotNull { it.roundIndex }.distinct().size

    private var phaseIndex = 0
    private var phaseRemainingSeconds = phases.first().durationSeconds
    private var totalRemainingSeconds = totalPlannedSeconds

    var isFinished = false
        private set

    fun tick(): List<HiitCueEvent> {
        if (isFinished) return emptyList()
        phaseRemainingSeconds -= 1
        totalRemainingSeconds = (totalRemainingSeconds - 1).coerceAtLeast(0)
        if (phaseRemainingSeconds > 0) {
            return if (phaseRemainingSeconds <= 3) listOf(HiitCueEvent.CountdownTick) else emptyList()
        }
        phaseIndex += 1
        val next = phases.getOrNull(phaseIndex)
        return if (next == null) {
            isFinished = true
            listOf(HiitCueEvent.Finished)
        } else {
            phaseRemainingSeconds = next.durationSeconds
            listOf(HiitCueEvent.PhaseChange)
        }
    }

    /** Replay [seconds] ticks without side effects — service restart recovery. */
    fun fastForward(seconds: Int) {
        repeat(seconds) {
            if (isFinished) return
            tick()
        }
    }

    fun state(status: HiitSessionStatus = HiitSessionStatus.RUNNING): HiitSessionState {
        val current = if (isFinished) null else phases.getOrNull(phaseIndex)
        val next = if (isFinished) null else phases.getOrNull(phaseIndex + 1)
        return HiitSessionState(
            status = status,
            workoutId = workoutId,
            templateId = templateId,
            templateName = templateName,
            startedAtMillis = startedAtMillis,
            phaseType = current?.phaseType,
            moveName = current?.moveName,
            nextMoveName = nextMovePreview(),
            nextPhaseType = next?.phaseType,
            nextPhaseMoveName = next?.moveName,
            nextPhaseDurationSeconds = next?.durationSeconds,
            roundIndex = current?.roundIndex,
            roundCount = roundCount,
            phaseRemainingSeconds = if (isFinished) 0 else phaseRemainingSeconds,
            totalRemainingSeconds = totalRemainingSeconds
        )
    }

    private fun nextMovePreview(): String? {
        val future = phases.drop(phaseIndex + 1)
        val futureWork = future.firstOrNull { it.phaseType == HiitPhaseType.WORK }
        if (futureWork != null) return futureWork.moveName
        return future.firstOrNull { it.phaseType == HiitPhaseType.COOLDOWN }?.moveName
    }

    /**
     * The plan truncated to what actually ran: phases before the current one completed
     * in full, the current phase counts only its elapsed seconds (dropped when none
     * elapsed), and later phases never started.
     */
    fun elapsedPhasePlans(): List<HiitPhasePlan> {
        if (isFinished) return phases
        val current = phases.getOrNull(phaseIndex) ?: return phases
        val completed = phases.take(phaseIndex)
        val elapsedSeconds = (current.durationSeconds - phaseRemainingSeconds)
            .coerceIn(0, current.durationSeconds)
        return if (elapsedSeconds > 0) completed + current.copy(durationSeconds = elapsedSeconds) else completed
    }

    fun fullPhasePlans(): List<HiitPhasePlan> = phases
}
