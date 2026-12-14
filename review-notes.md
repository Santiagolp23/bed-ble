
## 2026-12-01 iter/001-bed-app round 1
- BleLink.onDisconnected retries straight away (delay 0) after an unexpected disconnect from CONNECTED, but ✏️ A-6 says every 3 s. Later retries do wait 3 s because of the find timeout, so this is minor.
- BleLink.start() restarts the scan every time it runs (onForeground, Bluetooth STATE_ON, permission result). Android allows about 5 scan starts per 30 s. If that limit is hit the scan silently returns no results, and the user would wrongly see NOT_FOUND / 'busy or out of range'.
- BleLink.send can block the BLE handler thread for up to ~90 ms with Thread.sleep while retrying writes. A timer task such as a STOP due at the same moment runs late by that much. No failure seen, only reduced timing margin.
- Because of onWindowFocusChanged(false) → vm.stop(), any focus loss sends STOP, including a notification heads-up taking focus mid-hold. That is the safe direction, but it may look like a spurious stop during the owner's test.
- site/serve.py listens on 0.0.0.0 by default. It only serves site/public (the APK and index), so this is fine on a LAN; just be aware of it.

## 2026-12-01 iter/001-bed-app round 2
- Prior blockers: none (round 1 was clean).
- choose() connects directly, but a retry left queued from a deferred scanForChoice can still fire later. That is harmless, because start() sees gatt != null and only re-reports CONNECTING.
- RECEIVER_EXPORTED for ACTION_STATE_CHANGED is fine: it is a protected system broadcast.

## 2026-12-01 iter/001-bed-app: hub decision
- B-1 fix (ScanPacer + test) accepted by the hub under ADR 0019 (personal low-risk project); no third round.
- After round 2, these commits were NOT seen by the reviewer: Android SDK/build fixes, lint warnings as errors,
  UI fixes (text colour via Surface, disabled alpha, 2-column presets), BedActions interface, Robolectric UI tests.
  They are covered by checks/standard (49 tests, lint clean). History was rewritten to move the CI workflow to ci/.

## 2026-12-01 iter/002-remote-layout round 1
- BedViewModel.stopAll marks massage as off even when the ALL_MASSAGE_OFF send failed (SendFailed). Combined with the knownOff shortcut, a later PARAR would also skip the off frame.
- BedViewModel.press calls massage.onSent even when link/controller send fails, so the app's massage record can drift from what was actually sent.
- BleLink.closeGatt does not remove the readyFallback callback. A fallback left over from an earlier connection attempt could mark a later connection ready before its notification subscription is confirmed (A-13).

## 2026-12-01 iter/002-remote-layout round 2
- Prior blocker (BedViewModel.stopAll skipping ALL_MASSAGE_OFF) is fixed. PararPolicy now always sends it unless a VERIFIED decoder reports off. StatusDecoder.VERIFIED is false, so PARAR always sends it for now.
- PararPolicy.sendMassageOff still takes a `model` parameter it never uses. It is harmless, but someone could later read it as a signal to use.
- checks/review: NOREVIEW now leaves out /src/test/ paths, so Kotlin tests no longer reach the reviewer. That is a process change, not a code defect.
- BleLink.closeGatt now removes readyFallback, which fixes the round-1 note about a stale fallback marking a later connection ready.

## 2026-12-01 iter/004-live-status round 1
- MassageState.kt:56 openQueries only shrinks when a reply arrives, so if replies go missing it keeps growing for the whole connection (it is reset on reconnect).
- BedViewModel.kt:128 the BedUi log line is printed for every MassageState change, including the PREDICTED one; the device test uses the first 'state' line after a tap as tap->screen, which is the intent, but it does not prove the bed confirmed it (TAP_BED covers that).

