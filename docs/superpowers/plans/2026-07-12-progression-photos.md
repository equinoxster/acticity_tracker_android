# Progression Photos Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Progression photos: system-camera capture in the app, file upload in the webapp, JPEG files on a Docker volume + Postgres metadata, owner-only timeline with delete; photos excluded from the sync document, admin browse, and XML backup.

**Architecture:** Four dedicated Bearer endpoints (`POST/GET /api/photos`, `GET/DELETE /api/photos/{id}`), server list = source of truth (no LWW/tombstones — photos are immutable). App keeps a local cache table + files with a `pending_upload` flag for offline capture; webapp is a thin Pinia store over the endpoints with blob-fetched object URLs (plain `<img>` can't send the Bearer header).

**Tech Stack:** Go `mime/multipart` + `os`/`io` (new to the repo), app adds `androidx.exifinterface` (rotation before downscale), webapp uses canvas downscaling (no new deps).

**Spec:** `docs/superpowers/specs/2026-07-12-progression-photos-design.md`.

## Global Constraints

- Files: `<PHOTOS_DIR>/<user_id>/<taken_at>_<randomhex>.jpg`, JPEG only (sniffed via `http.DetectContentType` → 415), max 10 MB (→ 413). Metadata: `photos (id bigserial PK, user_id FK ON DELETE CASCADE, taken_at bigint, file_path text, size_bytes bigint, created_at timestamptz)`, migration **0007_photos.sql**.
- `PHOTOS_DIR` env is **required** (fail fast in `config.Load()`, like the TLS pair); `main.go` runs `os.MkdirAll`. compose: named volume `photodata:/photos` (writable) + `PHOTOS_DIR=/photos`.
- Owner-only: `GET/DELETE /api/photos/{id}` return **404** for another user's photo, admin included. `AdminDeleteUser` additionally `os.RemoveAll`s the user's photo directory (best effort, after DB delete).
- Client downscale: longest side **2048 px**, JPEG q85 (app) / q0.85 (webapp). Metadata = `taken_at` epoch ms only.
- App: DB_VERSION 13 → **14** (`progress_photos` local cache table — in the logout wipe list, NOT in XML backup); capture via `ACTION_IMAGE_CAPTURE`/`TakePicture()` with a FileProvider (no CAMERA permission); pending uploads retry on Photos-screen open and once at app launch; delete requires the server call to succeed unless never uploaded; logout clears the table and the cached files (server copies stay).
- Git rules as always: branch `feature/progression-photos` from `development` in each repo, merge back, no push, no branch deletes, no AI attribution, stage explicitly.
- Verify — backend: `go build ./... && go vet ./... && go test ./...`; app: `./gradlew assembleDebug :app:testDebugUnitTest lint`; webapp: `npx vitest run && npm run build`.

---

### Task 1: Backend — config, migration, store, handlers, router, compose

**Files:** Modify `internal/config/config.go` (add `PhotosDir` required), `cmd/server/main.go` (MkdirAll + `NewRouter` arg), `internal/httpapi/router.go` (4 routes + signature), `internal/httpapi/handlers.go` (fields + ctor), `internal/httpapi/adminhandlers.go` (RemoveAll in AdminDeleteUser), `internal/config/config_test.go` (set/require PHOTOS_DIR), `docker-compose.yml`; create `internal/store/migrations/0007_photos.sql`, `internal/store/photos.go`, `internal/httpapi/photohandlers.go`.

**Interfaces:**
```go
// store
type Photo struct {
	ID        int64  `json:"id"`
	TakenAt   int64  `json:"taken_at"`
	SizeBytes int64  `json:"size_bytes"`
	FilePath  string `json:"-"`
}
func (s *PG) CreatePhoto(ctx, userID, takenAt int64, filePath string, sizeBytes int64) (Photo, error)
func (s *PG) ListPhotos(ctx, userID int64) ([]Photo, error)            // taken_at DESC, id DESC
func (s *PG) GetPhoto(ctx, userID, id int64) (*Photo, error)           // nil when missing/foreign
func (s *PG) DeletePhoto(ctx, userID, id int64) (*Photo, error)        // returns deleted row for file cleanup

// httpapi
type PhotoStore interface { CreatePhoto(...); ListPhotos(...); GetPhoto(...); DeletePhoto(...) }
func NewRouter(s store.Store, users UserStore, photos PhotoStore, photosDir, staticDir string, maxBody int64) http.Handler
func NewHandlers(s store.Store, users UserStore, photos PhotoStore, photosDir string, maxBody int64) *Handlers
```
Routes on the `protected` mux: `POST /api/photos` (multipart: `taken_at`, `file`), `GET /api/photos`, `GET /api/photos/{id}` (ServeFile), `DELETE /api/photos/{id}`.

`PostPhoto` core (photohandlers.go): `r.Body = http.MaxBytesReader(w, r.Body, 11<<20)`; `r.ParseMultipartForm(1 << 20)` (413 on `*http.MaxBytesError`); `taken_at` parsed `> 0` else 400; `r.FormFile("file")`; sniff first 512 bytes → require `image/jpeg` else 415; name `fmt.Sprintf("%d_%s.jpg", takenAt, hex(8 random bytes))`; `os.MkdirAll(dir/userID)`; write sniffed prefix + `io.Copy`; `CreatePhoto` with relative path `userID/name`; on DB error remove the file; 200 `{id, taken_at, size_bytes}`. `GetPhoto`: path-traversal-safe join (`filepath.Join(photosDir, p.FilePath)`), `http.ServeFile`. `DeletePhoto`: DB row first, then best-effort `os.Remove`.

- [ ] Branch `feature/progression-photos`; implement all of the above; `config.Load()` gains
```go
	photosDir := os.Getenv("PHOTOS_DIR")
	if photosDir == "" {
		return nil, errors.New("PHOTOS_DIR is required")
	}
```
(+ field, + compose env/volume, + `config_test.go` sets it in every Load test and asserts the missing-case error); `go build ./... && go vet ./...` green (tests updated in Task 2). Commit `Add photos API: file storage on a volume, metadata in Postgres`.

### Task 2: Backend — tests, docs, merge

**Files:** Modify `internal/httpapi/handlers_test.go` (fakePhotos + `newTestEnv` gains `t.TempDir()` + multipart helper + photo tests), `internal/httpapi/contract_test.go` (`NewRouter` call sites), `README.md` (photos API section), `RUNBOOK.md` (photodata volume + backup note).

- [ ] `fakePhotos` in-memory `PhotoStore`; `newTestEnv` constructs `NewRouter(fs, fu, fp, t.TempDir(), staticDir, 1<<20)`; multipart request helper building `multipart.Writer` with a minimal JPEG (`\xff\xd8\xff\xe0` + padding + `\xff\xd9`). Tests: upload→list→fetch-bytes→delete round trip; cross-user GET/DELETE → 404; PNG magic → 415; missing/invalid `taken_at` → 400; oversize (12 MB) → 413; `AdminDeleteUser` removes `<dir>/<uid>` from disk (write a real file first). Contract tests: update both `NewRouter(pg, pg, ...)` calls to `NewRouter(pg, pg, pg, t.TempDir(), "", 16<<20)`.
- [ ] README: "Photos API" section (endpoints, limits, storage layout, excluded from /api/sync and admin browse). RUNBOOK: `photodata` volume documented next to `pgdata` (both need backup; tar example), `PHOTOS_DIR` env.
- [ ] `go test ./...` green → commit `Test and document the photos API` → merge to `development` → retest.

### Task 3: App — DB v14, PhotoRepository, PhotoStorage, FileProvider, deps

**Files:** Modify `TrainingDbHelper.kt` (v14 + table), `Models.kt` (`ProgressPhoto`), `SettingsDataService.kt` (+`progress_photos`), `gradle/libs.versions.toml` + `app/build.gradle.kts` (`androidx.exifinterface:exifinterface:1.3.7`), `AndroidManifest.xml` (provider), `TrainingApp.kt`; create `data/PhotoRepository.kt`, `photos/PhotoStorage.kt`, `photos/PhotoProcessor.kt`, `res/xml/file_paths.xml`.

**Interfaces:**
```kotlin
data class ProgressPhoto(val localId: Long, val serverId: Long?, val takenAtMillis: Long,
    val fileName: String, val pendingUpload: Boolean)

class PhotoRepository(dbHelper) {
    fun insert(takenAtMillis: Long, fileName: String, serverId: Long?, pendingUpload: Boolean): Long
    fun list(): List<ProgressPhoto>                 // taken_at DESC
    fun pendingUploads(): List<ProgressPhoto>
    fun markUploaded(localId: Long, serverId: Long)
    fun deleteByLocalId(localId: Long)
    fun knownServerIds(): Set<Long>
    fun findByServerId(serverId: Long): ProgressPhoto?
}

class PhotoStorage(context: Context) {
    fun dir(): File                                  // filesDir/photos, mkdirs
    fun fileFor(name: String): File
    fun newCaptureFile(): File                       // capture_<millis>.jpg in dir()
    fun captureUri(file: File): Uri                  // FileProvider.getUriForFile(ctx, "$packageName.fileprovider", file)
    fun clearAll()                                   // deletes dir contents (logout)
}

object PhotoProcessor {
    /** EXIF-rotates + downscales in place to maxDim on the long side, JPEG q85. */
    fun downscaleJpeg(file: File, maxDim: Int = 2048, quality: Int = 85)
}
```
Table: `progress_photos (local_id INTEGER PRIMARY KEY AUTOINCREMENT, server_id INTEGER, taken_at INTEGER NOT NULL, file_name TEXT NOT NULL, pending_upload INTEGER NOT NULL DEFAULT 0)`. Manifest provider:
```xml
        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.fileprovider"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data
                android:name="android.support.FILE_PROVIDER_PATHS"
                android:resource="@xml/file_paths" />
        </provider>
```
`file_paths.xml`: `<files-path name="photos" path="photos/" />`.

- [ ] Implement; `./gradlew assembleDebug :app:testDebugUnitTest`; commit `Add local progression-photo storage (DB v14)`.

### Task 4: App — PhotosApiClient (multipart HTTP)

**Files:** Create `sync/PhotosApiClient.kt`.

**Interfaces:**
```kotlin
data class RemotePhoto(val id: Long, val takenAt: Long, val sizeBytes: Long)

class PhotosApiClient(private val syncSettingsStore: SyncSettingsStore) {
    fun isConfigured(): Boolean
    fun list(): Result<List<RemotePhoto>>
    fun upload(takenAtMillis: Long, file: File): Result<RemotePhoto>
    fun download(id: Long, dest: File): Result<Unit>
    fun delete(id: Long): Result<Unit>
}
```
Mirrors `RestApiSyncService`'s connection conventions (HttpURLConnection, 30 s timeouts, `Authorization: Bearer`, 401 → `Exception("Login required.")`, empty URL/token → failure "Not configured"). `upload` hand-builds multipart/form-data (boundary `"----tc" + System.currentTimeMillis()`, `taken_at` text part + `file` part `application/octet-stream`… content type `image/jpeg`, CRLF framing, `chunkedStreamingMode`). `download` streams `connection.inputStream` → temp file → rename to `dest`.

- [ ] Implement + wire `TrainingApp`: `photoRepository`, `photoStorage`, `photosApiClient` lazies. Build green; commit `Add photos API client with multipart upload`.

### Task 5: App — PhotosViewModel + PhotosScreen + nav + logout wipe; merge

**Files:** Create `photos/PhotosViewModel.kt`, `photos/PhotosScreen.kt`; modify `navigation/Route.kt` (+`PHOTOS`), `MainActivity.kt` (routeTitles, `AppTopBar` gains a `PhotoCamera` action → `navigateTopLevel(Route.PHOTOS)`, `composable(Route.PHOTOS)`, launch-retry `LaunchedEffect(Unit) { photosViewModel.retryPending() }`), `AppViewModelFactory.kt`, `settings/SettingsViewModel.kt` (`confirmLogout` also calls `photoStorage.clearAll()`; constructor gains `photoStorage`).

**ViewModel:** `PhotosUiState(photos: List<ProgressPhoto> = emptyList(), isBusy = false, statusMessage: String? = null, fullscreen: ProgressPhoto? = null, pendingDelete: ProgressPhoto? = null)`; actions `refresh()` (local list → publish; then if `photosApiClient.isConfigured()`: remote list → download missing server photos into cache rows/files, drop local *uploaded* rows the server no longer has, retry pending uploads → publish again; failures set `statusMessage` without wiping local), `retryPending()`, `onPhotoCaptured(file: File)` (IO: `PhotoProcessor.downscaleJpeg(file)` → insert pending with `takenAt = System.currentTimeMillis()` → try upload → mark → refresh), `requestDelete/cancelDelete/confirmDelete` (server delete must succeed unless `serverId == null`), `openFullscreen/closeFullscreen`.

**Screen:** capture button (`rememberLauncherForActivityResult(ActivityResultContracts.TakePicture())` with `photoStorage.newCaptureFile()`/`captureUri`; remember the pending `File` across the launch); `LazyVerticalGrid(GridCells.Fixed(3))` of thumbnails month-grouped via `item(span)` headers ("July 2026" from `SimpleDateFormat("MMMM yyyy")`); thumbnail = `produceState<ImageBitmap?>` decoding with `inSampleSize` on IO; pending badge (small `CloudUpload` icon overlay); tap → fullscreen dialog (full-res decode, delete + close buttons); delete confirm `AlertDialog`; status line.

- [ ] Implement + wire; `./gradlew assembleDebug :app:testDebugUnitTest lint` green; commit `Add progression photos screen with camera capture`; merge `feature/progression-photos` → `development`; retest.

### Task 6: Webapp — photos store + resize util (+ tests)

**Files:** Create `src/stores/photos.js`, `src/photoResize.js`; test `src/stores/__tests__/photos.test.js`.

```js
// photoResize.js
export async function downscaleImage(file, maxDim = 2048, quality = 0.85) // → Blob (jpeg); passthrough if already smaller

// stores/photos.js — Pinia
state: { items: [], urls: {}, loading: false, error: '' }
async load()                       // GET /api/photos
async ensureUrl(id)                // axios GET blob → URL.createObjectURL, cached in urls
async upload(file, takenAtMs)      // downscaleImage → FormData(taken_at, file) → POST; then load()
async remove(id)                   // DELETE; revoke+drop url; then load()
```
Vitest (mock axios): load populates items; upload posts FormData with `taken_at` and reloads; remove deletes + reloads (skip `downscaleImage` in tests by passing a pre-sized Blob through a small injectable, or export `uploadBlob(blob, takenAtMs)` used by `upload` and test that).

- [ ] TDD; `npx vitest run` green; commit `Add photos store with blob URLs and client-side resize`.

### Task 7: Webapp — PhotosPage + nav + deploy; merge

**Files:** Create `src/pages/PhotosPage.vue`; modify `src/router.js` (`/photos`), `src/layouts/MainLayout.vue` (drawer item `{ to: '/photos', label: 'Photos', icon: 'photo_camera' }`).

Page: header row with date input (`type="date"`, default today) + "Upload photo" `q-btn` wrapping a hidden `<input type="file" accept="image/*">`; month-grouped sections (`text-subtitle2` headers) of a thumbnail grid (`<img :src="photos.urls[p.id]">` 160 px cells, `ensureUrl` on mount per item via a tiny `PhotoThumb` inline component); click → fullscreen `q-dialog` with the image + Delete (confirm via `$q.dialog`) + Close; empty state + error banner.

- [ ] Implement; `npx vitest run && npm run build`; deploy `rm -rf ../training-calculator-backup/webapp-dist/* && cp -r dist/* ../training-calculator-backup/webapp-dist/`; commit `Add photos timeline page with upload and delete`; merge → `development`; retest.

### Task 8: Manual E2E (deferred to device time)

1. `docker compose up -d --build` (migration 0007 + volume + new webapp).
2. Phone capture → appears in webapp timeline; desktop upload → appears on phone after opening Photos.
3. Offline capture → pending badge → auto-retries when back online/screen reopened.
4. Delete on web → gone on phone after refresh; delete never-uploaded photo offline → local only.
5. Second user sees nothing (404 isolation); deleting a user removes their photo dir on the volume.
6. Logout on phone wipes cached photos; logging back in re-downloads from the server.
