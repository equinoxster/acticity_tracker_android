# Multi-Device REST Sync — Design

**Date:** 2026-07-12
**Status:** Approved (pending spec review)
**Repos affected:** this app + `../training-calculator-backup` (Go REST service)

## Problem

The current REST sync is insert-only: finished workouts auto-upload (fire-and-forget,
no retry), pull is manual, duplicates are avoided by skip-if-exists, and edits,
deletions, move/template changes, and all regime state never propagate. Using the app
on two devices leaves them permanently diverged.

## Decisions (user-confirmed)

- **Conflicts:** last-write-wins by a client-set `updated_at` (epoch millis).
- **Auto-sync:** full two-way sync on app launch; keep the existing per-workout push
  after finishing a workout. No periodic background job, no new dependencies.
- **Regime:** sync everything — regime templates, active regime progress, and the
  completion log — as LWW documents.
- **Server data is disposable** (home server, docker compose); migrations may assume a
  wipe-and-recreate escape hatch exists.

## Architecture: stateless full-dataset LWW sync

No upload queue and no sync cursors. A sync is: push the full local dataset +
tombstones (server merges item-by-item, newer `updated_at` wins), then pull the
server's full dataset + tombstones and merge locally by the same rule. Any successful
sync converges both sides, so a failed after-workout push needs no bookkeeping — the
next launch sync covers it. Dataset size at personal scale (years ≈ a few MB JSON) is
trivial.

**Uniform LWW rule (both sides):**
- An incoming item replaces the stored one iff `incoming.updated_at > stored.updated_at`.
- A tombstone deletes a stored item iff `tombstone.deleted_at > stored.updated_at`.
- An incoming item is ignored when a stored tombstone has `deleted_at > incoming.updated_at`
  (deletes propagate); a newer item resurrects (re-creation after deletion works).
- Tombstones merge by max `deleted_at` and are retained indefinitely (tiny).
- Missing `updated_at` in a payload parses as 0 (v1 data is "oldest"; server stays
  tolerant of old payloads).

## Wire contract v2

Natural keys only — device-local row IDs never cross the wire. Moves, workout
templates, HIIT templates, and regime templates key by **name** (case-insensitive:
the app compares names lowercased+trimmed, the server uses `citext`); workouts and
HIIT workouts key by **`started_at`**; the active regime is a **singleton document**
(tombstone key `"active"`).

`GET /sync` returns, and `POST /sync` accepts:

```json
{
  "moves": [
    { "name": "Squat", "movement_height": "LOWER", "movement_group": "LEGS",
      "weight_note": "", "is_enabled": true, "laterality": "BILATERAL",
      "tracking_mode": "WEIGHT", "updated_at": 1720000000000 }
  ],
  "workout_templates": [
    { "name": "Leg day", "created_at": 1720000000000, "updated_at": 1720000000000,
      "entries": [ { "move_name": "Squat", "move_idx": 1, "set_no": 1, "reps": 5,
                     "weight": 100.0, "duration_seconds": 0 } ] }
  ],
  "hiit_templates": [
    { "name": "Sprints", "warmup_seconds": 60, "cooldown_seconds": 60,
      "created_at": 1720000000000, "updated_at": 1720000000000,
      "rounds": [ { "round_index": 1, "move_name": "Sprint",
                    "activity_seconds": 30, "rest_seconds": 15 } ] }
  ],
  "workouts": [
    { "started_at": 1720000000000, "ended_at": 1720003600000,
      "duration_seconds": 3600, "updated_at": 1720003600000,
      "entries": [ { "move_name": "Squat", "move_idx": 1, "set_no": 1, "reps": 5,
                     "weight": 100.0, "performed_at": 1720000100000,
                     "side": "BOTH", "duration_seconds": 0 } ] }
  ],
  "hiit_workouts": [
    { "started_at": 1720000000000, "ended_at": 1720001000000,
      "duration_seconds": 1000, "warmup_seconds": 60, "cooldown_seconds": 60,
      "round_count": 8, "total_activity_seconds": 240, "total_rest_seconds": 120,
      "template_name": "Sprints", "updated_at": 1720001000000,
      "phases": [ { "phase_index": 1, "phase_type": "WARMUP",
                    "duration_seconds": 60 } ] }
  ],
  "regime_templates": [
    { "name": "Spring block", "total_loops": 4, "loop_gap_days": 2,
      "created_at": 1720000000000, "updated_at": 1720000000000,
      "slots": [ { "slot_index": 0, "kind": "STRENGTH",
                   "template_name": "Leg day", "gap_days": 1 } ] }
  ],
  "active_regime": {
    "name": "Spring block", "total_loops": 4, "loop_gap_days": 2,
    "started_at": 1720000000000, "current_loop": 1, "current_slot_index": 2,
    "current_slot_due_at": 1720400000000, "status": "ACTIVE",
    "updated_at": 1720300000000,
    "slots": [ { "slot_index": 0, "kind": "STRENGTH",
                 "template_name": "Leg day", "gap_days": 1 } ],
    "log": [ { "loop_no": 1, "slot_index": 0, "fulfilled_kind": "STRENGTH",
               "workout_started_at": 1720000000000,
               "hiit_workout_started_at": null,
               "fulfilled_template_name": "Leg day", "label": "Leg day",
               "completed_at": 1720003600000 } ]
  },
  "tombstones": [
    { "entity": "workout", "key": "1719000000000", "deleted_at": 1720000000000 }
  ]
}
```

