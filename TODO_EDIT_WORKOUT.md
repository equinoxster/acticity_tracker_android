# Add Edit Option to HistoryView

## Objectives
Add the ability for users to edit an existing workout directly from the history view.

## Tasks
- [x] **Data Layer**: Added `updateWorkoutEntry` and `deleteWorkoutEntry` (with orphaned `workout_sets` cleanup) in `WorkoutRepository`; `WorkoutEntryItem` now carries `entryId`.
- [x] **State Management**: Updated `HistoryUiState` in `HistoryViewModel.kt` with:
    - `editWorkoutId`: Long?
    - `editEntries`: List<EditableWorkoutEntry>
    - `editStatus`: String?
- [x] **ViewModels Logic**:
    - Implemented `requestEdit(workoutId: Long)` in `HistoryViewModel`.
    - Implemented `cancelEdit()`, `confirmEdit()`, per-entry reps/weight change and delete-toggle handlers.
- [x] **UI Implementation**:
    - Added "Edit" button to the `FlowRow` in `HistoryScreen.kt`.
    - Implemented `EditWorkoutDialog` with per-set reps/weight fields and remove/restore toggle.
- [x] **Verification**:
    - Successful save refreshes the history list and the expanded details cache.
    - Edit state is isolated from Delete and Save Template state and cleared on cancel/save.
