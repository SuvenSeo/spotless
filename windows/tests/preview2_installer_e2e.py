"""Exercise the two actual Personal Trial installers. Disposable hosted CI only.

Never use real enrollment. Report ordinary setup/recovery separately from the older
setup's downgrade behavior and explicit, complete setup-folder replacements.
"""
from __future__ import annotations

import ctypes as ct
import hashlib
import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path
from zipfile import ZipFile

if sys.platform == "win32":
    import winreg

PREVIEWS = {
    1: (16857338325, "684a786a0e35c62462f0510a8ece9720a873b0dc21a14235ad51b6976b8a184e",
        "b3eb6309369526544d7a1236537fc19f28923a8bc6ba88ba88b499fbee162282"),
    2: (16861285904, "004ab06691157d8ebb442db648fc78c8756faa55011f160cb585ab99b9e240fa",
        "f592e87a380686a127b7187f7a91154c9b8298b2819cf4176e3a1d5f00df7c5f"),
}
ARTIFACT_EXE = "Spotless-Windows-Personal-Trial-x64-Setup.exe"
APP = "Spotless.Windows.exe"
PRODUCT = "Spotless Personal Trial"
KEY = r"SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\Spotless.Windows.PersonalTrial_is1"
SETUP = ["/VERYSILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/SP-"]
FIXTURE = {"registration.signed": b"not a real ticket; fixture A only",
           "ApprovedAttribution.png": b"not an image; fixture A only"}
PREFS = b'{"Settings":{"preserve":"existing library"},"Playlists":[],"Favorites":[]}\n'
BACKUP = b'{"Settings":{"preserve":"backup library"},"Playlists":[],"Favorites":[]}\n'


def need(ok, reason):
    if not ok:
        raise RuntimeError(reason)


def hashfile(path):
    with path.open("rb") as src:
        return hashlib.file_digest(src, "sha256").hexdigest()


def checked_exe(root, version):
    path = root / f"Preview {version} \u2013 \u0ba4\u0bae\u0bbf\u0bb4\u0bcd" / f"Spotless-Windows-Preview-{version}-Setup.exe"
    need(not path.is_symlink() and path.resolve().is_relative_to(root) and
         hashfile(path) == PREVIEWS[version][2], "Unexpected installer path or fingerprint")
    return path


def download(root):
    root.mkdir(exist_ok=False)
    for version, (artifact_id, archive_sha, exe_sha) in PREVIEWS.items():
        archive = root / f"p{version}.zip"
        with archive.open("xb") as stream:
            subprocess.run(["gh", "api", f"repos/SuvenSeo/spotless/actions/artifacts/{artifact_id}/zip"],
                           stdout=stream, check=True, timeout=150)
        need(hashfile(archive) == archive_sha, "Immutable upstream artifact digest mismatch")
        with ZipFile(archive) as z:
            need(sorted(z.namelist()) == sorted([ARTIFACT_EXE, "SHA256SUMS.txt"]) and
                 50_000_000 < z.getinfo(ARTIFACT_EXE).file_size < 100_000_000 and
                 z.getinfo("SHA256SUMS.txt").file_size < 200, "Unexpected delivery format")
            need(z.read("SHA256SUMS.txt").decode("ascii").split() == [exe_sha, ARTIFACT_EXE],
                 "SHA256SUMS.txt mismatch")
            folder = root / f"Preview {version} \u2013 \u0ba4\u0bae\u0bbf\u0bb4\u0bcd"
            folder.mkdir()
            out = folder / f"Spotless-Windows-Preview-{version}-Setup.exe"
            out.write_bytes(z.read(ARTIFACT_EXE))
            path = checked_exe(root, version)
            need(list(folder.iterdir()) == [path], "Extra input next to setup")
            print(f"Preview {version}: {path.stat().st_size} bytes, {exe_sha}; source EXE only", flush=True)


def record():
    try:
        key = winreg.OpenKey(winreg.HKEY_CURRENT_USER, KEY, 0, winreg.KEY_READ | winreg.KEY_WOW64_64KEY)
    except FileNotFoundError:
        return None
    with key:
        return {k: winreg.QueryValueEx(key, k)[0] for k in ("InstallLocation", "DisplayVersion", "UninstallString")}


