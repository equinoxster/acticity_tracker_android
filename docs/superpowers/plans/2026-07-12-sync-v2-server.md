# Sync v2 — Server (Go REST service) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Upgrade `training-calculator-backup` to sync contract v2: last-write-wins upserts by client `updated_at`, tombstoned deletions, opaque regime documents, the fields the app added (`tracking_mode`, entry `duration_seconds`), plus Docker persistence verification and a runbook.

**Architecture:** The wire shape stays a single full-dataset JSON document on `GET/POST /sync`. Every entity table gains `client_updated_at`; all upserts add `WHERE <table>.client_updated_at < EXCLUDED.client_updated_at`. A `tombstones` table records deletions; `UpsertDataset` merges tombstones (max `deleted_at`), applies them, then upserts items that aren't tombstoned-newer. Regime templates and the active regime are stored as opaque `jsonb` payloads — the server extracts only `name`/`updated_at` for keying.

**Tech Stack:** Go 1.26, net/http, pgx/pgxpool, goose migrations (embedded, auto-run at startup), testify + testcontainers-go (Postgres 16), docker compose.

**Spec:** `docs/superpowers/specs/2026-07-12-multi-device-rest-sync-design.md` (in the app repo — this plan lives there too; all file paths below are relative to `/home/okko/AndroidStudioProjects/training-calculator-backup`).

## Global Constraints

- Working directory for ALL tasks: `/home/okko/AndroidStudioProjects/training-calculator-backup` (its own git repo, currently on branch `development`; work on `feature/sync-v2` branched from it, merge back at the end, keep the branch, do not push).
- Commit style: human-authored messages, no AI attribution trailers.
- Uniform LWW rule: incoming wins iff `incoming.updated_at > stored`; tombstone deletes iff `deleted_at > stored.updated_at`; incoming item ignored iff a stored tombstone has `deleted_at > incoming.updated_at`; tombstones merge by max; missing `updated_at` = 0.
- Tombstone entities/keys: `move` / `workout_template` / `hiit_template` / `regime_template` keyed by lowercased+trimmed name; `workout` / `hiit_workout` keyed by decimal `started_at`; `active_regime` keyed by `"active"`.
- v1 tolerance: old payloads (no `updated_at`) must still return 200. Their items parse with `updated_at = 0`, so they insert when new but never overwrite (documented behavior).
- Pushing `"active_regime": null` does NOT delete the server's active regime — only a tombstone deletes.
- Endpoints unchanged: `POST /workouts`, `POST /moves`, `GET /sync`, `POST /sync`, `GET /health`.
- Test commands: `go vet ./...` and `go test ./...` (store/contract tests spin up Postgres via testcontainers — Docker must be running).

---

### Task 1: Contract v2 model types (TDD)

**Files:**
- Modify: `internal/model/model.go`
- Test: `internal/model/model_test.go`

**Interfaces:**
- Consumes: nothing new.
- Produces (used by Tasks 2–4):
  - `Move.TrackingMode string`, `Move.UpdatedAt int64`
  - `WorkoutEntry.DurationSeconds int`, `TemplateEntry.DurationSeconds int`
  - `UpdatedAt int64` on `Workout`, `HiitWorkout`, `WorkoutTemplate`, `HiitTemplate`
  - `type Tombstone struct { Entity, Key string; DeletedAt int64 }` (json: `entity`, `key`, `deleted_at`)
  - `type RegimeDocument struct { Raw json.RawMessage }` with custom JSON marshal/unmarshal and `Meta() (name string, updatedAt int64)`
  - `Dataset` gains `RegimeTemplates []RegimeDocument` (json `regime_templates`), `ActiveRegime *RegimeDocument` (json `active_regime`, null when absent), `Tombstones []Tombstone` (json `tombstones`); `NewEmptyDataset()` keeps all slices non-nil.

- [ ] **Step 1: Write the failing tests**

Append to `internal/model/model_test.go`:

