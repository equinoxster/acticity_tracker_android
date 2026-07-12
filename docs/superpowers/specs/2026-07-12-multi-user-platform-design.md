# Multi-User Platform — Design

**Date:** 2026-07-12
**Status:** Approved (pending spec review)
**Repos affected:**
- `../training-calculator-backup` (Go backend) — sub-project 1
- this repo (Android app) — sub-project 2
- `../training-calculator-web` (NEW: Quasar webapp) — sub-project 3

## Goal

Turn the single-user sync server into a multi-user platform: user accounts with
login in both the Android app and a new web app, all data scoped per user, an
admin role with a web-only admin panel, and HTTPS via a locally-trusted dev
certificate (mkcert) so the API key/password never travels in cleartext.

## Decisions (user-confirmed)

- **Webapp scope (first release):** manage + analyze — history browse/edit,
  moves + all template types CRUD, rich statistics, admin panel. No live
  workout logging in the browser.
- **Device user switching:** wipe-and-pull. One user's data on the device at a
  time; logout clears the local DB, the next login's sync pulls that user's data.
- **TLS + hosting:** the Go server serves TLS directly (mkcert cert via env
  paths) AND serves the built Quasar SPA as static files. One process, one
  port (8443), one origin, no CORS.
- **Auth:** opaque bearer tokens, DB-backed (revocable), bcrypt password
  hashes. Hard cutover — `X-Api-Key` is retired.
- **Existing data** is assigned to the bootstrap admin user.

## Contract v3

The sync document shape is **unchanged from v2** — the user is implied by the
authenticated token, never present in the payload. What changes:

