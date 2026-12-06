#!/usr/bin/env bash
# Under `set -o pipefail`, `cmd | grep -q x` is FALSE when x matches early in a long output: grep -q exits at the
# first match, cmd gets SIGPIPE, the pipeline fails. Hub 0.1.77: with the real 1066-line `dumpsys window` the lock
# check never refused a locked phone. Use `| grep x >/dev/null` (reads everything) or grep a variable/file.
set -uo pipefail
cd "$(dirname "$0")/../.."
HITS=$(grep -lE 'set -[a-z]*o pipefail|set -o pipefail' $(git ls-files '*.sh' 'device/*' 'checks/*') 2>/dev/null |
  sort -u | grep -vx 'checks/lib/no-pipe-grep-q.sh' | xargs -r grep -nE '\|[[:space:]]*grep[[:space:]]+(-[a-zA-Z]*q|--quiet)')
[[ -z $HITS ]] && exit 0
echo "$HITS"; echo "Under pipefail, '| grep -q' fails on SIGPIPE: use '| grep PATTERN >/dev/null'."; exit 1