```go
const sampleDatasetV2 = `{
  "moves": [
    {"name":"Push Up","movement_height":"UPPER","movement_group":"PUSH","weight_note":"BW",
     "is_enabled":true,"laterality":"UNILATERAL","tracking_mode":"TIME","updated_at":1720000000001}
  ],
  "workout_templates": [
    {"name":"A Day","created_at":1717000000000,"updated_at":1720000000002,
     "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,"reps":12,"weight":0.0,"duration_seconds":45}]}
  ],
  "hiit_templates": [],
  "workouts": [
    {"started_at":1717000000000,"ended_at":1717000300000,"duration_seconds":300,"updated_at":1720000000003,
     "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,"reps":12,"weight":20.5,
                 "performed_at":1717000050000,"side":"LEFT","duration_seconds":30}]}
  ],
  "hiit_workouts": [],
  "regime_templates": [
    {"name":"Spring block","total_loops":4,"loop_gap_days":2,"created_at":1,"updated_at":1720000000004,
     "slots":[{"slot_index":0,"kind":"STRENGTH","template_name":"A Day","gap_days":1}]}
  ],
  "active_regime": {"name":"Spring block","status":"ACTIVE","updated_at":1720000000005,
                    "slots":[],"log":[]},
  "tombstones": [
    {"entity":"workout","key":"1716000000000","deleted_at":1720000000006}
  ]
}`

func TestDatasetV2RoundTrip(t *testing.T) {
	var ds Dataset
	if err := json.Unmarshal([]byte(sampleDatasetV2), &ds); err != nil {
		t.Fatalf("unmarshal v2: %v", err)
	}
	if ds.Moves[0].TrackingMode != "TIME" || ds.Moves[0].UpdatedAt != 1720000000001 {
		t.Fatalf("move v2 fields lost: %+v", ds.Moves[0])
	}
	if ds.WorkoutTemplates[0].UpdatedAt != 1720000000002 || ds.WorkoutTemplates[0].Entries[0].DurationSeconds != 45 {
		t.Fatalf("template v2 fields lost: %+v", ds.WorkoutTemplates[0])
	}
	if ds.Workouts[0].UpdatedAt != 1720000000003 || ds.Workouts[0].Entries[0].DurationSeconds != 30 {
		t.Fatalf("workout v2 fields lost: %+v", ds.Workouts[0])
	}
	if len(ds.RegimeTemplates) != 1 {
		t.Fatalf("regime templates lost")
	}
	name, up := ds.RegimeTemplates[0].Meta()
	if name != "Spring block" || up != 1720000000004 {
		t.Fatalf("regime meta wrong: %q %d", name, up)
	}
	if ds.ActiveRegime == nil {
		t.Fatalf("active regime lost")
	}
	if _, up := ds.ActiveRegime.Meta(); up != 1720000000005 {
		t.Fatalf("active regime meta wrong")
	}
	if len(ds.Tombstones) != 1 || ds.Tombstones[0].Entity != "workout" ||
		ds.Tombstones[0].Key != "1716000000000" || ds.Tombstones[0].DeletedAt != 1720000000006 {
		t.Fatalf("tombstones wrong: %+v", ds.Tombstones)
	}

	out, err := json.Marshal(ds)
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	// The regime documents must survive byte-for-byte semantically: re-parse and compare.
	var again Dataset
	if err := json.Unmarshal(out, &again); err != nil {
		t.Fatalf("re-unmarshal: %v", err)
	}
	n2, u2 := again.RegimeTemplates[0].Meta()
	if n2 != "Spring block" || u2 != 1720000000004 {
		t.Fatalf("regime doc did not round-trip")
	}
	if !strings.Contains(string(out), `"total_loops":4`) {
		t.Fatalf("opaque regime fields dropped on marshal: %s", out)
	}
}

func TestDatasetV1PayloadStillParses(t *testing.T) {
	// The pre-v2 document: no updated_at, no tracking_mode, no regime sections.
	var ds Dataset
	if err := json.Unmarshal([]byte(sampleDataset), &ds); err != nil {
		t.Fatalf("v1 dataset must still parse: %v", err)
	}
	if ds.Moves[0].UpdatedAt != 0 || ds.Moves[0].TrackingMode != "" {
		t.Fatalf("v1 defaults wrong: %+v", ds.Moves[0])
	}
	if ds.ActiveRegime != nil || len(ds.Tombstones) != 0 {
		t.Fatalf("v1 defaults for new sections wrong")
	}
}

func TestEmptyDatasetSerializesNewSectionsAsArraysAndNull(t *testing.T) {
	out, err := json.Marshal(NewEmptyDataset())
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	s := string(out)
	for _, want := range []string{`"regime_templates":[]`, `"tombstones":[]`, `"active_regime":null`} {
		if !strings.Contains(s, want) {
			t.Fatalf("missing %s in %s", want, s)
		}
	}
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `go test ./internal/model/`
Expected: FAIL — compile errors (`TrackingMode`, `RegimeDocument`, `Tombstones` undefined).

- [ ] **Step 3: Implement the model changes**

In `internal/model/model.go`: add `"encoding/json"` to imports (create an `import` block). Add fields to existing structs:

```go
type Move struct {
	Name           string `json:"name"`
	MovementHeight string `json:"movement_height"`
	MovementGroup  string `json:"movement_group"`
	WeightNote     string `json:"weight_note"`
	IsEnabled      bool   `json:"is_enabled"`
	Laterality     string `json:"laterality"`
	TrackingMode   string `json:"tracking_mode"`
	UpdatedAt      int64  `json:"updated_at"`
}
```

Add `DurationSeconds int \`json:"duration_seconds"\`` as the last field of both `WorkoutEntry` and `TemplateEntry`. Add `UpdatedAt int64 \`json:"updated_at"\`` as the last field of `Workout`, `HiitWorkout`, `WorkoutTemplate`, and `HiitTemplate`.

Append the new types:

```go
// Tombstone records a deletion so it propagates to every device. Entity/key
// pairs follow the contract: name-keyed entities use lowercased+trimmed names,
// workouts use the decimal started_at, the active regime uses "active".
type Tombstone struct {
	Entity    string `json:"entity"`
	Key       string `json:"key"`
	DeletedAt int64  `json:"deleted_at"`
}

// RegimeDocument is an opaque client-owned JSON document. The server stores it
// verbatim and extracts only the LWW metadata, so the app can evolve regime
// internals without a server release.
type RegimeDocument struct {
	Raw json.RawMessage
}

func (d *RegimeDocument) UnmarshalJSON(b []byte) error {
	d.Raw = append(d.Raw[:0], b...)
	return nil
}

func (d RegimeDocument) MarshalJSON() ([]byte, error) {
	if len(d.Raw) == 0 {
		return []byte("null"), nil
	}
	return d.Raw, nil
}

// Meta extracts the LWW key and timestamp from the document.
func (d RegimeDocument) Meta() (name string, updatedAt int64) {
	var m struct {
		Name      string `json:"name"`
		UpdatedAt int64  `json:"updated_at"`
	}
	_ = json.Unmarshal(d.Raw, &m)
	return m.Name, m.UpdatedAt
}
```

Extend `Dataset` and `NewEmptyDataset`:

```go
type Dataset struct {
	Moves            []Move            `json:"moves"`
	WorkoutTemplates []WorkoutTemplate `json:"workout_templates"`
	HiitTemplates    []HiitTemplate    `json:"hiit_templates"`
	Workouts         []Workout         `json:"workouts"`
	HiitWorkouts     []HiitWorkout     `json:"hiit_workouts"`
	RegimeTemplates  []RegimeDocument  `json:"regime_templates"`
	ActiveRegime     *RegimeDocument   `json:"active_regime"`
	Tombstones       []Tombstone       `json:"tombstones"`
}

func NewEmptyDataset() Dataset {
	return Dataset{
		Moves:            []Move{},
		WorkoutTemplates: []WorkoutTemplate{},
		HiitTemplates:    []HiitTemplate{},
		Workouts:         []Workout{},
		HiitWorkouts:     []HiitWorkout{},
		RegimeTemplates:  []RegimeDocument{},
		Tombstones:       []Tombstone{},
	}
}
```

- [ ] **Step 4: Run tests to verify they pass**

