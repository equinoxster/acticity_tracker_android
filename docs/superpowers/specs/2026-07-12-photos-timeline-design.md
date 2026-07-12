# Photos Timeline & Slideshow — Design

Date: 2026-07-12
Repos: app + webapp (no backend changes). Order: sub-project 4 of 5.

## Goal

Replace the flat photo grids with a browsable **timeline of date bubbles** (tap a date → that day's photos) in both app and webapp, plus a **Play** mode: fullscreen chronological slideshow (~1 s per photo, animated crossfade, date caption) — a body-progress time-lapse.

## Decisions (user-approved)

Both platforms; auto-play slideshow (not just transitions). Capture / gallery / upload / delete flows stay exactly as they are.

## App (Body → Photos tab, `PhotosContent`)

- **Timeline**: `LazyColumn`; photos grouped by calendar day (`taken_at` → local date). Each group renders as a timeline row: a vertical guide line, a circular **date bubble** (day number large, `MMM yyyy` small, photo count badge) and a small leading thumbnail strip hint. Tapping a bubble toggles the group open (`AnimatedVisibility` expand/collapse) revealing a 3-column grid of that day's thumbnails (existing `PhotoThumb`); tapping a thumbnail opens the existing fullscreen viewer. Newest day first; the newest group starts expanded.
- **Play**: a `Play` button beside Take photo / Gallery (enabled when ≥ 2 photos). Opens a fullscreen `Dialog`: photos in **chronological (oldest→newest)** order, auto-advance every 1000 ms via `LaunchedEffect` + `Crossfade` (300 ms), caption `d MMM yyyy` + `n / total`, tap image to pause/resume, close button. Bitmaps decoded off-main (existing produceState pattern), next image pre-decoded.
- State stays in the composable (`remember` expanded-set, slideshow index); `PhotosViewModel` unchanged.

## Webapp (`PhotosPage.vue`)

- **Timeline**: vertical timeline (left guide line); per calendar day a **bubble** (circle with day number, side label `12 Jul 2026 · 3 photos`). Clicking toggles a Vue `<transition>`-animated expand showing that day's thumbnails (existing `PhotoThumb` lazy blob loading); click → existing viewer dialog. Newest first, newest expanded by default.
- **Play**: toolbar button (≥ 2 photos) → fullscreen overlay (`q-dialog` maximized, black): chronological slideshow, `setInterval` 1000 ms, CSS opacity crossfade between current/next `<img>`, caption date + counter, click image pauses, Esc/Close stops (interval cleared on unmount). Object URLs prefetched one ahead via the photos store's `ensureUrl`.
- Upload button + date picker remain in the toolbar.

## Testing

Webapp Vitest: a pure `groupByDay(photos)` helper (used by the timeline) — grouping, ordering (newest day first, photos within day ascending), count. Slideshow ordering helper `slideshowOrder(photos)` (oldest→newest). App: behavior is UI-only; verified by build + manual pass (bubbles expand, slideshow advances ~1 s, pause works, screen-off/rotation safe).

## Out of scope

Video export of the time-lapse, side-by-side compare view, pinch zoom in the viewer.
