# Expected decoded state for every distinct reply in capture-massage-2026-12-01.log

Rules from status-format.md (hub, 2026-12-01): bytes 4-5 = seconds left (0 = off); byte 6 = mode;
byte 7 = head level; byte 8 = foot level; timer LED: 0 -> off, <=600 s -> 10, <=1200 s -> 20, else 30.
Hand-checked anchors: 0257=599 (ON, 10 min), 04af=1199 (20), 0707=1799 (30), 0000 = off; mode 01->02->03;
head 01 -> 03 -> 01 (HEAD+, HEAD+, HEAD-); foot 01 after ON from cold.

| reply hex | decoded summary |
|---|---|
| a50b0e0000000100000000000c00000000 | on=0 left=0 timer=0 mode=1 head=0 foot=0 |
| a50b0e0000000300000000000c00000000 | on=0 left=0 timer=0 mode=3 head=0 foot=0 |
| a50b0e0002410301010000000c00000000 | on=1 left=577 timer=10 mode=3 head=1 foot=1 |
| a50b0e0002430301010000000c00000000 | on=1 left=579 timer=10 mode=3 head=1 foot=1 |
| a50b0e0002450201010000000c00000000 | on=1 left=581 timer=10 mode=2 head=1 foot=1 |
| a50b0e0002450301010000000c00000000 | on=1 left=581 timer=10 mode=3 head=1 foot=1 |
| a50b0e0002470201010000000c00000000 | on=1 left=583 timer=10 mode=2 head=1 foot=1 |
| a50b0e0002480201010000000c00000000 | on=1 left=584 timer=10 mode=2 head=1 foot=1 |
| a50b0e0002490101010000000c00000000 | on=1 left=585 timer=10 mode=1 head=1 foot=1 |
| a50b0e00024b0101010000000c00000000 | on=1 left=587 timer=10 mode=1 head=1 foot=1 |
| a50b0e00024c0101010000000c00000000 | on=1 left=588 timer=10 mode=1 head=1 foot=1 |
| a50b0e00024d0101000000000c00000000 | on=1 left=589 timer=10 mode=1 head=1 foot=0 |
| a50b0e00024f0101000000000c00000000 | on=1 left=591 timer=10 mode=1 head=1 foot=0 |
| a50b0e0002500101000000000c00000000 | on=1 left=592 timer=10 mode=1 head=1 foot=0 |
| a50b0e0002510103000000000c00000000 | on=1 left=593 timer=10 mode=1 head=3 foot=0 |
| a50b0e0002530103000000000c00000000 | on=1 left=595 timer=10 mode=1 head=3 foot=0 |
| a50b0e0002550100010000000c00000000 | on=1 left=597 timer=10 mode=1 head=0 foot=1 |
| a50b0e0002550101000000000c00000000 | on=1 left=597 timer=10 mode=1 head=1 foot=0 |
| a50b0e0002550301010000000c00000000 | on=1 left=597 timer=10 mode=3 head=1 foot=1 |
| a50b0e0002570100010000000c00000000 | on=1 left=599 timer=10 mode=1 head=0 foot=1 |
| a50b0e0002570101000000000c00000000 | on=1 left=599 timer=10 mode=1 head=1 foot=0 |
| a50b0e0002570301010000000c00000000 | on=1 left=599 timer=10 mode=3 head=1 foot=1 |
| a50b0e0004ad0100010000000c00000000 | on=1 left=1197 timer=20 mode=1 head=0 foot=1 |
| a50b0e0004af0100010000000c00000000 | on=1 left=1199 timer=20 mode=1 head=0 foot=1 |
| a50b0e0007040100010000000c00000000 | on=1 left=1796 timer=30 mode=1 head=0 foot=1 |
| a50b0e0007060100010000000c00000000 | on=1 left=1798 timer=30 mode=1 head=0 foot=1 |
| a50b0e0007070100010000000c00000000 | on=1 left=1799 timer=30 mode=1 head=0 foot=1 |
