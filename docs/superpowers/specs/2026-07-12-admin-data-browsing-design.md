# Admin Data Browsing — Design

**Date:** 2026-07-12
**Status:** Approved
**Repos:** `../training-calculator-backup`, `../training-calculator-web`

## Requirement

Admins browse any user's workout data read-only from the webapp admin panel.
(Deleting a user together with all their data already exists.)

## Backend

- `GET /api/admin/users/{id}/sync` — admin-only (existing RequireAdmin wall),
  returns the target user's dataset document (same shape as `/api/sync`).
  404 when no such user; store gains `GetUserByID`.
- No write path: the fetched dataset is never accepted back on behalf of
  another user.

## Webapp

- Admin user table gains a "View data" action → route `/admin/users/:id`
  (admin-guarded) rendering read-only:
  - summary line (workout count, HIIT count, last activity),
  - expandable workout history (no edit/delete controls),
  - the statistics charts, reusing the pure helpers in `src/charts.js`
    against the fetched dataset (never the logged-in user's sync store).

## Testing

Backend: admin reads another user's dataset (isolated content), non-admin
403, unknown id 404. Webapp: manual against the live stack.
