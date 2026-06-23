# Workout Regime / Calendar — Design

**Date:** 2026-06-23
**Status:** Approved, ready for planning

## Goal

Let a user define a **regime**: an ordered sequence of workout templates spaced by a
configurable number of days, repeated for a configurable number of loops. A regime can
be saved as a reusable template and started on a chosen day. While a regime is active the
app shows a timeline and lets the user start "today's workout" — either the scheduled
template, a substituted template, or a plain unguided workout.

## Key decisions

- **Adaptive / relative scheduling.** Only the *next* slot has a firm due date. When the
  linked workout finishes, the following slot's due date is computed as
  `completion_date + gap_days`. The whole chain follows the user's actual completion
  dates — missing a day just delays everything; the user never falls "behind."
- **Mixed slots.** A slot references either a strength template (`workout_templates`) or a
  HIIT template (`hiit_templates`). "Start today's workout" branches into the matching
  launch flow.
- **Two-level model** mirroring templates vs workouts: reusable **regime templates** vs a
  single running **active regime**. Only one regime active at a time.
- **Substitution.** Today's slot can be fulfilled by the scheduled template, a *different*
  template, or an unguided workout. The app trusts the user to pick a sensible swap; it
  does not enforce a match.
- **Linkage.** Only a workout *launched from the regime view* advances the regime. Ad-hoc
  workouts never touch the chain.
- **No skip button.** If a slot isn't done it simply stays due/overdue until fulfilled.
- **Timeline view is the app's landing screen** (NavHost start destination, first tab).
- **Snapshot, don't reference** (judgment call): starting a regime copies the slot
  structure + template names into the active regime, so later renaming/deleting a template
  cannot corrupt a running regime.
- **No in-place editing of an active regime** (judgment call): to change course, end the
  regime and start fresh; the saved regime template can still be edited anytime.
- **No regime archive** (judgment call): only the one active/just-completed regime is
  persisted. Individual workouts already live in History.

## Domain model

A **regime template**: `name`, ordered list of **slots**, `total_loops`, `loop_gap_days`.

A **slot**: `slot_index`, `template_kind` (`STRENGTH` | `HIIT`), `template_id`, `gap_days`
(days after the *previous* slot's completion until this slot is due).

Scheduling rules:
- First slot of the first loop is due on the regime **start date**.
- For slot `i > 0` within a loop: due = previous completion + `slot[i].gap_days`.
- At a loop boundary (after the last slot of a loop): next loop's slot 0 due =
  last completion + `loop_gap_days`.
- Regime ends after the last slot of the last loop.

**Gap example** — `[Upper (strength), HIIT (gap 2), Lower (gap 1)]`, `loop_gap 3`,
`4 loops`, started Mon Jun 23:

Upper due Mon → finish Mon → HIIT due Wed (+2) → finish Wed → Lower due Thu (+1) →
finish Thu → Loop 2 Upper due Sun (+3) → … → ends after loop 4. Finishing Upper a day
late (Tue) shifts HIIT to Thu; the chain follows actual completion dates.

Due dates are stored as day-granularity millis (start of local day). Completion uses the
workout's `ended_at` date.

## Database (`TrainingDbHelper`, `DB_VERSION` 8 → 9)

New tables (all timestamps in millis, FKs enabled, matching existing conventions):

```sql
CREATE TABLE regime_templates (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL COLLATE NOCASE UNIQUE,
    total_loops INTEGER NOT NULL,
    loop_gap_days INTEGER NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE TABLE regime_template_slots (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    regime_template_id INTEGER NOT NULL,
    slot_index INTEGER NOT NULL,
    template_kind TEXT NOT NULL,            -- 'STRENGTH' | 'HIIT'
    template_id INTEGER NOT NULL,
    gap_days INTEGER NOT NULL,
    FOREIGN KEY(regime_template_id) REFERENCES regime_templates(id) ON DELETE CASCADE
);

CREATE TABLE active_regime (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    regime_template_id INTEGER,             -- reference only; nullable
    name TEXT NOT NULL,                     -- snapshot
    total_loops INTEGER NOT NULL,
    loop_gap_days INTEGER NOT NULL,
    started_at INTEGER NOT NULL,
    current_loop INTEGER NOT NULL,          -- 1-based
    current_slot_index INTEGER NOT NULL,    -- 0-based
    current_slot_due_at INTEGER NOT NULL,   -- day-granularity millis
    status TEXT NOT NULL,                   -- 'ACTIVE' | 'COMPLETED'
    in_progress_kind TEXT,                  -- 'STRENGTH' | 'HIIT' | NULL
    in_progress_workout_id INTEGER,
    in_progress_hiit_workout_id INTEGER
);

CREATE TABLE active_regime_slots (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    active_regime_id INTEGER NOT NULL,
    slot_index INTEGER NOT NULL,
    template_kind TEXT NOT NULL,
    template_id INTEGER,                    -- nullable: template may be deleted later
    template_name TEXT NOT NULL,            -- snapshot for display
    gap_days INTEGER NOT NULL,
    FOREIGN KEY(active_regime_id) REFERENCES active_regime(id) ON DELETE CASCADE
);

CREATE TABLE regime_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    active_regime_id INTEGER NOT NULL,
    loop_no INTEGER NOT NULL,
    slot_index INTEGER NOT NULL,
    fulfilled_kind TEXT NOT NULL,           -- 'STRENGTH' | 'HIIT'
    workout_id INTEGER,
    hiit_workout_id INTEGER,
    label TEXT NOT NULL,                    -- what was actually done (for substitution display)
    completed_at INTEGER NOT NULL,
    FOREIGN KEY(active_regime_id) REFERENCES active_regime(id) ON DELETE CASCADE
);
```

`onUpgrade`: add an `if (oldVersion < 9) { createRegimeTables(db) }` branch.

## Navigation & screens

- New `Route.REGIME = "regime"`, added as the **first** bottom-bar tab
  (`"Regime"`, `Icons.Filled.CalendarMonth`) and the **NavHost start destination**.
- **`regime/RegimeScreen.kt`** (timeline, stateless):
  - *Active state:* header "Loop N of M"; completed slots (real dates, tap → History);
    a prominent **Today** card with `Start scheduled` / `Substitute` / `Unguided`;
    upcoming slots with *projected* dates and loop dividers.
  - *Empty state:* "Start a regime" (pick saved template + start date) / "Create regime."
  - *Completed state:* "🎉 Regime complete" + "Start new" + "End regime."
- **`regime/RegimeCreateScreen.kt`** (create/edit a regime template, stateless): name;
  add/reorder/remove slots (each: pick strength-or-HIIT template + `gap_days`); set
  `total_loops` and `loop_gap_days`; Save (upsert with name-conflict handling like
  existing template upserts).

## Behavior / flows

- **Start regime:** pick saved regime template + start date → snapshot into `active_regime`
  + `active_regime_slots`; `current_loop = 1`, `current_slot_index = 0`,
  `current_slot_due_at = start date`.
- **Today's slot — 3 launch paths,** each sets `active_regime.in_progress_*` and navigates
  to the Workout tab via the existing
  `startWorkoutFromTemplate` / `startHiitWorkoutFromTemplate` / start-blank flows:
  - **Start scheduled** — the slot's snapshotted template (disabled if its `template_id`
    no longer exists).
  - **Substitute** — pick any other template (strength or HIIT).
  - **Unguided** — a blank workout.
