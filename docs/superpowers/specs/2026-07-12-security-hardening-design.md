# Security Hardening — Design

Date: 2026-07-12
Repos: backend `../training-calculator-backup` (main), app (tiny: 429 message), webapp (admin section, in JS — converted by the TS migration right after).
Order: sub-project 1 of 5 (before TS migration, girths, timeline, move-uuid).

## Goal

Protect the REST service against brute-force login attacks (per-IP blacklist + per-account backoff), make failed logins auditable, expire tokens, handle reverse-proxy IPs, and deliver a written security review.

## Decisions (user-approved)

Per-IP blacklist; per-username exponential lockout; `login_attempts` audit table + admin visibility; 90-day sliding token expiry; `TRUST_PROXY` config; `docs/SECURITY.md` review document.

## Backend

### Login guard (`internal/httpapi/loginguard.go`, new)

In-memory, mutex-guarded, injectable `now func() time.Time` for tests:

- **Per IP**: sliding 60 s window of failure timestamps; ≥ 5 failures → blocked 15 min. `CheckIP(ip) (blocked bool, retryAfter time.Duration)`.
- **Per account** (normalized username): consecutive-failure counter; from the 5th consecutive failure, lockout 1 s doubling each further failure, capped 15 min. Success resets. `CheckAccount(user)`, `RecordFailure(ip, user)`, `RecordSuccess(user)`.
- Periodic pruning inline on access (no goroutine). `Snapshot()` returns active IP blocks + account lockouts for the admin endpoint.
- Blocked → HTTP 429 `{"error":"too many attempts"}` with `Retry-After` seconds header, evaluated BEFORE bcrypt work.

### Client IP

`clientIP(r, trustProxy bool)`: `TRUST_PROXY=1` → first entry of `X-Forwarded-For` (fallback RemoteAddr); else host part of `r.RemoteAddr`. Config: `Config.TrustProxy` from env, default false.

### Audit (`0010_login_attempts.sql`)

```sql
CREATE TABLE login_attempts (
    id bigserial PRIMARY KEY, at timestamptz NOT NULL DEFAULT now(),
    ip text NOT NULL, username text NOT NULL, success boolean NOT NULL
);
CREATE INDEX login_attempts_at_idx ON login_attempts (at DESC);
```

Store: `RecordLoginAttempt(ctx, ip, username, success)` (fire-and-forget from handler; errors logged not fatal), `ListLoginAttempts(ctx, limit)` newest-first. Login handler records every attempt (including blocked ones with success=false).

### Token expiry (`0011_token_expiry.sql`)

`ALTER TABLE tokens ADD COLUMN expires_at timestamptz NOT NULL DEFAULT now() + interval '90 days';`
Auth lookup adds `AND expires_at > now()`. Sliding renewal: when authenticating and remaining validity < 89 days, `UPDATE ... SET expires_at = now() + interval '90 days'` (max one write per token per day). Expired token → 401 (app already maps to "Login required.").

### Admin endpoint

`GET /api/admin/login-attempts` → `{ "attempts": [last 100], "blocked_ips": [...], "locked_accounts": [...] }` (admin-only, same guard as other admin routes). Webapp AdminPage gets a "Login attempts" card: table of recent attempts (time, IP, username, ok) + active blocks.

### Tests

- `loginguard_test.go`: 5th failure inside 60 s blocks the IP for 15 min (fake clock); window expiry unblocks; account lockout doubles 1→2→4 s and resets on success.
- Handler test: 5 wrong-password logins → 6th returns 429 even with correct password from same IP; different IP + correct password still succeeds (unless account locked).
- Token expiry test: expire a token via SQL → request 401; fresh login works; renewal bumps `expires_at`.

## App

`RestApiSyncService` login: map HTTP 429 → "Too many attempts — try again later." (both login and the 401 mapping stay as-is).

## Security review (`docs/SECURITY.md`, backend repo)

Documents current posture (bcrypt, sha256-hashed opaque tokens, TLS via env, EncryptedSharedPreferences on device, MaxBytesReader caps, owner-scoped SQL, admin-only routes, no public registration) and ranked further recommendations: HSTS + TLS-only deployment note, certificate pinning in the app, admin-action audit trail, encrypted off-site backups of `pgdata`+`photodata`, host-level fail2ban/CrowdSec, dependency update cadence, bcrypt cost review, secrets via env/docker secrets not compose file, rate limit on the whole API behind proxy.

## Out of scope

CAPTCHA, 2FA, public registration flows, webapp login throttling UI beyond the server's 429 message.
