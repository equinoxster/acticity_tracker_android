# Multi-User Backend Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the Go sync server into a multi-user platform: bcrypt+bearer auth, per-user data scoping (contract v3 under `/api`), admin user management, bootstrap admin, TLS serving, and SPA static hosting.

**Architecture:** New `internal/auth` package holds pure credential primitives. The store gains `users`/`auth_tokens` tables (migration 0004) and every dataset method takes an explicit `userID`; natural keys become composite with `user_id`. The router moves everything under `/api` behind a Bearer middleware that injects `(userID, role)` into the request context; admin handlers guard on role. `main.go` bootstraps the admin from env and serves TLS when cert env vars are set; non-`/api` paths serve the Quasar SPA from `STATIC_DIR`.

**Tech Stack:** Go 1.26, net/http, pgx, goose, `golang.org/x/crypto/bcrypt` (new dep), testify + testcontainers.

**Spec:** `docs/superpowers/specs/2026-07-12-multi-user-platform-design.md` (app repo). Working directory for ALL tasks: `/home/okko/AndroidStudioProjects/training-calculator-backup`, branch `feature/multi-user` from `development`, merge back at the end, no push, human-authored commits.

## Global Constraints

- Contract v3: same v2 document shapes; user implied by token; endpoints under `/api`; `X-Api-Key` and `POST /moves` retired.
- Auth: opaque 32-byte hex tokens, server stores `sha256(token)`; bcrypt (default cost) for passwords; 401 for missing/unknown/disabled, 403 for non-admin on `/api/admin/*`; deleting the last admin (or yourself) → 400.
- Bootstrap: if `users` is empty at startup, `ADMIN_USERNAME`+`ADMIN_PASSWORD` are required and seed the admin (migration pre-inserts user id 1 with an empty hash so legacy rows can FK to it; bootstrap fills it in).
- TLS: `TLS_CERT_FILE`+`TLS_KEY_FILE` both set → `ListenAndServeTLS`; both unset → HTTP; one set → config error. `STATIC_DIR` optional.
- Keys: `(user_id, name)` for moves/templates/regime_templates, `(user_id, started_at)` for workouts, `user_id` PK for active_regime, `(user_id, entity, key)` for tombstones.
- Tests: `go vet ./... && go test ./...` (Docker required).

---

### Task 1: Auth primitives (`internal/auth`, TDD, no DB)

**Files:** Create `internal/auth/auth.go`, `internal/auth/auth_test.go`.

**Produces:** `HashPassword(pw string) (string, error)`, `CheckPassword(hash, pw string) bool`, `NewToken() (token string, tokenHash string, err error)`, `HashToken(token string) string`.

- [ ] Test first: hash≠plaintext, Check ok/mismatch, NewToken returns 64-hex token whose HashToken matches returned hash, two NewToken calls differ. Run → compile fail.
- [ ] Implement:

```go
package auth

import (
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"

	"golang.org/x/crypto/bcrypt"
)

func HashPassword(pw string) (string, error) {
	b, err := bcrypt.GenerateFromPassword([]byte(pw), bcrypt.DefaultCost)
	return string(b), err
}

func CheckPassword(hash, pw string) bool {
	return bcrypt.CompareHashAndPassword([]byte(hash), []byte(pw)) == nil
}

// NewToken returns the client-facing token and the sha256 hex the server stores.
func NewToken() (string, string, error) {
	raw := make([]byte, 32)
	if _, err := rand.Read(raw); err != nil {
		return "", "", err
	}
	token := hex.EncodeToString(raw)
	return token, HashToken(token), nil
}

func HashToken(token string) string {
	sum := sha256.Sum256([]byte(token))
	return hex.EncodeToString(sum[:])
}
```

- [ ] `go get golang.org/x/crypto@latest`, `go test ./internal/auth/` → PASS. Commit `Add credential primitives`.

---

### Task 2: Migration 0004 + user/token store (TDD, testcontainers)

**Files:** Create `internal/store/migrations/0004_users.sql`, `internal/store/users.go`, `internal/store/users_test.go`.

**Migration:**