def registered(target, version):
    row = record()
    need(row and Path(row["InstallLocation"]).resolve() == target.resolve() and
         row["DisplayVersion"] == f"0.1.0-preview.{version}", "Wrong version or target in user Apps")
    files = list(target.glob("unins*.exe"))
    need(len(files) == 1 and Path(row["UninstallString"].strip('"')).resolve() == files[0].resolve(),
         "Missing, duplicate or misdirected uninstaller")
    return files[0]


def files(target):
    result = {}
    for path in target.rglob("*"):
        need(not path.is_symlink() and not getattr(path, "is_junction", lambda: False)(),
             "Unexpected link")
        if not path.is_file() or re.fullmatch(r"unins\d+\.(exe|dat|msg)", path.name, flags=re.I):
            continue
        need(path.suffix.lower() not in {".signed", ".apk", ".key", ".pfx", ".pem", ".pdb"}
             and path.name != "ApprovedAttribution.png", "Unexpected bundled input")
        result[path.relative_to(target).as_posix()] = hashfile(path)
    return result


def wait_missing(paths):
    deadline = time.monotonic() + 20
    while any(p.exists() for p in paths) and time.monotonic() < deadline:
        time.sleep(.25)
    need(not any(p.exists() for p in paths), "Uninstall did not remove app or Start menu link")


def lock_upgrade(binary, setup, root):
    # Simulate a running process holding one old DLL for reading. Never kill a process.
    kernel = ct.WinDLL("kernel32", use_last_error=True)
    kernel.CreateFileW.argtypes = [ct.c_wchar_p, ct.c_uint32, ct.c_uint32, ct.c_void_p,
                                  ct.c_uint32, ct.c_uint32, ct.c_void_p]
    kernel.CreateFileW.restype = ct.c_void_p
    kernel.CloseHandle.argtypes = [ct.c_void_p]
    handle = kernel.CreateFileW(str(binary), 0x80000000, 1, None, 3, 0x80, None)
    need(handle not in (None, ct.c_void_p(-1).value), "Test could not hold installed DLL")
    try:
        code = subprocess.run([str(setup), *SETUP, "/NOCLOSEAPPLICATIONS",
                               "/LOG=" + str(root / "busy.log")], cwd=setup.parent, timeout=150).returncode
        print("Locked DLL setup exit code:", code, flush=True)
        need(code != 0, "Setup reported success while an old library was locked")
        return code
    finally:
        kernel.CloseHandle(handle)


