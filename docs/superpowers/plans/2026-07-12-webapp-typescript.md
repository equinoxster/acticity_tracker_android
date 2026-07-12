# Webapp TypeScript Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Whole `src/` in strict TypeScript; zero behavior change; `vue-tsc --noEmit`, `vitest run`, `vite build` all green. Spec: `docs/superpowers/specs/2026-07-12-webapp-typescript-design.md` (app repo).

**Repo/branch:** `../training-calculator-web`, branch `feature/typescript` from `development`, merge back when green. Git rules: no AI attribution in commits, small commits, no push, keep branch, stage files explicitly.

### Task 1: Toolchain
- [ ] `npm i -D typescript vue-tsc`; `tsconfig.json` (strict, `"module": "ESNext"`, `"moduleResolution": "bundler"`, `"target": "ES2022"`, `"lib": ["ES2022","DOM","DOM.Iterable"]`, `"types": ["vite/client"]`, `"skipLibCheck": true`, include `src/**/*`, `"allowJs": true` during transition then off); `src/env.d.ts` with `declare module '*.vue'` shim. npm script `"typecheck": "vue-tsc --noEmit"`. Commit.

### Task 2: Core modules (rename via `git mv`, annotate)
- [ ] `src/types.ts`: interfaces matching `emptyDataset()` exactly — Move, TemplateEntry, WorkoutTemplate, WorkoutEntry, Workout, HiitRound, HiitTemplate, HiitPhase, HiitWorkout, RunSplit, RunWorkout, BodyWeight, Profile, BloodPressure, Tombstone, Dataset, RemotePhoto. Derive field lists from actual usage in stores/pages + backend model JSON tags; unknown/opaque shapes get explicit index signatures, not `any`.
- [ ] Convert in order: `sync/contract.js` → `.ts` (typed ENTITY as const, `emptyDataset(): Dataset`), `weight.js`, `height.js`, `girth`—(absent yet), `charts.js` (typed params/returns), `photoResize.js`, `api.js` (axios instance + WEIGHT_UNIT_KEY/HEIGHT_UNIT_KEY consts), `stores/auth.js`, `stores/dataset.js`, `stores/photos.js`, `router.js`, `main.js`. One commit per coherent group; `allowJs` keeps the app building between commits.

### Task 3: Tests + SFCs
- [ ] `git mv` all `*.test.js` → `*.test.ts`, type fixtures. All SFC `<script setup>` → `lang="ts"` (typed `ref<T>`, event handlers, `defineProps` where present): App.vue, layouts/MainLayout.vue, components/RunMap.vue, pages/{Login,History,Moves,Templates,Stats,Measurements,Photos,Admin,AdminUserData}Page.vue.

### Task 4: Verify + merge
- [ ] Drop `allowJs`; `npx vue-tsc --noEmit` clean; `npx vitest run` 36/36; `npm run build` OK. Merge `feature/typescript` → `development`, re-run vitest on the result. Do NOT deploy webapp-dist (next sub-project deploys).

Rules: no behavior changes (types only); latent bugs found → separate commit + test; `any` only for 3rd-party gaps with a comment.