```sql
-- +goose Up
CREATE TABLE users (
    id            bigserial   PRIMARY KEY,
    username      citext      UNIQUE NOT NULL,
    password_hash text        NOT NULL,
    role          text        NOT NULL CHECK (role IN ('admin','user')),
    disabled      boolean     NOT NULL DEFAULT false,
    created_at    timestamptz NOT NULL DEFAULT now()
);
-- Placeholder admin so legacy rows can reference user 1; bootstrap fills it in.
INSERT INTO users (id, username, password_hash, role) VALUES (1, 'admin', '', 'admin');
SELECT setval('users_id_seq', 1, true);

CREATE TABLE auth_tokens (
    token_hash   text        PRIMARY KEY,
    user_id      bigint      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at   timestamptz NOT NULL DEFAULT now(),
    last_used_at timestamptz
);

ALTER TABLE moves ADD COLUMN user_id bigint NOT NULL DEFAULT 1 REFERENCES users(id) ON DELETE CASCADE;
ALTER TABLE moves ALTER COLUMN user_id DROP DEFAULT;
ALTER TABLE moves DROP CONSTRAINT moves_pkey;
ALTER TABLE moves ADD PRIMARY KEY (user_id, name);
-- Same four statements for workout_templates, hiit_templates, regime_templates (PK (user_id, name))
-- and for workouts, hiit_workouts (PK (user_id, started_at))
-- and for tombstones (PK (user_id, entity, key)).
ALTER TABLE active_regime ADD COLUMN user_id bigint NOT NULL DEFAULT 1 REFERENCES users(id) ON DELETE CASCADE;
ALTER TABLE active_regime ALTER COLUMN user_id DROP DEFAULT;
ALTER TABLE active_regime DROP CONSTRAINT active_regime_pkey;
ALTER TABLE active_regime ADD PRIMARY KEY (user_id);
-- (the old id CHECK column disappears with the PK swap: drop column id first)
-- +goose Down
-- inverse drops (data disposable; Down restores single-user shape)
```

(The executor writes the full per-table statements; `active_regime` drops its `id` column.)

**Produces (`users.go`, all on `*PG`):** `type User struct { ID int64; Username string; Role string; Disabled bool; CreatedAt time.Time }`; `CreateUser(ctx, username, passwordHash, role) (User, error)`; `GetUserByUsername(ctx, username) (*User, string /*hash*/, error)`; `ListUsers(ctx) ([]User, error)`; `UpdateUser(ctx, id, passwordHash *string, role *string, disabled *bool) error`; `DeleteUser(ctx, id) error`; `CountAdmins(ctx) (int, error)`; `CreateToken(ctx, tokenHash string, userID int64) error`; `ResolveToken(ctx, tokenHash) (*User, error)` (joins users, nil when unknown or disabled, best-effort `last_used_at` update); `DeleteToken(ctx, tokenHash) error`; `EnsureBootstrapAdmin(ctx, username, passwordHash string) error` (only rewrites user 1 while its hash is empty; renames it to `username`).

