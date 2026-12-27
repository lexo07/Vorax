"""Render one Minecraft release from a versioned CHANGELOG.md. Exit nonzero on incomplete notes."""
import argparse
import re
from pathlib import Path

def group_changes(body):
    """Fold older subsystem headings into the two public patch-note sections."""
    groups = {"Features": [], "Bug Fixes": []}
    parts = re.split(r"^### +(.+)$", body, flags=re.M)
    # Some archived releases put a dependency note before their first list.
    if len(parts) > 1 and parts[0].strip() and not re.search(r"^[-*] +\S", parts[0], re.M):
        parts[2] = parts[0].strip() + "\n\n" + parts[2].lstrip()
        parts[0] = ""
    for title, block in [("", parts[0]), *zip(parts[1::2], parts[2::2])]:
        block = block.strip()
        if not title and not block:
            continue
        if not re.search(r"^[-*] +\S", block, re.M):
            raise ValueError(f"Missing changes under {title or 'the version heading'}")
        if re.search(r"^#+\s", block, re.M):
            raise ValueError("Use only Features and Bug Fixes under the version heading")
        fixes = title.strip().casefold() in {"bug fixes", "bugfixes", "fixed", "fixes"}
        for item in re.split(r"(?=^[-*] +\S)", block, flags=re.M):
            if item.strip() and not item.startswith(("- ", "* ")):
                groups["Bug Fixes" if fixes else "Features"].append(item.rstrip() + "\n")
            elif item.strip():
                # Older releases sometimes mix explicit fix bullets into one list.
                correction = fixes or re.match(r"^[-*] +fix(?:ed|es)?\b", item, re.I)
                groups["Bug Fixes" if correction else "Features"].append(item.rstrip())

    sections = ["### " + name + "\n\n" + "\n".join(items)
                for name, items in groups.items() if items]
    if not sections:
        raise ValueError("Describe at least one player-facing change")
    return "\n\n".join(sections) + "\n"


def render(text,version):
    version=version.removeprefix("v")
    number=r"\d+\.\d+(?:\.\d+)?(?:[-+][A-Za-z0-9.+-]+)?"
    if not re.fullmatch(number,version):
        raise ValueError("Expected a release version")
    # Some projects group releases under a title with Minecraft and loader information.
    title=rf"^# [^\n]+? v?({number}) · Minecraft [^\n]+$"
    if re.search(title,text,re.M):
        text=re.sub(r"^## ", "### ", text, flags=re.M)
        text=re.sub(title,r"## \1",text,flags=re.M)
    headings=list(re.finditer(r"^## (.+)$",text,re.M))
    matches=[i for i,h in enumerate(headings) if re.fullmatch(
        rf"(?:v?{re.escape(version)}|\[v?{re.escape(version)}\]\([^)]+\))(?: +[-\u2013] +\d{{4}}-\d{{2}}-\d{{2}})?",h[1].strip())]
    if len(matches)!=1:
        raise ValueError(f"Expected one changelog entry for {version}")
    i=matches[0]
    body=text[headings[i].end():headings[i+1].start() if i+1<len(headings) else None].strip()
    if re.search(r"(?im)\b(TODO|TBD|FIXME|PLACEHOLDER|UNRELEASED)\b|^[-*]\s*(?:none|n/a|bug fixes|various improvements|miscellaneous fixes)\.?[ \t]*$",body):
        raise ValueError("Replace placeholders and generic bullets with concrete changes")
    if re.search(r"(?im)^(?:[-*] +)?(?:replace (?:the |your )?(?:previous|old) jar\b|"
                 r"install vorax on (?:both |the )|(?:vorax (?:v?\d\S* )?)?requires minecraft (?:java )?\d)",body):
        raise ValueError("Keep installation steps and version requirements in the mod description")
    return group_changes(body)

if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag")
    parser.add_argument("--changelog",type=Path,default=Path("CHANGELOG.md"))
    parser.add_argument("--out",type=Path)
    parser.add_argument("--metadata",type=Path)
    args=parser.parse_args()
    try:
        if args.metadata:
            metadata=args.metadata.read_text(encoding="utf-8-sig")
            version=re.search(r'(?ms)^\[\[mods\]\].*?^version\s*=\s*"([^"]+)"',metadata)
            if not version or version[1]!=args.tag.removeprefix("v"):
                raise ValueError("The version in neoforge.mods.toml must match the release")
        body=render(args.changelog.read_text(encoding="utf-8-sig"),args.tag)
    except ValueError as err:
        parser.error(str(err))
    if args.out:
        if args.out.resolve()==args.changelog.resolve():
            parser.error("Use a separate release file")
        args.out.parent.mkdir(parents=True,exist_ok=True)
        args.out.write_text(body,encoding="utf-8",newline="\n")
    else:
        print(body,end="")
