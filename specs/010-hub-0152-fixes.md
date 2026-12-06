# Spec 010: fixes from the hub's test of v0.1.52 (sim, A06)

> Owner: Santi · Status: approved · Date: 2026-12-01
> Evidence: `/mnt/shared/bed/device-proof/0.1.52-sim/hub-test-0.1.52.md` and the logs/videos next to it.

## 0. Owner summary
- After you let go of a motor key, the position number now updates within about 0.4 s (before: up to 1.6 s, then a jump).
- With a larger phone font (1.15 to 1.3) words no longer split or get cut: the key labels stop growing at the normal size.
- Two problems in the hub's test tools fixed (a refused touch, leftover log processes).
- Your taste notes are untouched for now: "Pies 12" when flat, no number for Inclinar, Lounge/TV/PC look fainter, Temporizador with massage off.

## 1. Problem and user
- Hub verdict DEVOLVER on v0.1.52: 2 app bugs, 2 tool bugs.

## 2. Scope
- **In**: query after every STOP, font-size cap for key labels, device test retries, font-scale device tests, script logs.
- **Out**: the owner's taste notes, A-25 on the real bed.

## 3. Risk lane
- [x] **Fast lane**.

## 4. Acceptance criteria

### AC-40: Final position right after a STOP
- A status query goes out ~200 ms [assumption] after every STOP (release, slide-off, PARAR, cap); several STOPs close together give
  one query (fake clock). On the phone: the final head position is on screen within 400 ms [assumption], warns only, of release and stays.

## 6. Failure table (v0.1.52)
| Failure | Kind | Evidence | Fix |
|---|---|---|---|
| Position late and jumps after release (49 → 52) | app bug | hub logcat: STOP 666.236, next query 667.607, `pos head=52` at 667.811 | query 200 ms after every STOP (`HoldQueries.onStop`), AC-40 tests |
| "Antirronquid/o", "Cabez", "encendido" hidden at font 1.15-1.3 | app bug | hub screenshots c3-font-1.15/1.3; reproduced by FontScaleTest (JVM) at 1.15/1.3, passing at 0.9/1.0 | key panels cap the font size at 1.0; ScreenTest runs on the phone at 0.9, 1.0 and 1.3 |
| CancelTest setUp: "the system refused the injected touch" | test tool | refused right after returning from background, 0.6 s after focus | finger-down retried for up to ~2 s |
| `adb logcat` left running, logs mixed between runs | test tool | `kill` doesn't stop adb.exe in Git Bash; 14 processes found | sim scripts clear the log and dump it once (`logcat -d`); the real-bed smoke kills adb.exe by its Windows PID |

## 7a. Assumptions
- ✏️ A-27: capping key labels at font size 1.0 is acceptable to the owner (the buttons are large; other text still grows).

## 8. Owner test
1. Hub: `a06-sim-test.sh` → RESULT PASS (ScreenTest at 3 font sizes).
2. Owner: hold Subir cabeza, let go: the number settles at once.
