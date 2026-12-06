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

## Update 21:42 (hub, real bed, owner watching)
- Bytes 9-10 = HEAD position, bytes 11-12 = FOOT position, big-endian (flat: head 0x0000, foot 0x000c).
  ZERO_G → after 0.9 s head 0x49 foot 0x49, after 1.4 s 0x77/0x76; PARAR → stays 0x77/0x76 for 3.5 s.
- Q1 ANSWERED: PARAR (STOP + ALL_MASSAGE_OFF + STOP) stops a running preset mid-travel. Owner saw it stop half-way.
- Massage mode reported 2 here (byte 6) while massage off.
Raw: D:\shared\bed\capture-preset-stop-2026-12-01.log

## Tilt position (spec 014 research, 2026-12-05)
- None seen. Bytes 13-16 were `00000000` in all 13 589 replies under /mnt/shared/bed/, incl. after 11 real-bed
  Inclinar holds of 1-2 s (device-proof 0.1.29 / 0.1.34 logcats) [measured: n=13589 replies, n=11 holds]. Not proven
  that the tilt motor moved during those holds. To settle: a 10 s Inclinar hold on the real bed with replies logged.
