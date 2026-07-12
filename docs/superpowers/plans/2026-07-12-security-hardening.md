# Security Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Brute-force protection (per-IP blacklist + per-account backoff), login audit + admin view, 90-day sliding token expiry, TRUST_PROXY, SECURITY.md; app maps 429.

**Architecture:** In-memory `LoginGuard` consulted by the login handler before bcrypt; audit rows in Postgres; expiry enforced in `ResolveToken`'s existing lookup + renewed in its existing `last_used_at` UPDATE (no extra write). Spec: `docs/superpowers/specs/2026-07-12-security-hardening-design.md`.

**Tech Stack:** Go stdlib only (no new deps). Branches: backend `feature/login-hardening`, app `feature/login-429`, webapp `feature/admin-login-audit`.

## Global Constraints

- Git rules as always (no attribution, no push, keep branches, explicit staging).
- Thresholds: IP → ≥5 failures in 60 s ⇒ 429 for 15 min. Account → from 5th consecutive failure lock 1 s, ×2 each further failure, cap 15 min. Token TTL 90 days, renewed on every authenticated request (piggybacks the existing `last_used_at` write). Note: `auth_tokens` is the real table name.
- Verify: `go vet ./... && go test ./...`; app `assembleDebug :app:testDebugUnitTest`; webapp `vitest run && npm run build` + redeploy.

---

### Task 1: LoginGuard (TDD)

**Files:** Create `internal/httpapi/loginguard.go`, `internal/httpapi/loginguard_test.go`.

**Interfaces:** `NewLoginGuard(now func() time.Time) *LoginGuard`; methods `CheckIP(ip string) (bool, time.Duration)`, `CheckAccount(username string) (bool, time.Duration)`, `RecordFailure(ip, username string)`, `RecordSuccess(username string)`, `Snapshot() (blockedIPs []BlockedIP, lockedAccounts []LockedAccount)` where `BlockedIP{IP string; Until time.Time}`, `LockedAccount{Username string; Until time.Time}`. Username normalized `strings.ToLower(strings.TrimSpace(...))`. Pruning inline on access.

- [ ] Failing tests (fake clock var): 4 failures → not blocked; 5th within 60 s → blocked 15 min, unblocks after; failures 61 s apart never block; account: 5th consecutive fail locks 1 s, 6th → 2 s, 7th → 4 s, cap 900 s; success resets; Snapshot lists active entries only. Implement minimal; green. Commit `Add login guard with IP blacklist and account backoff`.

### Task 2: Audit + expiry (store layer)

**Files:** Create `internal/store/migrations/0010_login_attempts.sql` (per spec SQL), `0011_token_expiry.sql` (`ALTER TABLE auth_tokens ADD COLUMN expires_at timestamptz NOT NULL DEFAULT now() + interval '90 days';`). Modify `internal/store/users.go`.

- [ ] `LoginAttempt{ID int64; At time.Time; IP, Username string; Success bool}`; `RecordLoginAttempt(ctx, ip, username string, success bool) error`; `ListLoginAttempts(ctx, limit int) ([]LoginAttempt, error)` newest-first.
- [ ] `ResolveToken`: lookup adds `AND t.expires_at > now()`; the existing `last_used_at` UPDATE becomes `SET last_used_at = now(), expires_at = now() + interval '90 days'`.
- [ ] Store test (postgres_test/users_test pattern): expired token resolves to nil; fresh resolves and bumps expiry. Commit `Audit login attempts; expire tokens after 90 idle days`.

### Task 3: Handler wiring + admin endpoint

**Files:** Modify `internal/httpapi/auth.go` (UserStore interface += RecordLoginAttempt/ListLoginAttempts), `handlers.go` (Handlers += `guard *LoginGuard`, `trustProxy bool`; NewHandlers/NewRouter widened), `router.go` (admin route `GET /api/admin/login-attempts`), `authhandlers.go` (Login flow), `internal/config/config.go` (+`TrustProxy` from `TRUST_PROXY` in {"1","true"}), `cmd/server/main.go`, both `contract_test.go` NewRouter call sites, `handlers_test.go` fakes.
- Create `internal/httpapi/clientip.go`: `clientIP(r *http.Request, trustProxy bool) string` (XFF first hop trimmed when trusted, else `net.SplitHostPort(r.RemoteAddr)` host, raw RemoteAddr fallback).

- [ ] Login order: `ip := clientIP(...)`; IP blocked → record attempt(fail) + 429 `Retry-After`; account locked → same; then existing auth; wrong creds → `RecordFailure` + record attempt + 401; success → `RecordSuccess` + record attempt(true) + token. Admin endpoint returns `{attempts, blocked_ips, locked_accounts}` (limit 100).
- [ ] Handler test: 5 bad logins ⇒ 6th 429 even with right password; other IP (inject XFF w/ trustProxy true in test router) + right creds succeeds when account not locked; wrong-creds×5 on one account from rotating IPs locks the account.
- [ ] `go vet ./... && go test ./...` green. Commit `Rate-limit logins; expose audit to admins`.

### Task 4: Docs + merge + deploy

- [ ] `docs/SECURITY.md` per spec (posture + ranked recommendations); README env table += `TRUST_PROXY`; note thresholds. Commit `Add security review and TRUST_PROXY docs`.
- [ ] Merge → development, re-run tests, `docker compose up -d --build server`.

### Task 5: App 429 message

- [ ] Branch `feature/login-429`; in `RestApiSyncService` login response handling add `429 -> RestLoginResult.Failure("Too many attempts — try again later.")` (match existing result mapping style). Build+tests; commit `Show friendly message on rate-limited login`; merge → development.

### Task 6: Webapp admin audit card

- [ ] Branch `feature/admin-login-audit`; AdminPage.vue: "Login attempts" `q-card` — fetch `GET /api/admin/login-attempts` on mount; `q-markup-table` (time, IP, username, ✓/✗) + chips for blocked IPs / locked accounts; refresh button. `vitest run` (unchanged tests) + `npm run build`; redeploy `dist/*` → backend `webapp-dist/`; commit; merge → development.