- **Advance** (the core logic, pure & unit-testable): when the linked workout finishes,
  insert a `regime_log` row, compute the next due date
  (`completion + slot[i+1].gap_days`, or `+ loop_gap_days` at a loop boundary), bump
  `current_slot_index` / `current_loop`, clear `in_progress_*`. Advancing past the last
  slot of the last loop sets `status = 'COMPLETED'`.
- **End regime:** clears the active regime (CASCADE removes its slots + log) so a new one
  can be started.

## Architecture wiring

- **`data/RegimeRepository.kt`** (new) — all regime SQL plus the advance/due-date logic.
  Kept separate from the already-large `WorkoutRepository`. The pure schedule math
  (next-due-date given current position + completion date) is factored into plain
  functions so it can be unit-tested on the JVM without `Context`.
- **`Models.kt`** — new DTOs (`RegimeTemplate`, `RegimeSlot`, `RegimeTemplateItem`,
  `ActiveRegime`, `ActiveRegimeSlot`, `RegimeLogEntry`, timeline view models) and result
  types (`RegimeTemplateUpsertResult`, `StartRegimeResult`).
- **`regime/RegimeViewModel.kt`** + `RegimeUiState` — exposes `uiState` via
  `mutableStateOf`, repository calls on `Dispatchers.IO`, following existing patterns.
- **`AppViewModelFactory`** + **`MainActivity`** — register and build `RegimeViewModel`;
  add the route/tab; set start destination to `Route.REGIME`.
- **Cross-screen refresh:** `RegimeViewModel.onWorkoutCompleted()` /
  `onHiitWorkoutCompleted()` hooked into the existing `completedWorkoutVersion` /
  `completedHiitWorkoutVersion` `LaunchedEffect` watchers in `MainActivity`. When a
  workout finishes, the regime checks whether the completed workout matches its
  `in_progress_*` id and, if so, advances. Launching a regime workout bumps a counter that
  navigates the user to the Workout tab.

## Testing

- **JVM unit tests** (`app/src/test`) for the pure schedule logic: next-due-date across
  inter-slot gaps and loop boundaries; completion advancing current_loop/slot;
  regime-complete detection; late-completion adaptive shift.
- **Instrumented tests** (`app/src/androidTest`) for `RegimeRepository` CRUD,
  snapshot-on-start, advance, and the migration (v8 → v9).

## Out of scope (v1)

- Editing an active regime in place.
- An archive/history of past regimes.
- Reminders/notifications for due workouts.
- A month-grid calendar visualization.
