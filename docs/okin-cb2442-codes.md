# Okin CB2442 bed: BLE command codes (captured 2026-12-01 from the official app's own traffic)

Device: advertised name `Smartbed000000000`, MAC 00:11:22:33:44:55. No pairing, no PIN.
Service Nordic UART `6e400001-b5a3-f393-e0a9-e50e24dcca9e`; write char `6e400002-...` (ATT handle 0x10),
write WITHOUT response. The app also enables notify on 0x13 (`0100`) and sends `00b0` (status query) after massage keys.

## Timing (as the official app does it)
- Motors (hold buttons): send the frame every ~305 ms while held, then STOP `05020000000000` ~200 ms after release.
  A single frame does nothing visible.
- Presets, light, memory, massage: one frame, then STOP ~105 ms later. Sending the same preset again stops it mid-travel.

## Codes (7 bytes, hex)
| Button | Frame |
|---|---|
| STOP | 05020000000000 |
| HEAD up / down | 05020000000100 / 05020000000200 |
| FOOT up / down | 05020000000400 / 05020000000800 |
| HEAD+FOOT up / down | 05020000000500 / 05020000000a00 |
| HEADTILT up / down | 05020000001000 / 05020000002000 |
| FLAT | 05020800000000 |
| ZERO-G | 05020000100000 |
| LOUNGE | 05020000200000 |
| TV/PC | 05020000400000 |
| ANTI-SNORE | 05020000800000 |
| MEMORY (recall, app button) | 05020001000000 |
| LIGHT toggle | 05020002000000 |
| MASSAGE on/off | 05020000010000 |
| MASSAGE timer (cycles 10/20/30 min) | 05020000020000 |
| MASSAGE head + / - | 05020000080000 / 05020080000000 |
| MASSAGE foot + / - | 05020000040000 / 05020100000000 |
| MASSAGE mode next / prev | 05021000000000 / 05020400000000 |

Lumbar: the user's bed has no lumbar motor (not captured).
Protocol matches ha-adjustable-bed "SmartBed / CB24" (docs/beds/smartbed.md); headtilt and massage frames confirmed here.

## Not captured from this box yet (used by the app, see spec 002)
| What | Frame | Source / status |
|---|---|---|
| ALL MASSAGE OFF (absolute, not a toggle) | 05020200000000 | ha-adjustable-bed CB24 "all massage off" (key 0x02000000), confirmed by Lucid L600 / Amada owners. Unverified on CB2442: PARAR sends it. |
| STATUS QUERY | 00b0 | Official app sends it after massage keys; replies on 6e400003. Reply format unknown: app logs them (logcat tag `BedNotify`). |

## Memory save (research, spec 014, 2026-12-05; not tried)
- No save frame in our captures; the app's MEMORY key is recall only (`05020001000000`).
- ha-adjustable-bed lists no save frame for the CB24 family: "a 5.2 s hold is the receiver's save gesture", and
  repeating recall for saves is "unverified". It also lists a 2nd memory recall `05020004000000`.
  [source: https://raw.githubusercontent.com/kristofferR/ha-adjustable-bed/main/docs/beds/smartbed.md]
- Whether holding recall 5.2 s saves on this box: [assumption], untried (it would overwrite the stored position).
