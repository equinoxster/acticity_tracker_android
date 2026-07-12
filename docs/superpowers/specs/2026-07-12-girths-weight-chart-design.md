# Waist & Chest Circumference + Weight Chart Upgrade — Design

Date: 2026-07-12
Repos: app, backend, webapp. Order: sub-project 3 of 5.

## Goal

Track waist and chest circumference as dated history (synced, chartable, deletable) and make the weight chart genuinely good (date axis, smooth line with gradient fill, min/max context) in both app and webapp.

## Storage & sync — contract v3.2 → v3.3 (additive)

- Values stored as integer **millimetres**; displayed/entered as decimal **cm or inches following the existing height unit toggle** (`useCm`; 1 in = 25.4 mm, one decimal shown).
- App (DB v15 → 16):

```sql
CREATE TABLE body_girths (
    date TEXT NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('waist','chest')),
    mm INTEGER NOT NULL,
    updated_at INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (date, kind)
);
```

- `BodyGirthRepository` mirrors `BloodPressureRepository`: `list()` (date asc, waist before chest), `upsert(dateKey, kind, mm)` (valid mm 100..3000), `delete(dateKey, kind)` → tombstone entity `body_girth`, key `"date|kind"`, `applyRemote(...)` strict LWW. `SyncMeta.BODY_GIRTH = "body_girth"`. Wipe list + XML backup lists gain `body_girths`.
- Sync doc: `"body_girths": [{"date":"2026-07-12","kind":"waist","mm":940,"updated_at":...}]`; DTO `SyncBodyGirthDto(date, kind, mm, updatedAt)`; gather/apply/tombstone branches mirror blood pressures.
- Backend migration `0012_body_girths.sql` (`user_id, date, kind, mm, client_updated_at, updated_at`, PK (user_id, date, kind)); `model.BodyGirth`; LWW upsert with `tombstonedAfter("body_girth", date+"|"+kind, ...)`; load ordered date, waist-before-chest; tombstone case splits `"|"`. Contract test (round-trip, LWW, tombstone). README v3.3 section.
- Webapp: `GirthEntry` type; `contract.ts` `ENTITY.BODY_GIRTH` + `body_girths: []` in `emptyDataset`; dataset store `upsertBodyGirth(date, kind, mm)` / `deleteBodyGirth(date, kind)`; `src/girth.ts` (mmToDisplay/parseToMm/formatGirth per unit); `charts.ts` `girthSeries(girths, kind)` → `[timestamp, mm]` pairs; Vitest for all.

## UI

- **App, Body → Measurements**: one "Circumference" card — date picker (default today) + Waist and Chest decimal inputs (unit label from `useCm` → cm/in) + Save (saves whichever fields are non-blank, each to its own (date, kind) row); chart with two lines (waist `0xFFE53935`, chest `0xFF1E88E5`) when ≥ 2 readings; expandable history rows `"2026-07-12 · Waist — 94.0 cm"` with delete + confirm. `BodyViewModel` gains girth state/actions; refresh loads girths.
- **Webapp, Measurements page**: matching "Circumference" card (unit follows `tc_height_unit`), echarts two-line time chart, history with delete dialog.

## Weight chart upgrade

- **App** (`BodyWeightChart` in BodyScreen, and the new girth chart uses the same treatment): bottom axis shows dates (`AxisValueFormatter` mapping index → `d.M.` from the dateKey, thinned to ~5 labels), cubic/smoothed line, vertical gradient area fill under the line, y-axis labels in the selected unit; a caption row above the chart: `Current 84.6 kg · Min 82.1 · Max 87.3` (range = loaded history).
- **Webapp** (`bodyWeightOption` on MeasurementsPage): `smooth: true`, `areaStyle` vertical gradient fading to transparent, tooltip formatted `12.7.2026 — 84.6 kg`, echarts `markPoint` for min/max. Girth chart gets the same styling.

## Testing

App JVM: `GirthUnits` conversions (94.0 cm ↔ 940 mm, 37.0 in ↔ 940 mm rounding). Backend contract test as above. Webapp Vitest: girth.ts, dataset mutations + tombstone key, girthSeries. Manual: enter waist+chest, sync, webapp shows both; delete one side only.

## Out of scope

Other girth kinds (extensible via `kind` later), goals/targets, BMI-vs-girth overlays.
