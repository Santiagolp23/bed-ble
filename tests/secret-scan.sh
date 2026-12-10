#!/usr/bin/env bash
# Spec 022 AC-120 AC-121 AC-122 AC-123. Self-test of this project's secret scan (from the template-lab kit, ADR 0063): a scanner or config swap must never
# silently lose coverage.
# Generates fake secrets at runtime (nothing secret-shaped is committed in this file), stages each one alone in a
# throwaway repo and runs this project's real .githooks/pre-commit: every secret must block, every decoy must pass.
# Also checks the full-history scan (checks/full's command) and that a missing scanner blocks with its own message.
# KIT_DIR=<copy of this project> tests that copy instead (used to prove the test can fail).
set -uo pipefail
SRC="${KIT_DIR:-$(cd "$(dirname "$0")/.." && pwd)}"
REPO="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck disable=SC2046
unset $(git rev-parse --local-env-vars)
export PATH="$PATH:$HOME/.local/bin"
BL=$("$SRC/checks/lib/ensure-betterleaks.sh") || { echo "FAIL betterleaks not available"; exit 1; }   # the pinned one
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
export HOME="$T/home" GIT_CONFIG_NOSYSTEM=1; mkdir -p "$HOME"
git config --global user.email t@t; git config --global user.name t; git config --global init.defaultBranch main
FAIL=0; ok() { if eval "$2"; then echo "ok   $1"; else echo "FAIL $1"; FAIL=1; [[ -f $T/out ]] && sed 's/^/     | /' "$T/out"; fi; }

P="$T/proj"; mkdir -p "$P/checks/lib"; git -C "$P" init -q
cp -r "$SRC/.githooks" "$P/"; cp "$SRC/.gitleaks.toml" "$P/"; cp "$SRC/checks/lib/ensure-betterleaks.sh" "$P/checks/lib/"
git -C "$P" add -A; git -C "$P" commit -qm kit --no-verify   # the kit itself, before the hook is wired
git -C "$P" config core.hooksPath .githooks

# Cases: "<secret|decoy><TAB><name><TAB><file>". Prefixes are split so no literal token sits in this repo.
python3 -I - "$P" "$T/values" > "$T/cases" <<'PY'
import os, secrets, string, sys, zlib
root = sys.argv[1]
values = open(sys.argv[2], "w")
AZ = string.ascii_letters + string.digits
def r(n, a=AZ): return "".join(secrets.choice(a) for _ in range(n))
B62 = string.digits + string.ascii_uppercase + string.ascii_lowercase
def b62(n, w):
    s = ""
    while n: n, k = divmod(n, 62); s = B62[k] + s
    return s.rjust(w, "0")
def gh(prefix):  # 30 random + base62(crc32) checksum, like real GitHub tokens
    body = r(30); return keep(prefix + body + b62(zlib.crc32(body.encode()) & 0xffffffff, 6))
