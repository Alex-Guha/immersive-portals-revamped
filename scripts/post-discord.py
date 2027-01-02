#!/usr/bin/env python3
# Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
"""Posts a published GitHub release's notes to the Discord server, under a link to its file on CurseForge.

    python3 scripts/post-discord.py <tag> [--curseforge-file <id>] [--ping]

The link is the release's CurseForge file page: the id given (the upload's, from .github/workflows/publish.yml, which
posts once CurseForge has had time to review the file), else the file of the release's jar name in cfwidget's public
listing (approved files, cached up to an hour), else the project's page (its files list for a pre-release, whose
download is not the page's main one). The page is "page" under "curseforge" in scripts/mod-pages.json. The notes go as
message text, split at line breaks into Discord's 2000-character messages. --ping mentions the releases role under the
link; no other mention in the text pings anyone.

Needs gh (GH_TOKEN) and DISCORD_WEBHOOK (a channel webhook URL).
"""
import argparse
import json
import os
import pathlib
import subprocess
import sys
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
USER_AGENT = "DiscordBot (https://github.com/Alex-Guha/immersive-portals-revamped, 1)"
LIMIT = 2000
PING_ROLE = "1588941537662730240"   # the server's role for release announcements


def release_of(tag):
    release = json.loads(subprocess.run(
        ["gh", "release", "view", tag, "--json", "name,body,isDraft,isPrerelease,assets"],
        check=True, capture_output=True, text=True).stdout)
    if release["isDraft"]:
        sys.exit(f"{tag} is a draft: publish it first")
    return release


def curseforge_link(release, file_id):
    page = json.loads((ROOT / "scripts" / "mod-pages.json").read_text())["curseforge"]
    if not file_id:
        jars = [a["name"] for a in release["assets"] if a["name"].endswith(".jar") and not a["name"].endswith("-all.jar")]
        try:
            request = urllib.request.Request(f"https://api.cfwidget.com/{page['project']}", headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(request, timeout=30) as response:
                listing = json.load(response)
            file_id = next((f["id"] for f in listing.get("files", []) if f["name"] in jars), None)
        except (OSError, ValueError) as error:
            print(f"cfwidget: {error}")
    if file_id:
        return f"{page['page']}/files/{file_id}"
    return page["page"] + ("/files" if release["isPrerelease"] else "")


def messages_of(text):
    messages, current = [], ""
    for line in text.split("\n"):
        while len(line) > LIMIT:                  # a single overlong line: cut it hard
            if current:
                messages.append(current)
                current = ""
            messages.append(line[:LIMIT])
            line = line[LIMIT:]
        candidate = f"{current}\n{line}" if current else line
        if len(candidate) > LIMIT:
            messages.append(current)
            current = line
        else:
            current = candidate
    if current.strip():
        messages.append(current)
    return messages


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("tag")
    parser.add_argument("--curseforge-file", default="")
    parser.add_argument("--ping", action="store_true")
    args = parser.parse_args()
    webhook = os.environ.get("DISCORD_WEBHOOK", "").strip()
    if not webhook:
        sys.exit("the DISCORD_WEBHOOK secret is not set")
    release = release_of(args.tag)
    title = f"## Immersive Portals Revamped {release['name']}"
    if release["isPrerelease"]:
        title += " (pre-release)"
    link = curseforge_link(release, args.curseforge_file.strip())
    ping = f"\n<@&{PING_ROLE}>" if args.ping else ""
    text = f"{title}\n<{link}>{ping}\n\n{release['body'].strip()}".replace("\r\n", "\n")
    messages = messages_of(text)
    for i, content in enumerate(messages):
        roles = [PING_ROLE] if args.ping and i == 0 else []
        payload = {"content": content, "allowed_mentions": {"parse": [], "roles": roles}}
        request = urllib.request.Request(webhook + "?wait=true", data=json.dumps(payload).encode(),
                                         headers={"Content-Type": "application/json", "User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=30) as response:
            print(f"message {i + 1}/{len(messages)}: HTTP {response.status}")
        time.sleep(1)


if __name__ == "__main__":
    main()
