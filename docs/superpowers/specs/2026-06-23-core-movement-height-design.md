# Design: CORE movement height

**Date:** 2026-06-23
**Status:** Approved for implementation

## Summary

`MovementHeight` gains a third value — `UPPER`, `LOWER`, `CORE`. A move can now be a
core move. When a move is CORE it has **no** push/pull/legs group: the group selector
is hidden in the editor, the group label is dropped wherever a move is shown, and core
moves are excluded from the legs/push/pull composition stats. The Stats composition
card gains a **Core** bar.

## Goals

- Let a move be marked UPPER, LOWER, or CORE.
- Hide the "Legs, Push, or Pull?" selection when CORE is chosen.
- Show core moves correctly in the move list and in workout-composition stats.

## Non-goals

- No DB migration / `DB_VERSION` bump (the `movement_height` column already stores an
  arbitrary string; `CORE` is just a new value, existing rows are untouched).
- No new `MovementGroup` value. Core moves keep whatever group value is stored; it is
  ignored (hidden in UI, excluded from group stats).
- No new seeded default core moves.

## Data model (`data/Models.kt`)

- `enum class MovementHeight { UPPER, LOWER, CORE }`.
- `MoveComposition` gains `corePercentage: Double` (after `lowerPercentage`).

## Group handling for core moves

The `moves.movement_group` column is `NOT NULL`, so a CORE move still persists a group
value (the editor's current selection, default `LEGS`), but that value is never used:

- The editor hides the "Legs, Push, or Pull?" block when CORE is selected.
- The move-row display in `MoveManagementScreen` drops the group label for CORE moves.
- The composition queries exclude CORE moves from the legs/push/pull counts (see below),
  so a core move's leftover group value cannot inflate a group bar.

`MoveRepository.getMoves` already reads `movement_group` via `valueOf` with a `LEGS`
fallback — unchanged and safe.

## Stats (`data/WorkoutRepository.kt` + `stats/StatsScreen.kt`)

Two queries compute `MoveComposition`: `calculateWorkoutComposition()` (single workout)
and the average-composition subquery in `getWorkoutStats()`. Both:

- Add a core count: `COUNT(DISTINCT CASE WHEN m.movement_height = 'CORE' THEN ws.move_id END)`
  → `corePercentage = core_count / total_moves * 100`.
- Constrain the legs/push/pull `CASE`s with `AND m.movement_height != 'CORE'` so core
  moves are not counted toward any group.

Percentage semantics are unchanged: every bar is *% of all moves in the workout*. So
Upper + Lower + Core ≈ 100%, and Legs + Push + Pull sum to the non-core share. The
`getWorkoutStats()` average query reads the new `avg_core` column into `corePercentage`.

`stats/StatsScreen.kt` `CompositionCard` adds `PercentBar("Core", composition.corePercentage, ...)`
beneath Upper/Lower (before the spacer and the Legs/Push/Pull group).

## Editor UX (`moves/MoveManagementScreen.kt` + `moves/MovesViewModel.kt`)

- The "Upper or Lower?" block becomes three radios: Upper / Lower / Core, all wired to
  the existing `onHeightChange`. (The label can stay or read "Upper, Lower, or Core?".)
- The "Legs, Push, or Pull?" block is shown only when
  `uiState.selectedHeight != MovementHeight.CORE`.
- The move-row display drops `movementGroup.name` for CORE moves.

No `MovesViewModel` state changes are required (`selectedHeight` already exists); the
stored group for a core move is simply ignored.

## Untouched (verified)

- No exhaustive `when` on `MovementHeight`/`MovementGroup` anywhere.
- `XmlBackupService` exports columns generically; `RestApiSyncService` uses
  `.name` / `valueOf`-with-fallback — `CORE` round-trips through sync with no changes.
- `TrainingDbHelper` schema and defaults are unchanged.

## Testing

The composition logic lives in SQL and the UI in Compose, neither JVM-unit-testable
here (consistent with the project's sparse-unit-test reality). Verified via
`./gradlew assembleDebug`, `test`, `lint`, and the existing instrumented-test approach;
manual smoke: create a CORE move → group selector hidden → log it → Stats shows a Core
bar and the move is absent from legs/push/pull.

## Files touched

- `data/Models.kt` — enum value + `corePercentage`.
- `data/WorkoutRepository.kt` — two composition queries.
- `stats/StatsScreen.kt` — Core bar in `CompositionCard`.
- `moves/MoveManagementScreen.kt` — third radio, conditional group block, row label.