## 2026-12-01 iter/004-live-status round 2
- The AC-22 blocker in MassageState.kt is fixed. Replies are no longer paired with queries by count: after a key, the first reply that arrives once a query has gone out after that key replaces the prediction. A lost reply or a doubled reply can no longer throw off the matching.
- The fix also rewrites the AC-22 text in specs/004-live-status.md. The owner should know the acceptance criterion itself changed, not just the code.
- There is a remaining timing gap. Suppose a query is in flight when a key is pressed, and its reply arrives after the 150 ms follow-up query (for example, when that query is sent late because the link is busy). That reply would now be accepted and the screen would briefly flicker back to the old state. This relies on replies arriving within about 130 ms; it is not a blocker.
- The new review-notes.md entry for MassageState.kt:56 (openQueries keeps growing) is out of date: this fix removed openQueries.

## 2026-12-01 iter/005-device-fixes round 1
- device/a06-test.sh mode-next only checks that the mode changed (mode != LAST_MODE). A bed that stepped backwards or jumped by more than one would still PASS. AC-28 doesn't require more, but A-17 (step by one) goes untested on the device.
- device/a06-test.sh: the uiautomator screen check covers only encendido/apagado and 'quedan N min'. It never checks the 'Modo N' label (level_mode) against the bed's reported mode.
- device/test/fake-adb key_at: re.search(r'content-desc=...').group(1) raises AttributeError if a dump node has no content-desc attribute. Real dumps always include it, so there is no failure today.

## 2026-12-01 iter/006-sim-bed round 1
- INV-4 (no motor movement >320 ms after the last frame or a STOP) contradicts AC-30 (STOP does not stop presets). FakeBed follows AC-30, so preset motion goes on after STOP. The spec should scope INV-4 to motor frames.
- FakeBed.statusReply() runs from the scheduled lambda without the FakeBed lock, and `left` is not volatile. The reply can read a value from another thread that is slightly out of date.
- MassageState.pending is only cleared by an accepted reply or PARAR. If the bed stops answering after a mode or level key, the '…' stays until reconnect (STALE is still shown).
- BedViewModel.press predicts and sets pending even when controller.press fails to send (SendFailed). The '…' then waits for a reply to a key that was never sent.
- BedScreen.kt TopBar has a stray blank line inside the Row.

## 2026-12-01 iter/006-sim-bed round 2
- Round 1 had no blockers, so there was nothing to re-check. The fix diff adds no new blockers.
- FakeBed.kt:85: the lambda passed to `schedule` has type () -> Unit, so `this` is FakeBed. statusReply() now runs under the same lock as the rest of FakeBed.
- MassageState.kt:90: when the bed goes STALE, the pending key is now cleared. That fixes the '…' that stayed on screen until reconnect.
- specs/006-sim-bed.md: INV-4 now covers motor frames only, with presets excluded by AC-30/A-21. This resolves the conflict noted in round 1, but it is a spec text change the owner may want to confirm.

## 2026-12-01 iter/007-device-sim-fixes round 1
- BedViewModel.sendQuery: restartSilence() runs whenever two queries are more than 3 s apart, so one skipped 2 s tick is enough, even after a 1 s hold. If the user keeps holding motor keys every few seconds while the bed is really silent, STALE and the dropping of a pending '…' are put off each time. Only an edge case.
- CancelTest: `pausedAt` is written on the main thread and read on the test thread without @Volatile. Also, `pausedAt == 0L ||` makes the ≤150 ms-after-pause check pass silently if the PAUSED callback never fires.
- MassageState.restartSilence() is never reset when a new MassageState is made on reconnect; this is harmless because the instance is replaced, but `lastQueryAt` in the ViewModel carries over between connections.

## 2026-12-01 iter/007-device-sim-fixes round 2
- CLAUDE.md: the gotcha 'No phone or Bluetooth here; the hub tests on the A06 via ADB' was dropped. Nothing else in the file states that the box has no phone or Bluetooth.

## 2026-12-01 iter/009-positions-cap60 round 1
- HoldQueries: the pending query isn't cancelled on release. If a new motor hold starts within 150 ms of the last frame, the old query fires during the new hold. That's harmless, and the 1 s spacing still holds.
- FakeBed.receive: unrecognised frames (UNKNOWN hex) also stop a moving preset, because `cmd` is null for them. AC-38 doesn't say what should happen in this case.
- BedViewModel.sendQuery: the comment 'Queries are skipped while a motor is held' is now partly out of date, since HoldQueries sends queries during holds.
- A-25 (whether the real box tolerates a status query between motor frames during a hold) is still unverified on the real bed. Hold-time queries go to the real BleLink with no flag to turn them off if the box misbehaves.

