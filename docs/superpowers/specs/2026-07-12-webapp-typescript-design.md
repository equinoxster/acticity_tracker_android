# Webapp TypeScript Migration — Design

Date: 2026-07-12
Repo: webapp `../training-calculator-web` only.
Order: sub-project 2 of 5 (so girths/timeline/move-uuid webapp work lands in TS).

## Goal

Convert the Vue 3 + Quasar + Pinia webapp from JavaScript to TypeScript with `strict: true`, without behavior changes — all existing Vitest tests keep passing (renamed to `.ts`), production build output stays equivalent.

## Approach

- Add dev deps: `typescript`, `vue-tsc`, `@vue/tsconfig` (or hand-rolled tsconfig if friction). `tsconfig.json`: strict, `moduleResolution: bundler`, vue SFC support, vitest globals where needed.
- Vite/Quasar config stays JS if converting it fights the tooling; everything under `src/` becomes TS.
- New `src/types.ts`: the sync-contract document model — `Move`, `WorkoutEntry`, `Workout`, `WorkoutTemplate`, `HiitTemplate`, `HiitWorkout`, `RunWorkout`, `BodyWeight`, `BloodPressure`, `Profile`, `Tombstone`, `Dataset` — matching `emptyDataset()` exactly; plus `RemotePhoto`.
- Convert in dependency order: `sync/contract.js` → `.ts`, `weight.js`, `height.js`, `charts.js`, `photoResize.js`, `api.js`, `stores/*.js`, `router.js`, `main.js`, then SFC scripts to `<script setup lang="ts">` (HistoryPage, StatsPage, MeasurementsPage, PhotosPage, MovesPage, TemplatesPage, Admin pages, LoginPage, MainLayout, App.vue, components).
- Tests: rename `.test.js` → `.test.ts`, type the fixtures.
- Verification gates: `npx vue-tsc --noEmit` clean, `npx vitest run` all green, `npm run build` succeeds; add `"typecheck": "vue-tsc --noEmit"` npm script and treat it as part of the standard verification for later sub-projects.

## Constraints

- No behavior/logic changes; diffs should be types + syntax only. Any latent bug found gets a separate commit with a test, not silently folded in.
- `strict: true`; `any` only where a third-party type gap forces it, annotated with a comment.

## Out of scope

Rewriting components, changing state management, ESLint flat-config overhaul (only the minimal parser config needed to keep linting working, if it breaks).