- All endpoints move under `/api` (the SPA owns `/`):
  - `POST /api/auth/login` `{username, password}` → `{token, username, role}` (open endpoint)
  - `POST /api/auth/logout` — revokes the presented token
  - `GET /api/auth/me` → `{username, role}`
  - `GET/POST /api/sync`, `POST /api/workouts` — as v2, scoped to the
    token's user. (`POST /moves` is retired: no client has used it since
    sync v2 replaced the push-moves button.)
  - `GET /api/health` (open)
  - Admin only: `GET /api/admin/users`, `POST /api/admin/users`
    (`{username, password, role}`), `PATCH /api/admin/users/{id}`
    (`{password?, role?, disabled?}`), `DELETE /api/admin/users/{id}`
    (cascades all of that user's data)
- Auth header: `Authorization: Bearer <token>` on every `/api/*` endpoint
  except login and health. 401 on missing/unknown/disabled-user tokens;
  403 on non-admin calls to `/api/admin/*`.
- Deleting your own admin account is rejected (400) so the system always has
  at least one admin.

## Sub-project 1 — Backend

### Schema (migration `0004_users.sql`; server data is disposable)

- `users (id bigserial PK, username citext UNIQUE NOT NULL,
  password_hash text NOT NULL, role text NOT NULL CHECK (role IN ('admin','user')),
  disabled boolean NOT NULL DEFAULT false, created_at timestamptz DEFAULT now())`
- `auth_tokens (token_hash text PK, user_id bigint REFERENCES users ON DELETE CASCADE,
  created_at timestamptz DEFAULT now(), last_used_at timestamptz)`
- Every data table gains `user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE`
  and its key becomes composite:
  - `moves`, `workout_templates`, `hiit_templates`, `regime_templates`:
    PK `(user_id, name)`
  - `workouts`, `hiit_workouts`: PK `(user_id, started_at)`
  - `active_regime`: PK `user_id` (one document per user; the old `id=1 CHECK` goes away)
  - `tombstones`: PK `(user_id, entity, key)`
- Migration path: add `user_id` with DEFAULT 1 to existing tables, re-key,
  drop the default. The runbook documents `down -v` as the clean alternative.

### Auth

- Passwords: bcrypt (`golang.org/x/crypto/bcrypt`, default cost).
- Tokens: 32 random bytes, hex-encoded to the client; server stores
  `sha256(token)` only. No expiry (home scale); revocation via logout, user
  disable, or user deletion. `last_used_at` updated on use (best effort).
- Middleware resolves the token to `(userID, role)` and injects it into the
  request context; the store API takes `userID` explicitly on every call.
- **Bootstrap:** on startup, if `users` is empty, create an admin from
  `ADMIN_USERNAME` / `ADMIN_PASSWORD` env vars (both required in that case —
  fail fast if missing while the table is empty). `BACKUP_API_KEY` is removed
  from config, compose, and docs.

### TLS + static hosting

- `TLS_CERT_FILE` + `TLS_KEY_FILE` env → `ListenAndServeTLS` on `PORT`
  (compose default 8443). Both unset → plain HTTP (tests, CI). One set
  without the other → fail fast.
- `STATIC_DIR` env (optional) → serve the Quasar `dist/spa` with SPA
  history-mode fallback (unknown non-`/api` paths serve `index.html`).
- compose: mounts `./certs:/certs:ro` and `./webapp-dist:/webapp:ro`, maps
  `8443:8443`, env `TLS_CERT_FILE=/certs/cert.pem`, `TLS_KEY_FILE=/certs/key.pem`,
  `STATIC_DIR=/webapp`, `ADMIN_USERNAME`, `ADMIN_PASSWORD`.

### Dev certificate (CachyOS, documented in RUNBOOK.md)

```bash
sudo pacman -S mkcert
mkcert -install                     # creates + trusts a local CA
mkdir -p certs
mkcert -cert-file certs/cert.pem -key-file certs/key.pem 192.168.3.5 localhost
```

Phone trust: copy `$(mkcert -CAROOT)/rootCA.pem` to the phone and install it
(Settings → Security → More → Install from storage → CA certificate). Browsers
on other machines install the same file. The Android app trusts user CAs via
its network security config (sub-project 2).

### Tests

Extend the Go suite: login/logout/me round-trip; 401/403 matrix; per-user
data isolation (user A's sync never sees user B's rows); admin user CRUD
including last-admin protection and delete-cascades-data; bootstrap-admin
creation; static SPA fallback; the v2 contract tests re-run per-user.

## Sub-project 2 — Android app

- **Settings → Account section** replaces the REST credentials fields:
  server URL, username, password → **Log in** (calls `/api/auth/login`,
  stores the token in the existing `SyncSettingsStore` encrypted prefs),
  logged-in state shows "Logged in as <user>" + **Log out**.
- Sync sends `Authorization: Bearer <token>`; `X-Api-Key` handling is removed.
  A 401 during sync sets the status line to "Login required." and never
  wipes anything.
- **Logout = local wipe** (after an explicit confirmation dialog listing the
  consequence): revoke token server-side (best effort), clear token, run the
  existing `clearTrainingData` + tombstone clear. Logging in as a different
  user then pulls their data via the normal launch sync. Logging back in as
  the same user re-downloads from the server (server is source of truth).
  Logout is blocked while a workout session is active.
- **HTTPS:** remove `android:usesCleartextTraffic="true"`; add
  `res/xml/network_security_config.xml` trusting `system` + `user` certificate
  stores (release builds included — deliberate, this is a personal app using
  a self-managed CA). Cleartext stays disabled.
- URL setting default/hint becomes `https://<host>:8443`; the app appends
  `/api/...` paths (the configurable workout-post-path setting is retired —
  the path is now fixed by contract v3).

## Sub-project 3 — Quasar webapp (`../training-calculator-web`, new repo)

- Quasar v2 (Vue 3, Vite), Pinia, vue-router, axios; ECharts via
  `vue-echarts` for statistics. Own git repo, `development` branch convention.
- **Architecture: the webapp is a sync client.** After login it does
  `GET /api/sync` into a Pinia dataset store; every edit stamps `updated_at`
  (ms clock) or records a tombstone in the store, then pushes the full
  dataset via `POST /api/sync` automatically (debounced ~2 s after the last
  mutation), with a header Sync button that shows pending/synced state and
  forces an immediate push + re-pull. Merge semantics are identical to the
  app's — web and phone edits converge by LWW. No per-entity CRUD endpoints
  exist.
- **Pages:**
  - `Login` — username/password; token kept in localStorage; axios
    interceptor attaches it and redirects to login on 401.
  - `History` — workouts + HIIT workouts list (filter by month/type), detail
    view, entry editing and deletion (tombstones).
  - `Moves` — CRUD with enable/disable, laterality, tracking mode.
  - `Templates` — tabs for workout / HIIT / regime templates, full CRUD.
  - `Statistics` — the showcase screen: training volume over time, per-move
    progression (est. 1RM / max weight / total reps), workout-frequency
    calendar heatmap, movement-group composition, HIIT totals (rounds,
    activity/rest ratio). Time-range picker. Charts follow the dataviz
    design guidance at implementation time.
  - `Admin` — users table (create, reset password, promote/demote, disable,
    delete with confirm-typed-username); route-guarded by `role === 'admin'`
    from `/api/auth/me`.
- **Dev workflow:** `quasar dev` on :9000 proxying `/api` → `https://localhost:8443`
  (proxy config accepts the mkcert cert). Production: `quasar build`, copy
  `dist/spa` to the backend's `webapp-dist/` mount.

## Sequencing & compatibility

1. Backend (deployable + testable alone), 2. Android app, 3. Webapp.
The auth cutover is breaking: once the new server runs, pre-login app builds
get 401s (visible in their sync status) until updated. Update server and
phone app together; the webapp can follow.

## Known limitations (accepted)

- Single-device CA trust is a manual one-time step per phone/browser.
- Tokens don't expire; revocation is manual (logout / admin disable).
- LWW limitations from sync v2 carry over unchanged, now per user.
- No self-service registration or password reset — users are created and
  reset by an admin in the webapp (or via the bootstrap env for the first).
- Wipe-and-pull user switching discards any local-only changes made while
  offline since the last successful sync.

## Testing

- Backend: Go suite as above (testcontainers).
- App: existing JVM suites keep passing; login/token flows exercised
  manually (two users on one device: switch, verify isolation).
- Webapp: Vitest unit tests for the dataset store (LWW stamping, tombstone
  recording) and auth guard; manual E2E checklist against the real backend
  (login, edit-on-web → sync on phone, admin CRUD, stats rendering).
