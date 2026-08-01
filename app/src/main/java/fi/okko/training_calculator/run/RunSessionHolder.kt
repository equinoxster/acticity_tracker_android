package fi.okko.training_calculator.run

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class RunSessionStatus { COUNTDOWN, RUNNING, PAUSED, FINISHED, DISCARDED }

data class RunSessionState(
    val runId: Long,
    val activityType: String,
    val routeTag: String,
    val startedAtMillis: Long,
    val status: RunSessionStatus,
    val countdownSecondsRemaining: Int? = null,
    val activeSeconds: Long,
    val distanceM: Double,
    val currentPaceSecPerKm: Double?,
    val avgPaceSecPerKm: Double?,
    val currentHeartRateBpm: Int? = null
)

/**
 * Process-wide bridge between RunSessionService and the UI, mirroring HiitSessionHolder:
 * the service writes on the main thread; MainActivity observes via snapshot state and
 * mirrors into WorkoutViewModel.uiState. Terminal states stay until acknowledged.
 */
object RunSessionHolder {
    var state by mutableStateOf<RunSessionState?>(null)

    fun acknowledgeTerminal() {
        val status = state?.status
        if (
            status != RunSessionStatus.COUNTDOWN &&
            status != RunSessionStatus.RUNNING &&
            status != RunSessionStatus.PAUSED
        ) {
            state = null
        }
    }
}
