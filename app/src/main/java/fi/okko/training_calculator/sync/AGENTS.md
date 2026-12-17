# Sync

## Purpose

Data-sync transports: XML backup, SMB share, and REST API. Triggered from `settings/` (and per-workout from `workout/`).

## Ownership

- `XmlBackupService.kt`, `SmbSyncService.kt`, `RestApiSyncService.kt`.
- Import DTOs live in [`../data/RemoteImportModels.kt`](../data/AGENTS.md).

## Local Contracts

- Preserve youtube_url in XML and REST. Missing fields preserve overrides on merge. An empty string explicitly disables the default video.
- `XmlBackupService`: full-DB export/import as XML (to/from `Uri` or bytes). Import **overwrites** local tables. Methods return `Result<…>`.
- `SmbSyncService` (smbj): upload/download timestamped XML backups; retains the 3 newest (`selectBackupsToDelete`). Returns `NetworkSyncResult` with a `SyncFailureReason` on failure. The host is user-configurable. `buildSmbUrl` / `parseSmbUrl` and backup-filename helpers are **unit-tested — keep `SmbSyncServiceTest` green** when changing them.
- `RestApiSyncService`: auth header `X-Api-Key`. `uploadWorkout` / `uploadHiitWorkout` are auto-called on workout completion; `pullAndImportData` merges only rows missing locally (guarded by `WorkoutRepository.workoutExistsByStartedAt` etc.); `pushAllDataToServer` / `pushMoves` do full pushes. The endpoint + JSON contract is documented in `README.md` ("REST API Sync Contract") — **update that section when changing endpoints or payloads.**

## Verification

`SmbSyncServiceTest` in `app/src/test` (`./gradlew test`).
