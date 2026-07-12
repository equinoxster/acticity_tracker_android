# Girths + Weight Chart Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Waist/chest circumference (mm-stored, cm|in display, synced v3.3) + upgraded weight/girth charts, per spec `docs/superpowers/specs/2026-07-12-girths-weight-chart-design.md`. Mirrors the blood-pressures pattern everywhere.

**Branches:** backend `feature/body-girths`, app `feature/body-girths`, webapp `feature/girths-ui` (AFTER the TS migration merges; written in TS).

### Task 1: Backend (mirror blood_pressures end to end)
- [ ] `0012_body_girths.sql` (user_id/date/kind/mm/client_updated_at/updated_at, PK(user_id,date,kind)); `model.BodyGirth{Date,Kind string; Mm int; UpdatedAt int64}` + `Dataset.BodyGirths []BodyGirth` (json `body_girths`) + NewEmptyDataset init; `upsertBodyGirths` (valid: date non-blank, kind waist|chest, mm 100..3000; tombstonedAfter key date+"|"+kind); LoadDataset read ordered `date, CASE kind WHEN 'waist' THEN 0 ELSE 1 END`; SaveDataset call; applyTombstone `case "body_girth"` (SplitN "|"). Contract test `TestContract_BodyGirths` (round-trip incl. both kinds ordering, LWW old-loses/new-wins, tombstone delete + stale re-upload stays dead + newer resurrects). README v3.3 section. `go test ./...` green; merge.

### Task 2: App storage + units (TDD)
- [ ] DB v15→16: `createBodyGirthTable` (spec SQL) in onCreate + `if (oldVersion < 16)`. `SyncMeta.BODY_GIRTH = "body_girth"`. Wipe list += `body_girths`; XML lists (export/delete/insert) += `body_girths` + convertTypes branch (date/kind/mm ints, updated_at omitted).
- [ ] `ui/common/GirthUnits.kt` + failing `GirthUnitsTest` first: `MM_PER_INCH=25.4`; `parseToMm(input: String, useCm: Boolean): Int?` (existing parseDecimalInput; cm→×10 round, in→×25.4 round; valid 100..3000 else null); `format(mm: Int, useCm: Boolean): String` ("94.0 cm"/"37.0 in", one decimal); `displayValue(mm, useCm): Double`. Tests: 94.0cm↔940mm, 37.0in→940mm (939.8→940), format both, out-of-range null.
- [ ] `data/BodyGirthRepository.kt` mirroring BloodPressureRepository: `BodyGirthEntry(dateKey, kind, mm, updatedAtMillis)`; KIND_WAIST="waist"/KIND_CHEST="chest"; list ordered date asc waist-first; upsert/delete(tombstone "date|kind")/applyRemote strict-LWW; validation mm 100..3000.

### Task 3: App sync
- [ ] `SyncBodyGirthDto(date, kind, mm, updatedAt)`; SyncDataset += `bodyGirths` (json `body_girths` after blood_pressures); toJson/parse; RestApiSyncService: constructor `bodyGirthRepository: BodyGirthRepository? = null`, gather, apply (tombstone check `"${g.date}|${g.kind}"`), tombstone-apply branch, imported/uploaded counters; TrainingApp lazy + ctor arg; SyncContractTest fullDataset += two girth entries (one waist one chest). Tests green.

### Task 4: App UI (BodyViewModel + Circumference card + chart upgrade)
- [ ] BodyUiState += `bodyGirths`, `girthDateKey`, `girthWaistInput`, `girthChestInput`, `girthError`; actions `onGirthDateSelected/onGirthWaistChanged/onGirthChestChanged/saveGirths()` (parse each non-blank field via GirthUnits.parseToMm with uiState.useCm; both blank → error "Enter waist or chest"; save each; reload; clear) + `deleteGirth(dateKey, kind)`; refresh loads girths.
- [ ] BodyScreen: Circumference card after Blood pressure: date TextButton+picker, two decimal fields labeled `Waist (${if useCm "cm" else "in"})`/Chest, Save, two-line chart (waist 0xFFE53935 / chest 0xFF1E88E5) when ≥2 entries, history rows `"2026-07-12 · Waist — 94.0 cm"` + delete confirm; MainActivity callbacks.
- [ ] **Chart upgrade** (shared): in BodyScreen add `rememberDateBottomAxis(dateKeys: List<String>)` — vico `rememberBottomAxis(valueFormatter = ...)` mapping index→"d.M." (parse dateKey), `labelSpacing`/itemPlacer ~5 labels; weight chart: axis + `lineSpec(lineColor, lineBackgroundShader = DynamicShaders.fromBrush(Brush.verticalGradient(listOf(color.copy(alpha=.4f), Color.Transparent))))` + caption row `Current X · Min Y · Max Z` (WeightUnits.format); girth+BP charts get the same axis+gradient treatment. Build+lint green; merge app branch.

### Task 5: Webapp (in TS, after TS merge)
- [ ] `src/girth.ts` (+test): MM_PER_INCH, parseToMm, formatGirth, displayValue mirroring app. contract.ts: `ENTITY.BODY_GIRTH`, `body_girths: []`; types.ts `BodyGirth`. dataset store: `upsertBodyGirth(date, kind, mm)`, `deleteBodyGirth(date, kind)` (+tests incl. tombstone `date|kind`). charts.ts: `girthSeries(girths, kind, sinceMs): [number, number][]` (+test).
- [ ] MeasurementsPage: Circumference card (unit from tc_height_unit; date + waist + chest inputs + Save; two-line time chart; history + delete dialog). Weight chart polish: `smooth:true`, areaStyle gradient (echarts `color: {type:'linear',...}` fade), tooltip `formatter` "12.7.2026 — 84.6 kg", markPoint min/max; same styling on girth chart. typecheck+vitest+build green; deploy webapp-dist; merge.
