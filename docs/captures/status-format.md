# CB2442 status reply (decoded by the hub from a real capture on 2026-12-01; raw log: capture-massage-2026-12-01.log)
Query: write `00b0`. Reply on notify (6e400003), 17 bytes, e.g. `a5 0b 0e 00 | 02 57 | 01 | 00 | 01 | 00 00 00 0c 00 00 00 00`
| byte | meaning | evidence |
|---|---|---|
| 0-3 | header `a50b0e00` | constant |
| 4-5 | massage time remaining, seconds, big-endian; 0 = massage off | ON → 0x0257=599 (10 min), TIMER → 0x04af=1199 (20 min), TIMER → 0x0707=1799 (30 min), TIMER → 0x0000 (off); counts down 2 per 2 s |
| 6 | massage mode 1..3 (kept while off) | 01 → MODE_NEXT 02 → 03 |
| 7 | head massage intensity (0 = off) | HEAD+ 01, HEAD+ 03, HEAD- 01 (steps seen: 0,1,3; maybe 0..3 with 2 skipped or a 1/3 scale; show as level, don't assume max) |
| 8 | foot massage intensity | ON from cold → foot 01 head 00; FOOT+ → 01 |
| 11 | 0x0c constant in all samples (unknown) | |
Facts: TIMER cycles 10 → 20 → 30 → OFF (massage stops); pressing HEAD+ while off starts massage at 10 min.
`05020200000000` (ALL_MASSAGE_OFF) confirmed: massage on (0257) → off (0000) in one press; pressing again keeps it off.
Latency: write → reply ~40-130 ms; tap → write ~110 ms (incl. adb log overhead).

## Update 2026-12-01 (device run of v0.1.29 on the A06, `device/test/fixtures/a06-v0.1.29-logcat.txt`)
- Byte 6 (mode) is NOT limited to 1..3: MODE_NEXT from 3 gave 4 (`a50b0e00023d0401010000000c00000000`).
  The range is unknown; the app shows "Modo N" and accepts any value.
- The bed sometimes sends the same reply twice for one query (e.g. 20:10:28.764 in the first capture).
