#!/usr/bin/env python3
"""Fail-closed checks and provenance for a hermetic Spotless Android release."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

SHA = re.compile(r"^[0-9a-f]{64}$")
COMMIT = re.compile(r"^[0-9a-f]{40}$")
VERSION = re.compile(r"^(0|[1-9]\d*)\.[0-9]\.(0|[1-9]\d?)$")
PACKAGE = "app.spotless.music"
VARIANTS = {"ARMv8": {"arm64-v8a"}, "ARMv7": {"armeabi-v7a"},
            "universal": {"arm64-v8a", "armeabi-v7a"}, "TV": {"arm64-v8a", "armeabi-v7a"}}
GITHUB_PATH = re.compile(r"^[A-Za-z0-9_./+@-]+$")


# One-release owner deferral. Present on approve/spotless-16.2.0 only;
# the signed candidate, workflows and general physical-test requirement are unchanged.
V1620_DEFER = {
    "candidate": "b5eb39a1de243a19ecb3ba180b88fd94356cc597",
    "tree": "02afede0646b2ce67991d6ef5b54584e46020163",
    "checker_blob": "27eaf53bf985d514ead83570fa30f716a24e07a8",
    "draft": 489085055,
    "manifest": "a407d3f2d0852600a785dce46b653865e7b5819e46296135c76ae36c926061fe",
    "arm": "51b62eec2c0acb402088884f424abcab3e6c4d86e5c93dfd7bc52a6ac969da39",
    "run": 50485862815,
    "attempt": 1,
    "visual_run": 50485862815,
    "visual_attempt": 1,
    "visual_workflow_head": "b5eb39a1de243a19ecb3ba180b88fd94356cc597",
    "visual_artifact": 17308844065,
    "visual_digest": "sha256:2bd36e05b914933bca6ded89606ecab550454ccc61e4dfaabd75d43ae7fe94eb"
}
V1620_AUTHORIZATION = {
    "repository_owner": "SuvenSeo",
    "decision": "Ship 16.2.0 without phone checks",
    "manual_only": True
}
V1620_VISUAL = {
    "run": 50485862815,
    "artifact": 17308844065,
    "archive_sha256": "sha256:2bd36e05b914933bca6ded89606ecab550454ccc61e4dfaabd75d43ae7fe94eb",
    "candidate_commit": "b5eb39a1de243a19ecb3ba180b88fd94356cc597",
    "candidate_tree": "02afede0646b2ce67991d6ef5b54584e46020163"
}
V1620_VERDICTS = {
    "REAL_PHONE_landscape_rotation_cutout_and_controls": "deferred",
    "REAL_PHONE_60_120Hz_transitions_scroll_and_input": "deferred",
    "REAL_PHONE_playback_seek_interruption_and_route_continuity": "deferred",
    "NATIVE_PREVIEW_landscape_and_artist_visual_review": "pass",
    "NATIVE_PREVIEW_marketplace_android_visual_review": "pass"
}
V1620_REQUIRED_JOBS = {
    "155777644494": [
        "Capture exact candidate native visual evidence",
        "Run actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1",
        "Check exact reviewed release source before native review",
        "Run actions/setup-java@d1374f8ac74474200d16ef8ecee22c7ae7a51880",
        "Run android-actions/setup-android@be39fa834029ff78f1a44aa3bb0819b8fc2bd8fd",
        "Run gradle/actions/setup-gradle@e8fca55a592a1b6a1217db26eec54c8faaf5aceb",
        "Fetch and verify the Android unit test runtime",
        "Bootstrap the verified Android updater dependency",
        "Compile Android debug source and capture native Compose fixtures",
        "Store only native preview PNGs and provenance"
    ],
    "155777644700": [
        "Verify exact Record Shop flows on Android API 30",
        "Run actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1",
        "Match the read-only device lane to the exact release revision",
        "Run actions/setup-java@d1374f8ac74474200d16ef8ecee22c7ae7a51880",
        "Run android-actions/setup-android@be39fa834029ff78f1a44aa3bb0819b8fc2bd8fd",
        "Run gradle/actions/setup-gradle@e8fca55a592a1b6a1217db26eec54c8faaf5aceb",
        "Bootstrap the verified Android updater dependency",
        "Run offline Record Shop Android instrumentation with the exact release version",
        "Require each offline Android Marketplace case to pass without skips",
        "Retain only Android Marketplace test evidence"
    ],
    "155779374986": [
        "candidate / release_lint",
        "Run actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1",
        "Run actions/setup-java@d1374f8ac74474200d16ef8ecee22c7ae7a51880",
        "Run android-actions/setup-android@be39fa834029ff78f1a44aa3bb0819b8fc2bd8fd",
        "Run gradle/actions/setup-gradle@e8fca55a592a1b6a1217db26eec54c8faaf5aceb",
        "Check reviewed stable revision",
        "Bootstrap the verified Android updater dependency",
        "Require full release-variant lint on the exact stable version"
    ],
    "155779375053": [
        "candidate / host",
        "Run actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1",
        "Run actions/setup-java@d1374f8ac74474200d16ef8ecee22c7ae7a51880",
        "Run android-actions/setup-android@be39fa834029ff78f1a44aa3bb0819b8fc2bd8fd",
        "Run gradle/actions/setup-gradle@e8fca55a592a1b6a1217db26eec54c8faaf5aceb",
        "Check reviewed stable revision",
        "Fetch and verify the Android unit test runtime",
        "Bootstrap the verified Android updater dependency",
        "Regression-test the fail-closed release contract",
        "First independent release dependency receipt",
        "Unit tests and screenshot comparison on the exact stable version",
        "Preserve and require the complete, passing host suite",
        "Lint non-baselined errors",
        "Verify installed release notes and focused checks with the stable build version",
        "Record focused app test cases separately from the full suite",
        "Verify performance tooling and ART rule syntax",
        "Lossless FLAC extension tests",
        "Collect lint evidence in the same artifact root",
        "Upload host-only evidence"
    ],
    "155783539072": [
        "candidate / signed_candidate",
        "Run actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1",
        "Run actions/setup-java@d1374f8ac74474200d16ef8ecee22c7ae7a51880",
        "Run android-actions/setup-android@be39fa834029ff78f1a44aa3bb0819b8fc2bd8fd",
        "Run gradle/actions/setup-gradle@e8fca55a592a1b6a1217db26eec54c8faaf5aceb",
        "Check reviewed stable revision",
        "Fetch and verify the Android unit test runtime",
        "Bootstrap the verified Android updater dependency",
        "Compare exact same-revision dependencies on a second runner",
        "Signing key",
        "Release APKs",
        "Clean local signing material",
        "Verify the exact previous stable and new signed APK sets",
        "Verify ART profile on the exact signed candidate",
        "Prove signed update transports reconstruct byte-identical APKs",
        "Verify exact signed in-place upgrade and restart on Android API 30",
        "Verify Liked Songs chooser with real Android screen taps",
        "Record pointer case evidence",
        "Record hardware limits",
        "Upload signed-build evidence, not an installable candidate",
        "Prepare sealed candidate",
        "Stage a private draft only"
    ]
}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def json_read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def stable_code(version):
    require(VERSION.fullmatch(version), f"Invalid stable version: {version}")
    major, minor, patch = (int(i) for i in version.split("."))
    code = 1000 * major + 100 * minor + patch
    require(0 < code <= 2100000000, "Android versionCode out of range")
    return code


def reference(version):
    stable_code(version)
    path = Path("tools/android-release") / f"{version}.json"
    result = json_read(path)
    require(result["schema"] == 1 and result["version"] == version, "Wrong release contract/version")
    require(COMMIT.fullmatch(result["base_commit"]), "Invalid base commit")
    require(COMMIT.fullmatch(result["base_tree"]), "Invalid base tree")
    require(SHA.fullmatch(result["certificate"]), "Invalid stable certificate")
    require(result["version_code"] == stable_code(version), "Invalid version code")
    require(result["previous_code"] == stable_code(result["previous"]), "Invalid previous code")
    require(result["version_code"] > result["previous_code"], "Non-upgrade version")
    require(result["baseline_digests"].keys() == VARIANTS.keys(), "Incomplete previous asset set")
    require(all(SHA.fullmatch(v) for v in result["baseline_digests"].values()), "Invalid previous asset hashes")
    return result


def preflight(args):
    spec = reference(args.version)
    require(os.environ.get("GITHUB_REPOSITORY") == "SuvenSeo/spotless", "Wrong repository")
    run_head = args.expected_head
    release_ref = f"refs/heads/release/spotless-{args.version}"
    require(COMMIT.fullmatch(run_head) and
            command("git", "rev-parse", "HEAD") == run_head == os.environ.get("GITHUB_SHA"),
            "Not the exact workflow revision")
    if args.publish_order:
        require(os.environ.get("GITHUB_REF") == f"refs/heads/approve/spotless-{args.version}" and
                os.environ.get("GITHUB_EVENT_NAME") == "push", "Wrong explicit approval branch")
        order = Path(f"tools/android-release/{args.version}-publish.json")
        order_rel = order.as_posix()
        require(len(command("git", "rev-list", "--parents", "-n1", "HEAD").split()) == 2,
                "Approval must be a single-parent commit")
        approval = json_read(order)
        candidate = approval["candidate_commit"]
        changed = set(command("git", "diff", "--no-renames", "--name-only", "HEAD^", "HEAD").splitlines())
        if approval["schema"] == 1:
            require(changed == {order_rel}, "Approval commit must add exactly one release evidence file")
        else:
            bound = V1620_DEFER
            require(approval["schema"] == 2 and args.version == "16.2.0" and candidate == bound["candidate"] and
                    approval["verification_sha256"] == bound["manifest"] and
                    approval["device_review"]["schema"] == 2 and
                    changed == {order_rel, "tools/android_release_quality.py"} and
                    command("git", "rev-parse", f"{candidate}^{{tree}}") == bound["tree"],
                    "The one-time exception requires the exact 16.2.0 candidate, approval checker and evidence file")
        require(COMMIT.fullmatch(candidate) and command("git", "rev-parse", "HEAD^") == candidate and
                command("git", "diff", "--no-renames", "--diff-filter=A", "--name-only",
                        candidate, run_head) == order_rel and
                command("git", "ls-remote", "origin", release_ref).split()[0] == candidate,
                "Approval must immediately follow the still-current candidate with no code changes")
        require(SHA.fullmatch(approval["verification_sha256"]), "Invalid approval evidence SHA")
    else:
        require(os.environ.get("GITHUB_REF") == release_ref, "Wrong stable release branch")
        candidate = run_head
    previous = "v" + spec["previous"]
    require(command("git", "rev-parse", f"{previous}^{{commit}}") == spec["base_commit"], "Wrong baseline commit")
    require(command("git", "rev-parse", f"{previous}^{{tree}}") == spec["base_tree"], "Wrong baseline tree")
    subprocess.run(["git", "merge-base", "--is-ancestor", spec["base_commit"], candidate], check=True)
    with Path(f"tools/android-release/{args.version}-approved-paths.txt").open() as f:
        paths = [line.strip() for line in f if line.strip() and not line.startswith("#")]
    require(paths and len(paths) == len(set(paths)) and
            all(GITHUB_PATH.fullmatch(path) and not path.startswith("/") and
                ".." not in Path(path).parts for path in paths), "Invalid or empty reviewed path set")
    require(all(not re.fullmatch(r"\.github/workflows/publish-spotless-(?!"+re.escape(args.version)+r"\.yml$).+\.yml",
                                  path) for path in paths), "History-changing release path")
    actual = set(command("git", "diff", "--no-renames", "--name-only", "-z",
                         spec["base_commit"], candidate).split("\x00")) - {""}
    msg = f"Release scope changed; unreviewed={sorted(actual-set(paths))}; absent={sorted(set(paths)-actual)}"
    require(set(paths) == actual, msg)
    build = Path("base/app/build.gradle.kts").read_text()
    require('app.spotless.music' in build and
            re.search(r"(?m)^## "+re.escape(args.version)+r"\s*$", Path("CHANGELOG.md").read_text()),
            "Missing stable version or package")
    existing = command("git", "ls-remote", "origin", f"refs/tags/v{args.version}")
    require(not existing, "Target tag already exists")
    current = command("gh", "api", "repos/SuvenSeo/spotless/releases/latest", "--jq", ".tag_name")
    require(current == previous, "Latest stable changed; restart from the new release")
    with Path(os.environ["GITHUB_ENV"]).open("a", encoding="utf-8") as out:
        vals = {"VERSION": args.version, "PREVIOUS": previous, "CODE": spec["version_code"],
                "PREVIOUS_CODE": spec["previous_code"], "PACKAGE": PACKAGE,
                "STABLE_CERT_SHA256": spec["certificate"], "RELEASE_SHA": candidate,
                "RELEASE_REF": release_ref, "PREVIOUS_SHA": spec["base_commit"]}
        out.writelines(f"{k}={v}\n" for k, v in vals.items())
    print(f"Approved paths: {len(paths)}; baseline {previous}; exact {candidate}")


def apk_set(args):
    spec = reference(args.version)
    previous = args.baseline
    version = spec["previous"] if previous else args.version
    code = spec["previous_code"] if previous else spec["version_code"]
    actual = {path.name for path in args.apk_dir.glob("*.apk")}
    expected = {f"Spotless-{version}-{name}.apk" for name in VARIANTS}
    require(actual == expected, f"Wrong APK set: unexpected={sorted(actual-expected)} missing={sorted(expected-actual)}")
    rows = []
    for variant, abis in VARIANTS.items():
        apk = args.apk_dir / f"Spotless-{version}-{variant}.apk"
        signatures = command(str(args.build_tools / "apksigner"), "verify", "--print-certs", str(apk))
        observed = re.findall(r"(?m)^Signer #\d+ certificate SHA-256 digest: (\w+)$", signatures)
        require(observed == [spec["certificate"]], f"Unexpected signer for {apk.name}")
        badging = command(str(args.build_tools / "aapt2"), "dump", "badging", str(apk))
        expect = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
        require(badging.splitlines()[0].startswith(expect+" ") and
                "application-label:'Spotless'" in badging.splitlines(), f"Unexpected metadata for {apk.name}")
        # With current packaging, universal and TV have both ARM ABIs and no x86 tracks.
        native = re.findall(r"(?m)^native-code: (.+)$", badging)
        require(len(native) == 1 and set(re.findall(r"'([^']+)'", native[0])) == abis,
                f"Unexpected ABI for {apk.name}: {native}")
        digest = sha256(apk)
        if previous:
            require(digest == spec["baseline_digests"][variant], f"Previous official APK digest changed: {variant}")
        rows.append({"name": apk.name, "sha256": digest, "bytes": apk.stat().st_size,
                     "abis": sorted(abis), "cert_sha256": observed[0], "package": PACKAGE,
                     "version": version, "version_code": code})
    args.output.write_text(json.dumps(rows, indent=2) + "\n")
    print(f"Verified {len(rows)} {version} APK signatures, identities and file hashes")


def parse_reports(root):
    paths = sorted(root.rglob("TEST-*.xml"))
    cases = []
    for path in paths:
        suite = ET.parse(path).getroot()
        for case in suite.iter("testcase"):
            outcomes = {child.tag for child in case if child.tag in {"skipped", "failure", "error"}}
            require(len(outcomes) <= 1, f"Conflicting test outcomes in {path}")
            name = case.attrib.get("name", "")
            cls = case.attrib.get("classname", suite.attrib.get("name", ""))
            require(name and cls, f"Missing case identity in {path}")
            cases.append({"class": cls, "test": name, "status": next(iter(outcomes), "pass"),
                          "file": path.relative_to(root).as_posix()})
    return cases


def reports(args):
    if args.contract:
        required = reference(args.contract)["required_host_tests"]
        require(isinstance(required, list) and required and all(isinstance(i, str) and "#" in i for i in required),
                "Add exact P0 regression case IDs to the reviewed release contract")
        require(len(set(required)) == len(required), "Duplicated required contract cases")
        args.must_pass.extend(required)
    cases = parse_reports(args.root)
    totals = {state: sum(x["status"] == state for x in cases)
              for state in ("pass", "failure", "error", "skipped")}
    passed = [f'{x["class"]}#{x["test"]}' for x in cases if x["status"] == "pass"]
    missing = [test for test in args.must_pass if passed.count(test) != 1]
    summary = {"lane": args.lane, "variant": args.variant, "head": os.getenv("GITHUB_SHA"),
               "fixture": args.fixture, "totals": totals, "required_missing_or_duplicated": missing,
               "cases": cases}
    args.output.write_text(json.dumps(summary, indent=2) + "\n")
    if path := os.getenv("GITHUB_STEP_SUMMARY"):
        with Path(path).open("a") as out:
            out.write(f"### {args.lane}\n\n{args.variant}. Fixture: {args.fixture}. "
                      + ", ".join(f"{count} {state}" for state, count in totals.items())
                      + (f". Missing or duplicated required tests: {', '.join(missing)}" if missing else ".") + "\n\n")
    print(json.dumps(totals, sort_keys=True))
    if args.gate:
        require(totals["pass"] > 0 and not totals["failure"] and not totals["error"] and not missing,
                f"Release test lane did not pass: {args.lane}")


def allowed_assets(names, version):
    declared_apks = {f"Spotless-{version}-{variant}.apk" for variant in VARIANTS}
    require(declared_apks <= set(names), "Missing signed APK")
    require({"SHA256SUMS.txt", "Lossless-FLAC-1.2.7.zip"} <= set(names), "Missing signed hashes or FLAC extension")
    require({name + ".xz" for name in declared_apks} <= set(names), "Missing whole-APK transport")
    spec = reference(version)
    deltas = {f"Spotless-{version}-{variant}.apk.from-{digest}.spdelta.xz"
              for variant, digest in spec["baseline_digests"].items()}
    require(f"Spotless-{version}-ARMv8.apk.from-{spec['baseline_digests']['ARMv8']}.spdelta.xz" in names,
            "Missing expected ARMv8 delta")
    extra = set(names) - declared_apks - {"SHA256SUMS.txt", "Lossless-FLAC-1.2.7.zip"}
    require(extra <= deltas | {name + ".xz" for name in declared_apks}, "Unexpected release asset")
    return declared_apks


def seal(args):
    spec = reference(args.version)
    head = os.environ["RELEASE_SHA"]
    require(COMMIT.fullmatch(head), "Missing exact candidate revision")
    files = {p.name: p for p in args.assets}
    require(len(files) == len(args.assets), "Duplicate names in release bundle")
    apks = allowed_assets(files, args.version)
    listed_sums = {line.split(maxsplit=1)[1].lstrip("*"): line.split(maxsplit=1)[0]
                   for line in files["SHA256SUMS.txt"].read_text().splitlines() if line}
    expected_sums = {name: sha256(files[name]) for name in apks}
    require(listed_sums == expected_sums, "APK checksums manifest differs from delivered files")
    signed = json_read(args.signed)
    require({item["name"]: item["sha256"] for item in signed} == expected_sums and len(signed) == len(apks),
            "Exact release APKs differ from tested candidate")
    require(all(item["cert_sha256"] == spec["certificate"] and item["package"] == PACKAGE and
                item["version"] == args.version and item["version_code"] == spec["version_code"] for item in signed),
            "Different signing identity or version")
    host = json_read(args.host_report)
    cases = host["cases"]
    passes = [f"{case['class']}#{case['test']}" for case in cases if case["status"] == "pass"]
    require(host["head"] == head and spec["required_host_tests"] and
            all(passes.count(case) == 1 for case in spec["required_host_tests"]) and
            not host["totals"]["failure"] and not host["totals"]["error"],
            "Host proof did not pass the exact release revision and required P0 regressions")
    pointer = json_read(args.pointer_report)
    require(pointer["head"] == head and pointer["totals"]["pass"] > 0 and
            not pointer["totals"]["failure"] and not pointer["totals"]["error"],
            "Pointer test evidence does not match this revision")
    require(args.smoke.read_text().strip() == head, "Signed upgrade did not verify this exact candidate")
    require(sha256(files["Lossless-FLAC-1.2.7.zip"]) ==
            "4f52cfe11290d828cec1b6cd22bbfde3b73a14e165e9d65cc6f0d307775ba822",
            "Lossless extension no longer matches its reviewed unchanged version")
    manifest = {"schema": 1, "tag": f"v{args.version}", "target_commit": head,
                "previous": f"v{spec['previous']}", "package": PACKAGE, "version_code": spec["version_code"],
                "ci_run_id": os.environ["GITHUB_RUN_ID"], "usertest_required": spec["manual_gates"],
                "certificate": spec["certificate"], "host": host["totals"], "pointer": pointer["totals"],
                "signed_smoke": "Android API 30 emulator with ARM translation, muted, signed upgrade/restart",
                "required_host_tests": spec["required_host_tests"],
                "apk_proof": signed,
                "assets": [{"name": name, "size": p.stat().st_size, "digest": "sha256:" + sha256(p)}
                           for name, p in sorted(files.items())]}
    args.output.write_text(json.dumps(manifest, sort_keys=True, indent=2) + "\n")
    print(f"Draft verification manifest SHA-256: {sha256(args.output)}")


def public_action_result(kind, ident):
    # Exact evidence is read from the repository, not inferred from an approval comment.
    from urllib.request import Request, urlopen
    require(kind in {"runs", "jobs", "artifacts"} and type(ident) is int, "Invalid Actions evidence reference")
    endpoint = f"https://api.github.com/repos/SuvenSeo/spotless/actions/{kind}/{ident}"
    req = Request(endpoint, headers={"Accept": "application/vnd.github+json",
                                     "X-GitHub-Api-Version": "2022-11-28",
                                     "User-Agent": "Spotless-16.2.0-approved-release-evidence"})
    with urlopen(req, timeout=15) as response:
        require(response.status == 200 and response.geturl() == endpoint, "Unexpected GitHub evidence redirect")
        return json.load(response)


def v1620_automated_evidence(bound):
    def exact_run(run_id, commit, branch, name, attempt):
        run = public_action_result("runs", run_id)
        require(run.get("id") == run_id and run.get("head_sha") == commit and
                run.get("head_branch") == branch and run.get("event") == "push" and
                run.get("name") == name and run.get("status") == "completed" and
                run.get("conclusion") == "success" and run.get("run_attempt") == attempt and
                run.get("repository", {}).get("full_name") == "SuvenSeo/spotless" and
                run.get("head_repository", {}).get("full_name") == "SuvenSeo/spotless",
                f"Required exact workflow did not pass: {name}")
    exact_run(bound["run"], bound["candidate"], "release/spotless-16.2.0",
              "Spotless 16.2.0 release gates", bound["attempt"])
    for reference, (job_name, *steps) in V1620_REQUIRED_JOBS.items():
        job_id = int(reference)
        run, commit, attempt = bound['run'], bound['candidate'], bound['attempt']
        job = public_action_result("jobs", job_id)
        require(job.get("id") == job_id and job.get("run_id") == run and
                job.get("run_attempt") == attempt and job.get("name") == job_name and
                job.get("head_sha") == commit and job.get("status") == "completed" and
                job.get("conclusion") == "success", f"The exact automated job did not pass: {job_name}")
        recorded = job.get("steps", [])
        for name in steps:
            matches = [step for step in recorded if step.get("name") == name]
            require(len(matches) == 1 and matches[0].get("status") == "completed" and
                    matches[0].get("conclusion") == "success", f"Required automated step did not pass: {name}")
    artifact = public_action_result("artifacts", bound["visual_artifact"])
    require(artifact.get("id") == bound["visual_artifact"] and
            artifact.get("name") == "android-16.2.0-native-visual-review" and
            artifact.get("digest") == bound["visual_digest"] and artifact.get("expired") is False and
            artifact.get("workflow_run", {}).get("id") == bound["visual_run"] and
            artifact.get("workflow_run", {}).get("head_sha") == bound["visual_workflow_head"],
            "Missing or different native visual review archive")


def v1620_owner_deferral(args, spec, manifest, draft, signoff):
    bound = V1620_DEFER
    require(args.version == "16.2.0" and os.environ.get("GITHUB_REPOSITORY") == "SuvenSeo/spotless" and
            os.environ.get("GITHUB_REF") == "refs/heads/approve/spotless-16.2.0" and
            os.environ.get("GITHUB_EVENT_NAME") == "push" and
            signoff["candidate_commit"] == bound["candidate"] and
            signoff["verification_sha256"] == bound["manifest"] == args.approved_digest and
            signoff["arm64_apk_sha256"] == bound["arm"] and draft["id"] == bound["draft"] and
            manifest["ci_run_id"] == str(bound["run"]), "Wrong version, approval branch, draft, or signed binary")
    require(signoff["authorization"] == V1620_AUTHORIZATION and signoff["native_visual_evidence"] == V1620_VISUAL,
            "Missing exact owner authorization or native review provenance")
    require(set(spec["manual_gates"]) == V1620_VERDICTS.keys() == signoff["checks"].keys(), "Wrong manual checklist")
    for gate, disposition in V1620_VERDICTS.items():
        observed = signoff["checks"][gate]
        require(observed["result"] == disposition and isinstance(observed["evidence"], str) and
                len(observed["evidence"].strip()) >= 24, f"Wrong disposition or missing evidence: {gate}")
    require(manifest["host"] == {"pass": 2969, "failure": 0, "error": 0, "skipped": 5} and
            manifest["pointer"] == {"pass": 1, "failure": 0, "error": 0, "skipped": 0} and
            manifest["signed_smoke"] == "Android API 30 emulator with ARM translation, muted, signed upgrade/restart",
            "Sealed automated test totals differ from the observed run")
    path = f"{bound['candidate']}:tools/android_release_quality.py"
    require(command("git", "rev-parse", path) == bound["checker_blob"], "The immutable candidate checker drifted")
    original = command("git", "show", path)
    readback = command(sys.executable, "-B", "-c", original, "staged", args.version, "--manifest",
                       str(args.manifest), "--release", str(args.release))
    require(readback == str(draft["id"]), "The immutable candidate draft gate did not pass")
    v1620_automated_evidence(bound)


def staged(args):
    spec = reference(args.version)
    manifest = json_read(args.manifest)
    head = os.environ["RELEASE_SHA"]
    require(manifest["schema"] == 1 and manifest["tag"] == "v" + args.version and
            manifest["target_commit"] == head and manifest["previous"] == "v" + spec["previous"] and
            manifest["package"] == PACKAGE and manifest["certificate"] == spec["certificate"] and
            manifest["version_code"] == spec["version_code"] and
            manifest["usertest_required"] == spec["manual_gates"] and
            manifest["required_host_tests"] == spec["required_host_tests"], "Unexpected candidate provenance")
    evidence_sha = sha256(args.manifest)
    if args.approved_digest:
        require(SHA.fullmatch(args.approved_digest) and evidence_sha == args.approved_digest,
                "Draft differs from the explicitly approved verification hash")
    draft = json_read(args.release)
    require(draft["tag_name"] == manifest["tag"] and draft["target_commitish"] == head and
            draft["draft"] is True and draft["prerelease"] is False, "Unexpected draft target")
    require(isinstance(draft["id"], int) and draft["id"] > 0, "Invalid draft ID")
    assets = manifest["assets"]
    require(len({item["name"] for item in assets}) == len(assets), "Duplicate names in sealed candidate")
    names = {item["name"] for item in assets}
    allowed_assets(names, args.version)
    for item in assets:
        require(isinstance(item["size"], int) and item["size"] > 0 and item["digest"].startswith("sha256:") and
                SHA.fullmatch(item["digest"].removeprefix("sha256:")), "Invalid candidate asset fingerprint")
    assets = [*assets, {"name": args.manifest.name, "size": args.manifest.stat().st_size,
                        "digest": "sha256:" + evidence_sha}]
    expected = {(a["name"], a["size"], a["digest"]) for a in assets}
    actual = {(a["name"], a["size"], a["digest"]) for a in draft["assets"] if a["state"] == "uploaded"}
    require(len(draft["assets"]) == len(expected) and actual == expected, "Draft assets mismatch")
    if args.approved_digest:
        require(args.signoff and args.signoff.is_file(), "Missing separately reviewed hardware/localization signoff")
        signoff = json_read(args.signoff)
        arm = f"Spotless-{args.version}-ARMv8.apk"
        arm_sha = next(a["digest"].removeprefix("sha256:") for a in assets if a["name"] == arm)
        require(signoff["schema"] in {1, 2} and signoff["candidate_commit"] == head and
                signoff["verification_sha256"] == evidence_sha and
                signoff["arm64_apk_sha256"] == arm_sha, "Signoff is for different APK bytes")
        verdicts = signoff["checks"]
        require(isinstance(verdicts, dict) and verdicts.keys() == set(spec["manual_gates"]),
                "Incomplete hardware / language review checklist")
        if signoff["schema"] == 2:
            v1620_owner_deferral(args, spec, manifest, draft, signoff)
        else:
            for gate, verdict in verdicts.items():
                require(verdict["result"] == "pass" and isinstance(verdict["evidence"], str) and
                        len(verdict["evidence"].strip()) >= 12, f"Required real coverage not established: {gate}")
    print(draft["id"])

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    subs = parser.add_subparsers(required=True)
    call = subs.add_parser("preflight")
    call.add_argument("version")
    call.add_argument("expected_head")
    call.add_argument("--publish-order", action="store_true")
    call.set_defaults(impl=preflight)
    call = subs.add_parser("apk-set")
    call.add_argument("version")
    call.add_argument("--build-tools", type=Path, required=True)
    call.add_argument("--apk-dir", type=Path, required=True)
    call.add_argument("--output", type=Path, required=True)
    call.add_argument("--baseline", action="store_true")
    call.set_defaults(impl=apk_set)
    call = subs.add_parser("reports")
    call.add_argument("--root", type=Path, required=True)
    call.add_argument("--output", type=Path, required=True)
    call.add_argument("--lane", required=True)
    call.add_argument("--variant", required=True)
    call.add_argument("--fixture", required=True)
    call.add_argument("--must-pass", action="append", default=[])
    call.add_argument("--contract", help="Load exact required case IDs from this stable release contract")
    call.add_argument("--gate", action="store_true")
    call.set_defaults(impl=reports)
    call = subs.add_parser("seal")
    call.add_argument("version")
    call.add_argument("--assets", type=Path, nargs="+", required=True)
    call.add_argument("--signed", type=Path, required=True)
    call.add_argument("--host-report", type=Path, required=True)
    call.add_argument("--pointer-report", type=Path, required=True)
    call.add_argument("--smoke", type=Path, required=True)
    call.add_argument("--output", type=Path, required=True)
    call.set_defaults(impl=seal)
    call = subs.add_parser("staged")
    call.add_argument("version")
    call.add_argument("--manifest", type=Path, required=True)
    call.add_argument("--release", type=Path, required=True)
    call.add_argument("--approved-digest")
    call.add_argument("--signoff", type=Path)
    call.set_defaults(impl=staged)
    args = parser.parse_args()
    try:
        args.impl(args)
    except (KeyError, ValueError, TypeError, IndexError, OSError, subprocess.CalledProcessError, ET.ParseError) as err:
        print(f"Release check blocked: {err}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
