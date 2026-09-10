# Stats

## Purpose

Aggregated workout statistics, per-move details with trend charts, and a separate HIIT summary.

## Ownership

- `StatsViewModel.kt`, `StatsScreen.kt`.

## Local Contracts

- Three tabs (`StatsTab`: WORKOUTS / MOVES / HIIT) plus a `DateRange` selector (ALL_TIME / LAST_30_DAYS / LAST_90_DAYS).
- All aggregation lives in `data/WorkoutRepository` (`getWorkoutStats`, `getMoveStats`, `getMoveTrendPoints`, `getHiitWorkoutStats`, `getHiitMoveStats`); this ViewModel only requests data per range/tab and manages selection.
- On the Moves tab, if the selected move has no data in the chosen range, it auto-selects the first available move and shows an inline info message.
- Trend charts are rendered with Vico (`vico-compose`, `vico-compose-m3`).
- Standard and HIIT move filters use the shared searchable move picker.

## Verification

No package-specific tests; `./gradlew assembleDebug` / `lint`.