- [ ] Tests first (extend `resetDB` to truncate `auth_tokens` and delete non-placeholder users, resetting user 1's hash to ''): create/list/update/delete round-trip; unique username conflict; ResolveToken unknown/disabled→nil; token cascade on user delete; CountAdmins; EnsureBootstrapAdmin idempotence. Run → fail. Implement. PASS. Commit `Add users and auth tokens to the store`.

---

### Task 3: Per-user dataset scoping (TDD)

**Files:** Modify `internal/store/store.go`, `internal/store/postgres.go`, `internal/store/postgres_test.go`.

**Interface becomes:**

```go
type Store interface {
	UpsertMoves(ctx context.Context, userID int64, moves []model.Move) error
	UpsertWorkout(ctx context.Context, userID int64, w model.Workout) error
	UpsertHiitWorkout(ctx context.Context, userID int64, w model.HiitWorkout) error
	UpsertDataset(ctx context.Context, userID int64, ds model.Dataset) error
	LoadDataset(ctx context.Context, userID int64) (model.Dataset, error)
	Ping(ctx context.Context) error
}
```

Mechanical sweep of `postgres.go`: every INSERT adds `user_id`, every `ON CONFLICT` uses the composite key, every WHERE/SELECT filters `user_id = $n`, `tombstonedAfter`/`applyTombstone`/`upsertTombstones` take `userID`. `active_regime` operations key on `user_id` instead of `id = 1`.

- [ ] Tests: update every existing store test to pass a userID (use the placeholder admin `1`); add `TestUserIsolation` — seed user 2 (via Task 2's CreateUser), upsert distinct datasets for users 1 and 2, assert `LoadDataset(1)` and `LoadDataset(2)` see only their own moves/workouts/tombstones/active regimes; tombstone for user 1 never deletes user 2's row. Run → fail → implement sweep → PASS. Commit `Scope all dataset storage by user`.

---

### Task 4: HTTP layer — bearer middleware, auth + admin handlers, /api router, SPA statics

**Files:** Rewrite `internal/httpapi/auth.go` (BearerAuth + context helpers), create `internal/httpapi/authhandlers.go`, `internal/httpapi/adminhandlers.go`, `internal/httpapi/static.go`; modify `internal/httpapi/router.go`, `internal/httpapi/handlers.go` (userID from context), `handlers_test.go`, `contract_test.go`, `auth_test.go`.

**Middleware/contract:**

```go
type ctxKey int
const userKey ctxKey = 0
type AuthedUser struct { ID int64; Role string }

func BearerAuth(s store.Store, next http.Handler) http.Handler
// reads "Authorization: Bearer <token>", ResolveToken(HashToken(token)),
// 401 JSON on failure, else context.WithValue(userKey, AuthedUser{...})
func UserFrom(r *http.Request) AuthedUser
func RequireAdmin(next http.Handler) http.Handler // 403 unless Role == "admin"
```

**Router layout (NewRouter(s store.Store, staticDir string)):**

- Open: `POST /api/auth/login`, `GET /api/health`
- BearerAuth: `POST /api/auth/logout`, `GET /api/auth/me`, `GET /api/sync`, `POST /api/sync`, `POST /api/workouts`
- BearerAuth+RequireAdmin: `GET /api/admin/users`, `POST /api/admin/users`, `PATCH /api/admin/users/{id}`, `DELETE /api/admin/users/{id}`
- Everything else: SPA handler — serve `staticDir` file if it exists, else `staticDir/index.html`; 404 when staticDir is empty; `/api/...` unknown paths stay 404 JSON.

**Handlers (shapes):** login `{username,password}` → 200 `{token, username, role}` / 401; logout revokes presented token → `{"status":"ok"}`; me → `{username, role}`. Admin: list → `[{id,username,role,disabled,created_at}]`; create `{username,password,role}` (409 on duplicate, 400 on bad role/empty); patch `{password?,role?,disabled?}`; delete → 400 when target is the caller or the last enabled admin; else cascades. Sync/workout handlers call the store with `UserFrom(r).ID`.

- [ ] Tests: rewrite `fakeStore` for the new interface (+ fake user store or use small interfaces); auth_test covers 401 matrix + login/logout/me; admin handler tests cover CRUD, 403 as non-admin, last-admin and self-delete rejection; contract test becomes: migrate → bootstrap two users via store → login both via HTTP → run the v2 LWW/tombstone scenario as user A under `/api/sync` → assert user B pulls an empty dataset (isolation e2e); static test: temp dir with `index.html` + asset, assert direct file, SPA fallback, and `/api/nope` → 404 JSON. Commit `Move the API under /api with bearer auth and admin endpoints`.

---

### Task 5: Config, main, compose, docs, verification, merge

**Files:** Modify `internal/config/config.go` + `config_test.go`, `cmd/server/main.go`, `docker-compose.yml`, `README.md`, `RUNBOOK.md`.

- [ ] Config: drop `APIKey`; add `TLSCertFile`, `TLSKeyFile` (both-or-neither, else error), `StaticDir`, `AdminUsername`, `AdminPassword` (optional at Load; main enforces them only when bootstrap needs them). Update tests.
- [ ] main.go: after migrate + pool — if no real admin yet (user 1 hash empty and no other users), require env pair, `auth.HashPassword`, `EnsureBootstrapAdmin`; build router with staticDir; serve TLS when cert pair configured.
- [ ] compose: port `8443:8443`, env `PORT=8443`, `TLS_CERT_FILE=/certs/cert.pem`, `TLS_KEY_FILE=/certs/key.pem`, `STATIC_DIR=/webapp`, `ADMIN_USERNAME=${ADMIN_USERNAME:?}`, `ADMIN_PASSWORD=${ADMIN_PASSWORD:?}`; volumes `./certs:/certs:ro`, `./webapp-dist:/webapp:ro`; drop `BACKUP_API_KEY`.
- [ ] Local verification without sudo/mkcert: generate a throwaway self-signed pair with `openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:prime256v1 -keyout certs/key.pem -out certs/cert.pem -days 30 -nodes -subj "/CN=localhost" -addext "subjectAltName=IP:192.168.3.5,DNS:localhost"`, `mkdir -p webapp-dist && echo '<h1>placeholder</h1>' > webapp-dist/index.html`, compose up, then: `curl -k https://localhost:8443/api/health` → ok; login as admin → token; `GET /api/sync` with Bearer → empty dataset; admin create user; second login; isolation check; `curl -k https://localhost:8443/` → placeholder page. compose down.
- [ ] RUNBOOK: replace API-key sections with the account model (bootstrap env, login from app/web), add the full mkcert-on-CachyOS procedure (pacman install, `mkcert -install`, cert generation for `192.168.3.5 localhost`, phone CA install from `$(mkcert -CAROOT)/rootCA.pem`), update ports/URLs to `https://<host>:8443`, note the auth cutover (old app builds 401 until updated). README: contract v3 section (endpoints table above, Bearer auth, retired X-Api-Key and /moves).
- [ ] `go vet ./... && go test ./...` green → merge `feature/multi-user` → `development`, rerun tests.
