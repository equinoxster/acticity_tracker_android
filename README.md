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
  - Start a workout from a reusable template.
  - Main screen has two actions: start empty workout, or start directly from template list.
  - Start a workout as a copy of a previous workout from history.
  - In copied-workout mode, moves are prefilled and fixed while reps/weight remain editable.
  - **NEW: "Add extra set" button during copy mode** to insert additional sets for any move mid-workout.
  - After copied entries are completed, continue by adding extra sets/moves normally.
  - Tracks elapsed time from start to end.
  - Select a move and add move sets with reps and weight.
  - Move sets are numbered inside each workout move (`Move # / Set #`).
  - If selected move is the same as previous entry move, weight auto-fills from previous entry (still editable).
  - Consecutive same-move entries stay inside the current workout move and increment set numbering.
  - **NEW: HIIT mode toggle** inside the same screen:
    - Start HIIT only from a saved HIIT template
    - Live HIIT session view shows total time left, current phase, current move, remaining phase time, and next move
    - Last-3-seconds cueing uses vibration plus a short notification beep
- History view (`History`):
  - Browse completed workouts with date, duration, workout-move count, and move-set count.
  - Expand workout to view detailed `Move # / Set #` entries.
  - Delete completed workouts with confirmation dialog.
  - Copy previous workouts to repeat them (with optional adjustments via "Add extra set").
  - Save a completed workout as a reusable template.
- Templates view (`Templates`):
  - Select an existing template.
  - Create, edit, and delete templates.
  - **NEW: HIIT template toggle** in the same screen:
    - Create HIIT templates with warmup, repeated rounds, and cooldown
    - Round editor supports copy-previous-round behavior
- **NEW: Statistics view (`Stats`):**
  - Tabbed layout to reduce scrolling:
    - `Workouts` tab for overall workout and activity metrics
    - `Moves` tab for per-move details
    - `HIIT` tab for a separate HIIT summary and per-move HIIT usage
  - Date-range selector for all-time, 30-day, and 90-day views
  - **Overall workout statistics:**
    - Total workouts completed
    - Average and maximum workout duration
    - Average and maximum weight per workout (weighted entries only, bodyweight entries excluded from avg)
    - Average, min, and max workout moves per workout
    - Average, min, and max move sets per workout
    - Average, min, and max unique moves per workout
  - **Activity and volume insights:**
    - Days since the last completed workout
    - Average gap between completed workouts
    - Total training volume and average training volume per workout
    - Top moves by total training volume
  - **Per-move statistics** (moved from History, now shown for selected move only):
    - Pick a move from dropdown to view its stats and trend chart
    - If selected move is not available in the chosen date range, app auto-selects first available move and shows an inline info message
    - Workouts using the move
    - Total reps
    - Heaviest weighted set (`weight > 0`)
    - Greatest per-set load (`reps * weight`, `weight > 0`)
     - Total training volume (`reps * weight`, weighted entries only)
    - Bodyweight entry count (`weight = 0`), excluded from max-load metrics
    - Line graph (Vico) for reps, set number, and weight history per move
  - **HIIT statistics:**
    - Total HIIT workouts completed
    - Average/max duration and round counts
    - Average warmup/cooldown, total activity time, total rest time
    - Per-move HIIT usage, work phases, work time, and rest time
- **NEW: Settings view (`Settings`)**
  - XML export and import tools
  - XML import uses **full overwrite** strategy for local database tables
  - SMB network sync to fixed host `kotinasse.local` with user-entered username and folder name
  - Auto-sync runs after XML export and XML import; manual sync is also available
  - Sync stores SMB username, folder name, and password locally (encrypted preferences with fallback)
  - Last successful network sync time is shown in local device time
  - Sync failures are warning-only (no retry queue), with specific hints for auth, access denied, DNS, timeout, and unreachable host
  - Remote backup retention keeps 3 newest timestamped XML backups and deletes older ones
  - **NEW: REST API sync settings**
    - User-configurable REST API base URL and API key
    - User-configurable workout upload suffix path (for example `/workouts`)
    - Automatic REST upload after each completed standard and HIIT workout
    - Pull/merge endpoint that imports only missing local data (moves, workouts, HIIT workouts, templates)
    - Upload-all command that pushes the full local dataset to server (`moves`, templates, workouts, HIIT data)
    - Push all moves to REST endpoint (`POST <baseUrl>/moves`)

