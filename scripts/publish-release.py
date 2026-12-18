#!/usr/bin/env python3
# Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
"""Uploads a published GitHub release to Modrinth and CurseForge: its jar, with its notes as the changelog.

    python3 scripts/publish-release.py <tag> [--site modrinth|curseforge] [--dry-run] [--pages <mod-pages.json>]

The release's jar (its one asset that is a jar but not the -all jar) goes up as a release, or as a beta when the GitHub
release is a pre-release (the beta line, v<x.y.z>-beta). What each site is told besides (project, game versions,
loaders, related mods) is in scripts/mod-pages.json, as of the release's tag, so each line declares its own.
A site that already has this version is skipped, so a rerun uploads only what is missing.
--dry-run checks the tokens and prints what would be sent, uploading nothing.
Under GitHub Actions the CurseForge file's id (uploaded now, or found when already there) goes to the step's outputs as
curseforge_file_id, for the Discord post that links it (scripts/post-discord.py).

Needs gh (GH_TOKEN), MODRINTH_TOKEN (a Modrinth personal access token with the "Create versions", "Read versions" and
"Read projects" scopes) and CURSEFORGE_TOKEN (a CurseForge upload API token). .github/workflows/publish.yml runs it when a release is
published: publishing the beta line's release first and main's a few minutes after uploads them in that order, so main's
stays the newest file for launchers that update whatever the channel.
"""
import argparse
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parent.parent
USER_AGENT = "Alex-Guha/immersive-portals-revamped release workflow (github.com/Alex-Guha/immersive-portals-revamped)"
MODRINTH = "https://api.modrinth.com/v2/"
CURSEFORGE = "https://minecraft.curseforge.com/api/"
# CurseForge's game version types a file can be tagged with: Minecraft versions, loaders, client/server, Java
CURSEFORGE_TYPES = ("minecraft-", "modloader", "environment", "java")


def http(method, url, headers=None, body=None):
    request = urllib.request.Request(url, data=body, method=method, headers={"User-Agent": USER_AGENT, **(headers or {})})
    try:
        with urllib.request.urlopen(request, timeout=120) as response:
            text = response.read().decode()
    except urllib.error.HTTPError as error:
        sys.exit(f"{method} {url}: HTTP {error.code}: {error.read().decode(errors='replace')[:2000]}")
    return json.loads(text) if text.strip() else None


def multipart(fields, file_field, file_path):
    """(content type, body): JSON fields, then the file"""
    boundary = uuid.uuid4().hex
    parts = []
    for name, value in fields.items():
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n'
                     f'Content-Type: application/json\r\n\r\n{json.dumps(value)}\r\n'.encode())
    parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{file_field}"; filename="{file_path.name}"\r\n'
                 f'Content-Type: application/java-archive\r\n\r\n'.encode())
    parts.append(file_path.read_bytes())
    parts.append(f"\r\n--{boundary}--\r\n".encode())
    return f"multipart/form-data; boundary={boundary}", b"".join(parts)


def token(name):
    value = os.environ.get(name, "").strip()
    if not value:
        sys.exit(f"the {name} secret is not set")
    return value


def release_of(tag, workdir):
    release = json.loads(subprocess.run(
        ["gh", "release", "view", tag, "--json", "name,body,isDraft,isPrerelease,assets,tagName"],
        check=True, capture_output=True, text=True).stdout)
    if release["isDraft"]:
        sys.exit(f"{tag} is a draft: publish it first")
    jars = [a["name"] for a in release["assets"] if a["name"].endswith(".jar") and not a["name"].endswith("-all.jar")]
    if len(jars) != 1:
        sys.exit(f"{tag} should have one jar to upload, has {jars or 'none'}")
    version = tag.removeprefix("v")
    if version not in jars[0]:
        sys.exit(f"{tag}'s jar {jars[0]} is not version {version}")
    if release["isPrerelease"] != version.endswith("-beta"):
        sys.exit(f"{tag}: a pre-release on GitHub must be a -beta version and the other way round")
    subprocess.run(["gh", "release", "download", tag, "--pattern", jars[0], "--dir", str(workdir)], check=True)
    return {"version": version, "name": release["name"] or version, "notes": release["body"].replace("\r\n", "\n").strip(),
            "channel": "beta" if release["isPrerelease"] else "release", "jar": workdir / jars[0]}


def pages_of(tag, fallback):
    """scripts/mod-pages.json as of the tag, or the checked-out one if the tag predates it"""
    shown = subprocess.run(["git", "show", f"{tag}:scripts/mod-pages.json"], cwd=ROOT, capture_output=True, text=True)
    if shown.returncode == 0:
        return json.loads(shown.stdout)
    print(f"{tag} has no scripts/mod-pages.json: using {fallback}")
    return json.loads(pathlib.Path(fallback).read_text())


