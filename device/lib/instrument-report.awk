# Turns `am instrument -r` raw output into a JUnit XML (-v xml=path) and a PASS/FAIL summary on stdout.
# Raw format (AndroidJUnitRunner): blocks of "INSTRUMENTATION_STATUS: key=value" lines (values such as the
# stack trace may span lines) closed by "INSTRUMENTATION_STATUS_CODE: n": 1 started, 0 passed, -1 error,
# -2 failed, -3 ignored, -4 assumption failed. A crash shows "INSTRUMENTATION_FAILED" / "INSTRUMENTATION_RESULT".
function esc(s) { gsub(/&/, "\\&amp;", s); gsub(/</, "\\&lt;", s); gsub(/>/, "\\&gt;", s); gsub(/"/, "\\&quot;", s); return s }
/^INSTRUMENTATION_STATUS: / {
  # the value starts after "INSTRUMENTATION_STATUS: " (24 characters)
  kv = substr($0, 25); k = kv; sub(/=.*/, "", k); v = kv; sub(/^[^=]*=/, "", v)
  cur[k] = v; last = k; next
}
/^INSTRUMENTATION_STATUS_CODE: / {
  code = $2 + 0
  if (code != 1) {
    n++; cls[n] = cur["class"]; name[n] = cur["test"]; res[n] = code; stack[n] = cur["stack"]
    if (code == 0) pass++; else if (code == -3 || code == -4) skip++; else fail++
  }
  delete cur; last = ""; next
}
/^INSTRUMENTATION_(RESULT|FAILED|CODE)/ { tail = tail $0 "\n"; if ($0 == "INSTRUMENTATION_CODE: -1") ended = 1; if ($0 ~ /FAILED|shortMsg|Process crashed/) crashed = 1; next }
last != "" { cur[last] = cur[last] "\n" $0; next }
END {
  printf "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<testsuite name=\"bed-sim-on-device\" tests=\"%d\" failures=\"%d\" skipped=\"%d\">\n", n, fail, skip > xml
  for (i = 1; i <= n; i++) {
    printf "  <testcase classname=\"%s\" name=\"%s\">", esc(cls[i]), esc(name[i]) > xml
    if (res[i] == -1 || res[i] == -2) printf "<failure>%s</failure>", esc(stack[i]) > xml
    if (res[i] == -3 || res[i] == -4) printf "<skipped/>" > xml
    printf "</testcase>\n" > xml
  }
  printf "</testsuite>\n" > xml
  for (i = 1; i <= n; i++) if (res[i] == -1 || res[i] == -2) {
    s = stack[i]; sub(/\n.*/, "", s)
    printf "FAIL %s.%s\n     %s\n", cls[i], name[i], s
  }
  printf "tests: %d  passed: %d  failed: %d  skipped: %d\n", n, pass, fail, skip
  if (!ended) crashed = 1  # no normal end (cable pulled, process killed): never a PASS (spec 016 AC-73)
  if (crashed) printf "instrumentation crashed or was cut short:\n%s", tail
  if (n > 0 && fail == 0 && !crashed) print "RESULT: PASS"; else print "RESULT: FAIL"
}