Run: `go test ./internal/model/ && go vet ./internal/model/`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git checkout -b feature/sync-v2
git add internal/model/
git commit -m "Extend wire model to sync contract v2"
```

---

### Task 2: Migration 0003 + LWW upserts for core entities (TDD)

**Files:**
- Create: `internal/store/migrations/0003_sync_v2.sql`
- Modify: `internal/store/postgres.go`
- Test: `internal/store/postgres_test.go`

**Interfaces:**
- Consumes: Task 1 model fields.
- Produces: all existing store methods now LWW-aware; every upsert writes `client_updated_at` and updates only when `EXCLUDED.client_updated_at` is greater; `LoadDataset` returns `UpdatedAt`/`TrackingMode` populated. Helper `normalizeNameKey(s string) string` (lowercase+trim) used by Task 3.

- [ ] **Step 1: Write the migration**

Create `internal/store/migrations/0003_sync_v2.sql`:

```sql
-- internal/store/migrations/0003_sync_v2.sql
-- +goose Up
ALTER TABLE moves ADD COLUMN tracking_mode text NOT NULL DEFAULT 'WEIGHT';
ALTER TABLE moves ADD COLUMN client_updated_at bigint NOT NULL DEFAULT 0;
ALTER TABLE workout_templates ADD COLUMN client_updated_at bigint NOT NULL DEFAULT 0;
ALTER TABLE hiit_templates ADD COLUMN client_updated_at bigint NOT NULL DEFAULT 0;
ALTER TABLE workouts ADD COLUMN client_updated_at bigint NOT NULL DEFAULT 0;
ALTER TABLE hiit_workouts ADD COLUMN client_updated_at bigint NOT NULL DEFAULT 0;

CREATE TABLE regime_templates (
    name              citext      PRIMARY KEY,
    payload           jsonb       NOT NULL,
    client_updated_at bigint      NOT NULL DEFAULT 0,
    updated_at        timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE active_regime (
    id                integer     PRIMARY KEY CHECK (id = 1),
    payload           jsonb       NOT NULL,
    client_updated_at bigint      NOT NULL DEFAULT 0,
    updated_at        timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE tombstones (
    entity     text   NOT NULL,
    key        text   NOT NULL,
    deleted_at bigint NOT NULL,
    PRIMARY KEY (entity, key)
);

-- +goose Down
DROP TABLE IF EXISTS tombstones;
DROP TABLE IF EXISTS active_regime;
DROP TABLE IF EXISTS regime_templates;
ALTER TABLE hiit_workouts DROP COLUMN client_updated_at;
ALTER TABLE workouts DROP COLUMN client_updated_at;
ALTER TABLE hiit_templates DROP COLUMN client_updated_at;
ALTER TABLE workout_templates DROP COLUMN client_updated_at;
ALTER TABLE moves DROP COLUMN client_updated_at;
ALTER TABLE moves DROP COLUMN tracking_mode;
```

- [ ] **Step 2: Write the failing LWW tests**

Append to `internal/store/postgres_test.go` (the file already has `testPool`, `resetDB`, and imports for `context`, `testing`, `require`, `model`). Note `resetDB` truncates tables by name — extend its table list with `regime_templates, active_regime, tombstones` (open the function and add them to the TRUNCATE statement):

```go
func TestLWW_NewerMoveWins_OlderIgnored(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	require.NoError(t, s.UpsertMoves(ctx, []model.Move{{Name: "Squat", WeightNote: "v1", UpdatedAt: 100}}))
	// Newer wins.
	require.NoError(t, s.UpsertMoves(ctx, []model.Move{{Name: "Squat", WeightNote: "v2", UpdatedAt: 200}}))
	ds, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, ds.Moves, 1)
	require.Equal(t, "v2", ds.Moves[0].WeightNote)
	require.Equal(t, int64(200), ds.Moves[0].UpdatedAt)
	// Older ignored.
	require.NoError(t, s.UpsertMoves(ctx, []model.Move{{Name: "Squat", WeightNote: "stale", UpdatedAt: 150}}))
	ds, err = s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Equal(t, "v2", ds.Moves[0].WeightNote)
	// Equal ignored (stored wins ties).
	require.NoError(t, s.UpsertMoves(ctx, []model.Move{{Name: "Squat", WeightNote: "tie", UpdatedAt: 200}}))
	ds, err = s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Equal(t, "v2", ds.Moves[0].WeightNote)
}

func TestLWW_WorkoutEditReplacesEntries(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	w := model.Workout{StartedAt: 1000, EndedAt: 2000, DurationSeconds: 1,
		Entries: []model.WorkoutEntry{{MoveName: "Squat", MoveIdx: 1, SetNo: 1, Reps: 5, Weight: 100}},
		UpdatedAt: 100}
	require.NoError(t, s.UpsertWorkout(ctx, w))

	w.Entries[0].Reps = 8
	w.UpdatedAt = 200
	require.NoError(t, s.UpsertWorkout(ctx, w))

	ds, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, ds.Workouts, 1)
	require.Equal(t, 8, ds.Workouts[0].Entries[0].Reps)
	require.Equal(t, int64(200), ds.Workouts[0].UpdatedAt)
}

func TestMoves_TrackingModeAndDurationSecondsPersist(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	require.NoError(t, s.UpsertMoves(ctx, []model.Move{{Name: "Plank", TrackingMode: "TIME", UpdatedAt: 1}}))
	require.NoError(t, s.UpsertWorkout(ctx, model.Workout{StartedAt: 1, UpdatedAt: 1,
		Entries: []model.WorkoutEntry{{MoveName: "Plank", MoveIdx: 1, SetNo: 1, DurationSeconds: 60}}}))

	ds, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Equal(t, "TIME", ds.Moves[0].TrackingMode)
	require.Equal(t, 60, ds.Workouts[0].Entries[0].DurationSeconds)
}