## 2026-12-01 iter/009-positions-cap60 round 2
- Links.HOLD_QUERIES only gates onMotorFrame; this works because HoldQueries schedules only from that callback. If it ever schedules from somewhere else, the flag would stop working.
- A-25 is still unverified on the real bed. The real flavor ships with HOLD_QUERIES = true.

## 2026-12-02 iter/011-stop-100ms round 1
- MainActivity's ACTION_SCREEN_OFF receiver calls vm.stop() every time the screen goes off, even when idle, so an extra STOP is sent each time the screen turns off. This is harmless (cancel() already STOPs when idle), but it adds a STOP frame and a status query each time.
- HoldWatch.onHoldStart() runs even when press() failed to send. It is harmless because holding() is false on the first check, so the watch stops right away.
- In HoldTest, the end of a capped hold is measured from the first frame the simulated bed received (start + 60 000), not from the controller's own press time. The difference of a few ms counts against the 100 ms limit, which makes the check slightly stricter, not looser.
- Slide-off and Home are measured once per run (n=1) and logged with Proof.note, not Proof.measure. Their limit check is a separate assertTrue, so a 'MEASURE ... frames_after' line is missing for them in summary.txt. AC-44 only requires the release and power counts.

## 2026-12-02 iter/011-stop-100ms round 2
- There were no blockers from round 1, so nothing carries over. I found no new blocker in the fix diff (c620a7d..HEAD).
- BedViewModel.press: a motor key started by anything other than a touch on the window (accessibility actions, or Compose test injection that bypasses Activity.dispatchTouchEvent) has no finger to bind. It logs why=no-finger and stops at once. That fails safe, but it means those paths can never move the bed.
- BedViewModel.press: a very quick tap on a motor key (lifted before the BLE thread runs bind) now sends only a STOP and no motor frame. That is safe, but it changes behaviour without an AC for it.
- TouchGuard: ending the hold when a second finger goes down anywhere rests on ✏️ A-31, which the owner has not confirmed yet.
- BedViewModel.onEvent: the unbind on every event except a motor Started relies on BedController's pre-emption STOP not firing Stopped. If that changes, a new hold would be unbound right after bind and the watchdog would stop it within 300 ms. That fails safe.

## 2026-12-06 iter/015-foot-max-focus-guard round 1
- FocusGuard.ensure() and focus_guard wait up to another 2 s for focus after each BACK, on top of the 700 ms pause. AC-67 says to read again after 700 ms, so a stuck window costs about 3×2 s more before the abort. The outcome is the same.
- The diff range starts at 4b61b90, which also takes in specs 011–014. For those I only checked the code that touches spec 015 (PositionPercent, FakeBed range, FocusGuard, focus-guard.sh, a06-sim-test.sh, fake-adb-sim, sim-smoke.sh).
- guardFocus() kills the test process with killProcess. Any test that is running when that happens shows as a crash in instrument-raw.txt, and the summary's test counts above the RESULT: ABORTADA line come from that partial output. That matches AC-68, but whoever reads the summary should know where those counts come from.

## 2026-12-06 iter/016-close round 1
- device/a06-sim-test.sh:114,132: after the suite, an empty or unreadable crash-log.txt counts as 'no crash', so a FOCUS-ABORT run could end as exit 3 without that check. The guard itself treats an unreadable log as a doubt. This needs the log read to fail right after FOCUS-ABORT was read successfully, so it is unlikely.
- device/a06-sim-test.sh:132-134: a sim-app crash or ANR found in crash-log.txt without a FOCUS-ABORT is only printed. An ANR the app recovers from can still end in RESULT: PASS. AC-73 only covers the abort case.
- device/a06-sim-test.sh:146: the ABORTADA summary line mentions only the dumpsys in focus-guard/, but the on-phone guard now saves screenshots there too.
- BedViewModel.kt:280: the comment says the maxima are n=1, but since spec 015 they are the lower of two readings.

