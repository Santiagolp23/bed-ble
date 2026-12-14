# bed

An Android app that controls my adjustable bed (Okin CB2442 controller) over Bluetooth LE, so I don't need the official app or its cloud account.

I built it mostly with AI coding agents. They work in an isolated Linux sandbox, and I decide what goes in: I write what I want, approve the plan, sign off on the risks, and test the result on a phone. This repo is as much about that process as about the app.

Not affiliated with Okin. It only works with this controller, and it's a personal project, not a product.

<p>
  <img src="docs/images/screen-connected.png" width="280" alt="Main screen: position, preset and massage buttons, with a big PARAR (stop) button at the bottom">
  &nbsp;
  <img src="docs/images/screen-busy.png" width="280" alt="Bed busy: another phone holds the connection, so every button is disabled except PARAR">
</p>

The app is in Spanish. Left: the main screen. Right: another phone has the bed, so everything is disabled except PARAR (stop).

## How it was built

I didn't write this code by hand. I worked as the owner and tech lead, and AI coding agents did the building:

1. I describe what I want, in plain words.
2. An agent writes a spec with acceptance criteria.
3. I approve it, and for anything that can move a motor I sign off on the risks.
4. Agents build and test it in an isolated Linux sandbox.
5. Automated checks run and a separate review agent reads the change.
6. Tests run on a real phone against a simulated bed.
7. I try it and decide: ship it, or back to step 2 with changes.

In the first two weeks of December 2026 that loop ran 24 times (one spec each, in `specs/`), and left 120 test files for 32 source files. The agents never touched the real bed: they tested against a simulator, and only I ran the final check on the bed itself.

What made it work wasn't the model, it was the rules around it: specs with acceptance criteria, checks that block a merge, a separate agent reviewing each change, and a person approving anything that can move a motor.

## Why it's more careful than a remote control app needs to be

A bed has motors, so a stuck button is a real problem. The safety rules live in plain Kotlin in `core/` with no Android code, so they can be tested with a fake clock:

- Motors move only while you hold a button; lifting your finger, a cancelled touch or the screen turning off sends STOP.
- STOP (PARAR) wins over everything, and after a stop only a fresh press moves the bed again.
- Movements stop on their own after 60 seconds, and touches are checked before the screen sees them, so a stray touch ends a hold instead of starting one.

## Where to look

- `specs/`: one spec per iteration, with acceptance criteria, from the first version to the latest fixes.
- `core/src/test` and `app/src/test`: unit and UI tests. `app/src/androidTestSim`: tests that run on a real phone against a simulated bed, never the real one.
- `checks/`: the project-specific checks. `fast` runs on every change, `standard` before a hand-off, plus mutation testing for information. Some shared helper scripts are not included, so they will not run as-is.
- `docs/okin-cb2442-codes.md`: the Bluetooth protocol, worked out from captures.
- `CLAUDE.md`, `DETAILS.md`: the project notes the agents work from. The shared agent setup I use across projects (review agents, hooks, templates) is not included.

## Build

Needs JDK 17 and the Android SDK. `./gradlew assembleRealDebug` builds the app for the real bed, `./gradlew assembleSimDebug` builds a version with a simulated bed inside.