## REST API Sync Contract

- Authentication header: `X-Api-Key: <api key>`
- Base URL is set in Settings.
- Upload URL for workouts is built as: `baseUrl + workoutPostPathSuffix`

### Endpoints used by the app

- `POST <baseUrl><workoutPostPathSuffix>`
  - Uploads one completed workout (`type: standard`) or one completed HIIT workout (`type: hiit`)
- `GET <baseUrl>/sync`
  - Returns a JSON object that may contain:
    - `moves`
    - `workout_templates`
    - `hiit_templates`
    - `workouts`
    - `hiit_workouts`
- `POST <baseUrl>/sync`
  - Uploads full local dataset in one request with keys:
    - `moves`
    - `workout_templates`
    - `hiit_templates`
    - `workouts`
    - `hiit_workouts`
  - The document shape is the same as the pull JSON below; workout entries include `side` and `duration_seconds` just like the per-workout upload
- `POST <baseUrl>/moves`
  - Uploads all moves

### Pull JSON shape (accepted by app)

```json
{
  "moves": [
    {
      "name": "Push Up",
      "movement_height": "UPPER",
      "movement_group": "PUSH",
      "weight_note": "Bodyweight",
      "is_enabled": true,
      "laterality": "BILATERAL",
      "tracking_mode": "WEIGHT"
    }
  ],
  "workout_templates": [
    {
      "name": "A Day",
      "created_at": 1717000000000,
      "entries": [
        { "move_name": "Push Up", "move_idx": 1, "set_no": 1, "reps": 12, "weight": 0.0, "duration_seconds": 0 }
      ]
    }
  ],
  "hiit_templates": [
    {
      "name": "Morning HIIT",
      "warmup_seconds": 30,
      "cooldown_seconds": 60,
      "created_at": 1717000000000,
      "rounds": [
        { "round_index": 1, "move_name": "Push Up", "activity_seconds": 30, "rest_seconds": 15 }
      ]
    }
  ],
  "workouts": [
    {
      "started_at": 1717000000000,
      "ended_at": 1717000300000,
      "duration_seconds": 300,
      "entries": [
        {
          "move_name": "Push Up",
          "move_idx": 1,
          "set_no": 1,
          "reps": 12,
          "weight": 0.0,
          "performed_at": 1717000050000,
          "side": "BOTH",
          "duration_seconds": 0
        }
      ]
    }
  ],
  "hiit_workouts": [
    {
      "started_at": 1717001000000,
      "ended_at": 1717001300000,
      "duration_seconds": 300,
      "warmup_seconds": 30,
      "cooldown_seconds": 60,
      "round_count": 1,
      "total_activity_seconds": 30,
      "total_rest_seconds": 15,
      "template_name": "Morning HIIT",
      "phases": [
        {
          "phase_index": 1,
          "phase_type": "WORK",
          "round_index": 1,
          "move_name": "Push Up",
          "duration_seconds": 30
        }
      ]
    }
  ]
}
```

Field notes:

- `laterality` on a move is `"BILATERAL"` (both limbs at once, the default) or `"UNILATERAL"` (one limb at a time). Omitted → `BILATERAL`.
- `side` on a workout entry is `"BOTH"` (default, bilateral), `"LEFT"`, or `"RIGHT"`. For a unilateral move a left and a right entry share `set_no`, forming one set. Omitted → `BOTH`.
- `tracking_mode` on a move is `"WEIGHT"` (default, tracked by reps × weight) or `"TIME"` (tracked by seconds per set). Omitted → `WEIGHT`.
- `duration_seconds` on a workout or template entry is the per-set time in seconds for a `TIME` move; it is `0` for `WEIGHT` moves (which use `reps`/`weight` instead). Omitted → `0`.
- These fields are additive and default-applied, so older clients/servers that omit them interoperate.

## UI Architecture

- `MainActivity.kt` is now a thin host screen with navigation.
- Feature UI is split into dedicated packages with ViewModels:
  - `moves/` → move management screen + `MovesViewModel`
  - `workout/` → active workout screen + `WorkoutViewModel`
  - `history/` → workout history browser + `HistoryViewModel`
  - `stats/` → statistics view + `StatsViewModel` (NEW)
