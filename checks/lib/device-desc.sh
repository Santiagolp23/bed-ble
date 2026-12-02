#!/usr/bin/env bash
# The device test (device/a06-test.sh) finds keys by content-desc and reads screen words. If someone
# changes that copy in strings.xml, the device tier breaks on the phone; catch it here instead.
set -uo pipefail
cd "$(dirname "$0")/../.."
exec python3 -I - <<'PY'
import re, sys, pathlib, xml.etree.ElementTree as ET
xml = {e.get("name"): "".join(e.itertext()).replace("\\'", "'").replace('\\"', '"')
       for e in ET.parse("app/src/main/res/values/strings.xml").getroot() if e.tag == "string"}
values = set(xml.values())
err = []
script = pathlib.Path("device/a06-test.sh").read_text()
for name, val in re.findall(r'^(DESC_[A-Z_]+|TEXT_[A-Z_]+)="([^"]+)"', script, re.M):
    if val not in values:
        err.append(f"device/a06-test.sh {name}='{val}' is not a string in strings.xml")
hold = pathlib.Path("device/a06-hold.sh").read_text()
for name, val in re.findall(r'\[([A-Z_]+)\]="([^"]+)"', hold):
    if val not in values:
        err.append(f"device/a06-hold.sh [{name}]='{val}' is not a string in strings.xml")
if 'text="SIMULADO"' in hold and xml.get("sim_label") != "SIMULADO":
    err.append("sim_label must be 'SIMULADO' (device/a06-hold.sh checks the screen for it)")
# Words the script greps on screen.
for key, want in [("massage_state_on", "encendido"), ("massage_state_off", "apagado")]:
    if xml.get(key) != want:
        err.append(f"{key} must be '{want}' (device test greps it); is '{xml.get(key)}'")
if not xml.get("massage_left", "").startswith("quedan %1$d min"):
    err.append("massage_left must read 'quedan %1$d min' (device test greps 'quedan N min')")
print("\n".join(err) or "device test strings in sync"); sys.exit(1 if err else 0)
PY