func TestV1Payload_InsertsButNeverOverwrites(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	// v1 client: updated_at absent -> 0. First write inserts.
	require.NoError(t, s.UpsertMoves(ctx, []model.Move{{Name: "Row", WeightNote: "first"}}))
	ds, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Equal(t, "first", ds.Moves[0].WeightNote)
	// Second v1 write (also 0) does not overwrite: LWW requires strictly newer.
	require.NoError(t, s.UpsertMoves(ctx, []model.Move{{Name: "Row", WeightNote: "second"}}))
	ds, err = s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Equal(t, "first", ds.Moves[0].WeightNote)
}
```

- [ ] **Step 3: Run tests to verify they fail**

Run: `go test ./internal/store/ -run 'TestLWW|TestMoves_Tracking|TestV1Payload'`
Expected: FAIL (columns missing until the code uses them / values not persisted).

- [ ] **Step 4: Implement LWW in `postgres.go`**

Add near the top of `postgres.go`:

```go
// normalizeNameKey produces the tombstone key for name-keyed entities.
func normalizeNameKey(s string) string { return strings.ToLower(strings.TrimSpace(s)) }
```

Replace `upsertMoves` with:

```go
func upsertMoves(ctx context.Context, q querier, moves []model.Move) error {
	const sql = `
		INSERT INTO moves (name, movement_height, movement_group, weight_note, is_enabled,
		                   laterality, tracking_mode, client_updated_at, updated_at)
		VALUES ($1, $2, $3, $4, $5, $6, $7, $8, now())
		ON CONFLICT (name) DO UPDATE SET
			movement_height   = EXCLUDED.movement_height,
			movement_group    = EXCLUDED.movement_group,
			weight_note       = EXCLUDED.weight_note,
			is_enabled        = EXCLUDED.is_enabled,
			laterality        = EXCLUDED.laterality,
			tracking_mode     = EXCLUDED.tracking_mode,
			client_updated_at = EXCLUDED.client_updated_at,
			updated_at        = now()
		WHERE moves.client_updated_at < EXCLUDED.client_updated_at`
	for _, m := range moves {
		if strings.TrimSpace(m.Name) == "" {
			continue
		}
		laterality := m.Laterality
		if laterality == "" {
			laterality = "BILATERAL"
		}
		trackingMode := m.TrackingMode
		if trackingMode == "" {
			trackingMode = "WEIGHT"
		}
		if skip, err := tombstonedAfter(ctx, q, "move", normalizeNameKey(m.Name), m.UpdatedAt); err != nil {
			return err
		} else if skip {
			continue
		}
		if _, err := q.Exec(ctx, sql, m.Name, m.MovementHeight, m.MovementGroup, m.WeightNote,
			m.IsEnabled, laterality, trackingMode, m.UpdatedAt); err != nil {
			return err
		}
	}
	return nil
}

// tombstonedAfter reports whether a tombstone strictly newer than updatedAt
// exists — such items stay deleted (spec: deletes propagate, newer resurrects).
func tombstonedAfter(ctx context.Context, q querier, entity, key string, updatedAt int64) (bool, error) {
	var exists bool
	err := q.QueryRow(ctx,
		`SELECT EXISTS(SELECT 1 FROM tombstones WHERE entity = $1 AND key = $2 AND deleted_at > $3)`,
		entity, key, updatedAt).Scan(&exists)
	return exists, err
}
```

Apply the same three changes to every other upsert — add `client_updated_at` to the column list and `SET`, append the `WHERE <table>.client_updated_at < EXCLUDED.client_updated_at` clause, and guard with `tombstonedAfter` before the `Exec`:

`upsertWorkout` (entity `"workout"`, key `strconv.FormatInt(w.StartedAt, 10)` — add `"strconv"` to imports):

```go
func upsertWorkout(ctx context.Context, q querier, w model.Workout) error {
	entries, err := jsonBytes(w.Entries)
	if err != nil {
		return err
	}
	if skip, err := tombstonedAfter(ctx, q, "workout", strconv.FormatInt(w.StartedAt, 10), w.UpdatedAt); err != nil {
		return err
	} else if skip {
		return nil
	}
	const sql = `
		INSERT INTO workouts (started_at, ended_at, duration_seconds, entries, client_updated_at, updated_at)
		VALUES ($1, $2, $3, $4, $5, now())
		ON CONFLICT (started_at) DO UPDATE SET
			ended_at          = EXCLUDED.ended_at,
			duration_seconds  = EXCLUDED.duration_seconds,
			entries           = EXCLUDED.entries,
			client_updated_at = EXCLUDED.client_updated_at,
			updated_at        = now()
		WHERE workouts.client_updated_at < EXCLUDED.client_updated_at`
	_, err = q.Exec(ctx, sql, w.StartedAt, w.EndedAt, w.DurationSeconds, entries, w.UpdatedAt)
	return err
}
```

`upsertHiitWorkout` — same pattern (entity `"hiit_workout"`, key from `w.StartedAt`, guard before `Exec`, add `client_updated_at` as `$11` and the `WHERE hiit_workouts.client_updated_at < EXCLUDED.client_updated_at` clause).

`upsertWorkoutTemplates` — entity `"workout_template"`, key `normalizeNameKey(t.Name)`, `client_updated_at` as `$4`, `WHERE workout_templates.client_updated_at < EXCLUDED.client_updated_at`.

`upsertHiitTemplates` — entity `"hiit_template"`, key `normalizeNameKey(t.Name)`, `client_updated_at` as `$6`, `WHERE hiit_templates.client_updated_at < EXCLUDED.client_updated_at`.

In `LoadDataset`, extend the SELECTs and Scans:
- moves: `SELECT name, movement_height, movement_group, weight_note, is_enabled, laterality, tracking_mode, client_updated_at FROM moves ORDER BY name` scanning into `&m.TrackingMode, &m.UpdatedAt`.
- workouts: add `client_updated_at` → `&w.UpdatedAt`.
- hiit_workouts: add `client_updated_at` → `&w.UpdatedAt`.
- workout_templates: add `client_updated_at` → `&t.UpdatedAt`.
- hiit_templates: add `client_updated_at` → `&t.UpdatedAt`.

- [ ] **Step 5: Run tests to verify they pass**

Run: `go test ./internal/store/ && go vet ./...`
Expected: PASS (all existing tests too — the old contract test document has no `updated_at`, inserts fine at 0).

- [ ] **Step 6: Commit**

```bash
git add internal/store/
git commit -m "Add sync v2 migration and last-write-wins upserts"
```

---

### Task 3: Tombstones + regime documents in the store (TDD)

**Files:**
- Modify: `internal/store/postgres.go`
- Test: `internal/store/postgres_test.go`

**Interfaces:**
- Consumes: Task 1 types, Task 2 helpers (`normalizeNameKey`, `tombstonedAfter`).
- Produces: `UpsertDataset` handles tombstones + regime sections in one transaction (order: merge tombstones → apply deletions → upsert items); `LoadDataset` returns `RegimeTemplates`, `ActiveRegime`, `Tombstones`.

- [ ] **Step 1: Write the failing tests**

Append to `internal/store/postgres_test.go` (add `"encoding/json"` to its imports):

```go
func regimeDoc(t *testing.T, name string, updatedAt int64, extra string) model.RegimeDocument {
	t.Helper()
	raw := `{"name":` + string(mustJSON(t, name)) + `,"updated_at":` +
		strconv.FormatInt(updatedAt, 10) + extra + `}`
	return model.RegimeDocument{Raw: json.RawMessage(raw)}
}

