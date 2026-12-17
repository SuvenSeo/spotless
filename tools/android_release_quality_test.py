"""Contract checks with fake evidence only. No ADB, signing keys or network."""
import argparse
from contextlib import redirect_stdout
import hashlib
import io
import json
import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import android_release_quality as quality

VERSION = "16.0.0"
HEAD = "a" * 40
BASE = "b" * 64


class AndroidReleaseQualityTest(unittest.TestCase):
    def setUp(self):
        self.tmp = TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)

    def write(self, name, content):
        path = self.root / name
        path.write_text(content)
        return path

    def command(self, *args):
        with redirect_stdout(io.StringIO()):
            args[0](*args[1:])

    def reports(self, test, **changes):
        args = dict(root=self.root, output=self.root / "out.json", lane="synthetic",
                    variant="unit", fixture="contract-fixture", must_pass=["Fixture#protect"],
                    contract=None, gate=True)
        args.update(changes)
        self.write("TEST-fixture.xml", '<testsuite name="Fixture">' + test + '</testsuite>')
        self.command(quality.reports, argparse.Namespace(**args))
        return json.loads(args["output"].read_text())

    def test_empty_test_suite_is_not_a_release_pass(self):
        with self.assertRaisesRegex(ValueError, "did not pass"):
            self.reports("")

    def test_missing_required_p0_does_not_pass_even_if_other_case_passes(self):
        with self.assertRaisesRegex(ValueError, "did not pass"):
            self.reports('<testcase name="irrelevant"/>')

    def test_skipped_failed_and_duplicated_named_p0_are_not_passes(self):
        for cases in ('<testcase name="protect"><skipped/></testcase>',
                      '<testcase name="protect"><failure/></testcase>',
                      '<testcase name="protect"/><testcase name="protect"/>'):
            with self.subTest(cases=cases), self.assertRaisesRegex(ValueError, "did not pass"):
                self.reports(cases)

    def test_pass_records_names_counts_and_actual_fixture_on_good_control(self):
        rows = self.reports('<testcase name="protect"/>')
        self.assertEqual(rows["totals"], {"pass": 1, "skipped": 0, "failure": 0, "error": 0})
        self.assertEqual(rows["cases"][0]["class"], "Fixture")
        self.assertEqual(rows["fixture"], "contract-fixture")

    def test_version_calculation_bumps_exact_android_version_code(self):
        self.assertEqual(quality.stable_code("15.0.15"), 15015)
        self.assertEqual(quality.stable_code("16.0.0"), 16000)
        for value in ("16", "016.0.0", "16.0.0-beta", "16.10.0", "0.0.0", "16.0.100"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                quality.stable_code(value)

    def staged_fixture(self):
        params = {"schema": 1, "previous": "15.0.15", "certificate": "c" * 64,
                  "version_code": 16000, "manual_gates": ["physical", "locale"],
                  "required_host_tests": ["Fixture#protect"],
                  "baseline_digests": {name: BASE for name in quality.VARIANTS}}
        names = {f"Spotless-{VERSION}-{name}.apk" for name in quality.VARIANTS}
        ext = {"SHA256SUMS.txt", "Lossless-FLAC-1.2.7.zip"}
        names |= {name + ".xz" for name in names} | ext
        names.add(f"Spotless-{VERSION}-ARMv8.apk.from-{BASE}.spdelta.xz")
        assets = [{"name": name, "size": 100, "digest": "sha256:" + "d" * 64} for name in sorted(names)]
        manifest = self.write(f"Spotless-{VERSION}-Verification.json", json.dumps({
            "schema": 1, "tag": "v" + VERSION, "target_commit": HEAD, "previous": "v15.0.15",
            "package": quality.PACKAGE, "version_code": 16000, "certificate": params["certificate"],
            "usertest_required": params["manual_gates"], "required_host_tests": params["required_host_tests"],
            "assets": assets,
        }))
        digest = hashlib.sha256(manifest.read_bytes()).hexdigest()
        contents = {"id": 16, "tag_name": "v" + VERSION, "target_commitish": HEAD,
                    "draft": True, "prerelease": False,
                    "assets": [dict(a, state="uploaded") for a in assets] +
                        [{"name": manifest.name, "size": manifest.stat().st_size,
                          "digest": "sha256:" + digest, "state": "uploaded"}]}
        signoff = {
            "schema": 1, "arm64_apk_sha256": "d" * 64, "candidate_commit": HEAD,
            "verification_sha256": digest, "checks": {
                "physical": {"result": "pass", "evidence": "fake recorded contract test reference"},
                "locale": {"result": "pass", "evidence": "fake recorded localization test reference"},
            },
        }
        return params, manifest, contents, digest, signoff

    def staged(self, mutate):
        params, manifest, contents, digest, signoff = self.staged_fixture()
        change = {"contents": contents, "digest": digest, "signoff": signoff}
        mutate(change)
        release = self.write("release.json", json.dumps(change["contents"]))
        review = self.write("signoff.json", json.dumps(change["signoff"]))
        args = argparse.Namespace(version=VERSION, manifest=manifest, release=release,
                                  approved_digest=change["digest"], signoff=review)
        with patch.object(quality, "reference", return_value=params), patch.dict(os.environ, {"RELEASE_SHA": HEAD}):
            self.command(quality.staged, args)

    def test_verified_draft_shape_is_valid_but_tampered_content_or_missing_proof_is_blocked(self):
        self.staged(lambda _: None)
        bad = (
            lambda x: x["contents"]["assets"][0].update(digest="sha256:" + "e" * 64),
            lambda x: x["contents"]["assets"].pop(),
            lambda x: x["contents"].update(draft=False),
            lambda x: x["contents"].update(target_commitish="f" * 40),
            lambda x: x.update(digest="a" * 64),
            lambda x: x["signoff"].update(arm64_apk_sha256="a" * 64),
            lambda x: x["signoff"]["checks"].pop("locale"),
            lambda x: x["signoff"]["checks"]["physical"].update(result="pending"),
        )
        for i, mutate in enumerate(bad):
            with self.subTest(check=i), self.assertRaises(ValueError):
                self.staged(mutate)


if __name__ == "__main__":
    unittest.main()
