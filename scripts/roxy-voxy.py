#!/usr/bin/env python3
# Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
"""Makes the Voxy that a Roxy release makes, without the game.

    python3 scripts/roxy-voxy.py patch <Roxy version id> <out.jar>
    python3 scripts/roxy-voxy.py calls <Roxy version id> <Roxy version id>

Roxy runs the Fabric Voxy on NeoForge by rewriting its jar when the game starts; our Voxy compat compiles against that
rewritten jar (deps/voxy-roxy-patched-*.jar) and hooks it. patch downloads the Roxy release and the Voxy release it
requires from Modrinth and lets Roxy's own code rewrite it. calls prints how the calls that two Roxy releases add to
Voxy's classes differ: a new one can switch off part of Voxy for the worlds we draw through portals while every member
we hook still exists, which the mixin check cannot see.

Needs build/ipa/compile-classpath.txt (./gradlew writeCompileClasspath, or any build). It runs code of the Roxy release.
Jars are kept in ${XDG_CACHE_HOME:-~/.cache}/ipa-check. JAVA_HOME selects the JDK (21).
"""
import difflib
import hashlib
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
CLASSPATH = ROOT / "build" / "ipa" / "compile-classpath.txt"
CACHE = pathlib.Path(os.environ.get("XDG_CACHE_HOME") or pathlib.Path.home() / ".cache") / "ipa-check"
VOXY = "fxxUqruK"  # Voxy's project id on Modrinth


def fetch(url):
    request = urllib.request.Request(url, headers={"User-Agent": "dependency-check-script"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def download(version_id):
    """(jar, Modrinth's version entry) of a release, from the cache if it is there"""
    folder = CACHE / version_id
    jar, meta = folder / "mod.jar", folder / "version.json"
    if not (jar.exists() and meta.exists()):
        folder.mkdir(parents=True, exist_ok=True)
        entry = fetch(f"https://api.modrinth.com/v2/version/{version_id}")
        file = next(f for f in json.loads(entry)["files"] if f["primary"])
        data = fetch(file["url"])
        if hashlib.sha512(data).hexdigest() != file["hashes"]["sha512"]:
            sys.exit(f"{file['url']}: wrong checksum")
        jar.write_bytes(data)
        meta.write_bytes(entry)
    return jar, json.loads(meta.read_text())


def java(roxy, *args):
    if not CLASSPATH.exists():
        sys.exit(f"no {CLASSPATH}: run ./gradlew writeCompileClasspath first")
    home = os.environ.get("JAVA_HOME")
    with tempfile.TemporaryDirectory() as work:  # Roxy leaves its patched jar, logs and config there
        result = subprocess.run(
            [f"{home}/bin/java" if home else "java", "-Xmx1g", f"-Djava.io.tmpdir={work}",
             "-cp", f"{roxy}:{CLASSPATH.read_text().strip()}", str(ROOT / "scripts" / "RoxyVoxy.java"), *map(str, args)],
            cwd=work, capture_output=True, text=True)
    if result.returncode:
        sys.exit(f"RoxyVoxy {args[0]} failed:\n{(result.stdout + result.stderr)[-4000:]}")
    return result.stdout


def patch(version_id, out):
    roxy, entry = download(version_id)
    voxy = next((d["version_id"] for d in entry["dependencies"] if d["project_id"] == VOXY and d["version_id"]), None)
    if not voxy:
        sys.exit(f"Roxy {entry['version_number']} names no Voxy version on Modrinth")
    voxy_jar, voxy_entry = download(voxy)
    java(roxy, "patch", voxy_jar, out)
    return entry["version_number"], voxy_entry["version_number"]


def calls(version_id):
    with tempfile.TemporaryDirectory() as work:
        out = pathlib.Path(work) / "voxy.jar"
        number, _voxy = patch(version_id, out)
        return number, java(download(version_id)[0], "calls", out).splitlines()


def main():
    if len(sys.argv) == 4 and sys.argv[1] == "patch":
        out = pathlib.Path(sys.argv[3]).resolve()
        number, voxy = patch(sys.argv[2], out)
        print(f"{out.name}: Voxy {voxy} as Roxy {number} makes it")
    elif len(sys.argv) == 4 and sys.argv[1] == "calls":
        (old, before), (new, after) = calls(sys.argv[2]), calls(sys.argv[3])
        changed = [line for line in difflib.ndiff(before, after) if line.startswith(("+ ", "- "))]
        print(f"calls Roxy adds to Voxy, {old} -> {new}: {len(changed)} changed")
        print("\n".join(changed))
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
