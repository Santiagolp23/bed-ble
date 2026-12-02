# bed

Android app (Kotlin + Compose) that drives the owner's Okin CB2442 bed over BLE, replacing the OKIN app.
No server. Protocol + timing: `docs/okin-cb2442-codes.md` (verified). Background: `docs/DESIGN.md`.

## Verification (read VERIFY.md)
- One iteration = one spec `specs/NNN-slug.md` (lane spike | fast | formal) on branch `iter/NNN-slug`.
- Order: spec + assumptions approved → `test-writer` agent (not for spikes) → implement until `checks/fast`
  is green → `checks/standard` → `verify-app` agent → owner test → adjustments → `checks/review` → `checks/merge`.
- After every change: `checks/fast` (<30s). The Stop hook blocks finishing while it is red.
- The owner doesn't review code; a bounded automatic reviewer does. Merge only with checks green and review clean.
- Never edit `docs/RULES.md` or a ✏️ assumption without asking (NEEDS).
- All user-facing text lives in the copy file (`src/copy.*`) so the owner can approve it.