func mustJSON(t *testing.T, v any) []byte {
	t.Helper()
	b, err := json.Marshal(v)
	require.NoError(t, err)
	return b
}

func TestTombstone_DeletesOlderSparesNewer(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	require.NoError(t, s.UpsertMoves(ctx, []model.Move{
		{Name: "Old Move", UpdatedAt: 100},
		{Name: "New Move", UpdatedAt: 300},
	}))
	ds := model.NewEmptyDataset()
	ds.Tombstones = []model.Tombstone{
		{Entity: "move", Key: "old move", DeletedAt: 200},
		{Entity: "move", Key: "new move", DeletedAt: 200},
	}
	require.NoError(t, s.UpsertDataset(ctx, ds))

	got, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, got.Moves, 1)
	require.Equal(t, "New Move", got.Moves[0].Name)
	require.Len(t, got.Tombstones, 2)
}

func TestTombstone_BlocksStaleIncomingButAllowsResurrection(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	ds := model.NewEmptyDataset()
	ds.Tombstones = []model.Tombstone{{Entity: "workout", Key: "1000", DeletedAt: 500}}
	require.NoError(t, s.UpsertDataset(ctx, ds))

	// Stale incoming (older than tombstone): stays deleted.
	require.NoError(t, s.UpsertWorkout(ctx, model.Workout{StartedAt: 1000, UpdatedAt: 400}))
	got, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Empty(t, got.Workouts)

	// Newer incoming resurrects.
	require.NoError(t, s.UpsertWorkout(ctx, model.Workout{StartedAt: 1000, UpdatedAt: 600}))
	got, err = s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, got.Workouts, 1)
}

func TestTombstone_MergesByMaxDeletedAt(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	ds := model.NewEmptyDataset()
	ds.Tombstones = []model.Tombstone{{Entity: "move", Key: "x", DeletedAt: 300}}
	require.NoError(t, s.UpsertDataset(ctx, ds))
	ds.Tombstones = []model.Tombstone{{Entity: "move", Key: "x", DeletedAt: 100}}
	require.NoError(t, s.UpsertDataset(ctx, ds))

	got, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, got.Tombstones, 1)
	require.Equal(t, int64(300), got.Tombstones[0].DeletedAt)
}

func TestRegime_RoundTripAndLWW(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	s := New(testPool)

	ds := model.NewEmptyDataset()
	ds.RegimeTemplates = []model.RegimeDocument{regimeDoc(t, "Block", 100, `,"total_loops":4`)}
	active := regimeDoc(t, "Block", 100, `,"status":"ACTIVE","current_loop":1`)
	ds.ActiveRegime = &active
	require.NoError(t, s.UpsertDataset(ctx, ds))

	// Newer active regime wins; older regime template ignored.
	ds2 := model.NewEmptyDataset()
	newer := regimeDoc(t, "Block", 200, `,"status":"ACTIVE","current_loop":2`)
	ds2.ActiveRegime = &newer
	ds2.RegimeTemplates = []model.RegimeDocument{regimeDoc(t, "Block", 50, `,"total_loops":9`)}
	require.NoError(t, s.UpsertDataset(ctx, ds2))

	got, err := s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, got.RegimeTemplates, 1)
	require.Contains(t, string(got.RegimeTemplates[0].Raw), `"total_loops":4`)
	require.NotNil(t, got.ActiveRegime)
	require.Contains(t, string(got.ActiveRegime.Raw), `"current_loop":2`)

	// Pushing a dataset with no active regime does NOT delete the stored one.
	require.NoError(t, s.UpsertDataset(ctx, model.NewEmptyDataset()))
	got, err = s.LoadDataset(ctx)
	require.NoError(t, err)
	require.NotNil(t, got.ActiveRegime)

	// Only a tombstone deletes it.
	ds3 := model.NewEmptyDataset()
	ds3.Tombstones = []model.Tombstone{{Entity: "active_regime", Key: "active", DeletedAt: 300}}
	require.NoError(t, s.UpsertDataset(ctx, ds3))
	got, err = s.LoadDataset(ctx)
	require.NoError(t, err)
	require.Nil(t, got.ActiveRegime)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `go test ./internal/store/ -run 'TestTombstone|TestRegime'`
Expected: FAIL (tombstones ignored, regime sections not persisted).

- [ ] **Step 3: Implement tombstones + regime persistence**

Add to `postgres.go`:

