# HIIT Foreground-Service Timer — Design

**Date:** 2026-07-12
**Status:** Approved (pending spec review)

## Problem

The HIIT timer is a coroutine loop inside `WorkoutViewModel` (`viewModelScope` + `delay(1000)`).
When the screen turns off, Android freezes/throttles the cached process: the timer stops
ticking, phase transitions and cues stop happening in real time, and only the
monotonic-clock catch-up (`HiitTimer.elapsedWholeSeconds`) keeps recorded durations honest
after the app is reopened. The primary use case is running with the phone in a pocket —
the session must keep running with the screen off.

The existing cues are also inadequate for pocket use: an 80 ms vibration plus a
`TONE_PROP_BEEP` on `STREAM_NOTIFICATION` at volume 80, fired from a Compose
`LaunchedEffect` (`WorkoutScreen.kt`). The beep is barely audible when music is playing,
and UI-driven cues can never fire with the screen off (recomposition pauses).

## Requirements

1. HIIT sessions keep running — timing, cues, completion — with the screen off and the
   phone in a pocket.
2. Swiping the app away from recents does NOT kill a running session; reopening the app
   reattaches to it.
3. Persistent notification shows: current phase (type + move name + round), a live
   countdown, and the next phase with its duration.
4. Cues are vibration + sound. Countdown is **3-2-1-0**: identical short tick cues at
   remaining = 3, 2, 1, and a *distinct* cue at 0 (the phase boundary). The final phase's
   0-cue is the (again distinct) session-finished cue.
5. Sound must be clearly audible over playing music (the current beep is not).
6. Strength workouts are out of scope — they keep current behavior.

## Architecture

The session engine moves out of `WorkoutViewModel` into a foreground service that is the
single source of truth for a running HIIT session. The UI is a passive mirror.

```
MainActivity ──startForegroundService──▶ HiitSessionService (FGS, partial wake lock)
     │                                        │ owns
     │                                        ▼
WorkoutViewModel ◀── mirrors ── HiitSessionHolder ◀── publishes ── HiitSessionEngine
     (uiState)                  (mutableStateOf)                   (pure Kotlin, 1 tick/s)
                                     │
                                     ├──▶ Notification (phase + countdown + next phase)
                                     └──▶ HiitCuePlayer (vibration + tones)
```

## Components

### `TrainingApp : Application` (new)

Composition root moves from `MainActivity` up to the Application: lazily builds
`TrainingDbHelper`, `MoveRepository`, `WorkoutRepository`, `RegimeRepository`,
`SyncSettingsStore`, and the sync services. `MainActivity` consumes them via
`(application as TrainingApp)`; the service gets repository + REST access without an
Activity. Registered in the manifest with `android:name`.

### `HiitSessionEngine` (new, pure Kotlin, no Android imports)

Owns the session: phase plan list, current phase index, phase/total remaining seconds.
Logic moves nearly verbatim from `WorkoutViewModel`: `tickHiitSession`,
`loadCurrentHiitPhaseOrFinish`, `nextHiitMovePreview`, `buildHiitPhasePlans`,
`elapsedHiitPhasePlans`, `buildHiitPhaseRecords`, and the `HiitPhasePlan` data class.

API sketch:

