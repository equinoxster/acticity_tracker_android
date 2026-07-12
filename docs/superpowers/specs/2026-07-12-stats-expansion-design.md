# Statistics Expansion — Design

Date: 2026-07-12. Repos: app + webapp only (all stats computed client-side from existing data; no schema/contract/backend changes).

## Goal

Implement the full statistics catalogue approved by the user: strength analytics (e1RM, PRs, tonnage, balance, rep ranges, rest/density, asymmetry trend, habits, neglect), regime adherence, HIIT additions, run analytics (pace trend, fastest km, negative splits, milestones, route heatmap, pace zones), body analytics (rolling weight, weight-vs-waist, BP weekly AM/PM averages + normal band + pulse, BMI trend), and cross-domain views (weekly activity minutes, year in numbers).

## Definitions (single source of truth — both clients implement identically)

- **e1RM** (Epley): `weight × (1 + reps/30)` over WEIGHT-tracked sets with `1 ≤ reps ≤ 15` and `weight > 0`. Per move: trend = best e1RM per session, plotted over sessions.
- **PRs per move**: max single-set weight; best e1RM; max session volume (Σ reps×weight within one workout). **Recent PRs list**: the 10 most recent dates on which any per-move all-time max (weight or e1RM) was newly set.
- **Tonnage**: Σ reps×weight (WEIGHT sets). Weekly tonnage; split by `movement_group` (PUSH/PULL/LEGS) and `movement_height` (UPPER/LOWER/CORE); **push:pull ratio** = pushTonnage / pullTonnage in the selected range.
- **Rep ranges**: set counts in 1–5 / 6–12 / 13+ (WEIGHT sets, range-filtered).
- **Rest & density**: gaps between consecutive `performed_at` within one workout; gaps ≥ 15 min are ignored (phone left open). Median rest (s) and sets per hour = totalSets / (workout duration h), averaged over range.
- **Asymmetry trend**: per unilateral move, per session: `(bestLeft − bestRight) / max(bestLeft, bestRight)` using best set weight per side; plotted over sessions for the selected move.
- **Streaks / heatmap / habits**: an "active day" = any finished strength, HIIT, or run workout that local calendar day. Current streak (ending today or yesterday), longest streak; 26-week GitHub-style heatmap (weeks × Mon–Sun, intensity = activity count); weekday distribution; start-hour histogram (0–23).
- **Neglect**: per movement_group, days since last trained; enabled moves with no logged set in 30+ days (top 10 by staleness).
- **Regime adherence**: from `regime_log` + active regime: fulfilled slots ÷ planned slots so far (percent), average slip = mean(actual gap − planned gap days, fulfilled slots only), completed loop count. Shown only when a regime exists.
- **HIIT additions**: weekly HIIT minutes; work-seconds per move (exists in app — add webapp); longest session; work:rest ratio per week.
- **Run analytics**: per-activity pace trend (avg pace per finished run over time, distance > 0 only); fastest single km (min split seconds, all runs); longest run (km); negative-split share = runs where 2nd-half time < 1st-half (from splits, ≥ 2 splits); **milestones**: current-year km + all-time km per activity; treadmill share (count and km); **pace zones**: minutes in <5:00, 5:00–6:00, 6:00–7:00, >7:00 min/km buckets from split times; **route heatmap**: all GPS routes overlaid on one map (last 50 runs with points; app osmdroid, webapp leaflet; polylines, low opacity).
- **Body analytics**:
  - Rolling weight: trailing 7-day mean at each entry date; **rate of change** = least-squares slope over entries in the last 28 days, reported as kg/week (or lb/week per unit toggle). Both shown on the weight card (second smoothed series + caption).
  - Weight vs waist: both series **indexed to 100** at the first date where both exist (no dual axes), one chart, two lines.
  - **BP weekly averages (explicit user request)**: ISO-week buckets; per week and per slot (morning/evening) the mean systolic/diastolic (and pulse where present), shown as a compact list "Week 28 · AM 128/82 · PM 124/80" plus a chart of weekly mean systolic and diastolic with AM and PM as separate series; **normal-band share** = % of readings with sys < 130 AND dia < 85; pulse trend = per-reading pulse line.
  - BMI trend: weight series ÷ height² (only when height set).
- **Cross-domain**: weekly activity minutes = strength duration + HIIT duration + run duration per ISO week, stacked by type; **year in numbers** card (current calendar year): sessions per type, total hours, tonnage, run km, PR count.

## Placement

**App** — Stats screen tabs gain sections (all `SectionCard`s, order top-down):
- *Workouts*: Tonnage/week chart; Balance (push:pull ratio + group/height tonnage rows); Rep ranges; Rest & density; Regime adherence; Habits (streaks + heatmap + weekday/hour rows); Neglect; Year in numbers; Weekly activity minutes (total line + per-type tiles).
- *Moves*: e1RM trend chart + PR rows for the selected move; Recent PRs list; Asymmetry trend chart (unilateral moves only).
- *HIIT*: weekly minutes chart; longest session; (work-seconds per move exists).
- *Run*: pace trend chart (activity picker reuses existing route picker pattern); Fastest km / Longest run / Negative splits rows; Milestones; Pace zones bars; Route heatmap (osmdroid, behind a "Show map" toggle like history).
**Body view** (Measurements tab): weight card gains rolling-average series + rate caption; new "Weight vs waist" card (indexed chart, needs ≥ 2 common-date-range points each); BP card gains weekly AM/PM averages list + weekly-average chart + normal-band % + pulse line; new BMI trend line on the BMI card (when ≥ 2 weights and height set).

**Webapp** — StatsPage gains matching cards (tonnage, balance, rep ranges, rest/density, adherence, habits heatmap, neglect, year in numbers, activity minutes stacked bars, e1RM/PRs in the move progression card, HIIT weekly minutes, run pace trend/fastest km/milestones/pace zones, route heatmap via leaflet); MeasurementsPage gains rolling weight + rate, weight-vs-waist, BP weekly averages + band + pulse, BMI trend. All chart math in pure `charts.ts`/new `statsCalc.ts` functions with Vitest coverage.

## Engineering notes

- App: new query/aggregate functions live in the owning repositories (`WorkoutRepository`, `RunRepository`, `BodyWeightRepository`/`BloodPressureRepository`/`BodyGirthRepository`, `RegimeRepository`); heavy lifting in SQL where natural, Kotlin where windowing is needed (streaks, rolling means, e1RM). Pure date/math helpers (`StatsMath.kt`: epley, rolling mean, slope, ISO week, streaks from day-sets) get JVM tests.
- Webapp: all computation in pure TS modules (TDD); components only render. Route heatmap = new `RouteHeatmap.vue` (leaflet, multiple polylines, fitBounds over all).
- Charts respect existing conventions: no dual axes (indexing instead), existing color slots, vico in app / echarts in webapp.
- Empty-data behavior: every section hides or shows a one-line hint when its inputs are empty; nothing crashes on sparse data (1 weight, 0 runs, no regime).

## Out of scope

RPE/calories/HR-zone anything, elevation (not captured), goal setting, export.