```go
func upsertTombstones(ctx context.Context, q querier, ts []model.Tombstone) error {
	const sql = `
		INSERT INTO tombstones (entity, key, deleted_at)
		VALUES ($1, $2, $3)
		ON CONFLICT (entity, key) DO UPDATE SET
			deleted_at = GREATEST(tombstones.deleted_at, EXCLUDED.deleted_at)`
	for _, t := range ts {
		if t.Entity == "" || t.Key == "" {
			continue
		}
		if _, err := q.Exec(ctx, sql, t.Entity, t.Key, t.DeletedAt); err != nil {
			return err
		}
	}
	return nil
}

// applyTombstone deletes the target row when the tombstone is strictly newer.
func applyTombstone(ctx context.Context, q querier, t model.Tombstone) error {
	var sql string
	args := []any{t.Key, t.DeletedAt}
	switch t.Entity {
	case "move":
		sql = `DELETE FROM moves WHERE name = $1 AND client_updated_at < $2`
	case "workout_template":
		sql = `DELETE FROM workout_templates WHERE name = $1 AND client_updated_at < $2`
	case "hiit_template":
		sql = `DELETE FROM hiit_templates WHERE name = $1 AND client_updated_at < $2`
	case "regime_template":
		sql = `DELETE FROM regime_templates WHERE name = $1 AND client_updated_at < $2`
	case "workout":
		started, err := strconv.ParseInt(t.Key, 10, 64)
		if err != nil {
			return nil // malformed key: ignore, never fail the sync
		}
		sql, args = `DELETE FROM workouts WHERE started_at = $1 AND client_updated_at < $2`, []any{started, t.DeletedAt}
	case "hiit_workout":
		started, err := strconv.ParseInt(t.Key, 10, 64)
		if err != nil {
			return nil
		}
		sql, args = `DELETE FROM hiit_workouts WHERE started_at = $1 AND client_updated_at < $2`, []any{started, t.DeletedAt}
	case "active_regime":
		sql, args = `DELETE FROM active_regime WHERE id = 1 AND client_updated_at < $1`, []any{t.DeletedAt}
	default:
		return nil // unknown entity from a future client: ignore
	}
	_, err := q.Exec(ctx, sql, args...)
	return err
}

func upsertRegimeTemplates(ctx context.Context, q querier, docs []model.RegimeDocument) error {
	const sql = `
		INSERT INTO regime_templates (name, payload, client_updated_at, updated_at)
		VALUES ($1, $2, $3, now())
		ON CONFLICT (name) DO UPDATE SET
			payload           = EXCLUDED.payload,
			client_updated_at = EXCLUDED.client_updated_at,
			updated_at        = now()
		WHERE regime_templates.client_updated_at < EXCLUDED.client_updated_at`
	for _, d := range docs {
		name, updatedAt := d.Meta()
		if strings.TrimSpace(name) == "" {
			continue
		}
		if skip, err := tombstonedAfter(ctx, q, "regime_template", normalizeNameKey(name), updatedAt); err != nil {
			return err
		} else if skip {
			continue
		}
		if _, err := q.Exec(ctx, sql, name, []byte(d.Raw), updatedAt); err != nil {
			return err
		}
	}
	return nil
}

func upsertActiveRegime(ctx context.Context, q querier, doc *model.RegimeDocument) error {
	if doc == nil || len(doc.Raw) == 0 || string(doc.Raw) == "null" {
		return nil // absence never deletes; only tombstones do
	}
	_, updatedAt := doc.Meta()
	if skip, err := tombstonedAfter(ctx, q, "active_regime", "active", updatedAt); err != nil {
		return err
	} else if skip {
		return nil
	}
	const sql = `
		INSERT INTO active_regime (id, payload, client_updated_at, updated_at)
		VALUES (1, $1, $2, now())
		ON CONFLICT (id) DO UPDATE SET
			payload           = EXCLUDED.payload,
			client_updated_at = EXCLUDED.client_updated_at,
			updated_at        = now()
		WHERE active_regime.client_updated_at < EXCLUDED.client_updated_at`
	_, err := q.Exec(ctx, sql, []byte(doc.Raw), updatedAt)
	return err
}
```

In `UpsertDataset`, apply the spec order — tombstones first, then items:

```go
func (s *PG) UpsertDataset(ctx context.Context, ds model.Dataset) error {
	return s.inTx(ctx, func(q querier) error {
		if err := upsertTombstones(ctx, q, ds.Tombstones); err != nil {
			return err
		}
		for _, t := range ds.Tombstones {
			if err := applyTombstone(ctx, q, t); err != nil {
				return err
			}
		}
		if err := upsertMoves(ctx, q, ds.Moves); err != nil {
			return err
		}
		if err := s.upsertWorkoutTemplates(ctx, q, ds.WorkoutTemplates); err != nil {
			return err
		}
		if err := s.upsertHiitTemplates(ctx, q, ds.HiitTemplates); err != nil {
			return err
		}
		for _, w := range ds.Workouts {
			if err := upsertWorkout(ctx, q, w); err != nil {
				return err
			}
		}
		for _, w := range ds.HiitWorkouts {
			if err := upsertHiitWorkout(ctx, q, w); err != nil {
				return err
			}
		}
		if err := upsertRegimeTemplates(ctx, q, ds.RegimeTemplates); err != nil {
			return err
		}
		return upsertActiveRegime(ctx, q, ds.ActiveRegime)
	})
}
```

In `LoadDataset`, load the new sections before the final `return`:

```go
	rtRows, err := s.pool.Query(ctx, `SELECT payload FROM regime_templates ORDER BY name`)
	if err != nil {
		return ds, err
	}
	defer rtRows.Close()
	for rtRows.Next() {
		var payload []byte
		if err := rtRows.Scan(&payload); err != nil {
			return ds, err
		}
		ds.RegimeTemplates = append(ds.RegimeTemplates, model.RegimeDocument{Raw: payload})
	}
	if err := rtRows.Err(); err != nil {
		return ds, err
	}

	var activePayload []byte
	err = s.pool.QueryRow(ctx, `SELECT payload FROM active_regime WHERE id = 1`).Scan(&activePayload)
	switch {
	case err == nil:
		ds.ActiveRegime = &model.RegimeDocument{Raw: activePayload}
	case errors.Is(err, pgx.ErrNoRows):
		// no active regime
	default:
		return ds, err
	}

	tsRows, err := s.pool.Query(ctx, `SELECT entity, key, deleted_at FROM tombstones ORDER BY entity, key`)
	if err != nil {
		return ds, err
	}
	defer tsRows.Close()
	for tsRows.Next() {
		var t model.Tombstone
		if err := tsRows.Scan(&t.Entity, &t.Key, &t.DeletedAt); err != nil {
			return ds, err
		}
		ds.Tombstones = append(ds.Tombstones, t)
	}
	if err := tsRows.Err(); err != nil {
		return ds, err
	}
```

