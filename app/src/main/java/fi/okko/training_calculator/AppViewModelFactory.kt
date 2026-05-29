package fi.okko.training_calculator

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import fi.okko.training_calculator.data.MoveRepository
import fi.okko.training_calculator.data.WorkoutRepository
import fi.okko.training_calculator.history.HistoryViewModel
import fi.okko.training_calculator.moves.MovesViewModel
import fi.okko.training_calculator.stats.StatsViewModel
import fi.okko.training_calculator.workout.WorkoutViewModel

class AppViewModelFactory(
    private val moveRepository: MoveRepository,
    private val workoutRepository: WorkoutRepository
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return when {
            modelClass.isAssignableFrom(MovesViewModel::class.java) -> MovesViewModel(moveRepository) as T
            modelClass.isAssignableFrom(WorkoutViewModel::class.java) -> WorkoutViewModel(moveRepository, workoutRepository) as T
            modelClass.isAssignableFrom(HistoryViewModel::class.java) -> HistoryViewModel(workoutRepository) as T
            modelClass.isAssignableFrom(StatsViewModel::class.java) -> StatsViewModel(workoutRepository) as T
            else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
        }
    }
}
