"""Previous verified no-ID installer -> new EXE alone, only on disposable hosted Windows CI.

Run after tests/installed.py (which must have uninstalled the candidate). Do not run on an
owner machine or include a real registration. The older EXE is authorized here by an exact
previous CI fingerprint, never by the in-app updater trust policy.
"""
from __future__ import annotations
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import winreg

APP_ID = 'Spotless.Windows.PersonalTrial'
KEY = rf'SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\{APP_ID}_is1'
PREVIOUS_SHA = 'b3eb6309369526544d7a1236537fc19f28923a8bc6ba88ba88b499fbee162282'
TEST_FILES = {
    'registration.signed': b'fixture-only invalid registration; do not authorize\n',
    'ApprovedAttribution.png': b'fixture-only invalid attribution; do not authorize\n',
}
PROFILE_BYTES = b'{"Folders":[],"Favorites":[],"Playlists":[],"Settings":{"upgrade-canary":"personal profile retained"}}\n'
QUIET = ['/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/SP-']


def need(condition: bool, message: str) -> None:
    if not condition:
        raise RuntimeError(message)


def sha(path: Path) -> str:
    with path.open('rb') as source:
        return hashlib.file_digest(source, 'sha256').hexdigest()


def install_record() -> dict[str, str] | None:
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, KEY, 0,
                            winreg.KEY_READ | winreg.KEY_WOW64_64KEY) as item:
            return {name: winreg.QueryValueEx(item, name)[0] for name in ('InstallLocation', 'DisplayVersion')}
    except FileNotFoundError:
        return None


def run(exe: Path, *args: str) -> None:
    subprocess.run([str(exe), *QUIET, *args], cwd=exe.parent, check=True, timeout=240)


