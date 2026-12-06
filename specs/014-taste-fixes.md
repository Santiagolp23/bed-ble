# Spec 014: taste fixes (presets, Temporizador, one-line labels)

> Owner: Santi · Status: approved · Date: 2026-12-05
> Approved by the hub (low-risk, ADR 0019). Base: `iter/013-percent-two-keys` (v0.1.70, hub test 0.1.68 ENTREGAR CON
> NOTAS). Owner said yes on 2026-12-05 to the pending taste notes 1-5. No other features. The real bed is not touched.

## 0. Owner summary
- "Lounge" and "TV/PC" now look like the other preset keys: same height, bold text, same size.
- "Temporizador" looks dimmed while massage is off, with the hint "enciende el masaje" under it. The bed ignores the
  timer key while massage is off (the remote's TIMER key does the same), so a tap still changes nothing.
- "Gravedad cero" stays on one line at font size 0.9, 1.0 and 1.3: a label that does not fit gets a little smaller
  instead of wrapping. Same rule for every label on the screen. The wording does not change.
- "Inclinar" still shows no number: in every reply we have from your bed there is no tilt position (details in
  section 9). Nothing is invented.
- Saving a memory position: there is no separate "save" code for this bed. Other apps for this bed family save by
  holding Memory down for about 5 s. That was not built and not tried (section 9).

## 1. Problem and user
- **Who**: the owner, in bed, phone at font 0.9 (A06) or larger.
- **Job**: read and use every key at a glance.
- **Why now**: hub test 0.1.68 notes plus the owner's earlier taste notes, approved 2026-12-05.

## 2. Scope
- **In**: preset row look (Lounge, TV/PC), Temporizador look while massage is off, one-line labels (auto-size),
  JVM UI tests + the phone's ScreenTest, before/after screenshots, research notes 1 and 5.
- **Out**: any change to frames, timing or safety logic; the real bed; a tilt position; a memory-save key; wording
  changes beyond the one new hint string.

## 3. Risk lane
- [x] **Fast lane** (reversible, no money/auth/personal data). UI only; no motor logic touched.

## 4. Acceptance criteria

### AC-62: Lounge and TV/PC look like the other presets
- **GIVEN** the connected screen at fonts 0.9, 1.0 and 1.3
- **THEN** `key_LOUNGE` and `key_TV_PC` are as tall as `key_ZERO_G`, `key_FLAT` and `key_ANTI_SNORE` (±1 px), and
  their labels are bold (`FontWeight.Bold`) with the same font size as "Plana" (15 sp before any auto-size).

### AC-63: Temporizador while massage is off
- **GIVEN** the shown massage state is off (`MassageStatus.on == false`)
- **THEN** `key_MASSAGE_TIMER` is drawn dimmed (alpha 0.35, the disabled look), shows the hint `massage_timer_needs_on`
  under "Temporizador" (tag `massage_timer_hint`), and its state description is that hint.
- **WHEN** it is tapped **THEN** `MASSAGE_TIMER` is still sent (A-37).
- **GIVEN** massage on, or the state unknown (`on == null`) **THEN** no hint, full look (as in spec 004/011).

### AC-64: Every label on one line at fonts 0.9 / 1.0 / 1.3
- **GIVEN** the connected screen, massage off and massage on with the longest texts (`LONGEST_MASSAGE`), at fonts
  0.9, 1.0 and 1.3 (JVM: 360×800 dp and 411×840 dp; phone: the A06's own screen)
- **THEN** every text on the screen is laid out on exactly one line, nothing is cut (AC-45 check) and no word is split;
  the shown text equals the string in `strings.xml` (no wording change). "Gravedad cero" is the known case (hub 0.1.68,
  font 1.3: two lines).
- A label that would not fit is drawn smaller, never below 10 sp (A-38).
- Phone: `ScreenTest` runs the same one-line check (`wrappedTexts`, shared testkit) at 0.9 / 1.0 / 1.3.

## 4a. Test interface
- `dev.santi.bed.testkit.wrappedTexts(provider): List<String>` (app/src/sharedTest): texts laid out on more than one
  line, measured like `cutTexts`.
- Tags: `key_<CMD>` as today; `massage_timer_hint` (new).
- `R.string.massage_timer_needs_on`.
- Screenshots: `TasteShotsTest` writes `proof/screenshots/s014-<massage-off|massage-on>-font<scale>.png`.

## 5. Invariants
- none new (no logic beyond layout).

**Rules touched:** none

## 6. User-facing strings (owner owns them)
| key | text |
|-----|------|
| `massage_timer_needs_on` | enciende el masaje |

## 7. Thresholds
| where | value | tag | effect |
|---|---|---|---|
| smallest auto-sized label | 10 sp | [assumption] readable on the A06 at arm's length | test fails below it (owner taste item A-38) |
| dimmed key alpha | 0.35 | same as a disabled key today (`KeyBox`) | display only |

## 7a. Assumptions
- ✅ A-37: Temporizador still sends its code while massage is off; the bed leaves it unchanged (spec 004:
  "when off: unchanged"; the remote's TIMER does the same). Only the look and the hint change. Taste item for the
  owner; the other option (a tap turns massage on at 10 min) is an app-only behaviour the remote does not have.
- ✅ A-38: a label that does not fit shrinks to fit one line (min 10 sp) instead of wrapping, so at font 1.3
  "Gravedad cero" is a bit smaller than "Plana". Taste item.

## 8. Owner test
1. Hub: `a06-sim-test.sh --class dev.santi.bed.sim.ScreenTest` → PASS at 0.9 / 1.0 / 1.3.
2. Owner (sim app): Lounge / TV/PC look like Plana; with massage off Temporizador is dimmed with "enciende el
   masaje"; turn massage on → normal; set font 1.3 → "Gravedad cero" on one line.

## 9. Research (no code)
- **Tilt position (note 1)**: none in the status reply. Bytes 9-10 = head, 11-12 = foot
  [source: /mnt/shared/bed/status-format.md]; bytes 13-16 were `00000000` in every one of 13 589 replies logged
  under /mnt/shared/bed/ [measured: n=13589, grep of `rx=a50b…` in all captures and device-proof logcats],
  including the replies after 11 real-bed Inclinar holds of 1-2 s (device-proof 0.1.29 logcat, v0.1.29-0.1.34)
  [measured: n=11]. Not proven: whether the tilt motor moved in those holds (nobody watched). To be sure: a 10 s
  Inclinar hold on the real bed with the reply logged (owner OK, ~5 min).
- **Memory save (note 5)**: no save code in our captures or `docs/okin-cb2442-codes.md` (only recall
  `05020001000000`). ha-adjustable-bed lists no save frame for the CB24 family; it says "a 5.2 s hold is the
  receiver's save gesture" and that saving by repeating recall is "unverified"; it lists a 2nd memory recall
  `05020004000000` [source: https://raw.githubusercontent.com/kristofferR/ha-adjustable-bed/main/docs/beds/smartbed.md].
  Whether a 5.2 s held recall saves on this box: [assumption], untried; risky to try (it overwrites the stored
  position).