## 2026-12-06 iter/016-close, extra read-only pass over specs 013-015 (30df8c8..fe5110b): 0 blocking
- BedViewModel.press() is queued with post, PARAR/stop jump the queue: a motor key and PARAR touched almost together while the BLE thread is blocked (send retries) could start the key's motor after the PARAR, until that finger lifts. Same ordering since spec 008. Not fixed here (fixed in spec 017).
- Two races can stop both motors when only one of two fingers lifts (fails safe).
- A-33 (the box stops a motor as soon as its bit leaves the frame) is only modelled in the simulator.

## 2026-12-06 iter/017-parar-wins round 1
- core BedRemote.pressNow: if finger A's press (HEAD_UP) is queued or held and finger B taps FOOT_UP and lifts before the BLE thread runs B's press, bind() fails and controller.cancel() stops A as well. A's press does go out first, and the AC-77 test only requires that one frame. This fails safe and was already logged in the 016 pass.
- app BedViewModel/HoldKey: after PARAR, an old spent finger that slides off its key still triggers vm.stop("gesture"), which also stops a fresh hold by another finger. The spec lists 'slid off' as a stop, so it is consistent, but the owner may notice it.
- core TouchGuard.tapping(): a preset press with no raw event in progress counts as fresh (TalkBack rule). Safety for real touches therefore relies on Compose calling onClick synchronously inside dispatchTouchEvent, so a Compose upgrade that defers clicks would reopen AC-75 for presets.
- core WriteRetry: a stop landing between the mayMove check and the write cannot be caught. That frame goes out and the STOP follows right after.
- The diff range starts at 4b61b90 and includes specs 011-016. Those were read mainly where they touch the stop and press path.

## 2026-12-07 iter/018-test-gaps round 1
- checks/lib/control-lane.py start(): as the spec defines 'the current spec's work', a fast iter/901 branched from a RED, unsigned iter/900 is green, and checks/merge would carry 900's unsigned motor change into main. Merge could also check everything since main.
- checks/lib/control-lane.py why_not(): 'Status: approved' is searched in the whole spec text, so a draft that quotes that phrase anywhere counts as approved.
- checks/lib/test-guard.py: checks/ is excluded, so a small edit to checks/lib/core-tests.sh that skips tests is not seen as test configuration and needs no review in the fast lane if under 150 lines.
- proof/target.md Control paths: core/build.gradle.kts and app/build.gradle.kts are not listed, so source sets or dependencies of the control code can change without a physical spec.
- checks/mutation: an interrupted curl leaves a partial jar, and later runs fail the checksum until it is deleted by hand.

## 2026-12-07 iter/018-test-gaps round 3
- Prior blocker AC-87 (tests/controls.sh) is fixed: the missing 'd' is restored, so the core and app paths really are removed from the list. The new sed wrapper also fails the run when an in-place edit errors or changes nothing. Checked by reading only, not run.

## 2026-12-08 iter/019-parar-arrives round 1
- PararDelivery.attempt: when STOP and all-massage-off are accepted in the last ~105 ms, the closing STOP is scheduled at deadline-1 ms. A handler running 1 ms late lets it expire, so the screen shows "PARAR no llegó" although the two frames that matter were accepted (AC-91 edge; errs on the safe side).
- sim SimLink.setForeground(true) reconnects after 300 ms even during a longer dropLink/drop_ms fault, so pressing Home and coming back in hub test C1 ends the simulated drop early (simulator only).
- BedScreen hides msg_send_failed while pararNotArrived but does not clear it, so an old "No se pudo enviar la orden. Se detuvo todo." can reappear once PARAR arrives.

## 2026-12-08 iter/019-parar-arrives round 3
- tests/controls.sh:133: fixture number changed from 019 to 899 because the real specs/019-parar-arrives.md now collides with the generated specs/019-x.md; the assertion (red, "in the fast lane") is unchanged and the test is not weakened.

