# Move UUID Identity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Moves identified by uuid across sync (contract v4), rename support, phone-derived default moves. Spec: `docs/superpowers/specs/2026-07-12-move-uuid-identity-design.md`.

**Key simplification vs spec:** server workout/template/HIIT payloads are opaque jsonb — the server never joins on `move_name`, so ONLY the `moves` table gains a uuid server-side; entry `move_uuid` fields ride inside the jsonb verbatim. Old rows lacking `move_uuid` are handled by the importers' name fallback (spec already requires it). No entry-table backfill anywhere.

**Deterministic uuid** (all languages MUST agree): `bytes = UTF8("tc-move:" + name.trim().lowercase())`; `h = MD5(bytes); h[6]=(h[6]&0x0f)|0x30; h[8]=(h[8]&0x3f)|0x80`; lowercase hex 8-4-4-4-12. Kotlin: `UUID.nameUUIDFromBytes(bytes)`. Test vector (compute with python during implementation, pin in Go + Kotlin + TS tests): `"Barbell squat"` → derived uuid string.

**Branches:** backend `feature/move-uuids`, app `feature/move-uuids`, webapp `feature/move-uuids` (after TS merge).

### Task 1: Backend
- [ ] `0013_move_uuids.sql`: `ALTER TABLE moves ADD COLUMN uuid uuid;` + SQL backfill `encode(set_byte(set_byte(decode(md5('tc-move:' || lower(btrim(name::text))),'hex'),6,(get_byte(decode(md5('tc-move:' || lower(btrim(name::text))),'hex'),6)&15)|48),8,(get_byte(decode(md5('tc-move:' || lower(btrim(name::text))),'hex'),8)&63)|128),'hex')::uuid` + `SET NOT NULL` + `CREATE UNIQUE INDEX moves_user_uuid_idx ON moves (user_id, uuid);`
- [ ] `model.Move` += `UUID string \`json:"uuid"\``; `internal/model/moveuuid.go`: `MoveUUIDFromName(name string) string` (md5 + bit ops) + unit test with the pinned vector (guarantees = the SQL formula = Kotlin).
- [ ] `upsertMoves` v4: `uuid := m.UUID; if uuid == "" { uuid = model.MoveUUIDFromName(m.Name) }`; first `UPDATE moves SET name/attrs WHERE user_id AND uuid AND client_updated_at < $n` (rename path; on pg unique violation 23505 skip the move — a rename onto an existing name loses, never fails the sync); if 0 rows and uuid absent → existing `INSERT ... ON CONFLICT (user_id, name) DO UPDATE` extended with `uuid = EXCLUDED.uuid`.
- [ ] LoadDataset moves query += uuid. applyTombstone `case "move"`: key parses as uuid → delete by uuid, else legacy delete by name (old stored tombstones keep working).
- [ ] Contract tests: pinned-vector equality; upload v4 move + rename (same uuid new name, newer stamp) → load shows renamed, one row; v3-style doc (no uuid) still imports with derived uuid; move tombstone by uuid deletes. README v4 section. `go test ./...`; merge.

### Task 2: App storage + repository
- [ ] DB v16→17: `ALTER TABLE moves ADD COLUMN uuid TEXT` + Kotlin backfill loop (cursor name→`UUID.nameUUIDFromBytes(("tc-move:" + name.trim().lowercase()).toByteArray())`) + unique index. `onCreate` moves table includes uuid. `MoveUuid.kt` helper: `deriveMoveUuid(name)`, `randomMoveUuid()`; JVM test with pinned vector.
- [ ] `MoveRepository`: inserts stamp uuid (param `uuid: String? = null` → derive-or-random per call site: sync passes remote uuid; defaults seeding + XML import derive; UI add random); `getMoveUuid(moveId)`, `getMoveIdByUuid(uuid)`; `renameMove(moveId, newName): MoveSaveResult` (case-insensitive dupe check, LWW stamp); `deleteMove` tombstone key = uuid (lookup before delete). `SyncMeta` move tombstones by uuid; app tombstone-apply branch: uuid-looking key → by uuid, else legacy nameKey.
- [ ] DEFAULT_MOVES: replace with the 44 phone rows (pull full list incl. weight_note/laterality/is_enabled from the connected phone DB; seed disabled ones disabled).

### Task 3: App sync + XML
- [ ] `SyncMoveDto` += `uuid`; entry DTOs (`SyncWorkoutEntryDto`/template/hiit round/phase — actual names in SyncContract.kt) += `moveUuid: String?` (json `move_uuid`, omitted when null). Gather: fill uuids from repo. Import: build `uuid→id` map after move upsert phase; entry resolution move_uuid-first then move_name (existing path). SyncContractTest round-trip updated.
- [ ] XML backup: moves convertTypes += uuid (import derives when absent — old backups).

### Task 4: App UI + verify
- [ ] Moves screen: pencil `IconButton` per row → rename `AlertDialog` (OutlinedTextField prefilled) → `MovesViewModel.renameMove(id, name)` mapping `MoveSaveResult` errors like add-move. Build + all tests + lint; merge.

### Task 5: Webapp (TS, after TS migration)
- [ ] `types.ts` Move += uuid, entries += move_uuid?; `moveUuid.ts` (derive for display-fallback not needed — only `crypto.randomUUID()` for creates; derive helper + pinned-vector test for parity though). MovesPage: create sends uuid; rename dialog (same uuid); delete tombstone by uuid. Display name resolution `uuid→name` map fallback `move_name` in History/Stats/Templates pages. Store tests updated; typecheck+vitest+build; deploy; merge.
