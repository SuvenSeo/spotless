"""Run the real unpackaged Windows installer, WinUI app and per-user uninstaller on disposable CI only."""
from __future__ import annotations
from pathlib import Path
import hashlib
import json
import os
import subprocess
import sys
import time

SETUP = 'Spotless-0.1.0-preview.2-win-x64-Setup.exe'
CLIENT = 'Spotless.Windows.exe'
EXPECTED = {CLIENT, 'Spotless.Windows.dll', 'Spotless.Core.dll', 'coreclr.dll', 'hostfxr.dll',
            'Microsoft.ui.xaml.dll', 'Microsoft.WindowsAppRuntime.dll', 'Assets/Spotless.ico',
            'Assets/Demo/demo.json'}
EXPECTED_PRI = {'Spotless.Windows.pri', 'Microsoft.UI.pri', 'Microsoft.UI.Xaml.Controls.pri', 'Microsoft.WindowsAppRuntime.pri'}


def require(condition: bool, message: str) -> None:
    if not condition:
        raise RuntimeError(message)


def digest(path: Path) -> str:
    with path.open('rb') as file:
        return hashlib.file_digest(file, 'sha256').hexdigest()


def verify_resources(folder: Path, evidence: Path, stage: str) -> dict[str, dict]:
    # A self-contained publish can contain the framework indexes but omit the
    # application's own PRI. A successful compiler exit would not catch that.
    rows = {}
    for path in folder.rglob('*.pri'):
        with path.open('rb') as data:
            header = data.read(16)
        rows[path.relative_to(folder).as_posix()] = dict(
            size=path.stat().st_size, signature=header[:8].decode('ascii', 'replace'),
            declared=int.from_bytes(header[12:16], 'little'), sha256=digest(path))
    (evidence / f'pri-{stage}.json').write_text(json.dumps(rows, indent=2), encoding='utf-8')
    print('Resource indexes', stage, json.dumps(rows), flush=True)
    missing = {k.lower() for k in EXPECTED_PRI} - {k.lower() for k in rows}
    require(not missing, f'{stage} missing PRI: ' + ', '.join(sorted(missing)))
    for name, info in rows.items():
        require(info['signature'].startswith('mrm_pri') and info['size'] == info['declared'] > 16,
                f'{stage} invalid PRI: {name}')
    return rows


def startup_report(evidence: Path) -> None:
    """Capture only the failing app's events on the disposable runner, never a dump or other apps."""
    query = r"""
    $ErrorActionPreference = 'Continue'
    $ProgressPreference = 'SilentlyContinue'
    $since = (Get-Date).AddMinutes(-5)
    Write-Output "Interactive runner: $([Environment]::UserInteractive)"
    Write-Output "OS: $([Environment]::OSVersion.Version)"
    foreach ($dll in 'vcruntime140.dll','vcruntime140_1.dll','mfplat.dll','mf.dll') {
        $binary = Get-Item -LiteralPath (Join-Path "$env:WINDIR\System32" $dll) -ErrorAction SilentlyContinue
        Write-Output "$dll : $($binary.VersionInfo.FileVersion)"
    }
    Get-WinEvent -FilterHashtable @{LogName='Application';Id=1000,1001,1026;StartTime=$since} -ErrorAction SilentlyContinue |
        Where-Object { $_.Message -match 'Spotless[.]Windows' } |
        Select-Object -First 6 -Property TimeCreated,ProviderName,Id,Message | Format-List | Out-String -Width 220
    """
    try:
        diagnostic = subprocess.run(['pwsh', '-NoProfile', '-NonInteractive', '-Command', query],
                                    capture_output=True, text=True, errors='replace', timeout=20)
        (evidence / 'startup-events.log').write_text(diagnostic.stdout[:15000], encoding='utf-8')
    except (OSError, subprocess.TimeoutExpired) as error:
        print('Event summary unavailable:', error)
    for name in ('startup.log', 'startup-events.log', 'qa-phases.log', 'failure.txt'):
        path = evidence / name
        if path.exists():
            print(name, path.read_text(encoding='utf-8', errors='replace')[:12000], flush=True)


def manifest(folder: Path) -> dict[str, str]:
    rows = {}
    for path in folder.rglob('*'):
        require(not path.is_symlink() and not getattr(path, 'is_junction', lambda: False)(), 'Unexpected link: ' + path.name)
        if not path.is_file() or path.suffix.lower() == '.pdb':
            continue
        require(path.suffix.lower() not in {'.pfx', '.key', '.pem', '.jks', '.keystore', '.apk', '.log', '.user'},
                'Unexpected private/build file: ' + path.name)
        rows[path.relative_to(folder).as_posix()] = digest(path)
    missing = {name.lower() for name in EXPECTED} - {name.lower() for name in rows}
    require(not missing, 'Incomplete self-contained output: ' + ', '.join(sorted(missing)))
    return rows