## 2026-12-09 iter/020-a06-ghost-touch round 1
- smoke.sh `untouched` only checks that state.json is missing. fake-adb writes that file on launch and tap, so a regression that ran `adb install`, `pm grant` or `force-stop` before refusing would still pass. AC-110 says nothing may be installed either.
- The guard only refuses models matching `SM-A065*`. If the same A06 ever reports a different model string (another regional variant, for example), it would get through. A-60 was measured on one phone, so that is acceptable for now.
- The guard runs before the keyguard check, so a locked A06 is refused with the ghost-touch message rather than the locked message. Both exit 2, and that order matches the spec.

## 2026-12-10 iter/022-betterleaks round 1
- checks/lib/no-signing-secrets.sh only catches Kotlin-DSL `storePassword = "…"`. It misses Groovy `storePassword 'x'` / `storePassword "x"` (no `=` or `(`, or single quotes), and tracked `android.injected.signing.*password=` properties. The repo has no Groovy Gradle files today, so the gap is latent.
- tests/secret-scan.sh sets BL=$(command -v betterleaks) with ~/.local/bin appended to the end of PATH. The history-scan check can therefore run a different betterleaks than the pinned one that ensure-betterleaks.sh returns; it should use that script's output.
- tests/secret-scan.sh's 'another betterleaks on PATH is not used' case stubs ensure-betterleaks.sh to exit 1, so it proves the hook ignores PATH. It does not test that ensure-betterleaks.sh rejects an off-version binary.
- ensure-betterleaks.sh matches `betterleaks version` output exactly to '1.10.1'. If the binary prints 'v1.10.1', every hook run re-downloads, which needs network on every commit.
- Spec 022 hazards H-10/H-11 still say 'Signed by the owner: pending'. The physical lane needs that signature before merge.
- The 'bed' signingConfig is left empty when the key is missing. AGP's validateSigning task may fail first with its own message instead of 'bed signing key missing'. tests/signing-build.sh H-11 would catch that.

## 2026-12-10 iter/022-betterleaks round 2
- tests/secret-scan.sh: the new loop's `git checkout -- app/build.gradle.kts` restores the file from the index, and the index still holds the literal keyPassword added by the case above. So both new 'signing guard refuses' cases return rc=1 even if the Groovy/injected-property regex is reverted. The tests are vacuous, though the guard itself does match both forms. The fix is to `git rm --cached`/reset build.gradle.kts to the clean version before the loop, and to grep the output for x.gradle or gradle.properties.
- no-signing-secrets.sh still misses Groovy `storePassword = 'x'` written without whitespace before a parenthesis, such as `storePassword('x')`. Actually `(` is covered. It does miss `keyAlias`-style passwords held in other property names, such as a custom `releasePassword=`. This is latent, and no such file exists.

## 2026-12-10 iter/022-betterleaks round 3
- tests/secret-scan.sh: the cleanup `git rm --cached -f app/x.gradle gradle.properties` aborts when one of the two paths is not tracked, so the index is not cleared. It still works because the next `git add -A` stages the deletion, but the line does nothing on both iterations.
- review-notes.md round-2 entry: its second bullet contradicts itself ('misses ... storePassword('x')' followed by 'Actually `(` is covered').

## 2026-12-10 iter/019-parar-arrives round 1
- BedViewModel.onLinkState: on CONNECTED, remote.onConnected(true) sends the remembered PARAR first, which calls onAllOff → shown.onAllOff(). Right after, massage.reset() and newMassageState() run and wipe that 'off' prediction. So after a PARAR that arrives on reconnect, the screen shows 'unknown' until the bed answers, not 'Apagado'. Not wrong, but the prediction is lost.
- PararDelivery.linkLost schedules its expiry with the scheduler's uptime, but deadline is measured on elapsedRealtime. If the phone sleeps, the timer fires late and 'PARAR no llegó' can switch on later than 10 s. Any attempt still checks `expired` against the elapsed clock, so nothing is sent after the 10 s.
- BedController.sendFrame turns StopRequested into stopNow(), and while PARAR is pending mayMove refuses every frame but PARAR's own. If any future path calls stopNow/send while PARAR is pending, the two would call each other without end. No current path does (cancel, press and add are guarded), but it is fragile.
- A massage key whose WriteRetry is under way when PARAR is touched now gets StopRequested, then stopNow sends a plain STOP before PARAR's own sequence. Harmless, just one extra STOP frame.

