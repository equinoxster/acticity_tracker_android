# Backup Server Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a single-user Go + PostgreSQL service that implements the Training Calculator app's existing REST sync contract (`X-Api-Key` auth; `POST /workouts`, `POST /moves`, `GET/POST /sync`) so app data can be backed up and restored without any app changes.

**Architecture:** A small `net/http` service (Go 1.22+ method-routing, no web framework). HTTP concerns live in `internal/httpapi` behind an `X-Api-Key` middleware; all SQL lives in `internal/store` behind a `Store` interface so handlers test against a fake. Storage is the hybrid model from the design: one row per top-level entity keyed by a natural key, with nested children as JSONB; all writes are idempotent `ON CONFLICT … DO UPDATE` upserts.

**Tech Stack:** Go 1.23, `jackc/pgx/v5` (+ `pgxpool`), `pressly/goose/v3` (embedded migrations), `testcontainers-go` (Postgres integration tests), `stretchr/testify`.

**Source spec:** [`docs/backup-server-design.md`](backup-server-design.md). Section references below (e.g. "spec §7") point there.

---

## Update — 2026-06-15: move laterality & entry side

Added after initial build, to carry the app's unilateral/bilateral feature
(see `docs/superpowers/specs/2026-06-15-unilateral-bilateral-moves-design.md`). The
task snippets below predate this change; the delta against them is:

- **`internal/model/model.go`** — `Move` gains `Laterality string \`json:"laterality"\``;
  `WorkoutEntry` gains `Side string \`json:"side"\``.
- **New migration `internal/store/migrations/0002_laterality.sql`** —
  `ALTER TABLE moves ADD COLUMN laterality text NOT NULL DEFAULT 'BILATERAL';`
  (Down: `DROP COLUMN laterality`). No entries migration: `workouts.entries` is JSONB,
  so `side` round-trips without a schema change.
- **`internal/store/postgres.go`** — `upsertMoves` includes `laterality` in the column
  list, `VALUES` (`$6`), and `ON CONFLICT … DO UPDATE SET laterality = EXCLUDED.laterality`,
  defaulting an empty value to `BILATERAL`; the moves `SELECT`/`Scan` in `LoadDataset`
  includes `laterality`.
- **Contract** — `laterality` (`"BILATERAL"` default | `"UNILATERAL"`) on the move object;
  `side` (`"BOTH"` default | `"LEFT"` | `"RIGHT"`) on each workout entry. Both default
  when omitted, so older clients interoperate. A unilateral move's left and right entries
  share `set_no` to form one set.
- **Tests** — `model_test.go`, `httpapi/contract_test.go`, `store/postgres_test.go` assert
  the two fields round-trip (including the omitted-→-default case).

---

## Conventions & assumptions

- **Project root:** a new standalone directory **`training-calculator-backup/`** (sibling of the Android repo), with its **own git repository** and Go module `training-calculator-backup`. All file paths in tasks are relative to this root. If you prefer a different module path or location, set it once in Task 1 and the imports follow.
- **Two minor refinements to the spec's file layout (§5.1), made to keep Go idiomatic:**
  1. Shared data structs live in a neutral **`internal/model`** package (not `httpapi/dto.go`) so both `httpapi` and `store` can use them without an import cycle. `httpapi` keeps only a request-specific `workoutUpload` struct.
  2. Migrations live under **`internal/store/migrations/`** (not the repo root) because Go `//go:embed` can only embed files within the embedding package's own subtree.
- **POST /sync semantics:** the design names the method "ReplaceAll" in §5.2 but specifies *upsert all, transactional* in §8.2. This plan implements §8.2 and names the method **`UpsertDataset`**.
- **Permissiveness:** decoders do **not** use `DisallowUnknownFields` (a future app field must not break backups). Required-field checks are explicit.
- **Commits:** small and frequent, conventional-commit style, no agent attribution, no pushing.
- **Prerequisite for running tests:** Docker must be available (testcontainers starts a real Postgres). No other local Postgres is required.

## File structure

```
training-calculator-backup/
├── go.mod / go.sum
├── .gitignore
├── .dockerignore
├── Dockerfile
├── docker-compose.yml
├── Makefile
├── README.md
├── cmd/
│   └── server/
│       └── main.go              # wire config → migrate → pool → router → http.Server + graceful shutdown
└── internal/
    ├── config/
    │   ├── config.go            # Config struct + Load() from env
    │   └── config_test.go
    ├── model/
    │   ├── model.go             # Move, Workout, HiitWorkout, templates, Dataset (json tags = wire contract)
    │   └── model_test.go        # contract JSON round-trip
    ├── store/
    │   ├── store.go             # Store interface
    │   ├── postgres.go          # PG implementation (upserts, LoadDataset, Ping)
    │   ├── migrate.go           # embedded goose migrations + Migrate()
    │   ├── migrations/
    │   │   └── 0001_init.sql
    │   └── postgres_test.go     # TestMain (testcontainers) + per-method integration tests
    └── httpapi/
        ├── router.go            # NewRouter: mux, auth, logging, health, body-limit
        ├── auth.go              # APIKeyAuth middleware
        ├── handlers.go          # Handlers: PostWorkout, PostMoves, GetSync, PostSync, Health
        ├── respond.go           # writeJSON / writeJSONError / decodeJSON helpers
        ├── auth_test.go
        ├── handlers_test.go     # uses a fake Store
        └── contract_test.go     # POST /sync → GET /sync round-trip with literal app JSON
```

---

## Task 1: Initialize the Go module and project skeleton

**Files:**
- Create: `go.mod`, `.gitignore`, `.dockerignore`, `README.md`

- [ ] **Step 1: Create the project directory and initialize git + module**

```bash
mkdir -p training-calculator-backup
cd training-calculator-backup
git init
go mod init training-calculator-backup
```

- [ ] **Step 2: Add dependencies**

```bash
go get github.com/jackc/pgx/v5@latest
go get github.com/pressly/goose/v3@latest
go get github.com/stretchr/testify@latest
go get github.com/testcontainers/testcontainers-go@latest
go get github.com/testcontainers/testcontainers-go/modules/postgres@latest
```

- [ ] **Step 3: Create `.gitignore`**

```gitignore
/server
/bin/
*.test
.env
coverage.out
```

- [ ] **Step 4: Create `.dockerignore`**

```dockerignore
.git
*.md
.env
/bin
coverage.out
```

- [ ] **Step 5: Create `README.md`**

```markdown
# Training Calculator — Backup Server

Single-user Go + PostgreSQL service implementing the Training Calculator app's REST sync contract.
See `docs/backup-server-design.md` in the app repo for the full design.

## Run

    export BACKUP_API_KEY=change-me
    export DATABASE_URL=postgres://test:test@localhost:5432/training?sslmode=disable
    go run ./cmd/server

## Test (requires Docker)

    go test ./...

**Production:** the API key is sent as a plaintext header — terminate TLS at a reverse proxy.
```

- [ ] **Step 6: Verify the module builds and commit**

Run: `go build ./... && go vet ./...`
Expected: no output, exit 0 (no packages to build yet is fine; command succeeds).

```bash
git add -A
git commit -m "chore: initialize go module and project skeleton"
```

---

## Task 2: Configuration loading

**Files:**
- Create: `internal/config/config.go`
- Test: `internal/config/config_test.go`

- [ ] **Step 1: Write the failing test**

```go
package config

import "testing"

func TestLoad_RequiresAPIKey(t *testing.T) {
	t.Setenv("BACKUP_API_KEY", "")
	t.Setenv("DATABASE_URL", "postgres://x")
	if _, err := Load(); err == nil {
		t.Fatal("expected error when BACKUP_API_KEY is missing")
	}
}

func TestLoad_RequiresDatabaseURL(t *testing.T) {
	t.Setenv("BACKUP_API_KEY", "k")
	t.Setenv("DATABASE_URL", "")
	if _, err := Load(); err == nil {
		t.Fatal("expected error when DATABASE_URL is missing")
	}
}

func TestLoad_Defaults(t *testing.T) {
	t.Setenv("BACKUP_API_KEY", "k")
	t.Setenv("DATABASE_URL", "postgres://x")
	t.Setenv("PORT", "")
	t.Setenv("MAX_BODY_BYTES", "")
	t.Setenv("LOG_LEVEL", "")

	cfg, err := Load()
	if err != nil {
		t.Fatalf("unexpected error: %v", err)
	}
	if cfg.Port != "8080" {
		t.Errorf("Port = %q, want 8080", cfg.Port)
	}
	if cfg.MaxBodyBytes != 16<<20 {
		t.Errorf("MaxBodyBytes = %d, want %d", cfg.MaxBodyBytes, 16<<20)
	}
	if cfg.LogLevel != "info" {
		t.Errorf("LogLevel = %q, want info", cfg.LogLevel)
	}
}

func TestLoad_InvalidMaxBodyBytes(t *testing.T) {
	t.Setenv("BACKUP_API_KEY", "k")
	t.Setenv("DATABASE_URL", "postgres://x")
	t.Setenv("MAX_BODY_BYTES", "not-a-number")
	if _, err := Load(); err == nil {
		t.Fatal("expected error for invalid MAX_BODY_BYTES")
	}
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/config/ -run TestLoad -v`
Expected: FAIL — `undefined: Load` / package does not compile.

- [ ] **Step 3: Write minimal implementation**

