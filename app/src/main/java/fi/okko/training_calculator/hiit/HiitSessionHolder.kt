package fi.okko.training_calculator.hiit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Process-wide bridge between HiitSessionService and the UI. The service writes on the
 * main thread; MainActivity observes via snapshot state and mirrors into
 * WorkoutViewModel.uiState. Terminal states (FINISHED/CANCELLED) stay until the
 * ViewModel acknowledges them or a new session overwrites them — if the app is closed,
 * the stale value is harmless and dies with the process.
 */
object HiitSessionHolder {
    var state by mutableStateOf<HiitSessionState?>(null)

    fun acknowledgeTerminal() {
        if (state?.status != HiitSessionStatus.RUNNING) {
            state = null
        }
    }
}
