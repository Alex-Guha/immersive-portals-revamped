#!/usr/bin/env python3
# Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
"""Compares the public API (package iprevamped.api) of two jars by their javap signatures.

    scripts/apicheck.py <old jar> <new jar>

Prints what was removed or changed (a break for mods built against the old jar) and what was added. Only public and
protected members of public classes count; the constructors of records and of NeoForge events not (mods never
construct those). A new abstract member of a class mods may implement (a listener interface) is a break too: their
implementations lack it. Exit status 1 on a break, 2 on a usage error.
JAVAP selects javap (default: javap on the PATH).
"""
import os
import re
import subprocess
import sys
import zipfile

PACKAGE = "iprevamped/api/"
# classes whose constructors mods never call: we construct them and mods only read them
OUTPUT_SUPERS = ("java.lang.Record", "net.neoforged.bus.api.Event")
HEADER = re.compile(r"^(?P<mods>(?:[a-z]+ )*)(?P<kind>class|interface|enum|record|@interface) (?P<name>\S+?)(?:<.*?>)?"
                    r"(?: extends (?P<extends>.+?))?(?: implements (?P<implements>.+?))?(?: permits .+?)? \{$")


def split_types(text):
    """Splits a list of types at the commas outside angle brackets."""
    out, depth, start = [], 0, 0
    for i, c in enumerate(text or ""):
        if c == "<":
            depth += 1
        elif c == ">":
            depth -= 1
        elif c == "," and depth == 0:
            out.append(text[start:i].strip())
            start = i + 1
    if text:
        out.append(text[start:].strip())
    return set(out)


def api_of(jar):
    """{class name: (header fields, set of member signatures)} for the public classes of the package in jar."""
    with zipfile.ZipFile(jar) as z:
        names = sorted(n for n in z.namelist() if n.startswith(PACKAGE) and n.endswith(".class"))
    if not names:
        return {}
    classes = [n[:-len(".class")].replace("/", ".") for n in names]
    javap = os.environ.get("JAVAP", "javap")
    text = subprocess.run([javap, "-protected", "-cp", jar] + classes, check=True, capture_output=True,
                          text=True).stdout
    api, current = {}, None
    for line in text.splitlines():
        if line.startswith("Compiled from"):
            continue
        if current is None:
            m = HEADER.match(line.strip())
            if not m:
                continue
            mods = set(m.group("mods").split())
            if "public" not in mods:
                current = False  # skip a class mods cannot see, up to its closing brace
                continue
            kind = m.group("kind")
            # an interface's "extends" names interfaces: compare them as a set, as a class's "implements"
            supers = split_types(m.group("extends")) if kind == "interface" else set()
            header = (frozenset(mods), kind, None if kind == "interface" else m.group("extends"),
                      supers | split_types(m.group("implements")))
            current = m.group("name")
            api[current] = (header, set())
        elif line == "}":
            current = None
        elif current:
            member = line.strip()
            # records and events are outputs mods never construct: a component or field added later changes only the
            # constructor (javap shows a record as a class extending Record)
            is_output = api[current][0][2] in OUTPUT_SUPERS
            if not (is_output and member.startswith(("public " + current + "(", "protected " + current + "("))):
                api[current][1].add(member)
    return api


def main():
    if len(sys.argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    old, new = api_of(sys.argv[1]), api_of(sys.argv[2])
    broken, added = [], []
    for name, (header, members) in sorted(old.items()):
        if name not in new:
            broken.append(f"removed {name}")
            continue
        new_header, new_members = new[name]
        mods, kind, extends, supers = header
        new_mods, new_kind, new_extends, new_supers = new_header
        if kind != new_kind or extends != new_extends or not supers <= new_supers or mods != new_mods:
            broken.append(f"changed the declaration of {name}")
        for member in sorted(members - new_members):
            broken.append(f"removed or changed {name}: {member}")
        for member in sorted(new_members - members):
            if " abstract " in f" {member} ":
                broken.append(f"added an abstract member mods implementing {name} lack: {member}")
            else:
                added.append(f"{name}: {member}")
    for name in sorted(new.keys() - old.keys()):
        added.append(f"new {name}")
    for line in broken:
        print(line)
    for line in added:
        print("added", line)
    print(f"{len(old)} classes before, {len(new)} now: {len(broken)} removed or changed, {len(added)} added")
    return 1 if broken else 0


if __name__ == "__main__":
    sys.exit(main())
