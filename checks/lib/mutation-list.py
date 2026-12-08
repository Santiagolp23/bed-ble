#!/usr/bin/env python3
"""Reads a Pitest mutations.xml. Default: counts. --list STATUS,..: one TSV row per mutant: id, status, file, line,
class, method, mutator, what changed. An id (file:line:mutator:indexes) names the same mutant in every run of the same code."""
import argparse
import collections
import xml.etree.ElementTree as ET


def rows(path):
    for m in ET.parse(path).getroot():
        g = lambda t: (m.findtext(t) or "").strip()
        idx = ".".join(e.text for e in m.iter("index"))
        mut = g("mutator").rsplit(".", 1)[-1]
        cls = g("mutatedClass").replace("bed.core.", "")
        yield dict(id=f"{cls}.{g('mutatedMethod')}{g('methodDescription')}:{mut}:{idx}", status=m.get("status"), file=g("sourceFile"),
                   line=int(g("lineNumber")), cls=cls, method=g("mutatedMethod"), mutator=mut, desc=g("description"))


p = argparse.ArgumentParser()
p.add_argument("xml")
p.add_argument("--list")
a = p.parse_args()
all_ = sorted(rows(a.xml), key=lambda r: (r["file"], r["line"], r["id"]))
assert len({r["id"] for r in all_}) == len(all_), "ids are not unique"
if a.list:
    for r in all_:
        if r["status"] in a.list.split(","):
            print("\t".join(str(r[k]) for k in ("id", "status", "file", "line", "method", "mutator", "desc")))
else:
    print("total", len(all_), dict(collections.Counter(r["status"] for r in all_)))
    for f in sorted({r["file"] for r in all_}):
        print(f"{f:22}", dict(collections.Counter(r["status"] for r in all_ if r["file"] == f)))
