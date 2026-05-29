# Training Calculator - Exercise Tracker

This app is now implemented as a local SQLite exercise tracker with a clean separation of concerns using feature-specific repositories, ViewModels, and Compose navigation.

## Implemented features

- Move management in its own view (`Moves`):
  - Create and edit moves.
  - Case-insensitive duplicate prevention (`COLLATE NOCASE`).
  - Delete only if a move has never been used.
  - Disable/enable used moves.
  - `Show disabled` filter (session only, does not persist after restart).
  - Disabled rows are dimmed in the list.
  - Inline validation error on save.
  - If delete is blocked for a used move, app shows a dialog that suggests disabling and can do it immediately.
- Workout view (`Workout`):
  - Start and end a workout.
  - Tracks elapsed time from start to end.
  - Add set entries with move, reps, and weight.
  - If selected move is the same as previous entry move, weight auto-fills from previous entry (still editable).
  - Consecutive same-move entries are grouped into the same set.
- History view (`History`):
  - Browse completed workouts with date, duration, set count, and entry count.
  - Expand workout to view detailed set entries.
  - Delete completed workouts with confirmation dialog.

## UI Architecture

- `MainActivity.kt` is now a thin host screen with navigation.
- Feature UI is split into dedicated packages with ViewModels:
  - `moves/` → move management screen + `MovesViewModel`
  - `workout/` → active workout screen + `WorkoutViewModel`
  - `history/` → workout history screen + `HistoryViewModel`
- Shared formatting helpers live in `ui/common/`.
- Navigation via Compose `NavHost` with string-based routes (`navigation/Route.kt`).

## Data Architecture

- **Repository layer:** Separated into feature-specific repositories for clean data separation
  - `MoveRepository` → move CRUD operations (create, read, update, delete, enable/disable)
  - `WorkoutRepository` → workout logging, history, entries, and set management
- **Database:** SQLite via `TrainingDbHelper` with relational schema (see schema below)
- **Navigation:** Compose `NavHost` with string-based routes
  - `workout` → Active workout logging screen
  - `moves` → Move management screen
  - `history` → Workout history browser

## SQLite Relational Schema

Database: `training_tracker.db`

- `moves`
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `name` TEXT NOT NULL COLLATE NOCASE UNIQUE
  - `is_enabled` INTEGER NOT NULL DEFAULT 1
- `workouts`
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `started_at` INTEGER NOT NULL
  - `ended_at` INTEGER
  - `duration_seconds` INTEGER
- `workout_sets`
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `workout_id` INTEGER NOT NULL REFERENCES `workouts(id)` ON DELETE CASCADE
  - `move_id` INTEGER NOT NULL REFERENCES `moves(id)` ON DELETE RESTRICT
  - `set_index` INTEGER NOT NULL
- `workout_entries`
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `workout_set_id` INTEGER NOT NULL REFERENCES `workout_sets(id)` ON DELETE CASCADE
  - `reps` INTEGER NOT NULL
  - `weight` REAL NOT NULL
  - `performed_at` INTEGER NOT NULL

## Build and Run

```bash
cd /home/okko/AndroidStudioProjects/Training_calculator
./gradlew test              # Run unit tests
./gradlew assembleDebug     # Build debug APK
```

Then run on device/emulator from Android Studio.



