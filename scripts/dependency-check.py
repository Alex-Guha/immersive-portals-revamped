#!/usr/bin/env python3
# Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
"""Finds newer releases of the mods we build against or that hook into us, and tries each one.

    python3 scripts/dependency-check.py find              list the newer NeoForge 1.21.1 releases
    python3 scripts/dependency-check.py run <report.md>   for each, build our jar against it and run
                                                          scripts/check.sh --only mixins,hooks; write the report

The pins are the Modrinth coordinates in build.gradle (maven.modrinth:<project>:<version id or number>), its CurseForge
coordinates (curse.maven:<slug>-<project id>:<file id>, for mods only on CurseForge, whose files are listed by
api.cfwidget.com without an API key) and the "mod" lines of scripts/hooks-into-us.txt (mods that hook into us). Its "watch" lines (mods that hook Sable's physics, which
runs on ours, and mods too large to pin) are only reported, with what each wants before its line is bumped. Its "roxy"
line is the Roxy release whose Voxy our Voxy compat is written for: a newer one is run on Voxy without the game
(scripts/roxy-voxy.py), our jar is built against the result with the Voxy compat, which no other build here has, and the
calls Roxy newly adds to Voxy are listed to be read. run changes
build.gradle and hooks-into-us.txt for each try and puts them back after it, so the tree is as it was; it needs what a
build needs (JDK 21, deps/ extracted).
Nothing is bumped for real: the report says which updates break a hook, and a maintainer bumps the pins.
.github/workflows/dependencies.yml runs it twice a week and keeps one issue with the report open while there is anything new.
"""
import json
import pathlib
import re
import shutil
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
BUILD = ROOT / "build.gradle"
HOOKS = ROOT / "scripts" / "hooks-into-us.txt"
LOADER, GAME = "neoforge", "1.21.1"
STABILITY = {"alpha": 0, "beta": 1, "release": 2}  # Modrinth's version types
NOTES = {
    "sable": "Our physics library is matched to exact Sable versions (IPSableBackendVersion): with a new Sable, ships "
             "fall back to stock physics until its Rust changes are merged into natives/.",
    "create": "Create bundles Flywheel and Ponder: their hooks are checked with it.",
    "sodium": "Players on Sable 2.0.6 (Veil 4.3.2) run Sodium 0.8.13 or older: Sodium 0.8.14 renamed its quad and vertex "
              "API and refuses older Veil. Our compat must keep running on both, so a bump that changes our bytecode "
              "needs a look at the old Sodium too.",
    "create-pocket-sized": "Create: Pocket Sized needs Pym (a mod of its own since Pym 0.8), which most of our hooks reach: "
                           "bump the two together when Pocket's mods.toml asks for a newer Pym. A newer Pocket may need a "
                           "newer Create Aeronautics than the one we test with.",
    "pym": "Most of our Pocket Sized hooks reach Pym, many by reflection that check.sh does not see (IPPymCompat): "
           "compare the classes they name with javap before bumping.",
    "aeronautics-winds-and-weather": "Create: Atmospherics: if SeasonalFoliageBinder.bindIfNeeded no longer calls "
                                     "LevelRenderer.allChanged after rebinding on a dimension change, delete "
                                     "MixinAtmosphericsFoliageBinder_NoDimensionRebuild (it works around that).",
    "physicsmod": "Not built (a 94 MB jar): check with javap that net.diebuddies.render.MainRenderer still has render "
                  "or renderAll (MixinPhysicsModMainRenderer, which skips its draw in portal passes), then bump its watch line.",
    "spectrum": "Not built (a 107 MB jar): check with javap that de.dafuqs.spectrum.sound.DimensionReverb$SourceEffects "
                "still has tick (MixinSpectrumDimensionReverb_PlayerLevel), then bump its watch line.",
    "roxy": "Read the calls below that Roxy newly adds to Voxy, against its source (github.com/RasaNovum/Roxy): one that "
            "tells the player's renderer from others (Minecraft.levelRenderer) can switch Voxy off in the dimensions "
            "behind portals while every hook holds, as shouldCreateVoxyRenderer did in 0.4.2. Then bump its line.",
    "living-horizon-1730768": "Releases every few days. IPLivingHorizonCompat reaches FarPlayerTracker and MobMemory by "
                              "reflection (scripts/reflected-members.txt): a failed check there means mobs may show "
                              "twice after a crossing.",
}
ROXY = "hooks-into-us.txt (roxy)"
WATCH_NOTE = ("Not built: this mod hooks Sable's physics, which runs on our library and our fused step. Run the headless "
              "physics tests with it loaded, read what its new hooks into Sable do, then bump its watch line.")


