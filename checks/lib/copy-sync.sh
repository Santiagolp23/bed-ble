#!/usr/bin/env bash
# Every string in app/src/main/res/values/strings.xml must appear in COPY.md as a row
# "| `key` | text |" with the same text, and COPY.md must not list keys that no longer exist.
# COPY.md is the owner's view of all UI text; this keeps it from drifting.
set -uo pipefail
cd "$(dirname "$0")/../.."
exec python3 -I - <<'PY'
import re, sys, xml.etree.ElementTree as ET, pathlib
res = pathlib.Path("app/src/main/res/values/strings.xml")
if not res.exists(): print("missing", res); sys.exit(1)
def norm(t): return re.sub(r"\s+", " ", t.replace("\\'", "'").replace('\\"', '"')).strip()
xml = {e.get("name"): norm("".join(e.itertext())) for e in ET.parse(res).getroot() if e.tag == "string"}
copy = {}
for line in pathlib.Path("COPY.md").read_text().splitlines():
    m = re.match(r"^\|\s*`([a-z0-9_]+)`\s*\|\s*(.*?)\s*\|\s*$", line)
    if m: copy[m.group(1)] = norm(m.group(2).replace("\\|", "|"))
err = [f"{k}: in strings.xml but not in COPY.md" for k in xml if k not in copy]
err += [f"{k}: in COPY.md but not in strings.xml" for k in copy if k not in xml]
err += [f"{k}: text differs\n  xml:  {xml[k]}\n  copy: {copy[k]}" for k in xml if k in copy and xml[k] != copy[k]]
print("\n".join(err) or f"{len(xml)} strings in sync"); sys.exit(1 if err else 0)
PY