```go
package config

import (
	"errors"
	"fmt"
	"os"
	"strconv"
)

// Config holds all runtime configuration, sourced from environment variables.
type Config struct {
	APIKey       string
	DatabaseURL  string
	Port         string
	MaxBodyBytes int64
	LogLevel     string
}

// Load reads and validates configuration from the environment.
// It fails fast if a required variable is missing or malformed.
func Load() (*Config, error) {
	apiKey := os.Getenv("BACKUP_API_KEY")
	if apiKey == "" {
		return nil, errors.New("BACKUP_API_KEY is required")
	}
	dbURL := os.Getenv("DATABASE_URL")
	if dbURL == "" {
		return nil, errors.New("DATABASE_URL is required")
	}

	maxBody := int64(16 << 20) // 16 MiB
	if v := os.Getenv("MAX_BODY_BYTES"); v != "" {
		n, err := strconv.ParseInt(v, 10, 64)
		if err != nil || n <= 0 {
			return nil, fmt.Errorf("invalid MAX_BODY_BYTES %q: must be a positive integer", v)
		}
		maxBody = n
	}

	return &Config{
		APIKey:       apiKey,
		DatabaseURL:  dbURL,
		Port:         getenvDefault("PORT", "8080"),
		MaxBodyBytes: maxBody,
		LogLevel:     getenvDefault("LOG_LEVEL", "info"),
	}, nil
}

func getenvDefault(key, def string) string {
	if v := os.Getenv(key); v != "" {
		return v
	}
	return def
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `go test ./internal/config/ -v`
Expected: PASS (all four tests).

- [ ] **Step 5: Commit**

```bash
git add internal/config/
git commit -m "feat: env-based configuration loading"
```

---

## Task 3: Domain model and wire-contract round-trip

**Files:**
- Create: `internal/model/model.go`
- Test: `internal/model/model_test.go`

- [ ] **Step 1: Write the failing test**

This test pins the JSON contract from spec §4.3: parse the literal full dataset the app emits, and assert key behaviors (workout objects in `/sync` have no `type`; null HIIT phase fields are omitted).

```go
package model

import (
	"encoding/json"
	"strings"
	"testing"
)

const sampleDataset = `{
  "moves": [
    {"name":"Push Up","movement_height":"UPPER","movement_group":"PUSH","weight_note":"Bodyweight","is_enabled":true}
  ],
  "workout_templates": [
    {"name":"A Day","created_at":1717000000000,
     "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,"reps":12,"weight":0.0}]}
  ],
  "hiit_templates": [
    {"name":"Morning HIIT","warmup_seconds":30,"cooldown_seconds":60,"created_at":1717000000000,
     "rounds":[{"round_index":1,"move_name":"Push Up","activity_seconds":30,"rest_seconds":15}]}
  ],
  "workouts": [
    {"started_at":1717000000000,"ended_at":1717000300000,"duration_seconds":300,
     "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,"reps":12,"weight":20.5,"performed_at":1717000050000}]}
  ],
  "hiit_workouts": [
    {"started_at":1717001000000,"ended_at":1717001300000,"duration_seconds":300,
     "warmup_seconds":30,"cooldown_seconds":60,"round_count":1,
     "total_activity_seconds":30,"total_rest_seconds":15,"template_name":"Morning HIIT",
     "phases":[
       {"phase_index":1,"phase_type":"WARMUP","duration_seconds":30},
       {"phase_index":2,"phase_type":"WORK","round_index":1,"move_name":"Push Up","duration_seconds":30}
     ]}
  ]
}`

func TestDataset_RoundTrip(t *testing.T) {
	var ds Dataset
	if err := json.Unmarshal([]byte(sampleDataset), &ds); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}

	if len(ds.Moves) != 1 || ds.Moves[0].Name != "Push Up" || !ds.Moves[0].IsEnabled {
		t.Fatalf("moves not parsed: %+v", ds.Moves)
	}
	if got := ds.Workouts[0].Entries[0].Weight; got != 20.5 {
		t.Errorf("weight = %v, want 20.5", got)
	}
	if ds.HiitWorkouts[0].Phases[0].RoundIndex != nil {
		t.Error("warmup phase round_index should be nil")
	}
	if ds.HiitWorkouts[0].Phases[1].MoveName == nil || *ds.HiitWorkouts[0].Phases[1].MoveName != "Push Up" {
		t.Error("work phase move_name should be Push Up")
	}

	out, err := json.Marshal(ds)
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	s := string(out)
	if strings.Contains(s, `"type"`) {
		t.Error("dataset workouts must not serialize a type field")
	}
	// Null phase fields must be omitted, not emitted as null.
	if strings.Contains(s, `"round_index":null`) || strings.Contains(s, `"move_name":null`) {
		t.Error("null phase fields must be omitted")
	}
}

