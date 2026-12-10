# Spec 022: secret scan with betterleaks v1.10.1 instead of gitleaks; signing key out of the repo

> Owner: Santi · Status: approved · Date: 2026-12-10
> Owner approved 2026-12-10: same move as the template-lab kit (main 6f66a17, ADR 0063). Base: `main`.
> Checks and docs, plus the signing key (owner answer 2026-12-10, option 2): no change in `core/src` or `app/src`.
> New signing key: every phone needs one uninstall + reinstall.

## 0. Owner summary
- The pre-commit hook and `checks/full` scan for secrets with betterleaks 1.10.1 (pinned, checksum-verified).
- Rules: `.gitleaks.toml` from the kit (defaults + 2 AWS rules + placeholder-password allowlist).
- `tests/secret-scan.sh` proves it with fake secrets made at runtime; `checks/standard` runs it.
- The history scan found the public Android debug keystore password in `app/build.gradle.kts`. The keystore left the
  repo; a NEW key lives outside it (`DETAILS.md` "Signing"); the two old lines are in `.gitleaksignore`, retired.

## 2. Scope
- **In**: `.githooks/pre-commit`, `checks/full`, `checks/lib/ensure-betterleaks.sh` (replaces `ensure-gitleaks.sh`),
  `.gitleaks.toml`, `.gitleaksignore`, `tests/secret-scan.sh`, `checks/standard`, `VERIFY.md`, `ci/github-ci.yml` (comment only).
- **In (signing)**: `app/build.gradle.kts` reads the key from `~/.gradle/gradle.properties`; `keystore/debug.keystore`
  removed; `.gitignore`; `checks/lib/no-signing-secrets.sh` in `checks/fast`; `DETAILS.md`; backup in
  `/mnt/shared/handoff/bed-signing/`.
- **Out**: app code; `~/dev/bed-remote` and its GitHub repo.

## 3. Risk lane
- [x] **Physical lane**: `app/build.gradle.kts` is a control path (`proof/target.md`). Only its signing changes; the
  hazards below need the owner's signature before `checks/fast` turns green.

## 4. Acceptance criteria
### AC-120: The hook blocks secrets and lets decoys through
- **GIVEN** fake secrets generated at runtime (AWS, GitHub, Slack, private key, passwords, DB URLs) and decoys
  **WHEN** each is committed alone through `.githooks/pre-commit` **THEN** every secret is blocked, every decoy passes,
  and no secret value is printed.

### AC-121: The full-history scan finds deleted secrets
- **GIVEN** the same secrets committed and then deleted **WHEN** `checks/full`'s scan runs **THEN** each is reported;
  no decoy is.

### AC-122: A missing scanner blocks with its own message
- **GIVEN** the pinned install fails (even with another `betterleaks` on PATH) **WHEN** a commit runs
  **THEN** it is blocked with "betterleaks is not installed", never "found a secret".

### AC-123: The signing key and its passwords stay out of the repo
- **GIVEN** a tracked keystore, or a Gradle file with a literal signing password **WHEN** `checks/fast` runs
  **THEN** it fails naming the file; a repo that reads the passwords from properties passes.

## 5a. Hazards
| id | hazard | mitigation | test |
|---|---|---|---|
| H-10 | the build edit changes something besides signing (what the app sends to the bed) | only the signing block and its helper change; no change in `core/src` or `app/src`; device-sim suite on the A06 (hub) before your reinstall | `tests/signing-build.sh` H-10 |
| H-11 | without the key a build gets signed with some other key and a phone runs an unexpected APK | APK packaging fails with "bed signing key missing"; key backed up in `/mnt/shared/handoff/bed-signing/` | `tests/signing-build.sh` H-11 |

Signed by the owner: Santiago, 2026-12-10 (via hub chat) · table 31f154ee

## 5. Assumptions
- A-70 ✅ betterleaks 1.10.1 reads gitleaks configs passed with `--config` and never auto-loads `.gitleaks.toml`
  [source: template-lab commit 9c31422, kit ADR 0063; measured: n=1, tests/secret-scan.sh in this repo, 2026-12-10].
