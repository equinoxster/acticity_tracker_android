# Moves

## Purpose

Manage the catalog of exercises ("moves") used across workouts and templates.

## Ownership

- `MovesViewModel.kt`, `MoveManagementScreen.kt`, `MoveVideoButton.kt`, `MoveVideoActivity.kt`.

## Local Contracts

- MoveEditor accepts optional HTTPS YouTube links. MoveVideoButton opens the private MoveVideoActivity on request.
- Bind YouTubePlayerView to the activity lifecycle. Wait for VIDEO_CUED or PLAYING before clearing the loading state. Keep Retry and Open in YouTube available for failed loads.
- A move has a name (unique, `COLLATE NOCASE`), `movementHeight` (UPPER/LOWER), `movementGroup` (LEGS/PUSH/PULL), a `weightNote`, and an enabled flag.
- A move may be **deleted only if never used** (`MoveItem.isUsed`); used moves can only be disabled. When delete is blocked, the screen offers a dialog that disables instead.
- The Moves tab and workout dialog reuse `MoveEditor` with independent drafts. Successful creations publish the trimmed unique name and increment `moveCreatedVersion`.
- The `showDisabled` filter is session-only and not persisted.
- Save/delete outcomes come back as `MoveSaveResult` / `MoveDeleteResult` from `data/MoveRepository`; validation and duplicate handling are driven by those, not exceptions.
- `MAX_WEIGHT_NOTE_LENGTH` caps the weight note.

## Verification

Video link and catalog tests live in MoveVideosTest. Run `./gradlew assembleDebug` / `lint`.