- `active_regime` is `null` when no regime is active.
- Tombstone `entity` values: `move`, `workout_template`, `hiit_template`, `workout`,
  `hiit_workout`, `regime_template`, `active_regime`. `key` is the lowercased+trimmed
  name, the decimal `started_at` string, or `"active"`.
- Regime slots reference workout/HIIT templates by name; regime log entries reference
  workouts by `started_at` (nullable — the importer resolves them to local row IDs and
  stores NULL when the workout is absent locally).
- The active regime's transient `in_progress_*` columns are **excluded** from the
  payload (device-local session state).
- `POST /workouts` and `POST /moves` stay as-is with the new fields added
  (`updated_at`, `tracking_mode`, entry `duration_seconds`); the server applies the
  same LWW upsert.

## Server (`training-calculator-backup`)

### Migration `0003_sync_v2.sql` (goose, auto-applied at startup as today)

- `moves`: add `tracking_mode text NOT NULL DEFAULT 'WEIGHT'`.
- All five entity tables: add `client_updated_at bigint NOT NULL DEFAULT 0`.
- New tables:
  - `regime_templates (name citext PRIMARY KEY, payload jsonb NOT NULL,
    client_updated_at bigint NOT NULL DEFAULT 0, updated_at timestamptz NOT NULL DEFAULT now())`
  - `active_regime (id integer PRIMARY KEY CHECK (id = 1), payload jsonb NOT NULL,
    client_updated_at bigint NOT NULL DEFAULT 0, updated_at timestamptz NOT NULL DEFAULT now())`
  - `tombstones (entity text NOT NULL, key text NOT NULL, deleted_at bigint NOT NULL,
    PRIMARY KEY (entity, key))`

### Store

- All upserts become LWW: `ON CONFLICT ... DO UPDATE SET ... WHERE
  excluded.client_updated_at > <table>.client_updated_at`.
- `UpsertDataset` runs in one transaction: merge tombstones (max `deleted_at`), apply
  them (delete rows older than the tombstone), then upsert items (skipping items older
  than a stored tombstone).
- Regime payloads are stored as **opaque `jsonb`** (`json.RawMessage` in Go): the
  server never interprets regime internals, so the app can evolve them without server
  releases. Only `name`/`updated_at` are extracted for keying and LWW.
- Entry-level additions (`duration_seconds`, `tracking_mode` in nested JSON) ride
  through existing `jsonb` columns; Go model structs gain the fields so round-trips
  preserve them.
- `LoadDataset` returns the new sections + all tombstones.

### Docker / operations

- Compose already has the `pgdata` named volume and startup migrations; verify with a
  fresh `docker compose up` (tables exist, data survives `down` + `up`) and document.
- New `RUNBOOK.md` in the service repo: prerequisites, first deployment (setting
  `BACKUP_API_KEY`, compose up, health check), connecting the app (Settings → REST API
  URL/key), upgrading (pull + rebuild; migrations auto-apply), backing up and restoring
  the `pgdata` volume, full reset (`docker compose down -v`), and troubleshooting
  (401s, port conflicts, migration failures, checking logs).

## App — data layer