Add `"errors"` to the imports.

- [ ] **Step 4: Run all store tests**

Run: `go test ./internal/store/ && go vet ./...`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add internal/store/
git commit -m "Persist tombstones and opaque regime documents with LWW"
```

---

### Task 4: Handlers + end-to-end contract test

**Files:**
- Modify: `internal/httpapi/handlers.go` (workoutUpload gains `updated_at`)
- Modify: `internal/httpapi/contract_test.go`
- Modify: `internal/httpapi/handlers_test.go` (only if the compiler demands fakeStore changes — the Dataset struct growth is source-compatible)

**Interfaces:**
- Consumes: Tasks 1–3.
- Produces: the deployable v2 API.

- [ ] **Step 1: Extend `workoutUpload`**

In `handlers.go`, add to the `workoutUpload` struct:

```go
	UpdatedAt            int64                `json:"updated_at"`
```

and set `UpdatedAt: up.UpdatedAt` when building both `model.Workout` and `model.HiitWorkout` in `PostWorkout`.

- [ ] **Step 2: Write the failing contract test**

Append to `internal/httpapi/contract_test.go` a second test using the same container-boot pattern as `TestContract_PushThenPull` (copy its setup lines verbatim through `srv := httptest.NewServer(...)`):

```go
func TestContract_V2LWWAndTombstones(t *testing.T) {
	// ... same testcontainers + migrate + pool + srv setup as TestContract_PushThenPull ...

	post := func(path, body string) *http.Response {
		req, err := http.NewRequest(http.MethodPost, srv.URL+path, strings.NewReader(body))
		require.NoError(t, err)
		req.Header.Set("X-Api-Key", "secret")
		req.Header.Set("Content-Type", "application/json")
		resp, err := http.DefaultClient.Do(req)
		require.NoError(t, err)
		return resp
	}
	pull := func() model.Dataset {
		req, err := http.NewRequest(http.MethodGet, srv.URL+"/sync", nil)
		require.NoError(t, err)
		req.Header.Set("X-Api-Key", "secret")
		resp, err := http.DefaultClient.Do(req)
		require.NoError(t, err)
		defer resp.Body.Close()
		require.Equal(t, http.StatusOK, resp.StatusCode)
		var ds model.Dataset
		require.NoError(t, json.NewDecoder(resp.Body).Decode(&ds))
		return ds
	}

	// Device A pushes v2 data including a regime.
	respA := post("/sync", `{
	  "moves":[{"name":"Squat","movement_height":"LOWER","movement_group":"LEGS","weight_note":"",
	            "is_enabled":true,"laterality":"BILATERAL","tracking_mode":"WEIGHT","updated_at":100}],
	  "workouts":[{"started_at":1000,"ended_at":2000,"duration_seconds":1,"updated_at":100,
	               "entries":[{"move_name":"Squat","move_idx":1,"set_no":1,"reps":5,"weight":100.0,
	                           "performed_at":1500,"side":"BOTH","duration_seconds":0}]}],
	  "regime_templates":[{"name":"Block","total_loops":4,"loop_gap_days":2,"created_at":1,"updated_at":100,"slots":[]}],
	  "active_regime":{"name":"Block","status":"ACTIVE","current_loop":1,"updated_at":100,"slots":[],"log":[]},
	  "tombstones":[]
	}`)
	require.Equal(t, http.StatusOK, respA.StatusCode)
	respA.Body.Close()

	// Device B edits the workout (newer) and deletes the move (tombstone newer than move).
	respB := post("/sync", `{
	  "workouts":[{"started_at":1000,"ended_at":2000,"duration_seconds":1,"updated_at":200,
	               "entries":[{"move_name":"Squat","move_idx":1,"set_no":1,"reps":8,"weight":100.0,
	                           "performed_at":1500,"side":"BOTH","duration_seconds":0}]}],
	  "active_regime":{"name":"Block","status":"ACTIVE","current_loop":2,"updated_at":200,"slots":[],"log":[]},
	  "tombstones":[{"entity":"move","key":"squat","deleted_at":150}]
	}`)
	require.Equal(t, http.StatusOK, respB.StatusCode)
	respB.Body.Close()

	ds := pull()
	require.Empty(t, ds.Moves, "tombstone must delete the older move")
	require.Len(t, ds.Workouts, 1)
	require.Equal(t, 8, ds.Workouts[0].Entries[0].Reps, "newer edit must win")
	require.Len(t, ds.RegimeTemplates, 1)
	require.NotNil(t, ds.ActiveRegime)
	require.Contains(t, string(ds.ActiveRegime.Raw), `"current_loop":2`)
	require.Len(t, ds.Tombstones, 1)

	// A stale push (device A, older timestamps) changes nothing.
	respC := post("/sync", `{
	  "moves":[{"name":"Squat","movement_height":"LOWER","movement_group":"LEGS","weight_note":"",
	            "is_enabled":true,"laterality":"BILATERAL","tracking_mode":"WEIGHT","updated_at":100}],
	  "workouts":[{"started_at":1000,"ended_at":2000,"duration_seconds":1,"updated_at":100,
	               "entries":[{"move_name":"Squat","move_idx":1,"set_no":1,"reps":5,"weight":100.0,
	                           "performed_at":1500,"side":"BOTH","duration_seconds":0}]}]
	}`)
	require.Equal(t, http.StatusOK, respC.StatusCode)
	respC.Body.Close()

	ds = pull()
	require.Empty(t, ds.Moves)
	require.Equal(t, 8, ds.Workouts[0].Entries[0].Reps)

	// Single-workout endpoint carries updated_at through the same LWW gate.
	respD := post("/workouts", `{"type":"standard","started_at":1000,"ended_at":2000,
	  "duration_seconds":1,"updated_at":300,
	  "entries":[{"move_name":"Squat","move_idx":1,"set_no":1,"reps":9,"weight":100.0,
	              "performed_at":1500,"side":"BOTH","duration_seconds":0}]}`)
	require.Equal(t, http.StatusOK, respD.StatusCode)
	respD.Body.Close()
	ds = pull()
	require.Equal(t, 9, ds.Workouts[0].Entries[0].Reps)
}
```

- [ ] **Step 3: Run to verify the new test fails before Step 1's change is applied, passes after**

Run: `go test ./internal/httpapi/`
Expected: PASS once Step 1 + Tasks 1–3 are in place (if you ran Step 2 before Step 1, the `/workouts` assertion fails with reps=8).

- [ ] **Step 4: Run the full suite**

Run: `go vet ./... && go test ./...`
Expected: PASS everywhere, including the untouched v1 contract test (`TestContract_PushThenPull`) — proof of backward compatibility.

- [ ] **Step 5: Commit**

```bash
git add internal/httpapi/
git commit -m "Carry updated_at through the workout endpoint; cover v2 contract end to end"
```

---

### Task 5: Docker verification, RUNBOOK.md, README, merge

**Files:**
- Create: `RUNBOOK.md`
- Modify: `README.md` (document the v2 fields/sections in the endpoint docs)

- [ ] **Step 1: Verify compose persistence + auto-migration end to end**

```bash
cd /home/okko/AndroidStudioProjects/training-calculator-backup
BACKUP_API_KEY=testkey docker compose up -d --build
sleep 5
curl -fsS localhost:8080/health
docker compose exec db psql -U training -d training -c '\dt'
# Expected tables: moves, workout_templates, hiit_templates, workouts, hiit_workouts,
# regime_templates, active_regime, tombstones, goose_db_version
curl -fsS -X POST localhost:8080/sync -H 'X-Api-Key: testkey' -H 'Content-Type: application/json' \
  -d '{"moves":[{"name":"Volume Probe","movement_height":"LOWER","movement_group":"LEGS","weight_note":"","is_enabled":true,"laterality":"BILATERAL","tracking_mode":"WEIGHT","updated_at":1}]}'
