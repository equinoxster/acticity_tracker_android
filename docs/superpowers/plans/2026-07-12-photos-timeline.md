# Photos Timeline & Slideshow Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Date-bubble timeline (tap → that day's photos) + chronological auto-play slideshow, app and webapp. Spec: `docs/superpowers/specs/2026-07-12-photos-timeline-design.md`. No backend/VM/store changes.

**Branches:** app `feature/photos-timeline`; webapp `feature/photos-timeline` (AFTER TS migration merges; TS code).

### Task 1: App (`photos/PhotosScreen.kt`, UI-only)
- [ ] Replace month-grid with timeline in `PhotosContent`: group `uiState.photos` by day key (`SimpleDateFormat("yyyy-MM-dd")` of takenAtMillis), groups newest-first, photos within a day ascending. Each group: Row [ 52dp circle `Surface` (day number `titleMedium` + "MMM" `labelSmall`) | Column(date label `d MMM yyyy`, "N photos") ] clickable → toggle in `remember(photos)` expanded-set (newest day pre-expanded); `AnimatedVisibility(expand/shrink)` reveals the day's thumbs as `Column` of `chunked(3)` Rows of existing `PhotoThumb` (aspectRatio 1f, weight(1f), 4dp gaps). Fullscreen viewer + delete dialogs unchanged.
- [ ] Play: `OutlinedButton("Play", enabled = photos.size >= 2)` in the top action Row → state `showSlideshow`; fullscreen `Dialog`: photos sorted ascending by takenAt; `var index`, `var playing=true`; `LaunchedEffect(playing, index) { if (playing) { delay(1000); index = (index+1) % photos.size } }`; `Crossfade(index)` showing bitmap (produceState decode, like viewer); caption `d MMM yyyy · ${index+1}/$total`; tap image toggles playing; Close button. Build + lint green; commit `Show photos as a date timeline with slideshow`; merge → development.

### Task 2: Webapp (TS)
- [ ] `src/photoTimeline.ts` (+ Vitest): `groupByDay(photos: RemotePhoto[]): { day: string; label: string; photos: RemotePhoto[] }[]` (day = ISO date of taken_at local, groups newest-first, photos ascending); `slideshowOrder(photos)` ascending by taken_at.
- [ ] `PhotosPage.vue`: replace month groups with vertical timeline (guide line via CSS border-left; per group a 48px circle bubble with day number + count badge, side label) — click toggles `expandedDays` set (newest pre-expanded), `<transition>` slide/fade on the thumb row (existing PhotoThumb). Play button (≥2 photos) → maximized dark `q-dialog`: slideshow over `slideshowOrder`, `setInterval` 1000 ms advancing index (cleared on close/unmount), two stacked `<img>` with opacity transition (crossfade), caption date + `n / total`, click pauses/resumes; prefetch next via `photos.ensureUrl`. Upload/date-picker toolbar unchanged.
- [ ] `vue-tsc --noEmit` + vitest + build green; deploy `dist/*` → backend `webapp-dist/`; commit; merge → development.