- Shared formatting helpers live in `ui/common/`.
- Navigation via Compose `NavHost` with string-based routes (`navigation/Route.kt`).
- Navigation bar includes 6 tabs: Workout, Templates, Moves, History, Stats, Settings

## Data Architecture

- **Repository layer:** Separated into feature-specific repositories for clean data separation
  - `MoveRepository` → move CRUD operations (create, read, update, delete, enable/disable)
  - `WorkoutRepository` → workout logging, history, entries, set management, and **NEW: workout statistics queries**
- **Database:** SQLite via `TrainingDbHelper` with relational schema (see schema below)
- **Navigation:** Compose `NavHost` with string-based routes
  - `workout` → Active workout logging screen
  - `templates` → Template management screen
  - `moves` → Move management screen
  - `history` → Workout history browser
  - `stats` → Statistics view (NEW)
- **New Query Methods:**
  - `getWorkoutStats()` → Calculates aggregated workout statistics (duration, weight, sets, move variety)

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
  - `move_index` INTEGER NOT NULL
- `workout_entries`
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `workout_set_id` INTEGER NOT NULL REFERENCES `workout_sets(id)` ON DELETE CASCADE
  - `set_no` INTEGER NOT NULL
  - `reps` INTEGER NOT NULL
  - `weight` REAL NOT NULL
  - `performed_at` INTEGER NOT NULL
- `workout_templates` (NEW)
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `name` TEXT NOT NULL COLLATE NOCASE UNIQUE
  - `created_at` INTEGER NOT NULL
- `workout_template_entries` (NEW)
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `template_id` INTEGER NOT NULL REFERENCES `workout_templates(id)` ON DELETE CASCADE
  - `move_index` INTEGER NOT NULL
  - `set_no` INTEGER NOT NULL
  - `move_id` INTEGER NOT NULL REFERENCES `moves(id)` ON DELETE RESTRICT
  - `reps` INTEGER NOT NULL
  - `weight` REAL NOT NULL
- `hiit_templates` (NEW)
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `name` TEXT NOT NULL COLLATE NOCASE UNIQUE
  - `warmup_seconds` INTEGER NOT NULL DEFAULT 0
  - `cooldown_seconds` INTEGER NOT NULL DEFAULT 0
  - `created_at` INTEGER NOT NULL
- `hiit_template_rounds` (NEW)
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `template_id` INTEGER NOT NULL REFERENCES `hiit_templates(id)` ON DELETE CASCADE
  - `round_index` INTEGER NOT NULL
  - `move_id` INTEGER NOT NULL REFERENCES `moves(id)` ON DELETE RESTRICT
  - `activity_seconds` INTEGER NOT NULL
  - `rest_seconds` INTEGER NOT NULL
- `hiit_workouts` (NEW)
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `template_id` INTEGER NOT NULL REFERENCES `hiit_templates(id)` ON DELETE RESTRICT
  - `started_at` INTEGER NOT NULL
  - `ended_at` INTEGER
  - `duration_seconds` INTEGER
  - `warmup_seconds` INTEGER NOT NULL DEFAULT 0
  - `cooldown_seconds` INTEGER NOT NULL DEFAULT 0
  - `round_count` INTEGER NOT NULL DEFAULT 0
  - `total_activity_seconds` INTEGER NOT NULL DEFAULT 0
  - `total_rest_seconds` INTEGER NOT NULL DEFAULT 0
- `hiit_workout_phases` (NEW)
  - `id` INTEGER PRIMARY KEY AUTOINCREMENT
  - `hiit_workout_id` INTEGER NOT NULL REFERENCES `hiit_workouts(id)` ON DELETE CASCADE
  - `phase_index` INTEGER NOT NULL
  - `phase_type` TEXT NOT NULL
  - `round_index` INTEGER
  - `move_id` INTEGER
  - `duration_seconds` INTEGER NOT NULL

## Build and Run

```bash
cd /home/okko/AndroidStudioProjects/Training_calculator
./gradlew test              # Run unit tests
./gradlew assembleDebug     # Build debug APK
```

Then run on device/emulator from Android Studio.