def api(path, **query):
    url = "https://api.modrinth.com/v2/" + path
    if query:
        url += "?" + urllib.parse.urlencode({k: json.dumps(v) for k, v in query.items()})
    request = urllib.request.Request(url, headers={"User-Agent": "dependency-check-script"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def cfwidget(project_id):
    request = urllib.request.Request(f"https://api.cfwidget.com/{project_id}",
                                     headers={"User-Agent": "dependency-check-script"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def pins():
    """(project, pinned version id or number, where) of every pin; a CurseForge project is <slug>-<project id>"""
    found = []
    for project, version in re.findall(r'"maven\.modrinth:([\w.-]+):([^"]+)"', BUILD.read_text()):
        found.append((project, version, "build.gradle"))
    for project, file_id in re.findall(r'"curse\.maven:([\w.-]+-\d+):(\d+)"', BUILD.read_text()):
        found.append((project, file_id, "build.gradle (CurseForge)"))
    for line in HOOKS.read_text().splitlines():
        if line.startswith(("mod ", "watch ", "roxy ")):
            kind, project, version_id, *_ = line.split()
            found.append((project, version_id, "hooks-into-us.txt" + ("" if kind == "mod" else f" ({kind})")))
    return found


def find_curseforge(project, pinned, where, current=None):
    """the newest NeoForge 1.21.1 file of a CurseForge project if it is newer than the pinned one; otherwise the pin is
    added to current, if given"""
    files = [f for f in cfwidget(project.rsplit("-", 1)[1])["files"]
             if GAME in f["versions"] and any(v.lower() == LOADER for v in f["versions"])]
    if not files:
        return None
    files.sort(key=lambda f: f["uploaded_at"], reverse=True)
    mine = next((f for f in files if str(f["id"]) == pinned), None)
    newest = files[0]
    if mine and (newest["id"] == mine["id"] or newest["uploaded_at"] <= mine["uploaded_at"]):
        if current is not None:
            current.append((project, where, mine["display"]))
        return None
    return {"project": project, "where": where, "pinned": pinned,
            "pinned_number": mine["display"] if mine else "?",
            "id": str(newest["id"]), "number": newest["display"], "type": newest["type"],
            "date": newest["uploaded_at"][:10]}


def find(current, missing):
    """the newer releases; every pin with nothing newer is added to current as (project, where, version), and every pin
    whose project is not found (renamed or removed) to missing as (project, where, pinned, HTTP status)"""
    updates = []
    for project, pinned, where in pins():
        try:
            if where.endswith("(CurseForge)"):
                update = find_curseforge(project, pinned, where, current)
                if update:
                    updates.append(update)
                continue
            versions = api(f"project/{project}/version", loaders=[LOADER], game_versions=[GAME])
        except urllib.error.HTTPError as error:
            # api.cfwidget.com answers 500, not 404, for a project it does not know
            if error.code != 404 and not (error.code == 500 and where.endswith("(CurseForge)")):
                raise
            missing.append((project, where, pinned, error.code))
            continue
        if not versions:
            continue
        mine = next((v for v in versions if pinned in (v["id"], v["version_number"])), None)
        if mine:
            # only versions as stable as the pin: a release pin is not offered alphas, which some mods delete once the
            # next one is out, so they could not be pinned anyway
            versions = [v for v in versions if v["id"] == mine["id"]
                        or STABILITY.get(v["version_type"], 0) >= STABILITY.get(mine["version_type"], 0)]
        newest = versions[0]
        if mine and (newest["id"] == mine["id"] or newest["date_published"] <= mine["date_published"]):
            if current is not None:
                current.append((project, where, mine["version_number"]))
            continue
        updates.append({"project": project, "where": where, "pinned": pinned,
                        "pinned_number": mine["version_number"] if mine else "?",
                        "id": newest["id"], "number": newest["version_number"], "type": newest["version_type"],
                        "date": newest["date_published"][:10]})
    return updates


def run(command, log):
    result = subprocess.run(command, cwd=ROOT, capture_output=True, text=True)
    log.append(f"$ {' '.join(command)}\n{(result.stdout + result.stderr)[-6000:]}")
    return result.returncode == 0


def apply(update):
    if update["where"] == "build.gradle (CurseForge)":
        text = BUILD.read_text()
        BUILD.write_text(text.replace(f'curse.maven:{update["project"]}:{update["pinned"]}"',
                                      f'curse.maven:{update["project"]}:{update["id"]}"'))
    elif update["where"] == "build.gradle":
        text = BUILD.read_text()
        BUILD.write_text(text.replace(f'maven.modrinth:{update["project"]}:{update["pinned"]}"',
                                      f'maven.modrinth:{update["project"]}:{update["id"]}"'))
    else:
        text = HOOKS.read_text()
        HOOKS.write_text(re.sub(rf"^mod {re.escape(update['project'])} \S+ \S+ ",
                                f"mod {update['project']} {update['id']} {update['number']} ", text, flags=re.M))


def try_roxy(update):
    """(build ok, checks ok, log) against the Voxy this Roxy makes, with the Voxy compat; the checks are "read the calls"
    when they pass but Roxy adds other calls to Voxy than the pinned one"""
    log = []
    gradle = ["./gradlew", "--console=plain", "-q"]
    patched = ROOT / "deps" / "voxy-roxy-patched.jar"
    try:
        built = (run(gradle + ["writeCompileClasspath"], log)
                 and run(["python3", "scripts/roxy-voxy.py", "patch", update["id"], str(patched)], log)
                 and run(gradle + ["build", "-x", "test", "-PallowMissingNatives"], log))
        checked = built and run(["scripts/check.sh", "--only", "mixins"], log)
        compared = run(["python3", "scripts/roxy-voxy.py", "calls", update["pinned"], update["id"]], log)
        if checked and not (compared and ": 0 changed" in log[-1]):
            checked = "read the calls"
        return built, checked, log
    finally:
        patched.unlink(missing_ok=True)


def try_update(update):
    """(build ok, checks ok, log) with this one update applied"""
    if update["where"] == ROXY:
        return try_roxy(update)
    saved = {path: path.read_text() for path in (BUILD, HOOKS)}
    deps = ROOT / "deps"
    backup = ROOT / "build" / "deps-before-update"
    shutil.rmtree(backup, ignore_errors=True)
    if deps.exists():
        shutil.copytree(deps, backup)
    log = []
    try:
        apply(update)
        gradle = ["./gradlew", "--console=plain", "-q"]
        built = (run(gradle + ["downloadModJars"], log) and run(["scripts/extract-nested-deps.sh"], log)
                 and run(gradle + ["build", "-x", "test", "-PallowMissingNatives", "-PwithoutVoxy"], log))
        checked = built and run(["scripts/check.sh", "--only", "mixins,hooks"], log)
        return built, checked, log
    finally:
        for path, text in saved.items():
            path.write_text(text)
        if backup.exists():
            shutil.rmtree(deps, ignore_errors=True)
            backup.rename(deps)


def report(updates, results, current, missing):
    lines = []
    if missing:
        lines += ["These projects were not found, so they were not checked: renamed or removed (for CurseForge, a 500 may "
                  "also be an outage of api.cfwidget.com). For a renamed one, put its new address in the file named.", ""]
        lines += [f"- {project}, pinned at `{pinned}` ({where}): HTTP {status}" for project, where, pinned, status in missing]
        lines += [""]
    if updates:
        lines += report_updates(updates, results)
    lines += ["", f"<details><summary>{len(current)} other pins are current</summary>", "",
              "Watched, with nothing newer for NeoForge 1.21.1:", ""]
    lines += [f"- {project} {version} ({where})" for project, where, version in sorted(current)]
    lines += ["</details>"]
    return "\n".join(lines) + "\n"


def report_updates(updates, results):
    lines = ["The twice-weekly dependency check found newer NeoForge 1.21.1 releases on Modrinth or CurseForge of mods we build against or "
             "that hook into us. Our jar was built against each one alone and its hooks were checked "
             "(`scripts/check.sh --only mixins,hooks`). Nothing was changed in the repository.", "",
             "| Mod | Pinned | Newest | Published | Builds | Hooks hold |", "|---|---|---|---|---|---|"]
    for update, (built, checked, _log) in zip(updates, results):
        lines.append(f"| {update['project']} ({update['where']}) | {update['pinned_number']} | {update['number']} "
                     f"({update['type']}, `{update['id']}`) | {update['date']} | "
                     f"{'-' if built is None else 'yes' if built else '**no**'} | "
                     f"{checked if isinstance(checked, str) else 'yes' if checked else '**no**' if built else '-'} |")
    for update, (built, checked, log) in zip(updates, results):
        if built is None:
            lines += ["", f"{update['project']} {update['number']}: {NOTES.get(update['project'], WATCH_NOTE)}"]
            continue
        note = NOTES.get(update["project"])
        lines += ["", f"<details><summary>{update['project']} {update['number']}: "
                  f"{checked if isinstance(checked, str) else 'fine' if checked else 'breaks the build' if not built else 'breaks a hook'}</summary>", ""]
        if note:
            lines += [note, ""]
        lines += ["```", "\n\n".join(log)[-20000:], "```", "</details>"]
    return lines


def main():
    command = sys.argv[1] if len(sys.argv) > 1 else ""
    if command == "find":
        current, missing = [], []
        for update in find(current, missing):
            print(f"{update['project']}: {update['pinned_number']} -> {update['number']} ({update['type']}, "
                  f"{update['date']}, {update['id']}) in {update['where']}")
        for project, where, pinned, status in missing:
            print(f"{project}: not found (HTTP {status}), pinned at {pinned} in {where}")
        print(f"{len(current)} other pins current")
    elif command == "run" and len(sys.argv) == 3:
        if (ROOT / "deps").is_symlink():
            sys.exit("deps/ is a link (a worktree shares it): run this in a clone of its own")
        current, missing = [], []
        updates = find(current, missing)
        results = []
        for update in updates:
            print(f"== {update['project']} {update['number']}", flush=True)
            if update["where"].endswith("(watch)"):
                results.append((None, None, []))
                print("watched: not built")
                continue
            results.append(try_update(update))
            built, checked, _log = results[-1]
            print("built" if built else "build failed", "/",
                  checked if isinstance(checked, str) else "checks pass" if checked else "checks fail")
        out = pathlib.Path(sys.argv[2])
        if updates or missing:
            out.write_text(report(updates, results, current, missing))
        elif out.exists():
            out.unlink()
        print(f"{len(updates)} update(s), {len(missing)} not found")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