docker compose down            # no -v: the pgdata volume must survive
BACKUP_API_KEY=testkey docker compose up -d
sleep 5
curl -fsS localhost:8080/sync -H 'X-Api-Key: testkey' | grep -q "Volume Probe" && echo "PERSISTED"
docker compose down
```

Expected: `\dt` lists all 9 tables; final output `PERSISTED`.

- [ ] **Step 2: Write `RUNBOOK.md`**

Full content (adjust nothing except the host IP examples):

```markdown
# Training Calculator Backup — Runbook

The REST sync server for the Training Calculator Android app. Go binary +
PostgreSQL, run with docker compose. Data lives in the named Docker volume
`pgdata` and survives container restarts and image upgrades. The schema is
created and upgraded automatically at startup (goose migrations).

## First deployment

1. Install Docker + the compose plugin on the host.
2. Clone this repo onto the host.
3. Pick an API key (any long random string):
   `openssl rand -hex 32`
4. Start everything:
   ```bash
   BACKUP_API_KEY=<your-key> docker compose up -d --build
   ```
   Tip: put the key in a `.env` file next to `docker-compose.yml`
   (`BACKUP_API_KEY=...`) so plain `docker compose up -d` works.
5. Check it's alive:
   ```bash
   curl http://localhost:8080/health        # {"status":"ok"}
   ```

## Connecting the app

On every device, in the app: **Settings → REST API**
- **API URL**: `http://<host-ip>:8080` (no trailing path)
- **API key**: the `BACKUP_API_KEY` value
Then tap **Sync now**. The app also syncs automatically when it launches and
pushes each workout when you finish it.

## Upgrading the server

```bash
git pull
BACKUP_API_KEY=<your-key> docker compose up -d --build
```
Migrations apply automatically on startup. Data is untouched.

## Backing up the database

```bash
docker compose exec db pg_dump -U training training > backup-$(date +%F).sql
```

Restore into a fresh instance:
```bash
docker compose exec -T db psql -U training training < backup-2026-07-12.sql
```

## Full reset (wipe all synced data)

```bash
docker compose down -v      # -v deletes the pgdata volume
BACKUP_API_KEY=<your-key> docker compose up -d
```
Then open the app on a device that has your data and tap **Sync now** — the
server repopulates from the device.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| App says unauthorized / 401 | API key in the app ≠ `BACKUP_API_KEY`. Both are case-sensitive. |
| `curl /health` fails | `docker compose ps` — is `server` up? `docker compose logs server` for the reason. `BACKUP_API_KEY` unset makes the server exit at startup. |
| Port 8080 already in use | Change the mapping in `docker-compose.yml` (`"9090:8080"`) and use that port in the app URL. |
| Migration error in logs | `docker compose logs server | grep -i goose`. A fresh `down -v` + `up` recreates the schema from scratch. |
| Devices show different data | Sync is last-write-wins by device clock — check both devices have sane clocks, then Sync now on both, twice (push A → pull B → push B → pull A). |
| Old app version (pre-v2) | Still accepted: its uploads insert new items but never overwrite existing ones, and it ignores the regime/tombstone sections on pull. |

## What the server stores

One row per move / template / regime template (keyed by name,
case-insensitive), per workout (keyed by start timestamp), plus the single
active regime document and a tombstone per deletion. Conflict resolution is
last-write-wins on the client-set `updated_at`; deletions win over older
edits and lose to newer ones.
```

- [ ] **Step 3: Update `README.md`**

In the endpoint documentation: add `tracking_mode` + `updated_at` to the move fields, `duration_seconds` to entry fields, `updated_at` to workouts/templates, and document the three new dataset sections (`regime_templates`, `active_regime`, `tombstones`) with one example each (copy shapes from the contract test in Task 4), the LWW rule, and a pointer to `RUNBOOK.md` for operations.

- [ ] **Step 4: Final check + merge**

```bash
go vet ./... && go test ./...
git add RUNBOOK.md README.md
git commit -m "Add runbook and document sync contract v2"
git checkout development
git merge --no-ff feature/sync-v2 -m "Merge feature/sync-v2: LWW sync, tombstones, regime documents, runbook"
go test ./...
```

Expected: all green on `development`.
