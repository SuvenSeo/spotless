#!/usr/bin/env python3
"""Keep the public and legacy What's New unchanged; append a bounded machine-readable stable history."""
from pathlib import Path
import os
import re
import sys

STABLE = re.compile(r"\d{1,5}\.\d{1,5}\.\d{1,5}")
MARKER = "<!-- spotless-release-history-v1"


def sections(source):
    for section in re.split(r"(?m)(?=^## )", source):
        heading, _, content = section.partition("\n")
        if heading.startswith("## "):
            yield heading[3:].strip(), content.strip()


def release_body(source, target):
    entries = dict(sections(source))
    current = entries.get(target, "")
    if not current:
        raise ValueError(f"No notes for {target}")
    if not STABLE.fullmatch(target):
        return current + "\n"
    number = lambda v: tuple(map(int, v.split(".")))
    earlier = sorted(
        (v for v in entries if STABLE.fullmatch(v) and number(v) <= number(target)),
        key=number, reverse=True,
    )[:16]
    rows = [
        f"## {v}\n{entries[v]}"
        for v in earlier
        if entries[v] and len(entries[v]) <= 1800 and "-->" not in entries[v]
    ]
    history = "\n".join(rows)
    if not history or len(history) > 30000:
        return current + "\n"
    # Installed copies before 15.0.4 stop display before the Full Changelog heading.
    repo = os.environ.get("GITHUB_REPOSITORY", "SuvenSeo/spotless")
    prev = next((v for v in earlier if v != target), None)
    link = f": https://github.com/{repo}/compare/v{prev}...v{target}" if prev and re.fullmatch(r"[\w.-]+/[\w.-]+", repo) else ""
    return f"{current}\n\n**Full Changelog**{link}\n\n{MARKER}\n{history}\n-->\n"


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit("usage: release_history.py CHANGELOG VERSION")
    sys.stdout.write(release_body(Path(sys.argv[1]).read_text(encoding="utf-8"), sys.argv[2]))
