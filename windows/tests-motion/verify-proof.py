"""Guard the isolated source variant and export allowlisted installed evidence."""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys

BASE = "4253e91aa22f793004a86ae4414179c08b64bcb0"
BRANCH = "refs/heads/work/spotless-windows-motion-proof"
FLOW = ".github/workflows/spotless-windows-motion-proof.yml"
FILES = {FLOW, *(f"windows/Spotless.Windows/{name}" for name in (
    "MainWindow.Smoke.cs", "MainWindow.xaml.cs", "Views/Shell.cs",
    "Motion/MotionPolicy.cs", "Motion/WindowMotion.cs", "Motion/MainWindow.MotionSmoke.cs",
    "SpotifyOfficial/PersonalTrialChecks.cs",
)), *(f"windows/tests-motion/{name}" for name in (
    "Program.cs", "Spotless.MotionChecks.csproj", "README.md", "verify-proof.py",
))}


def need(ok, detail):
    if not ok:
        raise SystemExit(detail)


def git(*args):
    root = subprocess.check_output(["git", "rev-parse", "--show-toplevel"], text=True).strip()
    return subprocess.check_output(["git", "-C", root, *args])


def scope():
    sha = os.environ["GITHUB_SHA"]
    need(os.environ["GITHUB_REPOSITORY"] == "SuvenSeo/spotless"
         and os.environ["GITHUB_REF"] == BRANCH
         and re.fullmatch("[0-9a-f]{40}", sha)
         and git("rev-parse", "HEAD").decode().strip() == sha, "Unexpected motion job ref or checkout.")
    git("merge-base", "--is-ancestor", BASE, sha)
    changed = set(filter(None, git("diff", "--name-only", "--no-renames", "-z", BASE, sha).decode().split("\0")))
    need(changed == FILES, "Unexpected or missing motion-variant files.")
    actual = set()
    for row in filter(None, git("ls-tree", "-rz", sha, "--", *sorted(FILES)).decode().split("\0")):
        info, name = row.split("\t", 1)
        need(info.startswith(("100644 blob ", "100755 blob ")) and name in FILES, "Unexpected source type or link.")
        actual.add(name)
    need(actual == FILES, "Source missing or replaced in the exact commit.")
    print("Verified exact variant scope; no auth, assets, dependencies, configuration or installer edits.")
    return sha


def hashed(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def proof(root):
    sha = scope()
    ev = root / "evidence"
    load = lambda name: json.loads((ev / (name + ".json")).read_text(encoding="utf-8"))
    ui, pkg, audio = load("ui"), load("package"), load("audio")
    setup = root / "stage/Spotless-0.1.0-preview.1-win-x64-Setup.exe"
    need(all(pkg.get(k) == "passed" for k in ("install", "reinstall", "uninstall"))
         and pkg.get("build") == sha and pkg.get("signature") == "NotSigned"
         and pkg.get("release") == "not published" and pkg.get("isolatedData") == "preserved"
         and pkg.get("enrollment") == "copied synthetic pair" and pkg.get("sha256") == hashed(setup),
         "Installed artifact or source provenance did not verify.")
    need(ui.get("ui") == "passed" and ui.get("transitions", 0) >= 44, "Installed rendering/resize check missing.")
    motion = ui.get("motion")
    need(motion == {"browseTransportReuses": 64, "reducedMotion": "passed",
                    "surfaces": "passed", "queuedAudio": "unchanged"}, "Installed motion proof missing.")
    typography, viewports, spotify = ui["typography"], ui["viewports"], ui["spotify"]
    need(set(typography) == set(ui["screens"]) and all(
        t.get("display", 0) > 0 and t.get("body", 0) > 0 for t in typography.values()), "Installed typography proof missing.")
    compact = [{"layout": v["layout"], **v["compact"]} for v in viewports if v["layout"] <= 1]
    need(len(viewports) == 4 and viewports[0]["layout"] <= 1
         and all(c.get("settingsReachable") is True for c in compact), "Narrow Spotlight/Settings proof missing.")
    need(spotify.get("welcome") == "real Welcome click: cancel, denied/retry, OAuth-shaped fixture, playlist navigation"
         and spotify.get("offline") == "passed" and spotify.get("network") == "none; fixtures only",
         "Installed Welcome cancel/retry and synthetic direct connection checks missing.")
    need(audio.get("decode") == "passed" and audio.get("transport") in ("passed", "no-audio-device"),
         "Missing Windows decoder/transport result.")
    match = re.search(r"([\d,]+) assertions passed\. 50,000 seeded interruption/policy operations",
                      (ev / "motion-host.log").read_text(encoding="utf-8-sig"))
    need(match and int(match[1].replace(",", "")) >= 116_000, "Portable interruption checks missing.")

    # Only synthetic library app-scene renders. No account views, raw logs,
    # app/installer binaries, profile, ticket, or commercial imagery.
    output = root / "motion-proof"
    output.mkdir(exist_ok=False)
    captures = {name: ui["captures"][name] for name in ("home", "player", "lyrics", "queue", "mini")}
    captures.update({"welcome": ui["welcomeSha256"], "home-620": viewports[0]["resized"]["home"]})
    images = {}
    for name, expected in captures.items():
        source = ev / (name + ".png")
        need(source.is_file() and 24 <= source.stat().st_size <= 8_000_000, "Missing app-scene PNG.")
        with source.open("rb") as stream:
            header = stream.read(24)
        need(header[:8] == b"\x89PNG\r\n\x1a\n" and header[12:16] == b"IHDR", "App render is not a PNG.")
        width, height = struct.unpack(">II", header[16:24])
        need(250 < width <= 4096 and 250 < height <= 4096 and hashed(source) == expected.lower(), "App render did not match receipt.")
        shutil.copyfile(source, output / source.name)
        images[name] = dict(width=width, height=height, sha256=expected.lower())
    receipt = dict(baseCommit=BASE, motionCommit=sha, runId=os.environ["GITHUB_RUN_ID"],
                   runAttempt=os.environ["GITHUB_RUN_ATTEMPT"], status="passed", motion=motion,
                   source="Exact signed-out x64 installed build; synthetic auth only, no Spotify network or account",
                   packageSha256=pkg["sha256"], installedAndRetainedData=pkg["isolatedData"],
                   typography=typography, viewportTransitions=ui["transitions"], compact=compact,
                   hostAssertions=int(match[1].replace(",", "")), windowsDecode=audio["decode"],
                   windowsTransport=audio["transport"], appSceneCaptures=images,
                   limits="Still XAML captures; no physical FPS, captured motion, or real OS setting event observation.")
    (output / "motion-report.json").write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
    print(f"Installed motion proof passed for {sha}; only receipt and app-scene PNGs retained.")


if __name__ == "__main__":
    if sys.argv[1:] == ["scope"]:
        scope()
    elif len(sys.argv) == 3 and sys.argv[1] == "proof":
        proof(Path(sys.argv[2]))
    else:
        raise SystemExit("usage: verify-proof.py scope | proof ISOLATED_RUNNER_ROOT")
