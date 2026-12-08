"""Control of the bed changed -> the spec must be in the physical lane, approved and signed (spec 018, AC-87).

  python3 -I checks/lib/control-lane.py            exit 1 and says why when that rule is broken (a step of checks/fast)
  python3 -I checks/lib/control-lane.py --table    the code of the current spec's hazard table, for its signature line

Control paths: the list under "## Control paths" of proof/target.md, as it was at the start of the work AND as it is now:
taking a path off the list does not free it. "The work" = everything since iter/NNN left main or an earlier iteration,
committed or not. Tests (src/test*, androidTest*, sharedTest*) and texts (*.md, Android res/) under a listed path do not count.
Any doubt (no list, no main, git fails) is red.
"""
import hashlib
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
os.chdir(ROOT)
TARGET = "proof/target.md"
NOT_CODE = re.compile(r"(^|/)src/((test|androidTest)([A-Z]\w*)?|sharedTest)/|\.md$|(^|/)src/\w+/res/")
BOOTSTRAP = 18  # the iteration that created the list, see bootstrap()


def git(*args):
    return subprocess.run(["git", *args], check=True, capture_output=True).stdout.decode(errors="surrogateescape")


def quiet(*args):
    r = subprocess.run(["git", *args], capture_output=True)
    return r.stdout.decode(errors="replace").strip() if r.returncode == 0 else ""


def at(rev, path):
    return quiet("show", f"{rev}:{path}")


def now(path):
    return Path(path).read_text() if Path(path).is_file() else ""


def section(text, title):
    """The body of the first "## ...title..." section."""
    m = re.search(rf"^## [^\n]*(?:{title})[^\n]*\n(.*?)(?=^## |\Z)", text, re.M | re.S | re.I)
    return m.group(1) if m else ""


def paths(text):
    return set(re.findall(r"^- `([^`]+)`", section(text, "Control paths"), re.M))


# --- where the current spec's work starts -------------------------------------------------------
def iteration():
    m = re.match(r"iter/(\d+)", quiet("branch", "--show-current"))
    return int(m.group(1)) if m else None


def start(n):
    head = git("rev-parse", "HEAD").strip()
    main = git("merge-base", "HEAD", "main").strip()
    if n is None:
        # On main: since the last iteration merged there. On any other branch: since it left main.
        return main if main != head else quiet("rev-list", "--first-parent", "--merges", "-1", "HEAD") or \
            git("rev-list", "--max-parents=0", "HEAD").split()[-1]
    found = [main]
    for ref in git("for-each-ref", "--format=%(refname)", "refs/heads/iter", "refs/remotes/origin/iter").split():
        m = re.search(r"iter/(\d+)", ref)
        base = quiet("merge-base", "HEAD", ref) if m and int(m.group(1)) < n else ""
        # an earlier iteration that already holds this one's spec is not where this one started
        if base and not any(spec_of(n, f) for f in git("ls-tree", "--name-only", base, "specs/").split("\n")):
            found.append(base)
    return min(found, key=lambda c: int(git("rev-list", "--count", f"{c}..HEAD")))


def changed(since):
    out = git("diff", "--no-renames", "--name-only", "-z", since)
    out += git("diff", "--no-renames", "--name-only", "-z", since, "HEAD")
    out += git("ls-files", "--others", "--exclude-standard", "-z")
    return sorted({p for p in out.split("\0") if p})


def is_control(path, listed):
    if path == TARGET:
        return True
    inside = any(path == p or (p.endswith("/") and path.startswith(p)) for p in listed)
    return inside and not NOT_CODE.search(path)


def bootstrap(n, since):
    """Iteration 018 creates the list. Only there, only while neither its start nor main has one, and only if adding that
    section is ALL that changed in the file. From the merge on, main has the list and this is never true again."""
    if n != BOOTSTRAP or paths(at(since, TARGET)) or paths(at("main", TARGET)):
        return False
    rest = re.sub(r"^## Control paths.*?(?=^## |\Z)", "", now(TARGET), flags=re.M | re.S)
    return rest.split() == at(since, TARGET).split()


# --- the spec -------------------------------------------------------------------------------------
def spec_of(n, path):
    m = re.fullmatch(r"specs/(\d+)-.*\.md", path)
    return bool(m) and int(m.group(1)) == n


def table_code(spec):
    """Names the hazard table: the spec's own rows plus the project's list in proof/target.md."""
    rows = re.findall(r"^\|\s*H-\d+\s*\|.*$", section(spec, "Hazards|Peligros"), re.M)
    words = "\n".join(rows).split() + section(now(TARGET), "Hazards").split()
    return hashlib.sha256(" ".join(words).encode()).hexdigest()[:8], len(rows)


def why_not(n):
    """Why the current spec may not change the control of the bed, or None."""
    if n is None:
        return "this branch is not iter/NNN, so it has no spec of its own"
    specs = [str(p) for p in Path("specs").glob("*.md") if spec_of(n, str(p))]
    if len(specs) != 1:
        return f"iteration {n} needs exactly one spec, found {len(specs)}"
    env = {**os.environ, "SPEC": specs[0]}
    lane = subprocess.run(["checks/lib/lane.sh"], env=env, check=True, capture_output=True, text=True).stdout.strip()
    if lane != "physical":
        return f"{specs[0]} is in the {lane} lane"
    text = now(specs[0])
    header = re.search(r"^> *Owner\b.*$", text.split("\n## ")[0], re.M)  # the first one, above every section
    if not header or not re.search(r"Status: *approved\b", header.group(), re.I):
        return f"{specs[0]} is not approved"
    code, rows = table_code(text)
    if not rows:
        return f"{specs[0]} has no hazard table"
    line = re.search(r"^(?:Signed by the owner|Firmado por el due[^:\n]*)[^:\n]*:(.*)$", section(text, "Hazards|Peligros"), re.M | re.I)
    sign = line.group(1).strip() if line else ""
    if not sign or "<" in sign or re.match(r"pending|pendiente", sign, re.I):
        return f"{specs[0]}: the owner has not signed the hazards"
    if f"table {code}" not in sign:
        return f"{specs[0]}: the signature is not for this hazard table (it is now 'table {code}'): the owner signs it again"
    return None


def main():
    n = iteration()
    if sys.argv[1:] == ["--table"]:
        print(table_code(now(next(str(p) for p in Path("specs").glob("*.md") if spec_of(n, str(p)))))[0])
        return 0
    if not paths(now(TARGET)):
        print(f"{TARGET} has no '## Control paths' list")
        return 1
    since = start(n)
    listed = paths(at(since, TARGET)) | paths(now(TARGET))
    hits = [p for p in changed(since) if is_control(p, listed)]
    if hits == [TARGET] and bootstrap(n, since):
        print(f"{TARGET}: list of control paths created by this iteration (bootstrap, spec 018)")
        return 0
    reason = why_not(n) if hits else None
    if not reason:
        return 0
    print(f"The control of the bed changed since {since[:8]}:", *hits[:10], sep="\n  ")
    if len(hits) > 10:
        print(f"  and {len(hits) - 10} more")
    print(f"That needs a physical spec, approved, with its hazards signed by the owner. But {reason}.")
    return 1


try:
    sys.exit(main())
except (subprocess.CalledProcessError, OSError, StopIteration) as e:
    print(f"control-lane could not decide, so it is red: {e!r} {getattr(e, 'stderr', '')!r}")
    sys.exit(1)
