# Docs

## Purpose

Durable project documentation — design rationale and architecture that outlives any single change. Distinct from `README.md` (user/feature-facing) and `CLAUDE.md` (agent onboarding).

## Ownership

- `DESIGN.md` — the design document: what the app does and how it is structured.
- `backup-server-design.md` — approved design for the separate Go + PostgreSQL backup server that implements the app's REST sync contract.
- `backup-server-implementation-plan.md` — TDD, task-by-task build plan for the backup server (derived from the design).

## Local Contracts

- Docs here describe stable contracts, not change logs. Keep them current with the code; when code and a doc disagree, the code wins (and the doc must be fixed).
- `DESIGN.md` is derived from the implementation. When a change alters architecture, the data schema, a feature's behavior, or the sync contract, update the matching section here in the same DOX pass.
- The authoritative schema is `data/TrainingDbHelper`; the authoritative REST contract is `README.md`. This folder summarizes them — do not let the summary drift.

## Verification

No automated check (prose). Verify by reading against the current code.
