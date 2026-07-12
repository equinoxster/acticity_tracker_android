# Multi-User Android App Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The app logs in against contract v3: bearer-token auth, `/api` endpoints over HTTPS (user-CA trust for mkcert), Settings becomes an Account section, and logout wipes the device for user switching.

**Architecture:** `SyncSettingsStore` keeps the server URL plus the bearer token and logged-in username (encrypted prefs). `RestApiSyncService` gains `login`/`logout`, sends `Authorization: Bearer`, and uses fixed `/api/...` paths (the configurable post-path setting dies). Settings' REST section becomes Account: URL + username/password when logged out; "Logged in as X" + Logout (confirmation dialog, blocked mid-workout, wipes local data via the existing reset machinery) when logged in. Cleartext goes off; a network security config trusts system + user CAs.

**Tech Stack:** unchanged (Kotlin, Compose, org.json, HttpURLConnection).

**Spec:** `docs/superpowers/specs/2026-07-12-multi-user-platform-design.md`. Branch `feature/multi-user-platform` (current), merge to `development` at the end.

## Global Constraints

- Endpoints: `POST /api/auth/login` `{username,password}` → `{token,username,role}`; `POST /api/auth/logout` (Bearer); `GET/POST /api/sync`; `POST /api/workouts`. 401 → "Login required." status, never a wipe.
- Logout: confirmation dialog stating local data will be removed; blocked while `workoutRepository.hasOpenSession()`; best-effort server logout; clears token+username; runs `settingsDataService.clearTrainingData()` (which already clears tombstones); bumps `dataReloadVersion`.
- Manifest: drop `usesCleartextTraffic`; add `android:networkSecurityConfig="@xml/network_security_config"` trusting `system` + `user` stores (all builds — self-managed CA, personal app).
- URL hint: `https://192.168.3.5:8443`. `restWorkoutPostPath` setting and UI field are removed.
- Verify: `./gradlew assembleDebug :app:testDebugUnitTest lint`.

---

### Task 1: Store + service auth plumbing

- `SyncSettingsStore`: add `getAuthToken()/setAuthToken(String)`, `getLoggedInUsername()/setLoggedInUsername(String)`, extend `clearRestApiCredentials()` to clear both; delete the `restWorkoutPostPath` accessors and `DEFAULT_REST_WORKOUT_POST_PATH` (compiler-driven cleanup at call sites).
- `RestApiSyncService`: `getRestConfig()` returns `(baseUrl, token)` (token may be empty → `NotConfigured` for sync ops); `doPost`/`doGet` send `Authorization: Bearer <token>` instead of `X-Api-Key`; paths become constants `LOGIN_PATH="/api/auth/login"`, `LOGOUT_PATH="/api/auth/logout"`, `SYNC_PATH="/api/sync"`, `WORKOUTS_PATH="/api/workouts"` (drop the postPath parameter from uploads). New:
  - `sealed class RestLoginResult { data class Success(val username: String, val role: String); object BadCredentials; object NotConfigured; data class Failure(val message: String) }`
  - `fun login(username: String, password: String): RestLoginResult` — POSTs credentials, on 200 stores token+username in the settings store.
  - `fun logout()` — best-effort `POST /api/auth/logout`, then clears token+username.
  - 401 on any authed call maps to `Failure("Login required.")` (and `syncAll` likewise).
- HTTP: `doPost`/`doGet` need a "no-auth" variant for login; 401 must be distinguishable (read response code before treating as generic failure).
- Build + unit tests green; commit `Speak contract v3 with bearer tokens`.

### Task 2: Settings Account UI + logout wipe

- `SettingsViewModel`: uiState gains `loggedInUsername: String?`, `usernameInput`, `passwordInput`, `showLogoutConfirm: Boolean`; init loads username from store. Actions: `onUsernameInput`, `onPasswordInput`, `login()` (busy task → `restApiSyncService.login`; success clears password input, sets username, triggers `syncNow()`-equivalent full sync), `requestLogout()` (refuses with status message when a session is open), `confirmLogout()` (IO: `restApiSyncService.logout()`, `settingsDataService.clearTrainingData()`, bump `dataReloadVersion`, clear `loggedInUsername`), `dismissLogout()`. Remove `onRestApiKeyChanged`/`onRestWorkoutPostPathChanged`.
- `SettingsScreen`: REST section → **Account**: URL field always; logged out → username+password fields + Log in button; logged in → "Logged in as <user>" + Sync now + status line + Log out button (opens `AlertDialog` warning "removes all local data from this device"). Remove API-key and path fields.
- `MainActivity`: update `SettingsScreen(...)` call site.
- Build/tests; commit `Replace API-key settings with account login`.

### Task 3: HTTPS trust + docs + merge

- Create `app/src/main/res/xml/network_security_config.xml`:
  ```xml
  <network-security-config>
      <base-config cleartextTrafficPermitted="false">
          <trust-anchors>
              <certificates src="system" />
              <certificates src="user" />
          </trust-anchors>
      </base-config>
  </network-security-config>
  ```
- Manifest: remove `android:usesCleartextTraffic="true"` (+ its comment), add `android:networkSecurityConfig="@xml/network_security_config"`.
- README: account model + HTTPS/CA note in the app section; contract v3 pointer.
- `./gradlew assembleDebug :app:testDebugUnitTest lint` green; merge `feature/multi-user-platform` → `development`; rerun tests.