func TestEmptyDataset_SerializesArraysNotNull(t *testing.T) {
	out, _ := json.Marshal(NewEmptyDataset())
	s := string(out)
	for _, key := range []string{`"moves":[]`, `"workouts":[]`, `"hiit_workouts":[]`, `"workout_templates":[]`, `"hiit_templates":[]`} {
		if !strings.Contains(s, key) {
			t.Errorf("expected %s in %s", key, s)
		}
	}
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/model/ -v`
Expected: FAIL — `undefined: Dataset` / package does not compile.

- [ ] **Step 3: Write minimal implementation**

```go
// Package model holds the data structures shared by the HTTP and storage
// layers. JSON tags exactly match the wire contract the Android app speaks.
package model

type Move struct {
	Name           string `json:"name"`
	MovementHeight string `json:"movement_height"`
	MovementGroup  string `json:"movement_group"`
	WeightNote     string `json:"weight_note"`
	IsEnabled      bool   `json:"is_enabled"`
}

type WorkoutEntry struct {
	MoveName    string  `json:"move_name"`
	MoveIdx     int     `json:"move_idx"`
	SetNo       int     `json:"set_no"`
	Reps        int     `json:"reps"`
	Weight      float64 `json:"weight"`
	PerformedAt int64   `json:"performed_at"`
}

type Workout struct {
	StartedAt       int64          `json:"started_at"`
	EndedAt         int64          `json:"ended_at"`
	DurationSeconds int64          `json:"duration_seconds"`
	Entries         []WorkoutEntry `json:"entries"`
}

type HiitPhase struct {
	PhaseIndex      int     `json:"phase_index"`
	PhaseType       string  `json:"phase_type"`
	RoundIndex      *int    `json:"round_index,omitempty"`
	MoveName        *string `json:"move_name,omitempty"`
	DurationSeconds int     `json:"duration_seconds"`
}

type HiitWorkout struct {
	StartedAt            int64       `json:"started_at"`
	EndedAt              int64       `json:"ended_at"`
	DurationSeconds      int64       `json:"duration_seconds"`
	WarmupSeconds        int         `json:"warmup_seconds"`
	CooldownSeconds      int         `json:"cooldown_seconds"`
	RoundCount           int         `json:"round_count"`
	TotalActivitySeconds int         `json:"total_activity_seconds"`
	TotalRestSeconds     int         `json:"total_rest_seconds"`
	TemplateName         string      `json:"template_name"`
	Phases               []HiitPhase `json:"phases"`
}

type TemplateEntry struct {
	MoveName string  `json:"move_name"`
	MoveIdx  int     `json:"move_idx"`
	SetNo    int     `json:"set_no"`
	Reps     int     `json:"reps"`
	Weight   float64 `json:"weight"`
}

type WorkoutTemplate struct {
	Name      string          `json:"name"`
	CreatedAt int64           `json:"created_at"`
	Entries   []TemplateEntry `json:"entries"`
}

type HiitRound struct {
	RoundIndex      int    `json:"round_index"`
	MoveName        string `json:"move_name"`
	ActivitySeconds int    `json:"activity_seconds"`
	RestSeconds     int    `json:"rest_seconds"`
}

type HiitTemplate struct {
	Name            string      `json:"name"`
	WarmupSeconds   int         `json:"warmup_seconds"`
	CooldownSeconds int         `json:"cooldown_seconds"`
	CreatedAt       int64       `json:"created_at"`
	Rounds          []HiitRound `json:"rounds"`
}

type Dataset struct {
	Moves            []Move            `json:"moves"`
	WorkoutTemplates []WorkoutTemplate `json:"workout_templates"`
	HiitTemplates    []HiitTemplate    `json:"hiit_templates"`
	Workouts         []Workout         `json:"workouts"`
	HiitWorkouts     []HiitWorkout     `json:"hiit_workouts"`
}

// NewEmptyDataset returns a Dataset whose slices are non-nil so it serializes
// JSON arrays ([]) rather than null.
func NewEmptyDataset() Dataset {
	return Dataset{
		Moves:            []Move{},
		WorkoutTemplates: []WorkoutTemplate{},
		HiitTemplates:    []HiitTemplate{},
		Workouts:         []Workout{},
		HiitWorkouts:     []HiitWorkout{},
	}
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `go test ./internal/model/ -v`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add internal/model/
git commit -m "feat: domain model matching the app wire contract"
```

---

## Task 4: Database migrations + integration test harness

**Files:**
- Create: `internal/store/migrations/0001_init.sql`, `internal/store/migrate.go`, `internal/store/postgres_test.go`

- [ ] **Step 1: Write the migration SQL**

```sql
-- internal/store/migrations/0001_init.sql
-- +goose Up
CREATE EXTENSION IF NOT EXISTS citext;

CREATE TABLE moves (
    name             citext      PRIMARY KEY,
    movement_height  text        NOT NULL DEFAULT 'LOWER',
    movement_group   text        NOT NULL DEFAULT 'LEGS',
    weight_note      text        NOT NULL DEFAULT '',
    is_enabled       boolean     NOT NULL DEFAULT true,
    updated_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE workout_templates (
    name        citext      PRIMARY KEY,
    created_at  bigint      NOT NULL,
    entries     jsonb       NOT NULL DEFAULT '[]'::jsonb,
    updated_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE hiit_templates (
    name             citext      PRIMARY KEY,
    warmup_seconds   integer     NOT NULL DEFAULT 0,
    cooldown_seconds integer     NOT NULL DEFAULT 0,
    created_at       bigint      NOT NULL,
    rounds           jsonb       NOT NULL DEFAULT '[]'::jsonb,
    updated_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE workouts (
    started_at       bigint      PRIMARY KEY,
    ended_at         bigint,
    duration_seconds bigint      NOT NULL DEFAULT 0,
    entries          jsonb       NOT NULL DEFAULT '[]'::jsonb,
    updated_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE hiit_workouts (
    started_at             bigint      PRIMARY KEY,
    ended_at               bigint,
    duration_seconds       bigint      NOT NULL DEFAULT 0,
    warmup_seconds         integer     NOT NULL DEFAULT 0,
    cooldown_seconds       integer     NOT NULL DEFAULT 0,
    round_count            integer     NOT NULL DEFAULT 0,
    total_activity_seconds integer     NOT NULL DEFAULT 0,
    total_rest_seconds     integer     NOT NULL DEFAULT 0,
    template_name          text        NOT NULL DEFAULT '',
    phases                 jsonb       NOT NULL DEFAULT '[]'::jsonb,
    updated_at             timestamptz NOT NULL DEFAULT now()
);

-- +goose Down
DROP TABLE IF EXISTS hiit_workouts;
DROP TABLE IF EXISTS workouts;
DROP TABLE IF EXISTS hiit_templates;
DROP TABLE IF EXISTS workout_templates;
DROP TABLE IF EXISTS moves;
```

- [ ] **Step 2: Write the migration runner**

```go
// internal/store/migrate.go
package store

import (
	"database/sql"
	"embed"

	_ "github.com/jackc/pgx/v5/stdlib"
	"github.com/pressly/goose/v3"
)

//go:embed migrations/*.sql
var migrationsFS embed.FS

// Migrate applies all pending migrations against the database at dbURL.
func Migrate(dbURL string) error {
	db, err := sql.Open("pgx", dbURL)
	if err != nil {
		return err
	}
	defer db.Close()

	goose.SetBaseFS(migrationsFS)
	if err := goose.SetDialect("postgres"); err != nil {
		return err
	}
	return goose.Up(db, "migrations")
}
```

- [ ] **Step 3: Write the integration test harness with a smoke test**

```go
// internal/store/postgres_test.go
package store

import (
	"context"
	"log"
	"os"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"
	"github.com/stretchr/testify/require"
	"github.com/testcontainers/testcontainers-go"
	tcpostgres "github.com/testcontainers/testcontainers-go/modules/postgres"
	"github.com/testcontainers/testcontainers-go/wait"
)

var testPool *pgxpool.Pool

func TestMain(m *testing.M) {
	ctx := context.Background()

	container, err := tcpostgres.Run(ctx, "postgres:16-alpine",
		tcpostgres.WithDatabase("training"),
		tcpostgres.WithUsername("test"),
		tcpostgres.WithPassword("test"),
		testcontainers.WithWaitStrategy(
			wait.ForLog("database system is ready to accept connections").
				WithOccurrence(2).WithStartupTimeout(60*time.Second),
		),
	)
	if err != nil {
		log.Fatalf("start postgres container: %v", err)
	}

	dsn, err := container.ConnectionString(ctx, "sslmode=disable")
	if err != nil {
		log.Fatalf("connection string: %v", err)
	}
	if err := Migrate(dsn); err != nil {
		log.Fatalf("migrate: %v", err)
	}
	testPool, err = pgxpool.New(ctx, dsn)
	if err != nil {
		log.Fatalf("pool: %v", err)
	}

	code := m.Run()

	testPool.Close()
	_ = container.Terminate(ctx)
	os.Exit(code)
}

// resetDB clears all tables so each test starts clean.
func resetDB(t *testing.T) {
	t.Helper()
	_, err := testPool.Exec(context.Background(),
		`TRUNCATE moves, workouts, hiit_workouts, workout_templates, hiit_templates`)
	require.NoError(t, err)
}

func TestMigrations_CreateTables(t *testing.T) {
	resetDB(t)
	var n int
	err := testPool.QueryRow(context.Background(),
		`SELECT count(*) FROM information_schema.tables
		 WHERE table_schema='public'
		   AND table_name IN ('moves','workouts','hiit_workouts','workout_templates','hiit_templates')`).Scan(&n)
	require.NoError(t, err)
	require.Equal(t, 5, n)
}
```

- [ ] **Step 4: Run the smoke test (starts a real Postgres via Docker)**

Run: `go test ./internal/store/ -run TestMigrations_CreateTables -v`
Expected: PASS (first run pulls the `postgres:16-alpine` image).

- [ ] **Step 5: Commit**

```bash
git add internal/store/
git commit -m "feat: schema migrations and integration test harness"
```

---

## Task 5: Store interface + moves upsert

**Files:**
- Create: `internal/store/store.go`, `internal/store/postgres.go`
- Modify: `internal/store/postgres_test.go` (append test)

- [ ] **Step 1: Write the failing test**

Append to `internal/store/postgres_test.go`:

```go
func TestUpsertMoves_InsertsAndUpdates(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	st := New(testPool)

	err := st.UpsertMoves(ctx, []model.Move{
		{Name: "Push Up", MovementHeight: "UPPER", MovementGroup: "PUSH", WeightNote: "BW", IsEnabled: true},
		{Name: "", IsEnabled: true}, // blank name -> skipped
	})
	require.NoError(t, err)

	// Re-upsert same name (case-insensitive) with changed fields -> one row, updated.
	err = st.UpsertMoves(ctx, []model.Move{
		{Name: "push up", MovementHeight: "LOWER", MovementGroup: "LEGS", WeightNote: "x", IsEnabled: false},
	})
	require.NoError(t, err)

	ds, err := st.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, ds.Moves, 1)
	require.Equal(t, "LOWER", ds.Moves[0].MovementHeight)
	require.False(t, ds.Moves[0].IsEnabled)
}
```

Add the import `"training-calculator-backup/internal/model"` to the test file's import block.

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/store/ -run TestUpsertMoves -v`
Expected: FAIL — `undefined: New` / `undefined: Store`.

- [ ] **Step 3: Write the interface**

```go
// internal/store/store.go
package store

import (
	"context"

	"training-calculator-backup/internal/model"
)

// Store is the persistence boundary consumed by the HTTP layer.
type Store interface {
	UpsertMoves(ctx context.Context, moves []model.Move) error
	UpsertWorkout(ctx context.Context, w model.Workout) error
	UpsertHiitWorkout(ctx context.Context, w model.HiitWorkout) error
	UpsertDataset(ctx context.Context, ds model.Dataset) error
	LoadDataset(ctx context.Context) (model.Dataset, error)
	Ping(ctx context.Context) error
}
```

- [ ] **Step 4: Write the PG type, helpers, moves upsert, and a stub LoadDataset**

```go
// internal/store/postgres.go
package store

import (
	"context"
	"encoding/json"
	"strings"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"

	"training-calculator-backup/internal/model"
)

// PG is the PostgreSQL-backed Store.
type PG struct {
	pool *pgxpool.Pool
}

func New(pool *pgxpool.Pool) *PG { return &PG{pool: pool} }

// querier is satisfied by both *pgxpool.Pool and pgx.Tx.
type querier interface {
	Exec(ctx context.Context, sql string, args ...any) (pgconn.CommandTag, error)
	Query(ctx context.Context, sql string, args ...any) (pgx.Rows, error)
	QueryRow(ctx context.Context, sql string, args ...any) pgx.Row
}

func (s *PG) Ping(ctx context.Context) error { return s.pool.Ping(ctx) }

func (s *PG) inTx(ctx context.Context, fn func(q querier) error) error {
	tx, err := s.pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx)
	if err := fn(tx); err != nil {
		return err
	}
	return tx.Commit(ctx)
}

func (s *PG) UpsertMoves(ctx context.Context, moves []model.Move) error {
	return s.inTx(ctx, func(q querier) error { return upsertMoves(ctx, q, moves) })
}

func upsertMoves(ctx context.Context, q querier, moves []model.Move) error {
	const sql = `
		INSERT INTO moves (name, movement_height, movement_group, weight_note, is_enabled, updated_at)
		VALUES ($1, $2, $3, $4, $5, now())
		ON CONFLICT (name) DO UPDATE SET
			movement_height = EXCLUDED.movement_height,
			movement_group  = EXCLUDED.movement_group,
			weight_note     = EXCLUDED.weight_note,
			is_enabled      = EXCLUDED.is_enabled,
			updated_at      = now()`
	for _, m := range moves {
		if strings.TrimSpace(m.Name) == "" {
			continue
		}
		if _, err := q.Exec(ctx, sql, m.Name, m.MovementHeight, m.MovementGroup, m.WeightNote, m.IsEnabled); err != nil {
			return err
		}
	}
	return nil
}

// LoadDataset returns all stored data. Slices are always non-nil.
func (s *PG) LoadDataset(ctx context.Context) (model.Dataset, error) {
	ds := model.NewEmptyDataset()

	rows, err := s.pool.Query(ctx,
		`SELECT name, movement_height, movement_group, weight_note, is_enabled FROM moves ORDER BY name`)
	if err != nil {
		return ds, err
	}
	defer rows.Close()
	for rows.Next() {
		var m model.Move
		if err := rows.Scan(&m.Name, &m.MovementHeight, &m.MovementGroup, &m.WeightNote, &m.IsEnabled); err != nil {
			return ds, err
		}
		ds.Moves = append(ds.Moves, m)
	}
	if err := rows.Err(); err != nil {
		return ds, err
	}
	return ds, nil
}

// jsonBytes marshals v to JSON for a jsonb column.
func jsonBytes(v any) ([]byte, error) { return json.Marshal(v) }

// Stub upserts so PG satisfies Store; implemented in later tasks.
func (s *PG) UpsertWorkout(ctx context.Context, w model.Workout) error         { return errNotImplemented }
func (s *PG) UpsertHiitWorkout(ctx context.Context, w model.HiitWorkout) error { return errNotImplemented }
func (s *PG) UpsertDataset(ctx context.Context, ds model.Dataset) error        { return errNotImplemented }

var errNotImplemented = errNotImpl("not implemented")

type errNotImpl string

func (e errNotImpl) Error() string { return string(e) }
```

> The stubs and `errNotImplemented` exist only so the package compiles and `*PG` satisfies `Store` from this task forward. Tasks 6–8 replace each stub with a real implementation and remove the stub line. Once Task 8 lands, `errNotImplemented` is unused — delete it then.

- [ ] **Step 5: Run test to verify it passes**

Run: `go test ./internal/store/ -run "TestUpsertMoves|TestMigrations" -v`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add internal/store/
git commit -m "feat: store interface and idempotent moves upsert"
```

---

## Task 6: Workout and HIIT-workout upserts + dataset reads

**Files:**
- Modify: `internal/store/postgres.go` (replace the `UpsertWorkout` / `UpsertHiitWorkout` stubs; extend `LoadDataset`)
- Modify: `internal/store/postgres_test.go` (append test)

- [ ] **Step 1: Write the failing test**

Append to `internal/store/postgres_test.go`:

```go
func TestUpsertWorkout_Idempotent(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	st := New(testPool)

	w := model.Workout{
		StartedAt: 1717000000000, EndedAt: 1717000300000, DurationSeconds: 300,
		Entries: []model.WorkoutEntry{{MoveName: "Push Up", MoveIdx: 1, SetNo: 1, Reps: 12, Weight: 20.5, PerformedAt: 1717000050000}},
	}
	require.NoError(t, st.UpsertWorkout(ctx, w))

	w.DurationSeconds = 999 // same started_at -> update, not duplicate
	require.NoError(t, st.UpsertWorkout(ctx, w))

	ds, err := st.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, ds.Workouts, 1)
	require.EqualValues(t, 999, ds.Workouts[0].DurationSeconds)
	require.Len(t, ds.Workouts[0].Entries, 1)
	require.Equal(t, 20.5, ds.Workouts[0].Entries[0].Weight)
}

func TestUpsertHiitWorkout_Idempotent(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	st := New(testPool)

	move := "Push Up"
	round := 1
	hw := model.HiitWorkout{
		StartedAt: 1717001000000, EndedAt: 1717001300000, DurationSeconds: 300,
		WarmupSeconds: 30, CooldownSeconds: 60, RoundCount: 1,
		TotalActivitySeconds: 30, TotalRestSeconds: 15, TemplateName: "Morning HIIT",
		Phases: []model.HiitPhase{
			{PhaseIndex: 1, PhaseType: "WARMUP", DurationSeconds: 30},
			{PhaseIndex: 2, PhaseType: "WORK", RoundIndex: &round, MoveName: &move, DurationSeconds: 30},
		},
	}
	require.NoError(t, st.UpsertHiitWorkout(ctx, hw))
	require.NoError(t, st.UpsertHiitWorkout(ctx, hw))

	ds, err := st.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, ds.HiitWorkouts, 1)
	require.Equal(t, "Morning HIIT", ds.HiitWorkouts[0].TemplateName)
	require.Len(t, ds.HiitWorkouts[0].Phases, 2)
	require.Nil(t, ds.HiitWorkouts[0].Phases[0].RoundIndex)
	require.NotNil(t, ds.HiitWorkouts[0].Phases[1].MoveName)
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/store/ -run "TestUpsertWorkout_Idempotent|TestUpsertHiitWorkout_Idempotent" -v`
Expected: FAIL — `LoadDataset` returns no workouts (and upserts return "not implemented").

- [ ] **Step 3: Replace the workout stubs with implementations**

In `internal/store/postgres.go`, **delete** the two stub lines for `UpsertWorkout` and `UpsertHiitWorkout` and add:

```go
func (s *PG) UpsertWorkout(ctx context.Context, w model.Workout) error {
	return s.inTx(ctx, func(q querier) error { return upsertWorkout(ctx, q, w) })
}

func upsertWorkout(ctx context.Context, q querier, w model.Workout) error {
	entries, err := jsonBytes(w.Entries)
	if err != nil {
		return err
	}
	const sql = `
		INSERT INTO workouts (started_at, ended_at, duration_seconds, entries, updated_at)
		VALUES ($1, $2, $3, $4, now())
		ON CONFLICT (started_at) DO UPDATE SET
			ended_at         = EXCLUDED.ended_at,
			duration_seconds = EXCLUDED.duration_seconds,
			entries          = EXCLUDED.entries,
			updated_at       = now()`
	_, err = q.Exec(ctx, sql, w.StartedAt, w.EndedAt, w.DurationSeconds, entries)
	return err
}

func (s *PG) UpsertHiitWorkout(ctx context.Context, w model.HiitWorkout) error {
	return s.inTx(ctx, func(q querier) error { return upsertHiitWorkout(ctx, q, w) })
}

func upsertHiitWorkout(ctx context.Context, q querier, w model.HiitWorkout) error {
	phases, err := jsonBytes(w.Phases)
	if err != nil {
		return err
	}
	const sql = `
		INSERT INTO hiit_workouts (
			started_at, ended_at, duration_seconds, warmup_seconds, cooldown_seconds,
			round_count, total_activity_seconds, total_rest_seconds, template_name, phases, updated_at)
		VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10, now())
		ON CONFLICT (started_at) DO UPDATE SET
			ended_at               = EXCLUDED.ended_at,
			duration_seconds       = EXCLUDED.duration_seconds,
			warmup_seconds         = EXCLUDED.warmup_seconds,
			cooldown_seconds       = EXCLUDED.cooldown_seconds,
			round_count            = EXCLUDED.round_count,
			total_activity_seconds = EXCLUDED.total_activity_seconds,
			total_rest_seconds     = EXCLUDED.total_rest_seconds,
			template_name          = EXCLUDED.template_name,
			phases                 = EXCLUDED.phases,
			updated_at             = now()`
	_, err = q.Exec(ctx, sql,
		w.StartedAt, w.EndedAt, w.DurationSeconds, w.WarmupSeconds, w.CooldownSeconds,
		w.RoundCount, w.TotalActivitySeconds, w.TotalRestSeconds, w.TemplateName, phases)
	return err
}
```

- [ ] **Step 4: Extend `LoadDataset` to read workouts and HIIT workouts**

In `LoadDataset`, before `return ds, nil`, add:

```go
	wRows, err := s.pool.Query(ctx,
		`SELECT started_at, ended_at, duration_seconds, entries FROM workouts ORDER BY started_at`)
	if err != nil {
		return ds, err
	}
	defer wRows.Close()
	for wRows.Next() {
		var w model.Workout
		var entries []byte
		if err := wRows.Scan(&w.StartedAt, &w.EndedAt, &w.DurationSeconds, &entries); err != nil {
			return ds, err
		}
		if err := json.Unmarshal(entries, &w.Entries); err != nil {
			return ds, err
		}
		ds.Workouts = append(ds.Workouts, w)
	}
	if err := wRows.Err(); err != nil {
		return ds, err
	}

	hwRows, err := s.pool.Query(ctx,
		`SELECT started_at, ended_at, duration_seconds, warmup_seconds, cooldown_seconds,
		        round_count, total_activity_seconds, total_rest_seconds, template_name, phases
		 FROM hiit_workouts ORDER BY started_at`)
	if err != nil {
		return ds, err
	}
	defer hwRows.Close()
	for hwRows.Next() {
		var w model.HiitWorkout
		var phases []byte
		if err := hwRows.Scan(&w.StartedAt, &w.EndedAt, &w.DurationSeconds, &w.WarmupSeconds, &w.CooldownSeconds,
			&w.RoundCount, &w.TotalActivitySeconds, &w.TotalRestSeconds, &w.TemplateName, &phases); err != nil {
			return ds, err
		}
		if err := json.Unmarshal(phases, &w.Phases); err != nil {
			return ds, err
		}
		ds.HiitWorkouts = append(ds.HiitWorkouts, w)
	}
	if err := hwRows.Err(); err != nil {
		return ds, err
	}
```

> Multiple `defer rows.Close()` in one function is safe — pgx `Rows.Close` is idempotent and each fires at function return.

- [ ] **Step 5: Run tests to verify they pass**

Run: `go test ./internal/store/ -run "Upsert" -v`
Expected: PASS (moves, workout, hiit workout).

- [ ] **Step 6: Commit**

```bash
git add internal/store/
git commit -m "feat: workout and hiit-workout upserts with dataset reads"
```

---

## Task 7: Template and HIIT-template upserts + dataset reads

**Files:**
- Modify: `internal/store/postgres.go` (add template upserts; extend `LoadDataset`)
- Modify: `internal/store/postgres_test.go` (append test)

- [ ] **Step 1: Write the failing test**

```go
func TestUpsertTemplates_Idempotent(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	st := New(testPool)

	require.NoError(t, st.upsertWorkoutTemplates(ctx, testPool, []model.WorkoutTemplate{
		{Name: "A Day", CreatedAt: 1717000000000, Entries: []model.TemplateEntry{{MoveName: "Push Up", MoveIdx: 1, SetNo: 1, Reps: 12, Weight: 0}}},
	}))
	require.NoError(t, st.upsertHiitTemplates(ctx, testPool, []model.HiitTemplate{
		{Name: "Morning HIIT", WarmupSeconds: 30, CooldownSeconds: 60, CreatedAt: 1717000000000,
			Rounds: []model.HiitRound{{RoundIndex: 1, MoveName: "Push Up", ActivitySeconds: 30, RestSeconds: 15}}},
	}))

	ds, err := st.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, ds.WorkoutTemplates, 1)
	require.Len(t, ds.WorkoutTemplates[0].Entries, 1)
	require.Len(t, ds.HiitTemplates, 1)
	require.Len(t, ds.HiitTemplates[0].Rounds, 1)
	require.Equal(t, 30, ds.HiitTemplates[0].WarmupSeconds)
}
```

> This test calls unexported helpers (`upsertWorkoutTemplates`, `upsertHiitTemplates`) directly to exercise them in isolation; Task 8 wires them into `UpsertDataset`. They take a `querier`, so passing `testPool` works.

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/store/ -run TestUpsertTemplates -v`
Expected: FAIL — `st.upsertWorkoutTemplates undefined`.

- [ ] **Step 3: Add the template upsert helpers**

Add to `internal/store/postgres.go`. Note these are **methods on `*PG`** taking a `querier` so they can be called standalone (Task 7 test) or within a transaction (Task 8):

```go
func (s *PG) upsertWorkoutTemplates(ctx context.Context, q querier, ts []model.WorkoutTemplate) error {
	const sql = `
		INSERT INTO workout_templates (name, created_at, entries, updated_at)
		VALUES ($1, $2, $3, now())
		ON CONFLICT (name) DO UPDATE SET
			created_at = EXCLUDED.created_at,
			entries    = EXCLUDED.entries,
			updated_at = now()`
	for _, t := range ts {
		if strings.TrimSpace(t.Name) == "" {
			continue
		}
		entries, err := jsonBytes(t.Entries)
		if err != nil {
			return err
		}
		if _, err := q.Exec(ctx, sql, t.Name, t.CreatedAt, entries); err != nil {
			return err
		}
	}
	return nil
}

func (s *PG) upsertHiitTemplates(ctx context.Context, q querier, ts []model.HiitTemplate) error {
	const sql = `
		INSERT INTO hiit_templates (name, warmup_seconds, cooldown_seconds, created_at, rounds, updated_at)
		VALUES ($1, $2, $3, $4, $5, now())
		ON CONFLICT (name) DO UPDATE SET
			warmup_seconds   = EXCLUDED.warmup_seconds,
			cooldown_seconds = EXCLUDED.cooldown_seconds,
			created_at       = EXCLUDED.created_at,
			rounds           = EXCLUDED.rounds,
			updated_at       = now()`
	for _, t := range ts {
		if strings.TrimSpace(t.Name) == "" {
			continue
		}
		rounds, err := jsonBytes(t.Rounds)
		if err != nil {
			return err
		}
		if _, err := q.Exec(ctx, sql, t.Name, t.WarmupSeconds, t.CooldownSeconds, t.CreatedAt, rounds); err != nil {
			return err
		}
	}
	return nil
}
```

- [ ] **Step 4: Extend `LoadDataset` to read both template tables**

In `LoadDataset`, before `return ds, nil`, add:

```go
	tRows, err := s.pool.Query(ctx,
		`SELECT name, created_at, entries FROM workout_templates ORDER BY name`)
	if err != nil {
		return ds, err
	}
	defer tRows.Close()
	for tRows.Next() {
		var t model.WorkoutTemplate
		var entries []byte
		if err := tRows.Scan(&t.Name, &t.CreatedAt, &entries); err != nil {
			return ds, err
		}
		if err := json.Unmarshal(entries, &t.Entries); err != nil {
			return ds, err
		}
		ds.WorkoutTemplates = append(ds.WorkoutTemplates, t)
	}
	if err := tRows.Err(); err != nil {
		return ds, err
	}

	htRows, err := s.pool.Query(ctx,
		`SELECT name, warmup_seconds, cooldown_seconds, created_at, rounds FROM hiit_templates ORDER BY name`)
	if err != nil {
		return ds, err
	}
	defer htRows.Close()
	for htRows.Next() {
		var t model.HiitTemplate
		var rounds []byte
		if err := htRows.Scan(&t.Name, &t.WarmupSeconds, &t.CooldownSeconds, &t.CreatedAt, &rounds); err != nil {
			return ds, err
		}
		if err := json.Unmarshal(rounds, &t.Rounds); err != nil {
			return ds, err
		}
		ds.HiitTemplates = append(ds.HiitTemplates, t)
	}
	if err := htRows.Err(); err != nil {
		return ds, err
	}
```

- [ ] **Step 5: Run tests to verify they pass**

Run: `go test ./internal/store/ -run "TestUpsertTemplates|TestUpsert" -v`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add internal/store/
git commit -m "feat: template upserts and dataset reads"
```

---

## Task 8: Transactional full-dataset upsert

**Files:**
- Modify: `internal/store/postgres.go` (replace the `UpsertDataset` stub; remove `errNotImplemented`)
- Modify: `internal/store/postgres_test.go` (append test)

- [ ] **Step 1: Write the failing test**

```go
func TestUpsertDataset_AllCollections(t *testing.T) {
	resetDB(t)
	ctx := context.Background()
	st := New(testPool)

	ds := model.Dataset{
		Moves:            []model.Move{{Name: "Push Up", MovementHeight: "UPPER", MovementGroup: "PUSH", IsEnabled: true}},
		WorkoutTemplates: []model.WorkoutTemplate{{Name: "A Day", CreatedAt: 1, Entries: []model.TemplateEntry{{MoveName: "Push Up", MoveIdx: 1, SetNo: 1, Reps: 10}}}},
		HiitTemplates:    []model.HiitTemplate{{Name: "HIIT", CreatedAt: 1, Rounds: []model.HiitRound{{RoundIndex: 1, MoveName: "Push Up", ActivitySeconds: 30, RestSeconds: 15}}}},
		Workouts:         []model.Workout{{StartedAt: 1000, EndedAt: 2000, DurationSeconds: 1, Entries: []model.WorkoutEntry{{MoveName: "Push Up", MoveIdx: 1, SetNo: 1, Reps: 10, PerformedAt: 1500}}}},
		HiitWorkouts:     []model.HiitWorkout{{StartedAt: 3000, EndedAt: 4000, DurationSeconds: 1, TemplateName: "HIIT", Phases: []model.HiitPhase{{PhaseIndex: 1, PhaseType: "WORK", DurationSeconds: 30}}}},
	}
	require.NoError(t, st.UpsertDataset(ctx, ds))
	// Idempotent: applying twice changes nothing.
	require.NoError(t, st.UpsertDataset(ctx, ds))

	got, err := st.LoadDataset(ctx)
	require.NoError(t, err)
	require.Len(t, got.Moves, 1)
	require.Len(t, got.WorkoutTemplates, 1)
	require.Len(t, got.HiitTemplates, 1)
	require.Len(t, got.Workouts, 1)
	require.Len(t, got.HiitWorkouts, 1)
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/store/ -run TestUpsertDataset_AllCollections -v`
Expected: FAIL — `UpsertDataset` returns "not implemented", so `LoadDataset` is empty.

- [ ] **Step 3: Replace the `UpsertDataset` stub**

Delete the `UpsertDataset` stub line and the `errNotImplemented` / `errNotImpl` declarations (now unused), and add:

```go
func (s *PG) UpsertDataset(ctx context.Context, ds model.Dataset) error {
	return s.inTx(ctx, func(q querier) error {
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
		return nil
	})
}
```

- [ ] **Step 4: Run the full store suite**

Run: `go test ./internal/store/ -v`
Expected: PASS (all tests).

- [ ] **Step 5: Commit**

```bash
git add internal/store/
git commit -m "feat: transactional full-dataset upsert"
```

---

## Task 9: HTTP helpers + API-key auth middleware

**Files:**
- Create: `internal/httpapi/respond.go`, `internal/httpapi/auth.go`
- Test: `internal/httpapi/auth_test.go`

- [ ] **Step 1: Write the failing test**

```go
package httpapi

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestAPIKeyAuth(t *testing.T) {
	next := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(http.StatusNoContent) })
	h := APIKeyAuth("secret", next)

	cases := []struct {
		name, key string
		want      int
	}{
		{"valid", "secret", http.StatusNoContent},
		{"wrong", "nope", http.StatusUnauthorized},
		{"missing", "", http.StatusUnauthorized},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			req := httptest.NewRequest(http.MethodGet, "/sync", nil)
			if c.key != "" {
				req.Header.Set("X-Api-Key", c.key)
			}
			rec := httptest.NewRecorder()
			h.ServeHTTP(rec, req)
			if rec.Code != c.want {
				t.Errorf("status = %d, want %d", rec.Code, c.want)
			}
		})
	}
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/httpapi/ -run TestAPIKeyAuth -v`
Expected: FAIL — `undefined: APIKeyAuth`.

- [ ] **Step 3: Write the response helpers**

```go
// internal/httpapi/respond.go
package httpapi

import (
	"encoding/json"
	"errors"
	"net/http"
)

func writeJSON(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(v)
}

func writeJSONError(w http.ResponseWriter, code int, msg string) {
	writeJSON(w, code, map[string]string{"error": msg})
}

// decodeJSON reads a JSON body into dst, capping size at maxBytes.
// It reports whether the failure was an over-size body so the caller can
// return 413 rather than 400.
func decodeJSON(w http.ResponseWriter, r *http.Request, maxBytes int64, dst any) (tooLarge bool, err error) {
	r.Body = http.MaxBytesReader(w, r.Body, maxBytes)
	if err := json.NewDecoder(r.Body).Decode(dst); err != nil {
		var maxErr *http.MaxBytesError
		if errors.As(err, &maxErr) {
			return true, err
		}
		return false, err
	}
	return false, nil
}
```

- [ ] **Step 4: Write the auth middleware**

```go
// internal/httpapi/auth.go
package httpapi

import (
	"crypto/subtle"
	"net/http"
)

// APIKeyAuth rejects any request whose X-Api-Key header does not match key.
func APIKeyAuth(key string, next http.Handler) http.Handler {
	want := []byte(key)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		got := []byte(r.Header.Get("X-Api-Key"))
		if subtle.ConstantTimeCompare(got, want) != 1 {
			writeJSONError(w, http.StatusUnauthorized, "unauthorized")
			return
		}
		next.ServeHTTP(w, r)
	})
}
```

- [ ] **Step 5: Run test to verify it passes**

Run: `go test ./internal/httpapi/ -run TestAPIKeyAuth -v`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add internal/httpapi/
git commit -m "feat: json helpers and api-key auth middleware"
```

