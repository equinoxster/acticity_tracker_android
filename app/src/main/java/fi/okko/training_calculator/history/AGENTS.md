# History

## Purpose

Browse completed workouts (standard and HIIT), expand details, edit, delete, copy, and save a workout as a template.

## Ownership

- `HistoryViewModel.kt`, `HistoryScreen.kt`.

## Local Contracts

- The list is month-paged (`showPreviousMonth` / `showNextMonth`). `HistoryItem` is a sealed interface combining standard and HIIT workout rows.
- Edit-in-place uses `EditableWorkoutEntry` (per-set reps/weight + a delete toggle); `confirmEdit()` persists via `WorkoutRepository.updateWorkoutEntry` / `deleteWorkoutEntry`, which also clean up orphaned `workout_sets`. Edit state is isolated from delete and save-template state.
- "Save as template" bumps `templateSavedVersion`; `MainActivity` then refreshes `WorkoutViewModel`'s templates.
- "Copy workout" calls `workoutViewModel.startWorkoutFromHistory(...)` and navigates to the Workout tab (wired in `MainActivity`).
- Delete requires confirmation.

## Verification

No package-specific tests; `./gradlew assembleDebug` / `lint`.
