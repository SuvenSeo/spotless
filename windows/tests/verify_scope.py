"""Read-only source fence for the Windows staging branch. No API or Git writes."""
from pathlib import Path
from subprocess import check_output
import os
import re

BASE = "3a2ecf941bb57efab431f087adf67ca3a21b7893"
TAG = "windows-v0.1.0-preview.1"
REPO = "SuvenSeo/spotless"
BRANCH = "refs/heads/work/spotless-windows"
WORKFLOW = ".github/workflows/spotless-windows-preview.yml"
UPDATER = "base/app/src/main/java/com/music/spotui/data/api/UpdateChecker.kt"


def require(condition: bool, detail: str) -> None:
    if not condition:
        raise RuntimeError(detail)


def check_android(source: str) -> None:
    # Android's releaseOf() strips a single leading 'v'. isNewer() compares
    # integer components before the first '-' treating non-numeric as zero.
    for part in ('/releases/latest', 'it.optBoolean("prerelease")', 'removePrefix("v")',
                 """v.substringBefore('-').split('.')""", 'it.toIntOrNull() ?: 0', 'endsWith(".apk")'):
        require(part in source, 'Re-audit Android version/channel parser: ' + part)
    major = TAG.removeprefix('v').split('-', 1)[0].split('.')[0]
    require((int(major) if major.isdigit() else 0) == 0, 'Windows tag could be newer than Android')
    require(TAG.startswith('windows-') and '-beta' not in TAG, 'Windows tag overlaps Android channel')


def git(*args: str) -> bytes:
    return check_output(['git', *args])


def verify() -> None:
    require(os.environ['GITHUB_REPOSITORY'] == REPO and os.environ['GITHUB_REF'] == BRANCH,
            'Not the designated Windows staging branch')
    head = os.environ['GITHUB_SHA']
    require(re.fullmatch('[a-f0-9]{40}', head) and head == git('rev-parse', 'HEAD').decode().strip(),
            'Checkout SHA differs from event')
    git('merge-base', '--is-ancestor', BASE, head)
    changes = [p for p in git('diff', '--no-renames', '--name-only', '-z', BASE, head).decode().split('\0') if p]
    require(changes, 'No changes to verify')
    for name in changes:
        require(name == WORKFLOW or name.startswith('windows/'), 'Unapproved path: ' + ascii(name))
        require(not name.casefold().startswith('windows/spotless.windows/spotify/'),
                'Isolated prototype must not be tracked: ' + ascii(name))
        require(not set(name.casefold().split('/')) & {'obj', 'bin', '.git', '.vs', '.idea', '__pycache__', '..'},
                'Generated or reserved path: ' + ascii(name))
        require(Path(name).suffix.lower() not in {'.pyc', '.exe', '.msi', '.pfx', '.pem', '.jks', '.keystore', '.key', '.apk', '.dll'},
                'Unexpected prebuilt binary or key: ' + ascii(name))
    for item in git('ls-tree', '-rz', head, '--', 'windows', WORKFLOW).split(b'\0'):
        if item:
            require(item.startswith((b'100644 blob ', b'100755 blob ')), 'No symlinks or submodules in Windows inputs')
    check_android(Path(UPDATER).read_text(encoding='utf-8'))
    print(f'{len(changes)} scoped changes from Android v15.0.7. No APK, tag, release or updater mutation.')


if __name__ == '__main__':
    verify()
