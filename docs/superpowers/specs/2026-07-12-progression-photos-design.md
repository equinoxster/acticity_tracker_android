# Progression Photos — Design

**Date:** 2026-07-12
**Status:** Approved (pending spec review)
**Repos affected:**
- `../training-calculator-backup` (Go backend)
- this repo (Android app)
- `../training-calculator-web` (Quasar webapp)

## Goal

Users take progression pictures of themselves — with the phone camera in the
app, or by uploading a file in the webapp — and browse them as a timeline to
see physical progress. Photos are per user, synced through the server,
and deletable.

## Decisions (user-confirmed)

- Metadata: **date only** (`taken_at`, epoch ms). No captions or pose tags.
- Server storage: **files on a Docker volume**, metadata rows in Postgres.
- **Admins never see photos** in the admin data-browse. Deleting a user
  deletes their photos (rows + files).
- Third of the three new features → backend migration **0007**, app
  **DB_VERSION 14**.

## Architecture: photos are NOT sync-document data

Binaries don't belong in the LWW JSON document. Photos get four dedicated
endpoints; the **server list is the source of truth** for the timeline, so
no tombstones or LWW are needed — photos are immutable, only created and
deleted.

## Backend

- Migration `0007_photos.sql`:
  `photos (id bigserial PRIMARY KEY, user_id bigint NOT NULL REFERENCES users(id) ON DELETE CASCADE, taken_at bigint NOT NULL, file_path text NOT NULL, size_bytes bigint NOT NULL, created_at timestamptz NOT NULL DEFAULT now())`
- Config: `PHOTOS_DIR` env is **required** (fail fast at startup when
  missing, like the TLS pair rule); tests point it at a temp dir. Files
  stored as `<PHOTOS_DIR>/<user_id>/<taken_at>_<random>.jpg`.
- Endpoints (Bearer auth, owner-scoped):
  - `POST /api/photos` — multipart form: `taken_at` (epoch ms) + `file`
    (JPEG). Limits: JPEG only (sniffed content type), max 10 MB → 413/415.
    Returns `{id, taken_at, size_bytes}`.
  - `GET /api/photos` — `[{id, taken_at, size_bytes}]`, newest first.
  - `GET /api/photos/{id}` — the image bytes (`image/jpeg`). 404 if the
    photo doesn't exist **or belongs to another user** (admin included —
    browsing other users' photos is deliberately impossible).
  - `DELETE /api/photos/{id}` — removes file + row; 404 under the same rule.
- `DeleteUser` additionally removes the whole `<PHOTOS_DIR>/<user_id>/`
  directory (best effort, after the DB delete succeeds).
- compose: new named volume `photodata:/photos`, env `PHOTOS_DIR=/photos`.
  RUNBOOK: volume documented next to `pgdata` (both must be backed up; add a
  `docker run --rm -v` tar example), photos API summarized in README.
- Tests: upload → list → fetch bytes → delete round-trip; cross-user 404
  isolation; type/size rejection; user deletion removes files on disk.

## Android app

- **Entry point:** camera icon in the top app bar (next to Settings) →
  new `photos` route, "Progress photos" screen.
- **Capture:** system camera via `ACTION_IMAGE_CAPTURE` with a
  `FileProvider` output URI (new provider entry + `file_paths.xml`; no
  CAMERA permission needed). After capture the app downscales to max
  **2048 px** on the long side, JPEG quality 85 (~0.5–1.5 MB), saves to
  app-private `files/photos/`, then uploads.
- **Local state:** table
  `progress_photos (local_id INTEGER PRIMARY KEY, server_id INTEGER, taken_at INTEGER NOT NULL, file_name TEXT NOT NULL, pending_upload INTEGER NOT NULL DEFAULT 0)`
  (`DB_VERSION` 13 → 14). `server_id NULL` + `pending_upload=1` = not yet
  uploaded (offline capture). Pending uploads retry when the Photos screen
  opens and during the launch auto-sync. A small badge marks pending items.
- **Timeline:** grid grouped by month (newest first), thumbnails from the
  local files; photos that exist on the server but not locally (other
  device / reinstall) are fetched lazily via `GET /api/photos/{id}` and
  cached. Tap → fullscreen viewer; delete → confirm dialog → server DELETE
  then local removal (a never-uploaded photo deletes locally only; a failed
  server delete keeps the photo and shows an error).
- **Login required:** the screen works offline for viewing cached photos and
  capturing (pending), but shows the "Login required." status when a server
  operation fails with 401 — consistent with sync.
- **Logout wipe:** clears `progress_photos` and the cached files along with
  the rest of the local data. Server copies stay.
- **XML backup:** photos are NOT part of the XML backup (server is the
  backup; the XML stays a pure DB-data snapshot).

## Webapp

- New "Photos" drawer page:
  - Upload: file input (`accept="image/*"`), client-side canvas downscale to
    2048 px JPEG, date picker (defaults to today) → `taken_at`, multipart
    POST.
  - Timeline: month-grouped grid (object URLs fetched with the Bearer token
    via axios blob requests — plain `<img src>` can't send the header),
    fullscreen dialog, delete with confirmation.
- No dataset-store involvement; a small `photos` Pinia store wraps the four
  endpoints.

## Testing

- Backend: handler tests as above (testcontainers + temp dir for
  `PHOTOS_DIR`).
- App: downscale helper unit test (dimensions, orientation via EXIF
  rotation applied before scaling); manual E2E — capture offline → goes
  pending → retries; capture online → appears in webapp; delete on web →
  disappears from phone after refresh.
- Webapp: photos store Vitest with mocked axios (list/upload/delete);
  manual upload from desktop file.

## Out of scope

- Captions/pose tags, side-by-side compare view, video, non-JPEG output,
  photo editing, EXIF-based auto-dating of uploaded files (date picker
  instead), including photos in XML backup or admin browse.
