# Per-hold evidence from the sim run's logcat (-v epoch): for each HoldTest case, how many motor frames the
# simulated bed received, over what span, and when the STOP after the hold came. Expect span ~= hold length
# (29.7 s for the 30 s cap). Input lines: "<epoch> <pid> <tid> I <Tag><pad>: <msg>".
{ sub(/\r$/, "") }
/ TestRunner *: started: hold\[/ {
  flush(); name = $0; sub(/.*hold\[B1 AC-34 hold /, "", name); sub(/\].*/, "", name)
  split(name, p, " "); cmd = p[1]; secs = p[2]; tap = 0; first = 0; last = 0; n = 0; stop = 0; next
}
/ TestRunner *: started: / { flush(); cmd = ""; next }
cmd != "" && / BedUi *: tap=/ { if ($0 ~ ("tap=" cmd "$")) tap = $1; next }
cmd != "" && / BedSim *: rx / {
  m = $0; sub(/.* BedSim *: rx /, "", m); split(m, w, " ")
  if (w[1] == cmd && tap) { if (!first) first = $1; last = $1; n++ }
  else if (w[1] == "STOP" && first && !stop) stop = $1
}
function flush() {
  if (cmd == "") return
  printf "  %-10s %4s  frames %3d  span %6.2f s  STOP %+.2f s after last frame\n", cmd, secs, n, last - first, stop ? stop - last : 0
}
END { flush() }
