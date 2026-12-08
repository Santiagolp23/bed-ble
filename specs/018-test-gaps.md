# Spec 018: test gaps and two controls

> Owner: Santi · Status: approved · Date: 2026-12-07
> Plan approved by the owner 2026-12-07. Base: `main`. No app behaviour changes, no new version. Source: `docs/mutation-2026-12-07.md`.

## 0. Owner summary
- The app does not change. New tests watch seven safety or display behaviours that nothing was watching.
- Changing or removing an existing test now always needs a review.
- Changing the code that moves the bed now needs a "physical" spec, with the list of hazards signed by you.

## 2. Scope
- **In**: JVM tests for rows 1, 2, 3, 4, 5, 6 and 8 of the report's Open table; `checks/mutation` (information, in no tier); the kit's test guard;
  the kit's physical lane; a list of control paths in `proof/target.md`, enforced by `checks/fast`;
  `checks/merge` refuses a stacked iteration (hub review, 2026-12-07).
- **Out**: the hazards found by the report (not decided yet: nothing is fixed, signed or accepted); row 7; any change in `core/src/main`,
  `app/src/main`, `app/src/real` or `app/src/sim`; changing existing tests.

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data). Review forced (`REVIEW=force`).

## 4. Acceptance criteria
The behaviours of AC-79 to AC-85 already exist: their tests must PASS on the current code. A test that fails is a possible bug: it is
reported, not fixed and not bent.

### AC-79: Watchdog (row 1; AC-49, H-1)
- **GIVEN** `BedRemote` holding a motor key **WHEN** its finger is no longer down and no end was reported
- **THEN** no motor frame goes out from the next 300 ms tick on, and STOP does. Also with two keys held and only one finger gone.

### AC-80: The raw touch stream ends the hold (row 2; AC-48, H-1)
- **GIVEN** `BedRemote` holding a motor key **WHEN** the raw stream reports a cancel, a second finger elsewhere or the lift, and the screen itself
  reports nothing (no `release`, no `stop`)
- **THEN** STOP goes out at that same instant, once; and again for a second hold made and cut in the same way.

### AC-81: Screen off mid-hold (row 3; AC-42, H-1)
- **GIVEN** a held motor key **WHEN** the screen goes off between two frames
- **THEN** STOP within 25 ms; the checks end with the hold (no timer left running), and a key that is not a motor starts none.

### AC-82: A third finger on a motor key never moves the bed (row 4; AC-58)
- **GIVEN** two fingers down, the BLE thread busy or not **WHEN** a third goes down on a motor key, and later another finger lifts
- **THEN** that third key never moves the bed.

### AC-83: The clock does not start at 0 (row 5)
- A hold repeats its frame every 300 ms and stops at the 60 s cap when the clock starts at 1 000 000.

### AC-84: The pause between write retries is real (row 6)
- `WriteRetry` built with its default pause really waits 15 ms between tries.

### AC-85: Massage is shown right (row 8; AC-21, AC-22, AC-24)
- PARAR tells the massage prediction only when it sent the massage-off frame; from "unknown" the prediction stays unknown, from "on" it goes
  off; with no reply since the start, when a state becomes stale counts from that start, whatever the clock; head and foot levels read right.

### AC-86: Changing an existing test requires a review
- `checks/review` requires a review when an existing test, the test configuration or a simulator (`.simulators`) changes. New tests do not.

### AC-87: Changing the control of the bed requires a signed physical spec
- `checks/fast` is red when the current spec's work changes production code under "Control paths" of `proof/target.md`, or that file, unless
  the spec is in the physical lane, approved, and its hazards are signed. Tests and texts do not trigger it.
- "The current spec's work" = since `iter/NNN` left `main` or the previous iteration, plus what is not committed yet.
- The signature names the hazard table it signs (`table <code>`). Same table in a later spec → the same signature is enough; changed → sign again.
- "Approved" is read only from the spec's header line (`> Owner: ... Status: approved`). The list includes the Gradle build files.
- `checks/merge` refuses, before merging anything, a branch that carries commits of an earlier `iter/NNN` not in `main` yet: that one merges
  first, through its own checks. If git cannot tell, it refuses.
- Bootstrap: this iteration creates the list, so on `iter/018` only, while neither its start nor `main` has the list, `proof/target.md` may change
  by adding that section and nothing else. Code under the listed paths is still checked. Once `main` has the list, this can never apply again.

### AC-88: Mutation is never skipped in silence
- `checks/standard` prints `mutation score: NO DISPONIBLE (information only: checks/mutation)` and `checks/proof` lists it under "No probé".

## 4a. Test interface
- AC-79 to AC-85: `core/src/test/kotlin/bed/core/`, through the public API of `BedRemote`, `BedController`, `TouchGuard`, `WriteRetry`, `MassagePredict`,
  `MassageState`, `MassageStatus`. Existing helpers: `RemoteRig` (`BleRig.kt`), `FakeScheduler` (`TestSupport.kt`), `PararSupport.kt`.
- AC-86 to AC-88: `tests/*.sh` on throwaway copies.

**Rules touched:** none

## 5b. Found on the current code (not fixed: the owner has not decided)
Four tests that follow the spec FAIL today, so they are not in the branch [measured: n=2 runs, deterministic, JVM with simulated Bluetooth]:
- **AC-82, a third finger can move the bed.** Bluetooth busy 5 to 65 ms; fingers down at 20 ms (empty space, or on Subir cabeza) and 25 ms (empty
  space), a third on a motor key at 30 ms, the second lifts at 35 ms: that third key moves the bed from 65 ms while it stays down. `TouchGuard.onTouch` spends
  the third finger only if a motor key was pressed and not yet cut; otherwise only the count in `bind` says no, and `bind` runs late.
- **AC-85, PARAR shows massage off when the frame did not go out.** Bluetooth refuses PARAR's STOP or its massage-off frame: `BedRemote.stopAll` tells the
  prediction anyway. Same root as "PARAR gives up" in the report.

## 6. User-facing strings
- none.

## 8. Owner test
1. Nothing to test: the app is the same. The hub reviews the branch.