## 2026-12-10 iter/019-parar-arrives round 2
- tests/signing-build.sh: H-10 now runs only when the current branch name matches iter/022-*. That check belongs to spec 022 alone, so limiting it to that branch is right. Because the gate is the branch name, it is also skipped on a detached HEAD (CI) or on a renamed 022 branch, but nothing still relies on it there now that 022 is merged.
- There were no round-1 blockers to re-check. The fix only changed the test-script scoping and appended review notes, and neither adds a new blocker.

## 2026-12-10 iter/021-a06-target round 1
- H-5 is signed in specs/021-a06-target.md, but the 'Hazards (signed by the owner)' list in proof/target.md (H-1…) doesn't include it; the rule text is there but the hazard ID isn't.
- The spec says 'No code changes. Only proof/target.md changes', yet device/test/smoke.sh changed too. It is test-only: the adb-call log is stricter and the H-5 test names were updated. It weakens no check, since 'adb log empty' makes it fail if the log never gets written.
- The smoke.sh adb wrapper logs only if $FAKE_DIR exists; it does for every run because of the mkdir on line 15. A new run name added without mkdir would give a blind log. That case fails loudly through the getprop check and is not silent.

## 2026-12-10 iter/023-touch-evidence round 1
- touch-report.awk uses FNR == NR. If testrunner-monotonic.txt is empty (the logcat dump failed), every getevent line is read as part of the first file, so the report says 'NOT RECORDED (getevent.txt lists no input device)' and blames getevent, which was fine. It does not show 0 touches, but it points at the wrong file.
- fin[name] keeps only the last 'finished' time for a test name. If the same test name fails twice in one run, the first failure's window can stretch to the second run's end.
- With bash's & and no job control, adb shell -tt starts with stdin from /dev/null. Whether adb keeps the PTY session open after stdin EOF (adb.exe on Windows) is still unconfirmed (A-75); the hub follow-up should check getevent.txt is not cut short.

## 2026-12-10 iter/023-touch-evidence round 2
- Prior blocker AC-126 at device/lib/touch-report.awk:33 is fixed. The check is now `failed > nf`, and the report prints how many failed tests cannot be placed, including when some other failures are placed. The tlost case (nf=0) still matches 'touches cannot be placed', and a new smoke test covers 37 failed with 1 logged.
- checks/review now also treats device/test/ as a test directory for the fix-round gate. The comment says this matches checks/lib/spec-coverage.sh. It is a change to the review gate itself, not to the feature.

## 2026-12-13 iter/024-release-stop round 1
- BedViewModel/BedController: while the STOP is still retrying (up to 10 s), the SendFailed event already shows "No se pudo enviar la orden. Se detuvo todo." even though nothing has stopped yet. AC-129 only asks to hide it once "No se pudo parar" appears, so it is not a spec break, but the text claims a stop that has not happened yet.
- BedController KDoc line 38 still says "Any send failure cancels everything and makes one STOP attempt". Since spec 024 that STOP keeps retrying, so the doc no longer matches the code.
- BedController.sendFrame: when a motor frame is refused, the 10 s retry window is counted from that motor frame's first try, not from the follow-up STOP's own first try. That makes the window about 90 ms shorter, which stays inside INV-11's bound.
- Links.readyAt (sim) is set only on connect and reset on drop/pause. It does not reflect the end of a busy_ms period, so the phone test has to measure from busyUntil on its own, as the KDoc says.

## 2026-12-13 iter/024-release-stop round 2
- Round 1 had no blockers, so none carry over. The fix diff adds no new blockers.
- BedViewModel SendFailed now keeps the current message whenever `stopPending` is true. `stopPending` is `parar.pending`, so it is also true during a real PARAR retry. In that case "No se pudo enviar la orden. Se detuvo todo." is suppressed as well. That fits spec 019, which gives PARAR its own message.
- When the retried STOP is accepted, no "Se detuvo todo" message appears afterwards. A failed send while STOP is pending leaves no text on screen at all. The spec allows this, but it is a behaviour change the owner might notice.