def main() -> None:
    need(sys.platform == 'win32' and os.environ.get('RUNNER_ENVIRONMENT') == 'github-hosted'
         and os.environ.get('GITHUB_ACTIONS') == 'true' and os.environ.get('GITHUB_REPOSITORY') == 'SuvenSeo/spotless'
         and os.environ.get('GITHUB_REF') == 'refs/heads/work/spotless-windows-personal',
         'This proof is only for the exact hosted Windows trial branch.')
    cli = argparse.ArgumentParser()
    cli.add_argument('--previous', type=Path, required=True)
    cli.add_argument('--candidate', type=Path, required=True)
    cli.add_argument('--allow-same-version', action='store_true',
                     help='Label a same-version different-build proof accurately; no version bump claimed.')
    args = cli.parse_args()
    root = Path(os.environ['RUNNER_TEMP']).resolve() / 'SpotlessQA'
    old, new = args.previous.resolve(strict=True), args.candidate.resolve(strict=True)
    need(old.is_relative_to(root / 'baseline-exe') and new.is_relative_to(root / 'stage')
         and old.suffix.casefold() == new.suffix.casefold() == '.exe',
         'Installer inputs are not in the separate expected disposable roots.')
    digest_old, digest_new = sha(old), sha(new)
    need(digest_old == PREVIOUS_SHA and digest_new != digest_old, 'Prior installer fingerprint changed or same EXE supplied.')
    report = json.loads((root / 'evidence' / 'package.json').read_text(encoding='utf-8'))
    need(report['sha256'] == digest_new and report['build'] == os.environ.get('GITHUB_SHA')
         and report['reinstall'] == 'passed' and report['uninstall'] == 'passed',
         'Candidate is not the exact already-verified current artifact.')
    expected_app = sha(root / 'app' / 'Spotless.Windows.dll')
    target = root / 'Previous Personal Trial'
    local = Path(os.environ['LOCALAPPDATA']) / 'Spotless'
    profile, enroll = local / 'Windows-PersonalTrial', local / 'PersonalSpotify'
    source = old.parent / 'Spotify-Setup'
    paths = [target, profile, enroll, source, new.parent / 'Spotify-Setup']
    need(all(not p.exists() for p in paths) and install_record() is None, 'Runner contains prior data or configuration.')
    logs = root / 'evidence'
    source.mkdir()
    try:
        for name, content in TEST_FILES.items():
            (source / name).write_bytes(content)
        run(old, '/NOICONS', '/DIR=' + str(target), '/LOG=' + str(logs / 'upgrade-old.log'))
        previous = install_record()
        need(previous is not None and Path(previous['InstallLocation']).resolve() == target.resolve(),
             'Prior setup did not register the expected Personal Trial ID and location.')
        need(all((enroll / name).read_bytes() == content for name, content in TEST_FILES.items()),
             'Prior installer did not provision both synthetic sidecars.')
        old_app = sha(target / 'Spotless.Windows.dll')
        need(old_app != expected_app, 'Expected a different application payload in the upgrade.')
        for name in TEST_FILES:
            (source / name).unlink()
        source.rmdir()
        profile.mkdir()
        (profile / 'library.json').write_bytes(PROFILE_BYTES)

        # No /DIR override and no enrollment inputs: Windows/Inno must choose existing install.
        run(new, '/NOICONS', '/LOG=' + str(logs / 'upgrade-new.log'))
        after = install_record()
        need(after is not None and Path(after['InstallLocation']).resolve() == target.resolve()
             and sha(target / 'Spotless.Windows.dll') == expected_app,
             'EXE-only install did not update the same registered application.')
        need(len(list(target.glob('unins*.exe'))) == 1, 'Upgrade created a second uninstaller.')
        need((profile / 'library.json').read_bytes() == PROFILE_BYTES
             and all((enroll / name).read_bytes() == content for name, content in TEST_FILES.items()),
             'Replacement EXE changed the profile or retained enrollment.')

        version = re.compile(r'(\d+)\.(\d+)\.(\d+)(?:-preview\.(\d+)|\.(\d+))?\Z')
        before_version = version.fullmatch(previous['DisplayVersion'])
        after_version = version.fullmatch(after['DisplayVersion'])
        need(before_version is not None and after_version is not None, 'Unexpected version format.')
        build = lambda m: tuple(int(m[i] or 0) for i in (1, 2, 3)) + (int(m[4] or m[5] or 0),)
        older, newer = build(before_version), build(after_version)
        need(newer > older or (args.allow_same_version and newer == older),
             'Replacement was not a newer version (use --allow-same-version only for a preview rebuild).')
        uninstaller = next(target.glob('unins*.exe'))
        run(uninstaller, '/LOG=' + str(logs / 'upgrade-uninstall.log'))
        need(install_record() is None and not (target / 'Spotless.Windows.dll').exists()
             and (profile / 'library.json').read_bytes() == PROFILE_BYTES
             and all((enroll / name).read_bytes() == content for name, content in TEST_FILES.items()),
             'Uninstall did not preserve isolated profile and enrollment or did not remove the app.')
        proof = dict(passed=True, mode='cross-version' if newer > older else 'same-version different builds',
                     previous=previous['DisplayVersion'], installed=after['DisplayVersion'],
                     previousSha256=digest_old, replacementSha256=digest_new,
                     preservedProfile=True, preservedSyntheticEnrollment=True, replacementExeOnly=True,
                     actualSpotifySessionTested=False, systemTrustChanged=False)
        (logs / 'personal-upgrade.json').write_text(json.dumps(proof, indent=2), encoding='utf-8')
        print(json.dumps(proof), flush=True)
    finally:
        # Never remove a non-fixture or guessed location, even on failure.
        for folder in (source, enroll):
            for name, content in TEST_FILES.items():
                path = folder / name
                if path.is_file() and not path.is_symlink() and path.read_bytes() == content:
                    path.unlink()
            if folder.is_dir() and not any(folder.iterdir()):
                folder.rmdir()
        marker = profile / 'library.json'
        if marker.is_file() and not marker.is_symlink() and marker.read_bytes() == PROFILE_BYTES:
            marker.unlink()
        if profile.is_dir() and not any(profile.iterdir()):
            profile.rmdir()


if __name__ == '__main__':
    main()