def install_check() -> None:
    require(sys.platform == 'win32' and os.getenv('GITHUB_ACTIONS') == 'true' and os.getenv('RUNNER_ENVIRONMENT') == 'github-hosted',
            'Run installation smoke only on a disposable GitHub-hosted Windows runner.')
    root = Path(os.environ['RUNNER_TEMP']).resolve() / 'SpotlessQA'
    published, staging = root / 'app', root / 'stage'
    evidence = root / 'evidence'
    evidence.mkdir(parents=True, exist_ok=True)
    profile = root / 'profile'
    target = root / 'Installed Spotless'
    fixtures = root / 'fixtures'
    require(not profile.exists() and not target.exists() and not staging.exists(), 'Stale QA directory')
    require((fixtures / 'tone.wav').is_file() and (fixtures / 'tone.flac').is_file(), 'Missing generated media')
    songs = {p: digest(p) for p in fixtures.iterdir() if p.is_file()}
    staging.mkdir()
    expected = manifest(published)
    indexes = verify_resources(published, evidence, 'publish')

    compiler = Path(os.environ['ProgramFiles(x86)']) / 'Inno Setup 6' / 'ISCC.exe'
    require(compiler.is_file(), 'Windows image is missing Inno Setup 6.')
    enrollment_test = os.getenv('SPOTLESS_QA_ENROLLMENT') == '1'
    enrollment_dst = Path(os.environ['LOCALAPPDATA']) / 'Spotless' / 'PersonalSpotify'
    enrollment_src = staging / 'Spotify-Setup'
    enrollment_bytes = {
        'registration.signed': b'CI-only synthetic invalid ticket; must not authorize',
        'ApprovedAttribution.png': b'CI-only synthetic invalid mark; must not authorize',
    }
    if enrollment_test:
        require(not enrollment_dst.exists() and not enrollment_src.exists(), 'Unexpected real enrollment on disposable runner.')
    subprocess.run([str(compiler), '/Qp', '/DProductDir=' + str(published), '/DInstallerDir=' + str(staging),
                    *(['/DPersonalTrial=1'] if enrollment_test else []),
                    str(Path('installer/Spotless.iss').resolve())], check=True, timeout=480)
    setup = staging / SETUP
    require(setup.is_file() and setup.stat().st_size > 1_000_000, 'Installer did not build')
    status = subprocess.check_output(
        ['pwsh', '-NoProfile', '-NonInteractive', '-Command',
         '(Get-AuthenticodeSignature -LiteralPath $env:SPOTLESS_SETUP_FILE).Status.ToString()'],
        env={**os.environ, 'SPOTLESS_SETUP_FILE': str(setup)}, text=True, timeout=60).strip()
    require(status == 'NotSigned', 'Unexpected evaluation signature state: ' + status)
    fingerprint = digest(setup)
    print(f'Unsigned, CI-only setup: {setup.stat().st_size} bytes / SHA-256 {fingerprint}', flush=True)

    def run(path: Path, args: list[str], timeout: int, smoke: bool = False) -> None:
        env = os.environ.copy()
        if smoke:
            env.update(SPOTLESS_CI_SMOKE='1', SPOTLESS_QA_FIXTURES=str(fixtures),
                       SPOTLESS_QA_EVIDENCE=str(evidence), SPOTLESS_QA_DATA=str(profile))
        print('Running:', path.name, *args, flush=True)
        try:
            subprocess.run([str(path), *args], env=env, check=True, cwd=path.parent, timeout=timeout)
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
            if isinstance(error, subprocess.CalledProcessError):
                print(f'{path.name} returned 0x{error.returncode & 0xffffffff:08X}', flush=True)
            if smoke:
                startup_report(evidence)
            raise

    quiet = ['/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/SP-']
    for attempt in (1, 2):
        if enrollment_test and attempt == 2:
            enrollment_src.mkdir()
            for filename, blob in enrollment_bytes.items():
                (enrollment_src / filename).write_bytes(blob)
        run(setup, [*quiet, '/NOICONS', '/DIR=' + str(target),
                    '/LOG=' + str(evidence / f'install-{attempt}.log')], 240)
        if enrollment_test and attempt == 1:
            require(not enrollment_dst.exists(), 'Installer created enrollment from no sidecars.')
        if enrollment_test and attempt == 2:
            require(all((enrollment_dst / name).read_bytes() == value for name, value in enrollment_bytes.items()),
                    'Installer did not provision both sidecar files in current-user AppData.')
            print('Enrollment sidecars copied to the expected per-user folder; fixture is not a valid ticket.', flush=True)
        installed = manifest(target)
        require(verify_resources(target, evidence, f'install-{attempt}') == indexes,
                'Resource indexes differ from publish output')
        require(all(installed.get(n) == sha for n, sha in expected.items()), 'Installed payload bytes differ from publish output')
        if attempt == 1:
            run(target / CLIENT, ['--smoke-test', '--verify-spotify-fixture'], 230, smoke=True)
            ui = json.loads((evidence / 'ui.json').read_text(encoding='utf-8'))
            require(ui['ui'] == 'passed' and ui['transitions'] >= 44 and len(ui['screens']) >= 11, 'Missing UI evidence')
            for name in ui['screens']:
                png = evidence / (name + '.png')
                require(png.is_file() and digest(png) == ui['captures'][name].lower(), 'Capture unavailable: ' + name)
            spotify = ui['spotify']
            require(spotify['offline'] == 'passed' and spotify['network'] == 'none; fixtures only'
                    and spotify['appData'] == 'unchanged' and spotify['IndexReads'] == 1 and spotify['DetailReads'] == 3,
                    'Missing or unexpected native Spotify fixture evidence')
            if enrollment_test:
                require(spotify.get('welcome') == 'real Welcome click: cancel, denied/retry, OAuth-shaped fixture, playlist navigation',
                        'Missing installed Welcome click, retry, browser-consent fixture and library navigation proof.')
            spotify_captures = ('spotify-unconfigured', 'spotify-index', 'spotify-playlist', 'spotify-stale', 'spotify-disconnected')
            require(set(spotify['captures']) == set(spotify_captures), 'Missing Spotify screenshots')
            for name in spotify_captures:
                image = evidence / (name + '.png')
                require(image.is_file() and digest(image) == spotify['captures'][name].lower(),
                        'Spotify capture unavailable: ' + name)
            require(len({spotify['captures'][name] for name in spotify_captures[:-1]}) == 4,
                    'Spotify states did not render distinct screenshots')
            audio = json.loads((evidence / 'audio.json').read_text(encoding='utf-8'))
            require(audio['decode'] == 'passed' and audio['transport'] in ('passed', 'no-audio-device'), 'Audio self-test failed')
            print(json.dumps(audio), flush=True)
            if audio['transport'] == 'no-audio-device':
                print('::warning::Windows decoded FLAC, but there is no rendering endpoint. Audible transport is untested.')
            require((profile / 'library.json').is_file(), 'First run did not persist its isolated library.')
            for path in profile.glob('library.json*'):
                raw = path.read_bytes()
                require(not any(canary in raw for canary in (b'Synthetic Midnight Archive', b'fixture-no-real-account',
                    b'Returned after disconnect')), 'Spotify fixture metadata was written to the local library')
        else:
            run(target / CLIENT, ['--smoke-test', '--verify-restart'], 90, smoke=True)
            require(json.loads((evidence / 'restart.json').read_text(encoding='utf-8'))['restart'] == 'passed',
                    'Second launch did not recover data.')
    if enrollment_test:
        # Synthetic sidecars are removed before handing off the no-ID artifact.
        for filename in enrollment_bytes:
            (enrollment_src / filename).unlink()
            (enrollment_dst / filename).unlink()
        enrollment_src.rmdir()
        enrollment_dst.rmdir()
    retained = digest(profile / 'library.json')
    uninstallers = list(target.glob('unins*.exe'))
    require(len(uninstallers) == 1, 'Expected one in-place installation.')
    run(uninstallers[0], [*quiet, '/LOG=' + str(evidence / 'uninstall.log')], 180)
    deadline = time.monotonic() + 20
    while (target / CLIENT).exists() and time.monotonic() < deadline:
        time.sleep(0.2)
    require(not any((target / name).exists() for name in expected), 'Uninstall left application files behind.')
    require(digest(profile / 'library.json') == retained, 'Uninstaller removed or changed the QA library.')
    require(all(digest(p) == sha for p, sha in songs.items()), 'Uninstaller removed or changed a source file.')
    package = dict(sha256=fingerprint, signature=status, filesCompared=len(expected),
                   install='passed', reinstall='passed', uninstall='passed', isolatedData='preserved',
                   build=os.environ['GITHUB_SHA'], release='not published', enrollment='copied synthetic pair' if enrollment_test else 'not configured')
    (evidence / 'package.json').write_text(json.dumps(package, indent=2), encoding='utf-8')
    print(json.dumps(package))
    with Path(os.environ['GITHUB_STEP_SUMMARY']).open('a', encoding='utf-8') as summary:
        summary.write('### Windows verification only\n')
        summary.write(f'- Installed and compared {len(expected)} files twice. Relaunch recovered the test library. Uninstall preserved it.\n')
        summary.write(f'- {len(ui["screens"])} rendered XAML screens and {ui["transitions"]} resize/navigation steps.\n')
        summary.write(f'- Windows FLAC decode: {audio["decode"]}. Render endpoint transport: {audio["transport"]}.\n')
        summary.write('- Spotify UI: disabled by default; offline fixture index, filter, detail, stale data and disconnect passed.\n')
        summary.write('- No signed-in account or physical laptop tested. No installer published.\n')


if __name__ == '__main__':
    install_check()