---

## Task 10: Handlers — POST /workouts

**Files:**
- Create: `internal/httpapi/handlers.go`
- Test: `internal/httpapi/handlers_test.go`

- [ ] **Step 1: Write the failing test (includes a reusable fake store)**

```go
package httpapi

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"training-calculator-backup/internal/model"
)

// fakeStore is an in-memory Store for handler tests.
type fakeStore struct {
	moves          []model.Move
	workouts       []model.Workout
	hiitWorkouts   []model.HiitWorkout
	dataset        model.Dataset
	upsertedDS     *model.Dataset
	err            error
}

func (f *fakeStore) UpsertMoves(_ context.Context, m []model.Move) error {
	if f.err != nil {
		return f.err
	}
	f.moves = append(f.moves, m...)
	return nil
}
func (f *fakeStore) UpsertWorkout(_ context.Context, w model.Workout) error {
	if f.err != nil {
		return f.err
	}
	f.workouts = append(f.workouts, w)
	return nil
}
func (f *fakeStore) UpsertHiitWorkout(_ context.Context, w model.HiitWorkout) error {
	if f.err != nil {
		return f.err
	}
	f.hiitWorkouts = append(f.hiitWorkouts, w)
	return nil
}
func (f *fakeStore) UpsertDataset(_ context.Context, ds model.Dataset) error {
	if f.err != nil {
		return f.err
	}
	f.upsertedDS = &ds
	return nil
}
func (f *fakeStore) LoadDataset(_ context.Context) (model.Dataset, error) {
	return f.dataset, f.err
}
func (f *fakeStore) Ping(_ context.Context) error { return f.err }

func newTestHandlers(fs *fakeStore) *Handlers { return NewHandlers(fs, 1<<20) }

func TestPostWorkout_Standard(t *testing.T) {
	fs := &fakeStore{}
	h := newTestHandlers(fs)
	body := `{"type":"standard","started_at":1000,"ended_at":2000,"duration_seconds":1,
	          "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,"reps":10,"weight":0,"performed_at":1500}]}`
	req := httptest.NewRequest(http.MethodPost, "/workouts", strings.NewReader(body))
	rec := httptest.NewRecorder()

	h.PostWorkout(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", rec.Code, rec.Body)
	}
	if len(fs.workouts) != 1 || fs.workouts[0].StartedAt != 1000 {
		t.Fatalf("workout not stored: %+v", fs.workouts)
	}
}