def exercise(root, mode, info):
    need(not os.getenv("GH_TOKEN") and not os.getenv("GITHUB_TOKEN"), "No repo token when executing tests")
    local = Path(os.environ["LOCALAPPDATA"])
    target = local / "Programs" / PRODUCT
    link = Path(os.environ["APPDATA"]) / "Microsoft/Windows/Start Menu/Programs" / (PRODUCT + ".lnk")
    profile = local / "Spotless/Windows-PersonalTrial"
    enrollment = local / "Spotless/PersonalSpotify"
    old, new = checked_exe(root, 1), checked_exe(root, 2)
    side = new.parent / "Spotify-Setup"
    need(not any(p.exists() for p in [target, link, profile, enrollment, side, old.parent / "Spotify-Setup"])
         and record() is None, "Runner isn't disposable and clean")
    info.update(mode=mode, preview2Sha=PREVIEWS[2][2], syntheticOnly=True, systemTrustChanged=False,
                actualSpotifySession=False, completed=[])
    steps = info["completed"]

    def passed(label):
        steps.append(label)
        print(f"{len(steps):02d}. {label}", flush=True)

    def setup(n):
        exe = checked_exe(root, n)
        subprocess.run([str(exe), *SETUP], cwd=exe.parent, timeout=150, check=True)
        registered(target, n)
        need(link.is_file() and (target / APP).is_file(), "No app or Start menu link")

    def uninstall(n):
        exe = registered(target, n)
        subprocess.run([str(exe), *SETUP], cwd=target, check=True, timeout=150)
        wait_missing([target / APP, target / "Spotless.Windows.dll", link, exe])
        need(record() is None and not files(target), "Uninstall left registered package files")

    if mode == "shortcut":
        setup(2)
        passed("Reinstalled exact Preview 2 alone for normal user-mode startup")
        for step in ("first", "again"):
            subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-STA", "-File",
                            str(Path(__file__).with_name("preview2_shortcut_e2e.ps1")), step],
                           check=True, timeout=120)
            data = json.loads((profile / "library.json").read_bytes())
            need(data["Settings"].get("demo") == "on" and data["Settings"].get("welcome-pearl-completed") == "yes"
                 and len(data["Playlists"]) == 1 and len(data["Playlists"][0]["TrackIds"]) == 5
                 and len(data["Queue"]["Items"]) == 5, "Real profile missing demo playlist or queue")
            if step == "first":
                before = data
                passed("Start menu -> normal Welcome, no Spotify enrollment, Try the demo -> Home -> close")
            else:
                need(data["Playlists"] == before["Playlists"] and data["Queue"] == before["Queue"],
                     "Saved queue or playlist changed across reinstall")
                passed("Reopened from Start menu after reinstall; five-track queue and playlist unchanged")
            retained = hashfile(profile / "library.json")
            uninstall(2)
            need(hashfile(profile / "library.json") == retained, "User library changed on uninstall")
            if step == "first":
                setup(2)
                need(hashfile(profile / "library.json") == retained, "User library changed on reinstall")
                passed("Removed and reinstalled while preserving true local profile")
        passed("Uninstalled, removed shortcut, retained demo library")
        return

    setup(2)
    expected = files(target)
    need(not profile.exists() and not enrollment.exists() and len(expected) == 534 and
         all(name in expected for name in (APP, "Spotless.Windows.dll", "Assets/Demo/demo.json")),
         "Clean installation was incomplete or provisioned a profile")
    info["payloadFiles"] = len(expected)
    passed("Standalone EXE in Unicode folder, no sidecars, default path, one uninstaller and Start menu link")
    def preserved():
        need((profile / "library.json").read_bytes() == PREFS and (profile / "library.json.bak").read_bytes() == BACKUP
             and all((enrollment / k).read_bytes() == blob for k, blob in FIXTURE.items()),
             "Installer altered saved state or retained setup unexpectedly")

    if mode == "install":
        side.mkdir()
        members = list(FIXTURE)
        for name in members:
            (side / name).write_bytes(FIXTURE[name])
            setup(2)
            need(not enrollment.exists() and files(target) == expected, "A partial setup pair was installed or changed the app")
            (side / name).unlink()
            passed("Partial setup sidecar ignored: " + name)
        for name, blob in FIXTURE.items():
            (side / name).write_bytes(blob)
        setup(2)
        need(files(target) == expected, "Complete setup pair changed application files")
        for name in members:
            (side / name).unlink()
        side.rmdir()
        profile.mkdir(parents=True)
        (profile / "library.json").write_bytes(PREFS)
        (profile / "library.json.bak").write_bytes(BACKUP)

        preserved()
        passed("Complete synthetic pair provisioned; setup files then removed")
        (target / "Assets/Demo/demo.json").write_bytes(b"repair fixture: missing demo index")
        (target / "Assets/Spotless.ico").unlink()
        setup(2)
        need(files(target) == expected, "Repair did not restore original bytes")
        preserved()
        passed("One-EXE repair restored missing icon and damaged index without data loss")
        uninstall(2)
        preserved()
        passed("Uninstall removed user shortcut, registration and app; profile, backup, setup preserved")
        setup(2)
        need(files(target) == expected, "Reinstall changed payload")
        preserved()
        passed("Reinstall with the EXE alone preserved profile, backup and synthetic enrollment")
        # Verify the adjacent complete-folder case separately. Both pairs are invalid, so no real account exists.
        side.mkdir()
        for name, blob in FIXTURE.items():
            (side / name).write_bytes(blob + b"-replacement")
        setup(2)
        changed = [(enrollment / k).read_bytes() != b for k, b in FIXTURE.items()]
        need(all(changed) or not any(changed), "Mixed setup pair after reinstall")
        info["completeAdjacentFolderReplacedExistingSetup"] = all(changed)
        if all(changed):
            print("::warning::Both nearby setup files replaced the existing synthetic pair before app verification.", flush=True)
        for name in FIXTURE:
            (side / name).unlink()
        side.rmdir()
        passed("Measured complete, adjacent setup-folder replacement behavior")
    else:
        profile.mkdir(parents=True)
        (profile / "library.json").write_bytes(PREFS)
        (profile / "library.json.bak").write_bytes(BACKUP)
        enrollment.mkdir()
        for name, data in FIXTURE.items():
            (enrollment / name).write_bytes(data)
        uninstall(2)
        setup(1)
        prior = files(target)
        need(prior["Spotless.Windows.dll"] != expected["Spotless.Windows.dll"], "Not two different versions")
        preserved()
        info["lockedFileExit"] = lock_upgrade(target / "Spotless.Windows.dll", new, root)
        registered(target, 1)
        immediate = files(target)
        time.sleep(3)
        settled = files(target)
        changed = sorted(n for n in prior.keys() & settled.keys() if prior[n] != settled[n])
        missing = sorted(prior.keys() - settled.keys())
        extra = sorted(settled.keys() - prior.keys())
        new_files = sorted(n for n in settled if settled[n] != prior.get(n) and expected.get(n) == settled[n])
        info["rollback"] = {
            "exact": prior == settled, "initialExact": prior == immediate,
            "changed": changed[:16], "changedCount": len(changed),
            "missing": missing[:16], "missingCount": len(missing),
            "extra": extra[:16], "extraCount": len(extra),
            "matchesNewVersion": new_files[:16], "newFileCount": len(new_files),
            "priorVersionRegistered": True, "lockedLibraryPreserved": prior["Spotless.Windows.dll"] == settled.get("Spotless.Windows.dll")
        }
        print("Exact rollback report:", json.dumps(info["rollback"]), flush=True)
        preserved()
        if prior != settled:
            print("::warning::After the locked-file failure, the payload no longer matched the earlier installation.", flush=True)
        else:
            passed("Blocked upgrade rolled back cleanly with original files, version and data")
        setup(2)
        actual = files(target)
        need(all(actual.get(n) == v for n, v in expected.items()), "Retry after rollback lost current files")
        info["priorOnlyFilesAfterUpgrade"] = len(set(actual) - set(expected))
        preserved()
        passed("Retry with Preview 2 EXE alone updated the correct app and preserved data")

        # A previous EXE cannot be changed by the newer build. Report what it actually does.
        rc = subprocess.run([str(old), *SETUP], cwd=old.parent, timeout=150).returncode
        preserved()
        if rc == 0:
            registered(target, 1)
            observed = files(target)
            need(all(observed.get(n) == v for n, v in prior.items()), "Downgrade left the app inconsistent")
            info.update(previousInstallerAllowsDowngrade=True, newerFilesLeftAfterDowngrade=len(set(observed) - set(prior)))
            print("::warning::The older installer allows replacing Preview 2 with Preview 1.", flush=True)
            setup(2)
        else:
            registered(target, 2)
            info.update(previousInstallerAllowsDowngrade=False)
        need(files(target) == actual, "Unexpected files after recovering to Preview 2")
        preserved()
        passed("Measured downgrade behavior and restored Preview 2 payload")

    uninstall(2)
    need((profile / "library.json").read_bytes() == PREFS and (profile / "library.json.bak").read_bytes() == BACKUP,
         "Uninstallation removed preserved data")
    # Only remove fixture files created during this run. Never unlink unknown files.
    for name, seq in FIXTURE.items():
        file = enrollment / name
        need(file.read_bytes() in (seq, seq + b"-replacement") and not file.is_symlink(), "Unexpected non-fixture")
        file.unlink()
    enrollment.rmdir()
    for name in ("library.json", "library.json.bak"):
        (profile / name).unlink()
    profile.rmdir()
    passed("Final uninstall and bounded synthetic cleanup complete")
    if mode == "upgrade":
        need(info["rollback"]["exact"], "The previous installation was not completely restored after a locked-file failure.")


def main():
    need(sys.platform == "win32" and os.getenv("RUNNER_ENVIRONMENT") == "github-hosted" and
         os.getenv("GITHUB_ACTIONS") == "true" and os.getenv("GITHUB_REPOSITORY") == "SuvenSeo/spotless"
         and os.getenv("GITHUB_REF") == "refs/heads/work/spotless-windows-preview2-installer-e2e",
         "Only the scoped disposable Windows CI branch is supported")
    root = Path(os.environ["RUNNER_TEMP"]).resolve() / "Preview2Standalone"
    mode = sys.argv[1]
    if mode == "download":
        download(root)
        return
    need(mode in ("install", "shortcut", "upgrade"), "Incorrect test mode")
    info = {"passed": False}
    try:
        exercise(root, mode, info)
        info["passed"] = True
    finally:
        (root / (mode + ".json")).write_text(json.dumps(info, indent=2), encoding="utf-8")
        print(json.dumps(info), flush=True)


if __name__ == "__main__":
    main()
