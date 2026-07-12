# Body Weight Tracking — Design

**Date:** 2026-07-12
**Status:** Approved (pending spec review)
**Repos affected:**
- this repo (Android app)
- `../training-calculator-backup` (Go backend)
- `../training-calculator-web` (Quasar webapp)

## Goal

Let the user log their body weight over time, view it as a chart, and choose
kg or lb as the display unit. Weight is always stored as **grams** (integer)
in every store — app SQLite, sync document, server Postgres. Entries sync
across devices like all other data.

## Decisions (user-confirmed)

- **Unit preference is per device**, not synced: the phone has a kg | lb
  segmented toggle in Settings, the webapp has the same toggle on the Stats
  page (persisted in localStorage as `tc_weight_unit`). Default: kg.
- **One entry per calendar date**, keyed `YYYY-MM-DD` (device-local date).
  Logging again on the same date overwrites that day's value. Past dates can
  be backfilled via a date picker.
- Implemented first of the three new features → app **DB_VERSION 12**,
  backend migration **0005**.

## Units & conversion

A single `WeightUnits` helper (pure Kotlin, unit-tested; mirrored as a JS
helper in the webapp) owns all conversion:

- kg → grams: `round(kg * 1000)`; grams → kg: `grams / 1000.0`
- lb → grams: `round(lb * 453.59237)`; grams → lb: `grams / 453.59237`
- Display: one decimal ("84.6 kg", "186.5 lb").
- Input parsing accepts both `.` and `,` as decimal separator; invalid or
  non-positive input is rejected with a field error, never saved.

## Android app

- **Schema:** new table
  `body_weights (date_key TEXT PRIMARY KEY, grams INTEGER NOT NULL, updated_at INTEGER NOT NULL DEFAULT 0)`.
  `DB_VERSION` 11 → 12 with an `onUpgrade` branch creating the table.
- **Repository:** body-weight CRUD lives in `WorkoutRepository`'s pattern —
  a new small `BodyWeightRepository` (list ascending by date, upsert stamping
  `updated_at = now`, delete recording tombstone entity `body_weight` with
  the date key, plus `*FromRemote` LWW helpers mirroring the existing ones).
  Wired through `TrainingApp` + `AppViewModelFactory`.
- **Settings:** kg | lb `SingleChoiceSegmentedButtonRow` in Settings under a
  "Units" heading; stored in app SharedPreferences (not encrypted — not a
  secret), read via a small `DisplayPrefs` accessor.
- **Stats tab, "Body weight" section (top of screen):** current (latest)
  weight; input field + date picker (defaults today) + Save; vico line chart
  of weight over time (y-axis in the selected unit); expandable history list
  (date, value, delete icon with confirm). Changing an existing date's value
  goes through the same input (picker set to that date).
- **XML backup:** `body_weights` added to `XmlBackupService` export/import
  (import remains full-overwrite and clears sync tombstones, as today).
- **Refresh wiring:** saving/deleting bumps an existing-style version counter
  so the Stats screen refreshes; sync-applied changes already flow through
  `dataReloadVersion`.

## Sync contract v3.1 (additive)

- Sync document gains a top-level array:
  `"body_weights": [{"date": "2026-07-12", "grams": 84600, "updated_at": 1770000000000}]`
- Tombstone entity `"body_weight"`, key = the date string (already
  normalized; no lowercasing needed).
- Same strict LWW rules as every other entity; applied in both directions by
  `RestApiSyncService.buildSyncDataset`/`applySyncDataset`, the backend
  store, and the webapp dataset store.
- README contract section updated to v3.1 (v3 clients simply never send the
  array; the server treats a missing array as empty — no compatibility
  break).

## Backend

- Migration `0005_body_weights.sql`:
  `body_weights (user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE, date text NOT NULL, grams bigint NOT NULL, client_updated_at bigint NOT NULL, PRIMARY KEY (user_id, date))`
- Store: `UpsertBodyWeight` with the standard
  `ON CONFLICT ... WHERE t.client_updated_at < EXCLUDED.client_updated_at`
  guard; included in `LoadDataset` and the sync POST path; tombstone entity
  `body_weight` handled by the existing tombstone machinery.
- Tests: LWW upsert, tombstone delete, per-user isolation, round-trip
  through `POST /api/sync` → `GET /api/sync`.

## Webapp

- `contract.js`/dataset store: `body_weights` in `emptyDataset`,
  `upsertBodyWeight(date, grams)` (stamps `updated_at`),
  `deleteBodyWeight(date)` (tombstone). Vitest coverage alongside the
  existing store tests.
- Stats page: "Body weight" card — kg | lb toggle (localStorage), entry form
  (value + date, default today), ECharts line of weight over time, history
  table with delete. Admin user-data browse page shows the weight chart too
  (it arrives with the dataset automatically).

## Testing

- App: `WeightUnits` unit tests (round-trips, rounding, parsing with comma);
  repository LWW/tombstone tests follow the existing instrumented/unit split.
- Backend: store + handler tests as above (testcontainers).
- Webapp: dataset-store Vitest cases; manual E2E — log weight on phone, sync,
  see chart on web; edit on web, sync, phone updates.

## Out of scope

- Goal weights, reminders, body-fat or other measurements.
- Multiple entries per day (per-date key is deliberate).