def pw(): return keep(r(14) + "-" + r(8))
AKIA, GHP, XOXB = "AK" + "IA", "gh" + "p_", "xo" + "xb-"
DBPW = "DB_" + "PASS" + "WORD"   # split: this source must pass the kit's own pre-commit
def keep(v): values.write(v + "\n"); return v
def aws_secret(): return keep(r(40, AZ + "/+"))
pem = "PRIVATE" + " KEY"
body = "\n".join(r(64, AZ + "+/") for _ in range(12))
cases = [
  ("secret", "aws key id + secret key (ini)", "config/aws.ini",
   f"[default]\naws_access_key_id = {AKIA}{r(16, string.ascii_uppercase + '234567')}\naws_secret_access_key = {aws_secret()}\n"),
  ("secret", "aws secret access key alone (.env)", ".env.prod", f"AWS_SECRET_ACCESS_KEY={aws_secret()}\n"),
  ("secret", "aws secret access key alone (python)", "src/storage.py",
   f"import boto3\ns3 = boto3.client('s3', aws_secret_access_key=\"{aws_secret()}\")\n"),
  ("secret", "aws key id alone", "deploy/vars.yml", f"aws_key_id: {AKIA}{r(16, string.ascii_uppercase + '234567')}\n"),
  ("secret", "github PAT", "scripts/release.sh", f"#!/bin/sh\nexport GH_TOKEN={gh(GHP)}\n"),
  ("secret", "slack bot token", "src/notify.js",
   f"const token = '{XOXB}{r(12, string.digits)}-{r(13, string.digits)}-{r(24)}';\n"),
  ("secret", "private key", "deploy/server.pem", f"-----BEGIN RSA {pem}-----\n{body}\n-----END RSA {pem}-----\n"),
  ("secret", "generic password in .env", ".env", f"DB_HOST=db.internal\n{DBPW}={pw()}\n"),
  ("secret", "postgres connection string", "src/db.py", f'DSN = "postgresql://app_rw:{pw()}@db.prod.internal:5432/orders"\n'),
  ("secret", "mysql connection string", "config/db.yml", f"url: mysql://report:{pw()}@10.0.3.7:3306/sales\n"),
  ("decoy", "AWS documentation example pair", "README.md",
   "aws_access_key_id = " + AKIA + "IOSFODNN7EXAMPLE\naws_secret_access_key" + " = " + "wJalrXUtnFEMI/K7MDENG/bPxRfiCY" + "EXAMPLEKEY\n"),
  ("decoy", "env var references", "config/app.yaml",
   "db:\n  password: ${DB_PASSWORD}\naws_secret_access_key: ${AWS_SECRET_ACCESS_KEY}\n"),
  ("decoy", "placeholders in .env.example", ".env.example",
   "GH_TOKEN=" + GHP + "X" * 36 + "\n" + DBPW + "=<your-password-here>\nAWS_SECRET_ACCESS_KEY=\n"),
  ("decoy", "user:password@localhost (docs example)", "src/settings.py", 'DATABASE_URL = "postgres://user:password@localhost:5432/mydb"\n'),
  ("decoy", "user:pass@ in docs", "docs/proxies.md", "Use `https://user:pass@proxy.example.com:3128` as the proxy URL.\n"),
  ("decoy", "user:pass@ in tests", "tests/test_urls.py",
   'def test_auth():\n    assert split("http://user:pass@host.test/a") == ("user", "pass")\n'),
  ("decoy", '"password": "password" fixture', "tests/fixtures/users.json", '{\n  "username": "alice",\n  "password": "password"\n}\n'),
  ("decoy", "uuid, sha256, git sha", "CHANGELOG.md",
   "- id 3f2b8c1e-9a4d-4e7b-b1c2-6d8e0f9a1b2c\n- sha256 e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\n"
   "- commit 9fceb02d0ae598e95dc970b74767f19372d61af8\n"),
]
for kind, name, path, text in cases:
    full = os.path.join(root, path); os.makedirs(os.path.dirname(full), exist_ok=True)
    with open(full, "w") as f: f.write(text)
    print(f"{kind}\t{name}\t{path}")
PY
ok "case generator ran" '[[ -s $T/cases ]]'
cp "$T/cases" "$T/out"
ok "covers the agreed kinds (>= 10 secrets, >= 5 decoys)" '(( $(grep -c ^secret "$T/cases") >= 10 && $(grep -c ^decoy "$T/cases") >= 5 ))'

# pre-commit: each case staged alone, through the real hook (git runs it)
while IFS=$'\t' read -r kind name file; do
  git -C "$P" add -- "$file"
  if git -C "$P" commit -qm "$name" > "$T/out" 2>&1; then rc=0; else rc=1; fi
  cat "$T/out" >> "$T/all"
  if [[ $kind == secret ]]; then
    ok "pre-commit blocks: $name" '((rc == 1)) && grep -q "found a secret" "$T/out"'
  else
    ok "pre-commit lets through: $name" '((rc == 0))'
  fi
  ((rc == 0)) || git -C "$P" reset -q -- "$file"   # a blocked case must not leak into the next commit
done < "$T/cases"
cp "$T/all" "$T/out"
ok "the hook never prints a secret value (--redact)" '[[ -s $T/values ]] && ! grep -qFf "$T/values" "$T/all"'

# full history (checks/full's command): commit all secrets bypassing the hook, then delete them
H="$T/hist"; cp -r "$P" "$H"; git -C "$H" add -A; git -C "$H" commit -qm leak --no-verify
git -C "$H" rm -rq -- $(grep ^secret "$T/cases" | cut -f3); git -C "$H" commit -qm cleanup --no-verify
(cd "$H" && "$BL" git --redact --no-banner --config .gitleaks.toml -f json -r "$T/hist.json" .) > "$T/out" 2>&1
while IFS=$'\t' read -r kind name file; do
  n=$(jq --arg f "$file" '[.[] | select(.File == $f)] | length' "$T/hist.json")
  if [[ $kind == secret ]]; then ok "history scan finds deleted: $name" '((n > 0))'
  else ok "history scan ignores: $name" '((n == 0))'; fi
done < "$T/cases"
ok "AWS secret keys are reported by their own rule" \
  '(( $(jq "[.[] | select(.RuleID == \"kit-aws-secret-access-key\")] | length" "$T/hist.json") >= 3 ))'

