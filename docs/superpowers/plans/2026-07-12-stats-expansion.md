# Statistics Expansion Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Implement every statistic in `docs/superpowers/specs/2026-07-12-stats-expansion-design.md` (the definitions there are normative — both clients must match them exactly).

**Tracks:** webapp track (branch `feature/stats-expansion`, may run as a delegated agent) and app track (branch `feature/stats-expansion`) are fully independent — no shared files, no contract changes. Git rules as always (no AI attribution, no push, explicit staging, keep branches, merge to development only when green).

## Webapp track

### Task W1: Pure calculation modules (TDD — tests first for every function)
- Create `src/statsCalc.ts` + `src/__tests__/statsCalc.test.ts`. Functions (typed against `types.ts`):
  `epley(weight, reps)`; `e1rmTrend(workouts, moveName)` → per-session best e1RM `[ts, value][]`; `movePRs(workouts, moveName)` → `{maxWeight, bestE1rm, maxSessionVolume}`; `recentPRs(workouts, limit=10)` → newest-first PR events `{date, moveName, kind, value}`; `weeklyTonnage(workouts, sinceMs, nowMs)`; `tonnageByGroup(workouts, moves, sinceMs)` + `tonnageByHeight(...)` + `pushPullRatio(...)`; `repRangeDistribution(workouts, sinceMs)` → `{strength, hypertrophy, endurance}` set counts; `restStats(workouts, sinceMs)` → `{medianRestS, setsPerHour}` (gaps ≥ 900 s ignored); `asymmetryTrend(workouts, moveName)`; `activeDays(workouts, hiit, runs)` → ISO-date set; `streaks(days, todayISO)` → `{current, longest}`; `heatmapWeeks(days, nowMs, weeks=26)`; `weekdayHistogram(...)`, `startHourHistogram(...)`; `neglectedGroups(workouts, moves, nowMs)`, `neglectedMoves(workouts, moves, nowMs, staleDays=30)`; `regimeAdherence(activeRegime)` (parse slots/log payload; null when absent); `weeklyHiitMinutes(hiit, sinceMs, nowMs)`, `longestHiit(hiit)`; `paceTrend(runs, activity)`, `fastestKm(runs)`, `longestRun(runs)`, `negativeSplitShare(runs)`, `runMilestones(runs, nowMs)`, `treadmillShare(runs, sinceMs)`, `paceZones(runs, sinceMs)`; `rollingWeight(weights, windowDays=7)`, `weightSlopePerWeek(weights, nowMs, windowDays=28)`; `indexedPair(weightSeries, girthSeries)`; `bpWeekly(bloodPressures)` → `[{week, amSys, amDia, amPulse, pmSys, pmDia, pmPulse, n}]` newest-first; `bpNormalShare(bloodPressures)`; `bmiTrend(weights, heightCm)`; `weeklyActivityMinutes(workouts, hiit, runs, sinceMs, nowMs)` (stacked series); `yearInNumbers(all…, nowMs)`. Reuse `weekStart`/`weeksBetween` from `charts.ts` (export if private).
- All Date.now()-dependent functions take `nowMs` explicitly (testable).

### Task W2: UI
- `src/components/RouteHeatmap.vue`: leaflet map, polylines for last 50 runs with `points.length ≥ 2`, opacity 0.35, fitBounds union.
- StatsPage: new cards per spec placement (reuse card/chart idioms; stacked bars via echarts `stack`). MovesPage-side stats stay on StatsPage (move progression card gains e1RM series + PR rows + asymmetry chart for unilateral moves; recent-PRs list card).
- MeasurementsPage: rolling-average second series + `±x.x kg/week` caption; Weight-vs-waist indexed card; BP weekly AM/PM list + weekly chart + normal-band % + pulse line; BMI trend when height set.
- Empty-state hints everywhere; no dual axes.

### Task W3: Verify + merge + deploy
- `vue-tsc --noEmit` clean, `vitest run` green (new tests included), `npm run build`; merge → development; deploy `dist/*` → `../training-calculator-backup/webapp-dist/`.

## App track

### Task A1: `ui/common/StatsMath.kt` (pure, TDD via `StatsMathTest`)
- `epley(weightKg, reps)`; `rollingMean(points: List<Pair<String,Double>>, windowDays)`; `slopePerWeek(points, nowMs, windowDays)`; `isoWeekKey(millis)`; `streaks(activeDays: Set<String>, today: String)`; `median(List<Long>)`. Pin: epley(100,10)=133.33; slope of flat series = 0; streak fixtures.

### Task A2: Repository aggregates
- `WorkoutRepository`: `getSetRows(range)` (one row per WEIGHT set: moveId, name, group, height, laterality, reps, weight, side, performedAt, workoutId, workoutStartedAt, workoutDurationS) — single SQL join powering e1RM/PR/tonnage/rep-range/rest/asymmetry computations in Kotlin (`StatsAggregator.kt`, plain class, unit-testable with fixture rows); `getWorkoutStartTimes(range)`.
- `RunRepository`: `getFinishedRunsWithSplits(range)` (reuse existing history query), `loadAllRoutePoints(limit=50)` → `Map<runId, List<TrackPoint>>`.
- `RegimeRepository`: `getAdherence()` → `RegimeAdherence(fulfilled, planned, avgSlipDays, loops)?`.
- HIIT: weekly minutes + longest from existing history query.

### Task A3: ViewModels
- `StatsViewModel`: uiState += tonnage/balance/repRange/rest/habits/neglect/adherence/yearNumbers/activityMinutes/hiitWeekly/run-analytics/e1rm/PR/asymmetry fields; computed in `refreshStats()` off-main via `StatsAggregator`. Move-selection additions for e1RM/asymmetry reuse `selectedMoveId`.
- `BodyViewModel`: rolling weight series + slope, indexed weight-vs-waist, `bpWeekly` list + band share, BMI trend — computed in `refresh()`.

### Task A4: UI
- Stats tabs + Body cards per spec placement; charts via existing vico idioms (`gradientLineSpec`, `dateAxisFormatter`); heatmap = Compose grid of 7×26 boxes (no chart lib); route heatmap = `RunMapView` variant accepting `List<List<TrackPoint>>` behind a Show-map toggle.
- Empty-state hints; build + `:app:testDebugUnitTest` + lint green; merge → development.

## Final
- Full verification on both repos' development; report which sections show immediately vs. need data to accumulate.
