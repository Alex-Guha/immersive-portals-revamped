"""Copy the API guide (guides/api/*.md) into a checkout of the GitHub wiki, as pages named API, API-Ships, ...

Links between the guide's pages become wiki links; every other relative link becomes a link to the file on GitHub at the
given branch, and must point to a file or folder that exists in the repository. Each page it writes starts with a
marker comment, and only pages with that marker are ever replaced or deleted: the wiki's other pages are left alone.
Run by .github/workflows/wiki.yml; by hand from the repository root:
  python3 scripts/guides-to-wiki.py --check                                   check the links, write nothing
  python3 scripts/guides-to-wiki.py --wiki <wiki checkout> --repo <owner/name> --ref <branch>
"""
import argparse
import posixpath
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GUIDE = "guides/api"
MARKER = "<!-- Generated from " + GUIDE + "/"
LINK = re.compile(r"\]\(([^)\s]+)\)")


def anchors(path):
    """The heading anchors GitHub gives a markdown file: text lowercased, punctuation dropped, spaces as hyphens."""
    found, fenced = set(), False
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.lstrip().startswith("```"):
            fenced = not fenced
        elif not fenced and line.startswith("#"):
            text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", line.lstrip("#").strip())
            found.add(re.sub(r"[^\w\- ]", "", text.lower()).replace(" ", "-"))
    return found


def page_name(stem):
    """The wiki page for guides/api/<stem>.md: README is the guide's front page, API."""
    return "API" if stem == "README" else "API-" + stem[:1].upper() + stem[1:]


def rewrite(source, text, repo, ref, errors):
    """The page's text with its links made absolute or wiki-relative; bad links are added to errors."""
    def fix(match):
        target = match.group(1)
        if re.match(r"[a-z][a-z0-9+.-]*:", target):
            return match.group(0)
        if target.startswith("#"):
            if target[1:] not in anchors(ROOT / source):
                errors.append(f"{source}: {target} is no heading of the page")
            return match.group(0)
        path, _, anchor = target.partition("#")
        resolved = posixpath.normpath(posixpath.join(GUIDE, path))
        if resolved == ".." or resolved.startswith("../"):
            errors.append(f"{source}: {target} leaves the repository")
            return match.group(0)
        file = ROOT / resolved
        if not file.exists():
            errors.append(f"{source}: {target} does not exist ({resolved})")
            return match.group(0)
        if posixpath.dirname(resolved) == GUIDE and resolved.endswith(".md"):
            if anchor and anchor not in anchors(file):
                errors.append(f"{source}: {target} is no heading of {resolved}")
            new = page_name(Path(resolved).stem)
        else:
            new = f"https://github.com/{repo}/{'tree' if file.is_dir() else 'blob'}/{ref}/{resolved}"
        return "](" + new + ("#" + anchor if anchor else "") + ")"

    out, fenced = [], False
    for line in text.splitlines(keepends=True):
        if line.lstrip().startswith("```"):
            fenced = not fenced
        out.append(line if fenced else LINK.sub(fix, line))
    return "".join(out)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--wiki", type=Path, help="a checkout of the wiki repository to write the pages into")
    parser.add_argument("--repo", default="Alex-Guha/immersive-portals-revamped")
    parser.add_argument("--ref", default="beta", help="the branch the links to files point at")
    parser.add_argument("--check", action="store_true", help="check the links only")
    args = parser.parse_args()
    if not args.check and args.wiki is None:
        parser.error("give --wiki, or --check")

    sources = sorted((ROOT / GUIDE).glob("*.md"))
    if not sources:
        sys.exit(f"no pages in {GUIDE}")
    errors, pages = [], {}
    for source in sources:
        rel = f"{GUIDE}/{source.name}"
        header = (f"{MARKER}{source.name} in {args.repo} ({args.ref}) by scripts/guides-to-wiki.py: "
                  f"edit it there, as this page is overwritten. -->\n")
        pages[page_name(source.stem) + ".md"] = header + rewrite(rel, source.read_text(encoding="utf-8"), args.repo,
                                                                 args.ref, errors)
    if errors:
        sys.exit("broken links:\n  " + "\n  ".join(errors))
    if args.check:
        print(f"{len(pages)} pages, links fine")
        return

    for existing in sorted(args.wiki.glob("*.md")):
        if existing.name in pages:
            if not existing.read_text(encoding="utf-8").startswith(MARKER):
                sys.exit(f"{existing.name} is a wiki page this script did not make: rename the guide's page")
        elif existing.read_text(encoding="utf-8").startswith(MARKER):
            existing.unlink()
            print(f"removed {existing.name}")
    for name, text in pages.items():
        target = args.wiki / name
        if not target.exists() or target.read_text(encoding="utf-8") != text:
            target.write_text(text, encoding="utf-8")
            print(f"wrote {name}")


if __name__ == "__main__":
    main()