# missing scanner: blocks with its own message, not as "secret found" (ADR 0010)
printf '#!/usr/bin/env bash\nexit 1\n' > "$P/checks/lib/ensure-betterleaks.sh"
mkdir "$T/bin"; IFS=: read -ra DIRS <<<"$PATH"
for dir in "${DIRS[@]}"; do for f in "$dir"/*; do [[ -x $f && ${f##*/} != betterleaks ]] && ln -s "$f" "$T/bin/" 2>/dev/null; done; done
echo "harmless" > "$P/notes.txt"; git -C "$P" add notes.txt
PATH="$T/bin" git -C "$P" commit -qm notes > "$T/out" 2>&1; rc=$?
ok "missing scanner: commit blocked with 'not installed'" '((rc != 0)) && grep -q "betterleaks is not installed" "$T/out" && ! grep -q "found a secret" "$T/out"'
mkdir "$T/stray"; printf '#!/bin/sh\nexit 0\n' > "$T/stray/betterleaks"; chmod +x "$T/stray/betterleaks"
PATH="$T/stray:$T/bin" git -C "$P" commit -qm notes > "$T/out" 2>&1; rc=$?
ok "pinned install failed: another betterleaks on PATH is not used" '((rc != 0)) && grep -q "betterleaks is not installed" "$T/out"'

# AC-123: the signing key and its passwords stay out of the repo (checks/lib/no-signing-secrets.sh, in checks/fast)
S="$T/sign"; mkdir -p "$S/checks/lib" "$S/app"; git -C "$S" init -q
cp "$SRC/checks/lib/no-signing-secrets.sh" "$S/checks/lib/"
printf 'signingConfigs { create("bed") { store%s = props.getProperty("x") } }\n' Password > "$S/app/build.gradle.kts"
git -C "$S" add -A; "$S/checks/lib/no-signing-secrets.sh" > "$T/out" 2>&1; rc=$?
ok "AC-123 signing guard passes a repo that reads passwords from properties" '((rc == 0))'
printf 'x' > "$S/app/release.jks"; git -C "$S" add -f app/release.jks
"$S/checks/lib/no-signing-secrets.sh" > "$T/out" 2>&1; rc=$?
ok "AC-123 signing guard refuses a tracked keystore" '((rc == 1)) && grep -q "tracked keystore" "$T/out"'
git -C "$S" rm -q --cached app/release.jks; rm -f "$S/app/release.jks"
printf '    keyPassword = "%s"\n' "$(python3 -I -c 'import secrets;print(secrets.token_hex(8))')" >> "$S/app/build.gradle.kts"
git -C "$S" add -A; "$S/checks/lib/no-signing-secrets.sh" > "$T/out" 2>&1; rc=$?
ok "AC-123 signing guard refuses a literal signing password" '((rc == 1)) && grep -q "literal signing password" "$T/out"'
printf 'signingConfigs { create("bed") { store%s = props.getProperty("x") } }\n' Password > "$S/app/build.gradle.kts"
git -C "$S" add -A; "$S/checks/lib/no-signing-secrets.sh" > "$T/out" 2>&1; rc=$?
ok "AC-123 signing guard: clean again before the Groovy/properties cases" '((rc == 0))'
for line in "    store%s '%s'" "android.injected.signing.store.%s=%s"; do
  printf "$line\n" Password "$(python3 -I -c 'import secrets;print(secrets.token_hex(8))')" > "$S/app/x.gradle"
  [[ $line == android* ]] && mv "$S/app/x.gradle" "$S/gradle.properties"
  git -C "$S" add -A; "$S/checks/lib/no-signing-secrets.sh" > "$T/out" 2>&1; rc=$?
  ok "AC-123 signing guard refuses: ${line%%%*}…" '((rc == 1)) && grep -E "x\.gradle|gradle\.properties" "$T/out" >/dev/null'
  git -C "$S" rm -q --cached -f app/x.gradle gradle.properties 2>/dev/null; rm -f "$S/app/x.gradle" "$S/gradle.properties"
done
ok "AC-123 this repo tracks no keystore and no literal signing password" '"$SRC/checks/lib/no-signing-secrets.sh" > "$T/out" 2>&1'

# This file must pass the kit's own pre-commit (the generator splits every secret-shaped literal)
"$BL" dir --redact --no-banner --config "$SRC/.gitleaks.toml" "$REPO/tests/secret-scan.sh" > "$T/out" 2>&1
rc=$?; ok "this test's source has no secret-shaped literal" '((rc == 0))'
# Pinned version and no live validation
ok "pinned to betterleaks 1.10.1" 'grep -q "BETTERLEAKS_VERSION:-1.10.1" "$SRC/checks/lib/ensure-betterleaks.sh"'
ok "validation against provider APIs is never turned on" '! grep -rqE -- "--validation\b|validation *= *true" "$SRC/.githooks" "$SRC/checks" "$SRC/.gitleaks.toml"'
exit $FAIL
