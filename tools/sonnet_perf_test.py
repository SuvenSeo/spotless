import json
from pathlib import Path
import tempfile
import unittest

from sonnet_perf import compare, fields, frames, percent, PKGS, DEFAULT_PACKAGE
from types import SimpleNamespace
from unittest.mock import patch
import sonnet_startup
import sonnet_perf


class PerfTest(unittest.TestCase):
    def test_spotless_and_legacy_scoped_to_explicit_packages(self):
        self.assertEqual(DEFAULT_PACKAGE, "app.spotless.music")
        for name in ("app.spotless.music", "app.spotless.music.beta", "app.spotless.music.beta.dev",
                     "app.spotless.music.dev", "app.myspoti.stable"):
            self.assertIn(name, PKGS)
        with patch("subprocess.run") as mock:
            for capture in (sonnet_startup.capture, sonnet_perf.capture):
                for name in ("app.spotless.music.other", "app.spotless.music;reboot", "com.example"):
                    with self.assertRaises(ValueError):
                        capture(SimpleNamespace(package=name, dedicated_test_device=True, iterations=10))
            mock.assert_not_called()

    def test_parse_cold_launch(self):
        self.assertEqual(fields("Status: ok\nLaunchState: COLD\nTotalTime: 195\n")["TotalTime"], "195")

    def test_framestats_flags_duplicate_deadline_and_missing_deadline(self):
        one = ("---PROFILEDATA---\n"
               "Flags,IntendedVsync,FrameDeadline,FrameCompleted\n"
               "0,1000000000,1016000000,1017000000\n"
               "0,1200000000,0,1210000000\n"
               "1,1300000000,1316000000,1410000000\n"
               "0,2000000000,0,0\n"
               "---PROFILEDATA---\n")
        self.assertEqual(frames(one * 2), [[17.0, True], [10.0, None]])
        self.assertAlmostEqual(percent([16.7, 10, 9, 25, 13.1], .95), 25)

    def test_comparison_refuses_unmatched_devices_or_protocol(self):
        run = {"device": {"device": "tester1"}, "fixture": "fixture-a", "package": "app.myspoti.stable",
               "protocol": {"same": True}, "condition": "baseline", "version": {"name": "v11"},
               "runs": [{"launch_total_ms": 100, "frames_ms_and_missed_deadline": [[7, None], [12, None]],
                         "deadline_miss_percent": None}]}
        with tempfile.TemporaryDirectory() as tmp:
            a, b = Path(tmp) / "a.json", Path(tmp) / "b.json"
            a.write_text(json.dumps(run))
            b.write_text(json.dumps({**run, "condition": "candidate"}))
            self.assertEqual(compare([a, b])["candidate"]["scroll_frame_p95_ms_median_of_runs"], 12)
            b.write_text(json.dumps({**run, "device": {"device": "another"}}))
            with self.assertRaises(ValueError):
                compare([a, b])
