# Spec 021: the A06 ghost-touch rule in proof/target.md

> Owner: Santi · Status: approved · Date: 2026-12-10
> Follows spec 020 (rule approved 2026-12-09). Only `proof/target.md` changes; it is a control path, so physical lane.

## 0. Owner summary
- Adds the "Where to test" section (no real bed from the A06 while it has ghost touches) to `proof/target.md`.
- No code changes. You sign the hazard below; then it merges.

## 3. Risk lane
- [x] **Physical lane** (`proof/target.md` is a control path).

## Hazards
| H-n | hazard | mitigation | test |
|-----|--------|------------|------|
| H-5 | a ghost touch on the A06 presses a motor key during a real-bed run | no real-bed run from the A06 until a clean 20-min re-listen is in `proof/`; `device/a06-test.sh` refuses on the A06 | `device/test/smoke.sh` AC-110 |

Signed by the owner: Santiago, 2026-12-10, table 7b62acdc
