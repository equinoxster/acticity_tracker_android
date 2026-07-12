# Multi-User Webapp (Quasar) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** New sibling repo `training-calculator-web`: a Quasar (Vue 3 + Vite) SPA that logs in against contract v3, mirrors the app (history, moves, templates), ships a statistics screen (ECharts), and an admin panel — all through the sync-document API.

**Architecture:** Vite + `@quasar/vite-plugin` (scriptable scaffold; same Quasar v2 components as the CLI flavor). Pinia stores: `auth` (token/username/role in localStorage, axios interceptor redirects to login on 401) and `dataset` (the full sync document; every mutation stamps `updated_at`/records a tombstone, a debounced `push()` POSTs the dataset and re-pulls; a header chip shows pending/synced). Pages: Login, History, Moves, Templates, Statistics, Admin. Dev: Vite proxy `/api` → `https://localhost:8443` (`secure:false`); prod: `npm run build` output copied to the backend's `webapp-dist/`.

**Tech Stack:** Vue 3, Quasar 2, Pinia, vue-router 4, axios, echarts + vue-echarts, Vitest (store tests), sass.

**Spec:** `docs/superpowers/specs/2026-07-12-multi-user-platform-design.md` (app repo). New repo at `/home/okko/AndroidStudioProjects/training-calculator-web`, branch `development`, human-authored commits.

## Global Constraints

- The webapp is a sync client: no per-entity endpoints; all data flows through `GET/POST /api/sync` with the LWW rules (stamp `updated_at = Date.now()` on every mutation; deletes append `{entity, key, deleted_at}` tombstones with normalized keys — lowercased/trimmed names, decimal `started_at`, `"active"`).
- Auth: `POST /api/auth/login` → store `{token, username, role}`; `Authorization: Bearer` on every request; 401 → clear session + redirect `/login`; `/admin` route requires `role === 'admin'`.
- Admin API: `GET/POST /api/admin/users`, `PATCH/DELETE /api/admin/users/{id}`; delete confirms by typing the username.
- Statistics (read the dataviz skill before writing chart code): volume over time, per-move progression, weekly frequency, movement-group composition, HIIT totals; time-range select.
- Verify: `npx vitest run` + `npm run build`; manual E2E against the live backend.

## Tasks

1. **Scaffold + auth.** `npm create vite` skeleton by hand (package.json, vite.config.js with Quasar plugin + `/api` proxy, index.html, main.js, App.vue, router with guards, `src/api.js` axios instance + interceptors, `src/stores/auth.js`, `MainLayout.vue` with nav drawer + user menu + logout, `LoginPage.vue`). `npm install`, `npm run build` green. Commit.
2. **Dataset store (TDD).** `src/stores/dataset.js`: state = sync document; `load()`, `push()` (debounced 2 s + immediate `syncNow()`), `dirty`/`syncing` flags; mutation API: `upsertMove`, `deleteMove`, `upsertTemplate`, `deleteTemplate`, `upsertHiitTemplate`, `deleteHiitTemplate`, `updateWorkout`, `deleteWorkout`, `deleteHiitWorkout`, `upsertRegimeTemplate`, `deleteRegimeTemplate` — each stamps/tombstones per the contract. Vitest with mocked axios covers stamping, tombstone keys, debounce, and 401 propagation. Commit.
3. **Pages: History, Moves, Templates.** History: month filter + type filter, expandable workout cards (entries table), edit entry values, delete workout/HIIT workout. Moves: table CRUD dialog (name, group, height, laterality, tracking mode, note, enabled). Templates: tabs (Workout / HIIT / Regime), list + editor dialogs mirroring the app's fields; regime slots reference templates by name via selects. Commit per page or together.
4. **Statistics.** Read the dataviz skill first. `StatsPage.vue` + `src/charts.js` helpers computing series from the dataset store; ECharts via vue-echarts: volume line, per-move progression (move select), weekly frequency bars, group composition donut, HIIT activity/rest stacked bars; range select (30/90/365/all). Commit.
5. **Admin + polish + delivery.** `AdminPage.vue` (user table, create dialog, reset-password, role toggle, disable, delete with typed confirmation), admin-only route guard + nav entry. `README.md` (dev workflow, build → `../training-calculator-backup/webapp-dist/`, mkcert note for browsers). `npm run build` + `vitest` green; build copied into `webapp-dist/`; compose smoke test serving the real SPA over TLS. Commit; leave repo on `development`.
