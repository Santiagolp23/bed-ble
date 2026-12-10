# Test debt (failures judged tool problems, not app bugs)

One row per failure the hub and `devils-advocate` judged as debt. Not an app result; kept so a repeat is noticed.

| Date | Version | Test | What failed | Evidence | Verdict | Next |
|------|---------|------|-------------|----------|---------|------|
| 2026-12-08 | 0.1.112-sim | `HoldTest` hold FOOT_UP 15s | 1 of 70 in the full suite; HoldTest alone 25/25 | `device-proof/0.1.112-sim/20261208-145154`, `hub-test-0.1.112.md` | DEUDA (devils-advocate) | - |
| 2026-12-10 | 0.1.135-sim | `MultiHoldTest` "every pair of motor keys sends its combined frame" | "the system refused the injected touch ACTION_MOVE pointers=[0, 1]"; system log: Motion - Cancel, then "input event injection failed"; no focus change, no app error. Full suite 69/70; MultiHoldTest alone 5/5 [measured: n=1 each, hub, A06] | `device-proof/0.1.135-sim/20261210-143540`, `…/20261210-145018-MultiHoldTest`, `hub-test-0.1.135.md` | DEUDA (herramienta), devils-advocate. Cause unproven: a physical ghost touch or a Samsung gesture monitor | Spec 023: sim runs now record real touches (`getevent.txt`) and list them next to each failed test in `summary.txt` |