def modrinth(release, pages, dry_run):
    auth = {"Authorization": token("MODRINTH_TOKEN")}
    project = pages["modrinth"]["project"]
    versions = http("GET", MODRINTH + f"project/{project}/version", auth)   # also checks the token
    present = any(v["version_number"] == release["version"] for v in versions)
    if present and not dry_run:
        print(f"Modrinth: {release['version']} is already there, skipped")
        return
    data = {
        "project_id": project,
        "name": release["name"],
        "version_number": release["version"],
        "changelog": release["notes"],
        "version_type": release["channel"],
        "game_versions": pages["game_versions"],
        "loaders": pages["loaders"],
        "dependencies": [{k: v for k, v in d.items() if k != "name"} for d in pages["modrinth"]["dependencies"]],
        "featured": False,
        "status": "listed",
        "file_parts": ["file"],
        "primary_file": "file",
    }
    if dry_run:
        print(f"Modrinth: the token reads the project's {len(versions)} versions. "
              + (f"{release['version']} is already there: a real run skips it. " if present else "")
              + f"Would POST version:\n{json.dumps({**data, 'changelog': '...'}, indent=2)}")
        return
    content_type, body = multipart({"data": data}, "file", release["jar"])
    created = http("POST", MODRINTH + "version", {**auth, "Content-Type": content_type}, body)
    print(f"Modrinth: uploaded {release['version']} as {release['channel']}: "
          f"https://modrinth.com/mod/{project}/version/{created['id']}")


def curseforge_game_versions(auth, names):
    types = {t["id"]: t["slug"] for t in http("GET", CURSEFORGE + "game/version-types", auth)}
    known = [v for v in http("GET", CURSEFORGE + "game/versions", auth)
             if types.get(v["gameVersionTypeID"], "").startswith(CURSEFORGE_TYPES)]
    ids = []
    for name in names:
        matches = [v["id"] for v in known if v["name"] == name]
        if len(matches) != 1:
            sys.exit(f"CurseForge: game version {name!r} matches {len(matches)} entries, not one")
        ids.append(matches[0])
    return ids


def curseforge_file(project, jar_name):
    """the id of the project's file of this name, or None (cfwidget's public listing: approved files, an hour's cache)"""
    try:
        listing = http("GET", f"https://api.cfwidget.com/{project}")
    except SystemExit:
        return None
    return next((f["id"] for f in listing.get("files", []) if f["name"] == jar_name), None)


def output(name, value):
    """a step output under GitHub Actions; nothing elsewhere"""
    path = os.environ.get("GITHUB_OUTPUT")
    if path:
        with open(path, "a") as out:
            out.write(f"{name}={value}\n")


def curseforge(release, pages, dry_run):
    auth = {"X-Api-Token": token("CURSEFORGE_TOKEN")}
    page = pages["curseforge"]
    game_versions = curseforge_game_versions(auth, page["game_versions"])   # also checks the token
    present = curseforge_file(page["project"], release["jar"].name)
    if present and not dry_run:
        print(f"CurseForge: {release['jar'].name} is already there (file id {present}), skipped")
        output("curseforge_file_id", present)
        return
    metadata = {
        "changelog": release["notes"],
        "changelogType": "markdown",
        "gameVersions": game_versions,
        "releaseType": release["channel"],
        "relations": {"projects": [{k: v for k, v in r.items() if k != "name"} for r in page["relations"]]},
    }
    if dry_run:
        print("CurseForge: the token reads the game versions. "
              + (f"{release['jar'].name} is already there: a real run skips it. " if present else "")
              + f"Would upload {release['jar'].name}:\n{json.dumps({**metadata, 'changelog': '...'}, indent=2)}")
        return
    content_type, body = multipart({"metadata": metadata}, "file", release["jar"])
    created = http("POST", CURSEFORGE + f"projects/{page['project']}/upload-file", {**auth, "Content-Type": content_type}, body)
    print(f"CurseForge: uploaded {release['jar'].name} as {release['channel']}, file id {created['id']}")
    output("curseforge_file_id", created["id"])


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("tag")
    parser.add_argument("--site", choices=("modrinth", "curseforge"))
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--pages", default=str(ROOT / "scripts" / "mod-pages.json"))
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as workdir:
        release = release_of(args.tag, pathlib.Path(workdir))
        pages = pages_of(args.tag, args.pages)
        print(f"{args.tag}: {release['jar'].name} as {release['channel']}, {len(release['notes'])} characters of notes")
        print(release["notes"])
        print()
        if args.site in (None, "modrinth"):
            modrinth(release, pages, args.dry_run)
        if args.site in (None, "curseforge"):
            curseforge(release, pages, args.dry_run)


if __name__ == "__main__":
    main()
