# Spec 020: no real-bed run from the A06 while it has ghost touches

> Owner: Santi · Status: approved · Date: 2026-12-09
> Rule approved by the owner 2026-12-09, relayed by the hub. Base: `main`. Docs and one test script only: no change in
> `core/src`, `app/src` or Gradle files, no new app version.

## 0. Owner summary
- The A06 registers touches nobody makes. Nothing drives the real bed from it until a 20-minute listen shows none.
- `device/a06-test.sh` now refuses to run on the A06. The real-bed smoke runs from your Pixel.
- Sim runs on the A06 stay allowed.

## 2. Scope
- **In**: the rule in `CLAUDE.md` and `DETAILS.md`; a guard in `device/a06-test.sh`; its test in
  `device/test/smoke.sh` (checks/standard).
- **Out**: app code; `proof/target.md` (a control path: its edit waits for a physical spec the owner signs, iter/021); the per-tap `topResumedActivity` check for sim runs (stated as a requirement, not built here).

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data; docs and a test script).

## 4. Acceptance criteria
### AC-110: The A06 is refused
- **GIVEN** `device/a06-test.sh` without `BED_A06_RELISTEN_OK=1` **WHEN** the phone's `ro.product.model` is `SM-A065*`
  or cannot be read
- **THEN** exit 2, a message naming ghost touches and pointing to `DETAILS.md`, and nothing installed, started or tapped.

### AC-111: Other phones, or the override, run as before
- **GIVEN** another model, or the A06 with `BED_A06_RELISTEN_OK=1` **WHEN** the script runs **THEN** it behaves as before.

## 5. Assumptions
- A-60 ✅ The A06 reports `SM-A065M` [measured: n=35, `device-proof/*/phone.txt` on the exchange share, hub runs].