- **`DB_VERSION` 9 → 10**, with an `onUpgrade` branch following the existing pattern:
  - `updated_at INTEGER NOT NULL DEFAULT 0` added to `moves`, `workout_templates`,
    `hiit_templates`, `workouts`, `hiit_workouts`, `regime_templates`, `active_regime`.
  - New table `sync_tombstones (entity TEXT NOT NULL, key TEXT NOT NULL,
    deleted_at INTEGER NOT NULL, PRIMARY KEY (entity, key))`.
- **Repositories stamp `updated_at = System.currentTimeMillis()`** on every durable
  create/update: move save/rename/enable/disable; template upserts (both kinds);
  `endWorkout`; history edit (`confirmEdit` path); `completeHiitWorkout`; regime
  template save; active regime start/advance/status change. Active-regime
  `in_progress_*` writes deliberately do NOT bump `updated_at` — they are excluded
  from the payload, and bumping would win LWW wars with no synced change.
- **Repositories record a tombstone** inside every delete: `deleteWorkout`,
  `deleteHiitWorkout`, `deleteTemplate`, `deleteHiitTemplate`, move delete, regime
  template delete, and active-regime clear (regime ended/discarded). Callers inherit
  this automatically.
- **Local "delete all data" does NOT write tombstones** — it is a local reset; the
  next sync restores from the server instead of wiping it. XML backup/import is
  unaffected (it serializes tables generically, so `updated_at` rides along;
  import remains full-overwrite).

## App — sync engine and triggers

- `RestApiSyncService.syncAll()`: build full dataset (now with regime sections +
  tombstones) → `POST /sync` → `GET /sync` → merge locally (LWW + tombstones, one
  transaction). Import changes from skip-if-exists to replace-if-newer; replacing a
  workout deletes its local entry/set (or phase) rows and reinserts from the payload.
  Regime import maps template names and workout `started_at` refs back to local IDs
  (NULL when absent). Replacing the active regime replaces the whole document (row +
  slots + log) but preserves local `in_progress_*` values when the local session is
  still open.
- **Launch sync:** once per process, started from `MainActivity` in the background;
  non-blocking; silent on failure. When the pull changed anything, it triggers the
  existing `dataReloadVersion` refresh path (which already refreshes every ViewModel
  and re-validates active sessions). It must not run while a workout is active —
  skip and let the next launch handle it (avoids replacing rows mid-session).
- **Per-workout push** after finishing stays (now carrying `updated_at`).
- **Settings UI:** the separate "sync from REST" / "upload all" / "push moves"
  buttons collapse into one **"Sync now"** running `syncAll()`, plus a persistent
  last-sync status line (timestamp, result, item counts). Credentials fields and
  reset stay unchanged.
- **README:** the REST contract section is updated to v2 (repo rule: README tracks
  the code).

## Known limitations (accepted)

- LWW trusts device wall clocks; two offline edits of the same item within clock-skew
  resolve arbitrarily. Harmless at single-user scale.
- Renaming a move or template creates a new identity on the wire (name is the key);
  the old name lingers on other devices until deleted manually.
- Two devices advancing the same active regime while both offline: the newer document
  wins wholesale; one slot completion can be overwritten.
- Historical/completed regimes: only the current active-regime document syncs.

## Testing

- **Server (Go):** unit tests for the LWW matrix (newer wins / older ignored / equal
  ignored), tombstone matrix (delete older, spare newer, resurrect, merge max),
  regime document round-trip, v1-payload tolerance (missing `updated_at`), plus the
  existing contract round-trip extended to the new sections. Compose smoke test
  documented in the runbook.
- **App (JVM):** LWW merge decisions and dataset/tombstone JSON build+parse extracted
  into pure helpers with unit tests; repository stamping verified through existing
  instrumented-test patterns where present.
- **Manual two-device checklist:** log on A → launch B → appears; edit workout on A →
  sync → replaced on B; delete on B → sync → gone on A; regime advances on A →
  appears advanced on B; offline finish on A → next launch pushes it.

## Delivery

One spec (this document); two implementation plans executed in order:

1. **Server plan** (`training-calculator-backup`): migration 0003, model/store/handler
   changes, tests, Docker verification, `RUNBOOK.md`. Backward compatible —
   deployable before the app updates.
2. **App plan** (this repo): DB v10, repository stamping + tombstones, sync engine v2,
   launch trigger, Settings UI, README contract update.
