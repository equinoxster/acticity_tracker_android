# Admin Data Browsing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps use checkbox syntax.

**Goal:** Read-only admin browsing of any user's dataset (spec 2026-07-12-admin-data-browsing-design.md).

1. Backend (`../training-calculator-backup`, branch `feature/admin-browse`):
   - [ ] `store.GetUserByID(ctx, id) (*User, error)` in `users.go` (+ store test).
   - [ ] `UserStore` interface + fakes gain `GetUserByID`.
   - [ ] Handler `AdminGetUserData` (404 unknown, else `LoadDataset(id)`); route
         `GET /api/admin/users/{id}/sync` in the admin mux; handler test:
         admin sees target's data, unknown id 404 (403 covered by RequireAdmin).
   - [ ] `go vet ./... && go test ./...`; commit; merge to `development`.
2. Webapp (`../training-calculator-web`, `development`):
   - [ ] Route `/admin/users/:id` (admin meta) → `AdminUserDataPage.vue`:
         fetch `/api/admin/users/{id}/sync`, summary chips, read-only history
         list, volume/frequency/composition charts via `src/charts.js`.
   - [ ] AdminPage row action "visibility" → router push.
   - [ ] `npm run build`; deploy `dist/` to backend `webapp-dist/`; commit.
3. README (server) endpoint table gains the new route; commit.