func TestPostWorkout_Hiit(t *testing.T) {
	fs := &fakeStore{}
	h := newTestHandlers(fs)
	body := `{"type":"hiit","started_at":3000,"ended_at":4000,"duration_seconds":1,"template_name":"HIIT",
	          "phases":[{"phase_index":1,"phase_type":"WORK","duration_seconds":30}]}`
	req := httptest.NewRequest(http.MethodPost, "/workouts", strings.NewReader(body))
	rec := httptest.NewRecorder()

	h.PostWorkout(rec, req)

	if rec.Code != http.StatusOK || len(fs.hiitWorkouts) != 1 {
		t.Fatalf("hiit workout not stored: code=%d %+v", rec.Code, fs.hiitWorkouts)
	}
}

func TestPostWorkout_BadInput(t *testing.T) {
	cases := map[string]string{
		"bad json":      `{not json`,
		"missing start": `{"type":"standard"}`,
		"unknown type":  `{"type":"weird","started_at":1}`,
	}
	for name, body := range cases {
		t.Run(name, func(t *testing.T) {
			fs := &fakeStore{}
			h := newTestHandlers(fs)
			req := httptest.NewRequest(http.MethodPost, "/workouts", strings.NewReader(body))
			rec := httptest.NewRecorder()
			h.PostWorkout(rec, req)
			if rec.Code != http.StatusBadRequest {
				t.Errorf("status = %d, want 400", rec.Code)
			}
		})
	}
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/httpapi/ -run TestPostWorkout -v`
Expected: FAIL — `undefined: NewHandlers` / `Handlers`.

- [ ] **Step 3: Write the handlers type and PostWorkout**

```go
// internal/httpapi/handlers.go
package httpapi

import (
	"net/http"

	"training-calculator-backup/internal/model"
	"training-calculator-backup/internal/store"
)

// Handlers holds dependencies for the HTTP handlers.
type Handlers struct {
	store    store.Store
	maxBody  int64
}

func NewHandlers(s store.Store, maxBody int64) *Handlers {
	return &Handlers{store: s, maxBody: maxBody}
}

// workoutUpload is the POST /workouts request: a standard or HIIT workout,
// discriminated by Type. It is the only HTTP-specific DTO; everything else
// uses model types directly.
type workoutUpload struct {
	Type                 string               `json:"type"`
	StartedAt            int64                `json:"started_at"`
	EndedAt              int64                `json:"ended_at"`
	DurationSeconds      int64                `json:"duration_seconds"`
	WarmupSeconds        int                  `json:"warmup_seconds"`
	CooldownSeconds      int                  `json:"cooldown_seconds"`
	RoundCount           int                  `json:"round_count"`
	TotalActivitySeconds int                  `json:"total_activity_seconds"`
	TotalRestSeconds     int                  `json:"total_rest_seconds"`
	TemplateName         string               `json:"template_name"`
	Entries              []model.WorkoutEntry `json:"entries"`
	Phases               []model.HiitPhase    `json:"phases"`
}

func (h *Handlers) PostWorkout(w http.ResponseWriter, r *http.Request) {
	var up workoutUpload
	if tooLarge, err := decodeJSON(w, r, h.maxBody, &up); err != nil {
		if tooLarge {
			writeJSONError(w, http.StatusRequestEntityTooLarge, "request too large")
			return
		}
		writeJSONError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	if up.StartedAt == 0 {
		writeJSONError(w, http.StatusBadRequest, "started_at is required")
		return
	}

	switch up.Type {
	case "standard":
		wo := model.Workout{
			StartedAt:       up.StartedAt,
			EndedAt:         up.EndedAt,
			DurationSeconds: up.DurationSeconds,
			Entries:         up.Entries,
		}
		if wo.Entries == nil {
			wo.Entries = []model.WorkoutEntry{}
		}
		if err := h.store.UpsertWorkout(r.Context(), wo); err != nil {
			writeJSONError(w, http.StatusInternalServerError, "internal error")
			return
		}
	case "hiit":
		hw := model.HiitWorkout{
			StartedAt:            up.StartedAt,
			EndedAt:              up.EndedAt,
			DurationSeconds:      up.DurationSeconds,
			WarmupSeconds:        up.WarmupSeconds,
			CooldownSeconds:      up.CooldownSeconds,
			RoundCount:           up.RoundCount,
			TotalActivitySeconds: up.TotalActivitySeconds,
			TotalRestSeconds:     up.TotalRestSeconds,
			TemplateName:         up.TemplateName,
			Phases:               up.Phases,
		}
		if hw.Phases == nil {
			hw.Phases = []model.HiitPhase{}
		}
		if err := h.store.UpsertHiitWorkout(r.Context(), hw); err != nil {
			writeJSONError(w, http.StatusInternalServerError, "internal error")
			return
		}
	default:
		writeJSONError(w, http.StatusBadRequest, "unknown workout type")
		return
	}

	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `go test ./internal/httpapi/ -run TestPostWorkout -v`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add internal/httpapi/
git commit -m "feat: POST /workouts handler"
```

---

## Task 11: Handlers — POST /moves

**Files:**
- Modify: `internal/httpapi/handlers.go` (add `PostMoves`)
- Modify: `internal/httpapi/handlers_test.go` (append test)

- [ ] **Step 1: Write the failing test**

```go
func TestPostMoves(t *testing.T) {
	fs := &fakeStore{}
	h := newTestHandlers(fs)
	body := `[{"name":"Push Up","movement_height":"UPPER","movement_group":"PUSH","weight_note":"","is_enabled":true},
	          {"name":"Squat","movement_height":"LOWER","movement_group":"LEGS","weight_note":"","is_enabled":true}]`
	req := httptest.NewRequest(http.MethodPost, "/moves", strings.NewReader(body))
	rec := httptest.NewRecorder()

	h.PostMoves(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", rec.Code, rec.Body)
	}
	if len(fs.moves) != 2 {
		t.Fatalf("moves stored = %d, want 2", len(fs.moves))
	}
}

func TestPostMoves_BadJSON(t *testing.T) {
	fs := &fakeStore{}
	h := newTestHandlers(fs)
	req := httptest.NewRequest(http.MethodPost, "/moves", strings.NewReader(`{"not":"an array"}`))
	rec := httptest.NewRecorder()
	h.PostMoves(rec, req)
	if rec.Code != http.StatusBadRequest {
		t.Errorf("status = %d, want 400", rec.Code)
	}
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/httpapi/ -run TestPostMoves -v`
Expected: FAIL — `h.PostMoves undefined`.

- [ ] **Step 3: Add the handler**

```go
func (h *Handlers) PostMoves(w http.ResponseWriter, r *http.Request) {
	var moves []model.Move
	if tooLarge, err := decodeJSON(w, r, h.maxBody, &moves); err != nil {
		if tooLarge {
			writeJSONError(w, http.StatusRequestEntityTooLarge, "request too large")
			return
		}
		writeJSONError(w, http.StatusBadRequest, "invalid JSON body: expected an array of moves")
		return
	}
	if err := h.store.UpsertMoves(r.Context(), moves); err != nil {
		writeJSONError(w, http.StatusInternalServerError, "internal error")
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `go test ./internal/httpapi/ -run TestPostMoves -v`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add internal/httpapi/
git commit -m "feat: POST /moves handler"
```

---

## Task 12: Handlers — GET /sync, POST /sync, health

**Files:**
- Modify: `internal/httpapi/handlers.go` (add `GetSync`, `PostSync`, `Health`)
- Modify: `internal/httpapi/handlers_test.go` (append test)

- [ ] **Step 1: Write the failing test**

```go
func TestGetSync(t *testing.T) {
	fs := &fakeStore{dataset: model.Dataset{
		Moves:    []model.Move{{Name: "Push Up", IsEnabled: true}},
		Workouts: []model.Workout{},
	}}
	h := newTestHandlers(fs)
	req := httptest.NewRequest(http.MethodGet, "/sync", nil)
	rec := httptest.NewRecorder()

	h.GetSync(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200", rec.Code)
	}
	if ct := rec.Header().Get("Content-Type"); !strings.HasPrefix(ct, "application/json") {
		t.Errorf("content-type = %q", ct)
	}
	if !strings.Contains(rec.Body.String(), `"name":"Push Up"`) {
		t.Errorf("body missing move: %s", rec.Body.String())
	}
}

func TestPostSync(t *testing.T) {
	fs := &fakeStore{}
	h := newTestHandlers(fs)
	body := `{"moves":[{"name":"Push Up","is_enabled":true}],"workouts":[],"hiit_workouts":[],
	          "workout_templates":[],"hiit_templates":[]}`
	req := httptest.NewRequest(http.MethodPost, "/sync", strings.NewReader(body))
	rec := httptest.NewRecorder()

	h.PostSync(rec, req)

	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d, want 200; body=%s", rec.Code, rec.Body)
	}
	if fs.upsertedDS == nil || len(fs.upsertedDS.Moves) != 1 {
		t.Fatalf("dataset not upserted: %+v", fs.upsertedDS)
	}
}

func TestHealth(t *testing.T) {
	h := newTestHandlers(&fakeStore{})
	req := httptest.NewRequest(http.MethodGet, "/health", nil)
	rec := httptest.NewRecorder()
	h.Health(rec, req)
	if rec.Code != http.StatusOK {
		t.Errorf("status = %d, want 200", rec.Code)
	}
}

func TestHealth_DBDown(t *testing.T) {
	h := newTestHandlers(&fakeStore{err: context.DeadlineExceeded})
	req := httptest.NewRequest(http.MethodGet, "/health", nil)
	rec := httptest.NewRecorder()
	h.Health(rec, req)
	if rec.Code != http.StatusServiceUnavailable {
		t.Errorf("status = %d, want 503", rec.Code)
	}
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/httpapi/ -run "TestGetSync|TestPostSync|TestHealth" -v`
Expected: FAIL — `h.GetSync undefined`.

- [ ] **Step 3: Add the handlers**

```go
func (h *Handlers) GetSync(w http.ResponseWriter, r *http.Request) {
	ds, err := h.store.LoadDataset(r.Context())
	if err != nil {
		writeJSONError(w, http.StatusInternalServerError, "internal error")
		return
	}
	writeJSON(w, http.StatusOK, ds)
}

func (h *Handlers) PostSync(w http.ResponseWriter, r *http.Request) {
	var ds model.Dataset
	if tooLarge, err := decodeJSON(w, r, h.maxBody, &ds); err != nil {
		if tooLarge {
			writeJSONError(w, http.StatusRequestEntityTooLarge, "request too large")
			return
		}
		writeJSONError(w, http.StatusBadRequest, "invalid JSON body")
		return
	}
	if err := h.store.UpsertDataset(r.Context(), ds); err != nil {
		writeJSONError(w, http.StatusInternalServerError, "internal error")
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}

func (h *Handlers) Health(w http.ResponseWriter, r *http.Request) {
	if err := h.store.Ping(r.Context()); err != nil {
		writeJSONError(w, http.StatusServiceUnavailable, "database unavailable")
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `go test ./internal/httpapi/ -v`
Expected: PASS (all httpapi tests).

- [ ] **Step 5: Commit**

```bash
git add internal/httpapi/
git commit -m "feat: GET/POST /sync and health handlers"
```

---

## Task 13: Router wiring (routing, auth, logging, body limit)

**Files:**
- Create: `internal/httpapi/router.go`
- Modify: `internal/httpapi/handlers_test.go` (append routing test)

- [ ] **Step 1: Write the failing test**

```go
func TestRouter_RoutesAndAuth(t *testing.T) {
	fs := &fakeStore{dataset: model.NewEmptyDataset()}
	router := NewRouter("secret", fs, 1<<20)

	// Health is unauthenticated.
	t.Run("health no auth", func(t *testing.T) {
		req := httptest.NewRequest(http.MethodGet, "/health", nil)
		rec := httptest.NewRecorder()
		router.ServeHTTP(rec, req)
		if rec.Code != http.StatusOK {
			t.Fatalf("health status = %d", rec.Code)
		}
	})

	// /sync requires the key.
	t.Run("sync needs key", func(t *testing.T) {
		req := httptest.NewRequest(http.MethodGet, "/sync", nil)
		rec := httptest.NewRecorder()
		router.ServeHTTP(rec, req)
		if rec.Code != http.StatusUnauthorized {
			t.Fatalf("unauth sync status = %d, want 401", rec.Code)
		}
	})

	t.Run("sync with key", func(t *testing.T) {
		req := httptest.NewRequest(http.MethodGet, "/sync", nil)
		req.Header.Set("X-Api-Key", "secret")
		rec := httptest.NewRecorder()
		router.ServeHTTP(rec, req)
		if rec.Code != http.StatusOK {
			t.Fatalf("auth sync status = %d, want 200", rec.Code)
		}
	})

	// Wrong method on a known path -> 405.
	t.Run("method not allowed", func(t *testing.T) {
		req := httptest.NewRequest(http.MethodGet, "/workouts", nil)
		req.Header.Set("X-Api-Key", "secret")
		rec := httptest.NewRecorder()
		router.ServeHTTP(rec, req)
		if rec.Code != http.StatusMethodNotAllowed {
			t.Fatalf("status = %d, want 405", rec.Code)
		}
	})
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `go test ./internal/httpapi/ -run TestRouter -v`
Expected: FAIL — `undefined: NewRouter`.

- [ ] **Step 3: Write the router**

```go
// internal/httpapi/router.go
package httpapi

import (
	"log/slog"
	"net/http"
	"time"

	"training-calculator-backup/internal/store"
)

// NewRouter builds the full HTTP handler: health (open), the protected API
// behind X-Api-Key, and request logging around everything.
func NewRouter(apiKey string, s store.Store, maxBody int64) http.Handler {
	h := NewHandlers(s, maxBody)

	protected := http.NewServeMux()
	protected.HandleFunc("POST /workouts", h.PostWorkout)
	protected.HandleFunc("POST /moves", h.PostMoves)
	protected.HandleFunc("GET /sync", h.GetSync)
	protected.HandleFunc("POST /sync", h.PostSync)

	root := http.NewServeMux()
	root.HandleFunc("GET /health", h.Health)
	root.Handle("/", APIKeyAuth(apiKey, protected))

	return logging(root)
}

type statusRecorder struct {
	http.ResponseWriter
	status int
}

func (r *statusRecorder) WriteHeader(code int) {
	r.status = code
	r.ResponseWriter.WriteHeader(code)
}

func logging(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		start := time.Now()
		rec := &statusRecorder{ResponseWriter: w, status: http.StatusOK}
		next.ServeHTTP(rec, r)
		slog.Info("request",
			"method", r.Method,
			"path", r.URL.Path,
			"status", rec.status,
			"duration_ms", time.Since(start).Milliseconds(),
		)
	})
}
```

> Routing note (Go 1.22+ `ServeMux`): `GET /health` is more specific than `/`, so health is matched before the protected catch-all. A known path with the wrong method (e.g. `GET /workouts`) yields `405`; an unknown path yields `404` from the protected mux.

- [ ] **Step 4: Run test to verify it passes**

Run: `go test ./internal/httpapi/ -v`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add internal/httpapi/
git commit -m "feat: router with auth, health, and request logging"
```

---

## Task 14: Server entrypoint (`cmd/server/main.go`)

**Files:**
- Create: `cmd/server/main.go`

- [ ] **Step 1: Write the entrypoint**

There is no unit test for `main`; it is verified by the integration test in Task 16 and a manual smoke run. Write:

```go
// Command server runs the Training Calculator backup API.
package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"training-calculator-backup/internal/config"
	"training-calculator-backup/internal/httpapi"
	"training-calculator-backup/internal/store"
)

func main() {
	if err := run(); err != nil {
		slog.Error("fatal", "err", err)
		os.Exit(1)
	}
}

func run() error {
	cfg, err := config.Load()
	if err != nil {
		return err
	}

	slog.SetDefault(slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{Level: parseLevel(cfg.LogLevel)})))

	// Run migrations before serving.
	if err := store.Migrate(cfg.DatabaseURL); err != nil {
		return err
	}

	ctx := context.Background()
	pool, err := pgxpool.New(ctx, cfg.DatabaseURL)
	if err != nil {
		return err
	}
	defer pool.Close()

	srv := &http.Server{
		Addr:              ":" + cfg.Port,
		Handler:           httpapi.NewRouter(cfg.APIKey, store.New(pool), cfg.MaxBodyBytes),
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      30 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	// Graceful shutdown on SIGINT/SIGTERM.
	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGINT, syscall.SIGTERM)

	errCh := make(chan error, 1)
	go func() {
		slog.Info("listening", "addr", srv.Addr)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			errCh <- err
		}
	}()

	select {
	case err := <-errCh:
		return err
	case <-stop:
		slog.Info("shutting down")
		shutdownCtx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
		defer cancel()
		return srv.Shutdown(shutdownCtx)
	}
}

func parseLevel(s string) slog.Level {
	switch s {
	case "debug":
		return slog.LevelDebug
	case "warn":
		return slog.LevelWarn
	case "error":
		return slog.LevelError
	default:
		return slog.LevelInfo
	}
}
```

- [ ] **Step 2: Verify it builds and the whole module vets**

Run: `go build ./... && go vet ./...`
Expected: exit 0, no errors.

- [ ] **Step 3: Commit**

```bash
git add cmd/server/
git commit -m "feat: server entrypoint with migrations and graceful shutdown"
```

---

## Task 15: Containerization and developer tooling

**Files:**
- Create: `Dockerfile`, `docker-compose.yml`, `Makefile`

- [ ] **Step 1: Write the `Dockerfile`**

```dockerfile
# syntax=docker/dockerfile:1
FROM golang:1.23-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY . .
RUN CGO_ENABLED=0 go build -o /out/server ./cmd/server

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/server /server
EXPOSE 8080
USER nonroot:nonroot
ENTRYPOINT ["/server"]
```

- [ ] **Step 2: Write `docker-compose.yml`**

```yaml
services:
  db:
    image: postgres:16-alpine
    environment:
      POSTGRES_DB: training
      POSTGRES_USER: training
      POSTGRES_PASSWORD: training
    volumes:
      - pgdata:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U training"]
      interval: 5s
      timeout: 5s
      retries: 5

  server:
    build: .
    environment:
      BACKUP_API_KEY: ${BACKUP_API_KEY:?set BACKUP_API_KEY}
      DATABASE_URL: postgres://training:training@db:5432/training?sslmode=disable
      PORT: "8080"
    ports:
      - "8080:8080"
    depends_on:
      db:
        condition: service_healthy

volumes:
  pgdata:
```

> Production note: the API key is a plaintext bearer header — front this with a TLS-terminating reverse proxy. Do not expose port 8080 directly to the internet.

- [ ] **Step 3: Write the `Makefile`**

```makefile
.PHONY: test build run vet docker

test:
	go test ./...

vet:
	go vet ./...

build:
	CGO_ENABLED=0 go build -o bin/server ./cmd/server

run:
	go run ./cmd/server

docker:
	docker compose up --build
```

- [ ] **Step 4: Verify the image builds**

Run: `docker build -t tc-backup .`
Expected: image builds successfully.

- [ ] **Step 5: Commit**

```bash
git add Dockerfile docker-compose.yml Makefile
git commit -m "chore: dockerfile, compose, and makefile"
```

---

## Task 16: End-to-end contract round-trip test

**Files:**
- Create: `internal/httpapi/contract_test.go`

This is the test that proves the server honors the app's contract: push the literal JSON the app emits, then pull it back and confirm equivalence. The `store` package's test harness (Task 4) is not importable from another package's tests, so this test starts its own Postgres container, wires the real `store.PG` behind an in-process `httptest.Server`, and exercises the full router (auth + routing + handlers + storage) over real HTTP.

- [ ] **Step 1: Write the end-to-end test**

```go
package httpapi

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"
	"github.com/stretchr/testify/require"
	"github.com/testcontainers/testcontainers-go"
	tcpostgres "github.com/testcontainers/testcontainers-go/modules/postgres"
	"github.com/testcontainers/testcontainers-go/wait"

	"training-calculator-backup/internal/model"
	"training-calculator-backup/internal/store"
)

func TestContract_PushThenPull(t *testing.T) {
	ctx := context.Background()
	container, err := tcpostgres.Run(ctx, "postgres:16-alpine",
		tcpostgres.WithDatabase("training"),
		tcpostgres.WithUsername("test"),
		tcpostgres.WithPassword("test"),
		testcontainers.WithWaitStrategy(
			wait.ForLog("database system is ready to accept connections").
				WithOccurrence(2).WithStartupTimeout(60*time.Second)),
	)
	require.NoError(t, err)
	defer func() { _ = container.Terminate(ctx) }()

	dsn, err := container.ConnectionString(ctx, "sslmode=disable")
	require.NoError(t, err)
	require.NoError(t, store.Migrate(dsn))

	pool, err := pgxpool.New(ctx, dsn)
	require.NoError(t, err)
	defer pool.Close()

	srv := httptest.NewServer(NewRouter("secret", store.New(pool), 16<<20))
	defer srv.Close()

	// The literal full-dataset document the app's pushAllDataToServer emits.
	const push = `{
	  "moves":[{"name":"Push Up","movement_height":"UPPER","movement_group":"PUSH","weight_note":"BW","is_enabled":true}],
	  "workout_templates":[{"name":"A Day","created_at":1717000000000,
	     "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,"reps":12,"weight":0.0}]}],
	  "hiit_templates":[{"name":"Morning HIIT","warmup_seconds":30,"cooldown_seconds":60,"created_at":1717000000000,
	     "rounds":[{"round_index":1,"move_name":"Push Up","activity_seconds":30,"rest_seconds":15}]}],
	  "workouts":[{"started_at":1717000000000,"ended_at":1717000300000,"duration_seconds":300,
	     "entries":[{"move_name":"Push Up","move_idx":1,"set_no":1,"reps":12,"weight":20.5,"performed_at":1717000050000}]}],
	  "hiit_workouts":[{"started_at":1717001000000,"ended_at":1717001300000,"duration_seconds":300,
	     "warmup_seconds":30,"cooldown_seconds":60,"round_count":1,"total_activity_seconds":30,"total_rest_seconds":15,
	     "template_name":"Morning HIIT",
	     "phases":[{"phase_index":1,"phase_type":"WARMUP","duration_seconds":30},
	               {"phase_index":2,"phase_type":"WORK","round_index":1,"move_name":"Push Up","duration_seconds":30}]}]
	}`

	// POST /sync
	req, _ := http.NewRequest(http.MethodPost, srv.URL+"/sync", strings.NewReader(push))
	req.Header.Set("X-Api-Key", "secret")
	resp, err := http.DefaultClient.Do(req)
	require.NoError(t, err)
	require.Equal(t, http.StatusOK, resp.StatusCode)
	resp.Body.Close()

	// GET /sync
	req, _ = http.NewRequest(http.MethodGet, srv.URL+"/sync", nil)
	req.Header.Set("X-Api-Key", "secret")
	resp, err = http.DefaultClient.Do(req)
	require.NoError(t, err)
	require.Equal(t, http.StatusOK, resp.StatusCode)
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()

	var got model.Dataset
	require.NoError(t, json.Unmarshal(body, &got))
	require.Len(t, got.Moves, 1)
	require.Equal(t, "Push Up", got.Moves[0].Name)
	require.Len(t, got.WorkoutTemplates, 1)
	require.Len(t, got.HiitTemplates, 1)
	require.Len(t, got.Workouts, 1)
	require.Equal(t, 20.5, got.Workouts[0].Entries[0].Weight)
	require.Len(t, got.HiitWorkouts, 1)
	require.Nil(t, got.HiitWorkouts[0].Phases[0].RoundIndex)         // warmup
	require.NotNil(t, got.HiitWorkouts[0].Phases[1].MoveName)        // work
	// /sync output must not carry a per-workout type field.
	require.NotContains(t, string(body), `"type"`)
}
```

- [ ] **Step 2: Run the end-to-end test**

Run: `go test ./internal/httpapi/ -run TestContract_PushThenPull -v`
Expected: PASS.

- [ ] **Step 3: Run the entire suite**

Run: `go test ./...`
Expected: PASS across `config`, `model`, `store`, `httpapi`.

- [ ] **Step 4: Commit**

```bash
git add internal/httpapi/contract_test.go
git commit -m "test: end-to-end push/pull contract round-trip"
```

---

## Final verification

- [ ] **Step 1: Full build, vet, and test**

Run: `go build ./... && go vet ./... && go test ./...`
Expected: all succeed.

- [ ] **Step 2: Manual smoke test against compose**

```bash
export BACKUP_API_KEY=dev-key
docker compose up --build -d
curl -s localhost:8080/health
curl -s -H "X-Api-Key: dev-key" localhost:8080/sync
curl -s -X POST -H "X-Api-Key: dev-key" -H 'Content-Type: application/json' \
  -d '[{"name":"Push Up","movement_height":"UPPER","movement_group":"PUSH","weight_note":"","is_enabled":true}]' \
  localhost:8080/moves
curl -s -H "X-Api-Key: dev-key" localhost:8080/sync   # should now list Push Up
docker compose down
```
Expected: `/health` returns `{"status":"ok"}`; the second `/sync` includes the pushed move.

- [ ] **Step 3: Point the app at the server (optional integration check)**

In the Android app's Settings → REST API: set base URL to the server, set the API key to `BACKUP_API_KEY`, leave the workout path at `/workouts`. Complete a workout and confirm it appears via `GET /sync`; on a fresh install, pull and confirm the data restores.

---

## Self-review: spec coverage

| Spec section | Covered by |
|---|---|
| §3 single-user, env API key | Task 2 (config), Task 9 (auth) |
| §3 hybrid storage | Tasks 4–8 |
| §4.1 `X-Api-Key` auth | Task 9, Task 13 |
| §4.2 endpoints (`/workouts`, `/moves`, `/sync`) | Tasks 10–13 |
| §4.3 JSON shapes (incl. no `type` in `/sync`, omitted null phase fields) | Task 3, Task 16 |
| §4.3 permissiveness (no `DisallowUnknownFields`, skip blank names) | Tasks 5, 7, 10 |
| §6 config (env vars, defaults, body cap) | Task 2, Tasks 10–12 (413 path) |
| §7 schema / DDL | Task 4 |
| §8.1 idempotent upserts | Tasks 5–8 (idempotency tests) |
| §8.2 endpoint logic (`type` routing, 400 on missing `started_at`, transactional `/sync`) | Tasks 8, 10, 12 |
| §8.2 empty arrays not null | Task 3 (`NewEmptyDataset`), Task 5 (`LoadDataset`) |
| §9 error handling (401/400/405/413/500) | Tasks 9, 10–13 |
| §10 security (constant-time compare, body limit, HTTPS note) | Task 9, Task 15 |
| §11 deployment (Docker, compose, migrations on boot, health, graceful shutdown) | Tasks 14, 15 |
| §12 testing (store integration, contract round-trip, handler units, auth) | Tasks 4–16 |

No spec requirement is left without a task.
