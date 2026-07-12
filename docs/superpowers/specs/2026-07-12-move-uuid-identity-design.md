# Move Identity by UUID + Rename + Phone Defaults — Design

Date: 2026-07-12
Repos: app, backend, webapp. Order: sub-project 5 of 5 (last — highest risk, touches all data paths).

## Goal

Moves become identified by a globally unique `uuid` instead of their name across sync — enabling safe **rename** (history, templates, stats, and other devices follow) with **zero data loss** — and the app's "Insert default moves" list is replaced with the 44 moves currently on the user's phone.

## The deterministic backfill (the heart of the no-data-loss migration)

Existing moves everywhere (app SQLite, server Postgres) independently compute the SAME uuid from the move's normalized name, so no coordination or mapping exchange is needed:

- **Input bytes**: UTF-8 of `"tc-move:" + nameKey` where `nameKey = name.trim().lowercase()` (exactly the existing `SyncMeta.nameKey` / backend `nameKey` normalization).
- **Algorithm**: RFC 4122 **version-3** (MD5) UUID of those bytes *without* a namespace — i.e. exactly Kotlin's `UUID.nameUUIDFromBytes(bytes)`: `h = MD5(bytes); h[6] = (h[6] & 0x0f) | 0x30; h[8] = (h[8] & 0x3f) | 0x80`, hex-formatted 8-4-4-4-12, lowercase.
- Kotlin: `UUID.nameUUIDFromBytes(...)`. Go: manual `crypto/md5` + bit twiddling (unit-tested against a fixed vector). Postgres (migration SQL): `md5()` + `set_byte`/`get_byte` on the bytea, same bit ops — verified in the contract test to equal the Go/Kotlin value for a known name.
- **New moves**: random UUIDv4 (app `UUID.randomUUID()`, webapp `crypto.randomUUID()`).

Test vector pinned in all three codebases: `nameKey "barbell squat"` → the same uuid string.

## App (DB v16 → 17)

- Migration: `ALTER TABLE moves ADD COLUMN uuid TEXT`; Kotlin-side backfill loop (cursor over moves, `UPDATE ... SET uuid = ?`) using the algorithm above; then `CREATE UNIQUE INDEX moves_uuid_idx ON moves(uuid)`. `onCreate` includes the column from the start; all inserts (UI add, sync-created, defaults seeding, XML import) set a uuid (random v4 for genuinely new; sync uses the incoming uuid; XML import uses the backed-up uuid, falling back to derived-from-name for old backups).
- `MoveRepository`: `renameMove(moveId, newName): MoveSaveResult` (case-insensitive uniqueness check against others, stamps updated_at, uuid unchanged); move deletion tombstone key becomes the **uuid** (`SyncMeta.MOVE` key = uuid). `addMove*` paths gain uuid params/defaults.
- **Rename UI**: Moves screen — edit (pencil) action per move → dialog prefilled with the name → save; errors surfaced like the add-move flow. History/stats/templates need no change (they join on local `move_id`).
- XML backup: moves list carries `uuid`.

## Sync contract v3.3 → v4

- `moves`: each object gains `"uuid"`; **identity key is the uuid** (LWW by `updated_at`; `name` is a mutable attribute — a rename is just a move upsert with the same uuid, new name, newer stamp). Move tombstones: key = uuid.
- Workout / template / HIIT-round / HIIT-phase entries: gain `"move_uuid"`; keep `"move_name"` as denormalized fallback for old rows/readers. Importers resolve `move_uuid` first (creating the move from the doc's `moves` array if locally unknown), falling back to `move_name` when `move_uuid` is absent (old server data mid-transition).
- Name collision on first sync after upgrade cannot happen: same name ⇒ same derived uuid by construction.

## Backend

- Migration `0013_move_uuids.sql`: add `uuid` to `moves` + SQL backfill (md5/set_byte formula) + `UNIQUE (user_id, uuid)`; add `move_uuid` columns to the entry/round/phase tables + backfill by joining moves on the name-derived uuid formula.
- Store: move upsert keyed by `(user_id, uuid)` with LWW (name updatable); dataset load emits uuids + `move_uuid` on entries; tombstone `case "move"` deletes by uuid. Entry upserts store `move_uuid` (+ existing name column).
- Contract tests: fixed-vector uuid equality; rename-follows-uuid round trip (upload rename → load shows new name, same uuid, entries still linked); v3-style doc without uuids still imports (name fallback + derived uuid).
- README contract v4 section.

## Webapp

- `types.ts`: `Move.uuid`, entry `move_uuid`. MovesPage: create uses `crypto.randomUUID()`; **rename action** (edit dialog) updating name on the same uuid; delete tombstones by uuid. Display everywhere resolves names via a `uuid → move.name` map with `move_name` fallback (so renames reflect in history/stats/templates immediately). Dataset store mutations + tests updated.

## Default moves from the phone

`SettingsDataService.DEFAULT_MOVES` replaced by the 44 moves read from the connected phone's DB (name, movement_height, movement_group, weight_note, laterality, is_enabled; tracking_mode WEIGHT) — e.g. "Dumbbell bench press · per hand · BILATERAL", "Barbell split squat" seeded disabled. Seeder inserts them with derived uuids (they're "existing-style" names — derived keeps them mergeable across a household's devices).

## Rollout

Order within the sub-project: backend first (accepts + emits uuids, still tolerates v3 docs), then app, then webapp. After upgrade: one full sync per device converges everything; no manual steps.

## Out of scope

Merging two differently-named moves into one, move aliases, other entities switching to uuids (names remain fine for templates — renames there aren't requested).
