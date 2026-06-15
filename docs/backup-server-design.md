# Backup Server — Design Document

| | |
|---|---|
| **Status** | Approved design — ready for implementation planning |
| **Last updated** | 2026-06-14 |
| **Component** | New backend service (separate repo/module), Go + PostgreSQL |
| **Consumes / serves** | The existing Android app via its `RestApiSyncService` |

## 1. Purpose & context

The Training Calculator Android app already has a REST sync client (`fi.okko.training_calculator.sync.RestApiSyncService`). It can upload each completed workout, push the full local dataset, push the move catalog, and pull-and-merge a remote dataset. Until now there has been **no server** implementing the other side of that contract.

This document designs that server: a small Go service backed by PostgreSQL whose sole job is to **safely store the app's data and serve it back** so a user can restore onto a new device.

The single hard constraint that shapes everything below:

> **The server must implement the exact wire contract the existing app already speaks** — same paths, the `X-Api-Key` header, and the same JSON field names — so that **no change to the Android app is required.**

## 2. Goals & non-goals

### Goals
- Durably store the app's full dataset (moves, workouts, HIIT workouts, workout templates, HIIT templates).
- Accept incremental single-workout uploads (the app's auto-upload on completion).
- Accept a full-dataset push and a moves-only push.
- Serve the complete dataset for `GET /sync` so the app can restore/merge.
- Be **idempotent**: re-uploading the same item never creates duplicates.
- Deploy as a single static binary + Postgres, self-hostable by one person.

### Non-goals (explicitly out of scope)
- Multi-tenancy / user accounts. **This is a single-user server** — one dataset, one API key.
- Versioned or point-in-time snapshots (the app's restore only fetches current state, so historical versions would be unconsumable).
- Delete endpoints (the app never deletes server-side).
- A web UI, analytics dashboards, or metrics endpoints.
- Changing the app or its API contract.

## 3. Decisions (resolved during design)

| Decision | Choice | Rationale |
|---|---|---|
| Tenancy | **Single-user, one key** | The app sends only an API key, no user id. Server holds exactly one dataset; the key is a secret read from the environment. No `account_id` columns. |
| Storage model | **Hybrid** | One row per top-level entity keyed by a natural key; nested children stored as JSONB. Idempotent per-entity upserts with minimal mapping code. Children are never queried server-side. |
| Web framework | **stdlib `net/http`** (Go 1.22+ routing) | The surface is five routes; a framework would add dependencies for no benefit. |
| DB driver | **`jackc/pgx` v5** (`pgxpool`) | Idiomatic, performant, first-class JSONB support. |
| Migrations | **`pressly/goose`** (embedded SQL) | Simple, runs on startup, no external tool needed at deploy time. |

## 4. Compatibility contract (authoritative)

These are the requests the app emits today, lifted from `RestApiSyncService`. The server **must** accept them verbatim.

### 4.1 Authentication
- Every request except `GET /health` carries header `X-Api-Key: <key>`.
- The app sends the key in plaintext → **production deployments must use HTTPS** (see §10).

### 4.2 Endpoints

| Method | Path | Request body | Client expects |
|---|---|---|---|
| `POST` | `/workouts` * | one workout object (`type: "standard"` or `"hiit"`) | `2xx` (body ignored) |
| `POST` | `/moves` | JSON **array** of move objects | `2xx` (body ignored) |
| `GET` | `/sync` | — | `2xx` + dataset JSON object (parsed) |
| `POST` | `/sync` | full dataset JSON object | `2xx` (body ignored) |

\* The workout-upload path is configurable in the app (`workoutPostPath`, default `/workouts`). The server mounts the single-workout-upload handler at `/workouts`; if a deployment changes the app's suffix, the route must match.

The app inspects only the **HTTP status code** for the three POSTs; it parses the JSON body only for `GET /sync`. A `2xx` is success; anything else is surfaced as `HTTP <code>: <body>`. Timeouts are 30 s.

### 4.3 JSON shapes

**Move** (in the `/moves` array and inside `/sync`):
```json
{ "name": "Push Up", "movement_height": "UPPER", "movement_group": "PUSH",
  "weight_note": "Bodyweight", "is_enabled": true, "laterality": "BILATERAL" }
```
`laterality` is `"BILATERAL"` (default) or `"UNILATERAL"`; omitted → `BILATERAL`.

**`POST /workouts` — standard:**
```json
{ "type": "standard", "started_at": 1717000000000, "ended_at": 1717000300000,
  "duration_seconds": 300,
  "entries": [ { "move_name": "Push Up", "move_idx": 1, "set_no": 1,
                 "reps": 12, "weight": 0.0, "performed_at": 1717000050000,
                 "side": "BOTH" } ] }
```
Entry `side` is `"BOTH"` (default), `"LEFT"`, or `"RIGHT"`; a unilateral move's left and
right entries share `set_no` to form one set. Omitted → `BOTH`.

**`POST /workouts` — hiit:**
```json
{ "type": "hiit", "started_at": 1717001000000, "ended_at": 1717001300000,
  "duration_seconds": 300, "warmup_seconds": 30, "cooldown_seconds": 60,
  "round_count": 1, "total_activity_seconds": 30, "total_rest_seconds": 15,
  "template_name": "Morning HIIT",
  "phases": [ { "phase_index": 1, "phase_type": "WORK", "round_index": 1,
                "move_name": "Push Up", "duration_seconds": 30 } ] }
```
`round_index` and `move_name` are omitted when null (e.g. warmup/cooldown phases).

**`GET /sync` / `POST /sync` — full dataset.** Note the per-workout objects here carry **no `type`** field (the array they live in determines the kind):
```json
{
  "moves": [ /* Move objects */ ],
  "workout_templates": [
    { "name": "A Day", "created_at": 1717000000000,
      "entries": [ { "move_name": "Push Up", "move_idx": 1, "set_no": 1,
                     "reps": 12, "weight": 0.0 } ] }
  ],
  "hiit_templates": [
    { "name": "Morning HIIT", "warmup_seconds": 30, "cooldown_seconds": 60,
      "created_at": 1717000000000,
      "rounds": [ { "round_index": 1, "move_name": "Push Up",
                    "activity_seconds": 30, "rest_seconds": 15 } ] }
  ],
  "workouts": [
    { "started_at": 1717000000000, "ended_at": 1717000300000,
      "duration_seconds": 300, "entries": [ /* standard entry objects */ ] }
  ],
  "hiit_workouts": [
    { "started_at": 1717001000000, "ended_at": 1717001300000,
      "duration_seconds": 300, "warmup_seconds": 30, "cooldown_seconds": 60,
      "round_count": 1, "total_activity_seconds": 30, "total_rest_seconds": 15,
      "template_name": "Morning HIIT", "phases": [ /* phase objects */ ] }
  ]
}
```

**Permissiveness.** The app's importer is tolerant (defaults for missing fields, accepts unknown enum strings). The server mirrors this: it stores `movement_height` / `movement_group` / `phase_type` as received without enforcing the app's enum set, so a future app enum value never breaks a backup. Required fields are validated (see §8).

## 5. Architecture

```
                 X-Api-Key
 Android app  ───────────────▶  ┌─────────────────────────────┐
 (RestApiSyncService)           │  Go service (net/http)       │
                                │                              │
                                │  httpapi  ── auth middleware │
                                │     │       request DTOs     │
                                │     ▼                        │
                                │  store (interface)           │
                                │     │  pgxpool               │
                                └─────┼────────────────────────┘
                                      ▼
                                ┌───────────────┐
                                │  PostgreSQL   │  5 tables, JSONB children
                                └───────────────┘
```

### 5.1 Package layout
```
backup-server/
  cmd/server/main.go            # config load, pool, migrations, router, graceful shutdown
  internal/config/config.go     # env parsing + validation
  internal/httpapi/
      router.go                 # ServeMux wiring, middleware chain
      auth.go                   # X-Api-Key middleware (constant-time compare)
      handlers.go               # the 5 handlers
      dto.go                    # request/response structs with exact json tags
      errors.go                 # JSON error helper
  internal/store/
      store.go                  # Store interface (consumed by handlers)
      postgres.go               # pgx implementation: upserts + dataset read
      postgres_test.go          # integration tests (testcontainers-go)
  migrations/0001_init.sql
  migrations/0002_laterality.sql
  Dockerfile
  docker-compose.yml
  Makefile
  go.mod
  README.md
```

### 5.2 Boundaries
- **`httpapi`** owns HTTP concerns only: routing, auth, decoding/encoding, status codes. It depends on the `store.Store` *interface*, never on pgx directly — so handlers are unit-testable with a fake store.
- **`store`** owns all SQL. It exposes intent-revealing methods (`UpsertMove`, `UpsertWorkout`, `UpsertHiitWorkout`, `UpsertWorkoutTemplate`, `UpsertHiitTemplate`, `ReplaceAll`, `LoadDataset`) and hides JSONB marshalling.
- **`config`** is pure and validated once at startup; a missing `BACKUP_API_KEY` or `DATABASE_URL` is a fatal boot error.

## 6. Configuration

All configuration is via environment variables; the process fails fast if a required one is missing.

| Var | Required | Default | Notes |
|---|---|---|---|
| `BACKUP_API_KEY` | yes | — | The single shared secret. Must be non-empty. |
| `DATABASE_URL` | yes | — | e.g. `postgres://user:pass@host:5432/training?sslmode=disable` |
| `PORT` | no | `8080` | HTTP listen port |
| `MAX_BODY_BYTES` | no | `16777216` (16 MiB) | Per-request body cap (`http.MaxBytesReader`) |
| `LOG_LEVEL` | no | `info` | `slog` level |

## 7. Data model

Hybrid schema: natural-key rows with JSONB children. `started_at` / `ended_at` / `created_at` are epoch **milliseconds** (`bigint`, matching the app). `weight` lives inside JSONB as a JSON number (maps to the app's `double`). `citext` gives case-insensitive name keys, mirroring the app's `COLLATE NOCASE`.

```sql
-- migrations/0001_init.sql
CREATE EXTENSION IF NOT EXISTS citext;

CREATE TABLE moves (
    name             citext PRIMARY KEY,
    movement_height  text        NOT NULL DEFAULT 'LOWER',
    movement_group   text        NOT NULL DEFAULT 'LEGS',
    weight_note      text        NOT NULL DEFAULT '',
    is_enabled       boolean     NOT NULL DEFAULT true,
    laterality       text        NOT NULL DEFAULT 'BILATERAL',  -- added in migrations/0002_laterality.sql
    updated_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE workout_templates (
    name        citext      PRIMARY KEY,
    created_at  bigint      NOT NULL,
    entries     jsonb       NOT NULL DEFAULT '[]'::jsonb,  -- [{move_name,move_idx,set_no,reps,weight}]
    updated_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE hiit_templates (
    name             citext      PRIMARY KEY,
    warmup_seconds   integer     NOT NULL DEFAULT 0,
    cooldown_seconds integer     NOT NULL DEFAULT 0,
    created_at       bigint      NOT NULL,
    rounds           jsonb       NOT NULL DEFAULT '[]'::jsonb, -- [{round_index,move_name,activity_seconds,rest_seconds}]
    updated_at       timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE workouts (
    started_at       bigint      PRIMARY KEY,
    ended_at         bigint,
    duration_seconds bigint      NOT NULL DEFAULT 0,
    entries          jsonb       NOT NULL DEFAULT '[]'::jsonb, -- [{move_name,move_idx,set_no,reps,weight,performed_at,side}]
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
    phases                 jsonb       NOT NULL DEFAULT '[]'::jsonb, -- [{phase_index,phase_type,round_index?,move_name?,duration_seconds}]
    updated_at             timestamptz NOT NULL DEFAULT now()
);
```

Natural keys chosen to match how the app de-duplicates on import: moves & templates by **name**, workouts & HIIT workouts by **`started_at`**.

## 8. Behavior & semantics

### 8.1 Upsert / idempotency
Every write is `INSERT … ON CONFLICT (<natural key>) DO UPDATE SET …` — **last-writer-wins**. Re-posting the same workout (e.g. an auto-upload retry) updates the existing row rather than duplicating it. Example:

```sql
INSERT INTO workouts (started_at, ended_at, duration_seconds, entries, updated_at)
VALUES ($1, $2, $3, $4, now())
ON CONFLICT (started_at)
DO UPDATE SET ended_at = EXCLUDED.ended_at,
              duration_seconds = EXCLUDED.duration_seconds,
              entries = EXCLUDED.entries,
              updated_at = now();
```

### 8.2 Endpoint logic
- **`POST /workouts`** — decode, read `type`; route to the standard or HIIT upsert. Reject `400` if `started_at` is missing/zero or `type` is neither value.
- **`POST /moves`** — decode the array; upsert each move by name within one transaction. Empty/blank names are skipped (matches the app's importer).
- **`POST /sync`** — decode the full dataset; upsert all five collections in a **single transaction** (all-or-nothing). Moves first is unnecessary server-side (no FKs to moves; entries store `move_name` as data), but order is fixed for determinism.
- **`GET /sync`** — load all five tables and assemble the dataset object. Per-workout objects are emitted **without** `type`; null `round_index`/`move_name` in phases are omitted. An empty backup returns empty arrays, not `null`.

### 8.3 Relationship to moves
The app resolves `move_name` → local move id on import; the server therefore does **not** enforce a foreign key from workout/template children to `moves`. Move names are stored as plain data inside JSONB. The `moves` table exists so the catalog round-trips through `GET /sync`.

## 9. Error handling

| Condition | Status | Body |
|---|---|---|
| Missing/invalid `X-Api-Key` | `401` | `{"error":"unauthorized"}` |
| Malformed JSON / wrong shape / missing `started_at` / bad `type` | `400` | `{"error":"<reason>"}` |
| Unknown route / wrong method | `404` / `405` | `{"error":"..."}` (ServeMux) |
| Body exceeds `MAX_BODY_BYTES` | `413` | `{"error":"request too large"}` |
| DB / internal failure | `500` | `{"error":"internal error"}` (detail logged, not leaked) |
| Success (POST) | `200` | `{"status":"ok"}` (app ignores it) |
| Success (`GET /sync`) | `200` | dataset JSON |

The full-dataset push is wrapped in a transaction, so a mid-import failure rolls back entirely and returns `500` with nothing partially applied.

## 10. Security

- **API key**: compared with `crypto/subtle.ConstantTimeCompare` to avoid timing leaks. It is a single static secret from `BACKUP_API_KEY`; not stored in the DB.
- **HTTPS is mandatory in production** — the key is a bearer credential sent in a header. TLS is terminated by a reverse proxy (Caddy/nginx/Traefik) in front of the service; the Go process itself serves plain HTTP on the internal network. This is documented in the deployment README.
- **Body size cap** via `http.MaxBytesReader` (`MAX_BODY_BYTES`) to bound memory on a full push.
- No CORS handling (the consumer is a mobile app, not a browser). Add later only if a web UI appears.

## 11. Deployment & operations

- **Artifact**: a single statically-linked binary (`CGO_ENABLED=0`), shipped in a multi-stage `Dockerfile` (build on `golang`, run on `gcr.io/distroless/static` or `alpine`).
- **Compose**: `docker-compose.yml` brings up `postgres` + `server`, wiring `DATABASE_URL` and `BACKUP_API_KEY` (the latter from the host env / `.env`, never committed).
- **Migrations**: `goose` runs embedded migrations on startup before the listener binds; a failed migration aborts boot.
- **Health**: `GET /health` (no auth) returns `200` and pings the pool, for container/orchestrator liveness and readiness probes.
- **Shutdown**: `SIGTERM`/`SIGINT` trigger `http.Server.Shutdown` with a timeout, then the pool closes.
- **Logging**: structured `slog` (JSON), one line per request (method, path, status, latency), no request bodies (they contain personal training data).

## 12. Testing strategy

- **Store integration tests** (`postgres_test.go`) against a real Postgres via `testcontainers-go`: each upsert, idempotency (insert twice → one row, second wins), and `LoadDataset` reconstruction.
- **Contract round-trip test**: feed the literal JSON documents from §4.3 (copied from what `RestApiSyncService` emits) through `POST /sync`, then `GET /sync`, and assert the returned dataset is equivalent (modulo the absent `type` field and omitted null phase fields).
- **Handler unit tests** with a fake `Store`: status codes, `400` on bad input, `type` routing for `/workouts`, array handling for `/moves`.
- **Auth middleware tests**: missing key, wrong key, correct key.
- **CI**: `go test ./...`, `go vet`, `golangci-lint`.

## 13. Project file tree (deliverable)

See §5.1. The implementation plan will create these files in dependency order: `config` → `store` (interface + pg + migrations) → `httpapi` (dto → auth → handlers → router) → `cmd/server` → Docker/compose → tests throughout.

## 14. Open assumptions

- The server lives in its **own repository/module**, not inside the Android Gradle project. (The existing repo's `README.md` documents the contract this server fulfils; a link can be added there.)
- The default app path `/workouts` is used; deployments that changed the app's `workoutPostPath` must align the route.
- "Backup" means current-state safekeeping for device restore, not versioned history (see non-goals).

## 15. Future work (not in this design)

- Optional append-only audit/snapshot table for point-in-time restore (requires app support to be useful).
- Multi-tenancy by API key if the server ever serves more than one person.
- Prometheus metrics and rate limiting.