- `tick(): TickResult` — advance one second; returns cue events and the new state.
- Cue events: `CountdownTick` (remaining ∈ {3,2,1}, also on entering a phase ≤ 3 s long,
  preserving today's semantics), `PhaseChange` (remaining hit 0, next phase loaded),
  `Finished` (final phase hit 0).
- `state: HiitSessionState` — immutable snapshot: workoutId, templateId, template name,
  phase type, move name, round index, phase remaining, total remaining,
  next phase name + duration, started-at millis, finished flag.
- `elapsedPhaseRecords()` — for early finish (records only phases that actually ran).
- `fastForward(seconds)` — replay ticks without cues, for service restart recovery.

Fully JVM-unit-testable.

### `HiitSessionService` (new foreground service)

- Manifest: `exported=false`, `foregroundServiceType="specialUse"`, child
  `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
  android:value="interval_timer"/>`. `specialUse` because: `health` requires
  activity-recognition/body-sensor permissions this app doesn't need, `shortService` caps
  at ~3 minutes, and the app is sideloaded (no Play declaration hurdle).
- Intents: `ACTION_START` (extra: templateId) · `ACTION_FINISH_EARLY` · `ACTION_CANCEL`
  · `ACTION_STOP_SILENT` (data reset/import removed the open row — stop without DB writes).
- On `ACTION_START`: creates the DB row (`startHiitWorkout`), loads template + rounds,
  builds the engine, calls `startForeground`, acquires a `PARTIAL_WAKE_LOCK` with timeout
  = planned total duration + 5 min slack.
- Tick loop (main-dispatcher coroutine): `delay(1000)` anchored to
  `SystemClock.elapsedRealtime()` with `HiitTimer.elapsedWholeSeconds` catch-up — same
  pattern as today. Each whole elapsed second → `engine.tick()` → fire cues, write
  `HiitSessionHolder.state`, re-post notification on phase change.
- Natural finish: `completeHiitWorkout(...)` + `restApiSyncService.uploadHiitWorkout(id)`
  (both off the main thread), publish finished state, release wake lock,
  `stopForeground` + `stopSelf`.
- `ACTION_FINISH_EARLY`: same, but with `elapsedPhaseRecords()`.
- `ACTION_CANCEL`: `deleteHiitWorkout(id)`, stop.
- `onTaskRemoved`: no-op — the session keeps running (requirement 2).
- Restart after process death: `START_REDELIVER_INTENT`; on redelivery, if the DB row is
  still open, rebuild plans, `fastForward(now − startedAt)`, resume ticking (cues during
  the gap are lost; timing stays honest). If the row is gone or the plan has fully
  elapsed, complete/stop accordingly.

### Notification

- Channel `hiit_session`, `IMPORTANCE_LOW` (cues make the noise, not the notification).
- Title: `Work — Burpees · Round 2/4` (phase type, move name when present, round).
- Countdown: `setUsesChronometer(true)` + `setChronometerCountDown(true)` +
  `setWhen(now + phaseRemaining·1000)` — ticks natively, re-posted only on phase change.
- Text: `Next: Rest (20 s)`; final phase shows `Last phase`.
- Content intent opens `MainActivity`. No action buttons.
- `POST_NOTIFICATIONS` (API 33+): `MainActivity` hosts the permission launcher and
  requests it when a HIIT session is started without the grant. If denied, the session
  still runs; Android surfaces the FGS in its task manager UI.

### `HiitCuePlayer` (new)

Wraps `Vibrator` + `ToneGenerator` + `AudioManager`.

| Event | Vibration | Sound |
|---|---|---|
| Countdown tick (3, 2, 1) | short buzz (~120 ms) | short tick beep (~180 ms) |
| Phase change (the 0) | double buzz | distinct, longer double-beep (different tone than ticks) |
| Session finished (final 0) | long buzz (~600 ms) | distinct finish tone, longest |

Audibility over music (requirement 5), fixing all three current problems:

1. `ToneGenerator(STREAM_MUSIC, 100)` — media stream at max generator volume
   (was: notification stream at 80).
2. `requestAudioFocus(AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)` around each cue, abandoned
   right after — playing music ducks while the beep sounds.
3. Longer, more distinctive tones than `TONE_PROP_BEEP`'s 150 ms blip.

### `HiitSessionHolder` (new, tiny)

Process-wide object: `var state by mutableStateOf<HiitSessionState?>(null)`, written by
the service on the main thread. Matches the codebase's snapshot-state style (no
StateFlow). Terminal states (finished/cancelled) stay in the holder until the ViewModel
acknowledges them (explicit `acknowledgeTerminal()` call after bumping version counters)
or the next `ACTION_START` overwrites them; if the app is closed, the stale terminal
state is harmless and vanishes with the process.

### `WorkoutViewModel` / `WorkoutScreen` changes

- Delete from the ViewModel: HIIT branches of `startTimer` loop, `tickHiitSession`,
  `loadCurrentHiitPhaseOrFinish`, `finalizeHiitWorkoutFromTimer`, `hiitPhasePlans`,
  `hiitPhaseIndex`, plan-building helpers (moved to engine). The timer loop remains only
  for the strength-workout clock (`nowMillis`).
- Delete from the screen: the `LaunchedEffect` vibrator/ToneGenerator cue block.
- `startHiitWorkoutFromTemplate`: keep validation (no active workout, template has
  rounds), then fire `ACTION_START` via `startForegroundService`. The DB row is created
  by the service.
- New mirror: `LaunchedEffect(HiitSessionHolder.state)` in the screen calls one ViewModel
  callback that copies session state into `uiState` — existing HIIT session UI renders
  unchanged. On terminal Finished state: bump `completedHiitWorkoutVersion`, set
  `lastCompletedHiitWorkoutId`, show "HIIT workout completed.", refresh templates —
  same effects as today's `finishHiitWorkout`.
- Finish-early / cancel buttons send `ACTION_FINISH_EARLY` / `ACTION_CANCEL` intents.
- `validateActiveWorkout`: when the open HIIT row vanished (data reset/import), also send
  `ACTION_STOP_SILENT`.
- Session finished while app closed: no ViewModel involvement — per-screen
  refresh-on-entry picks the workout up from the DB on next launch.

### Manifest

- Permissions added: `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`,
  `POST_NOTIFICATIONS`.
- `<application android:name=".TrainingApp" ...>` and the `<service>` declaration.

## Error handling

- `ToneGenerator` construction throws → vibration-only fallback. No `Vibrator` →
  sound-only. Both null/exception-safe.
- Wake-lock failure is non-fatal — monotonic catch-up compensates.
- Service only ever starts from a foreground user action, so FGS
  background-start restrictions don't apply.
- Deep Doze is not a practical concern (device in motion while running never enters it);
  wake lock + FGS cover light throttling; catch-up remains the last-resort net.

## Testing

- **JVM unit tests** for `HiitSessionEngine`: phase progression; 3-2-1 tick cues; the
  distinct 0/`PhaseChange` cue at every boundary; `Finished` on the final boundary;
  short-phase (≤3 s) entry cues; multi-second catch-up bursts; early-finish record
  truncation; `fastForward` reconstruction.
- Existing `HiitTimer` tests unchanged.
- **Manual on-device verification**: screen off mid-session (cues + notification
  countdown continue), music playing (cues audible, music ducks), swipe-away
  (session survives, reopening reattaches), natural finish with app closed
  (workout appears in History).

## Out of scope

- Strength-workout foreground service / notification.
- Notification action buttons.
- HIIT session recovery across a user-initiated force-stop.
- Pause/resume of HIIT sessions (doesn't exist today).
