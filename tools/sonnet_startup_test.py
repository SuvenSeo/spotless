"""Host tests; synthetic ADB/log fixtures, not performance measurements."""
import contextlib
from decimal import Decimal
import io
import json
from pathlib import Path
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from sonnet_startup import capture, find_marker, summarize


def event(stamp, delta):
    return f"{stamp}  812  812 I SonnetStartup: home_usable_ms={delta}"


class StartupTest(unittest.TestCase):
    def test_marker_is_fresh_exact_and_first(self):
        output = "\n".join([event("100.997", "700"), event("101.111", "0"),
                            event("101.222", "1810") + " private",
                            event("101.445", "3000"), event("101.337", "1840")])
        self.assertEqual(find_marker(output, Decimal("101")), 1840)
        self.assertIsNone(find_marker(output, Decimal("102")))

    def test_timeouts_not_imputed_as_timings(self):
        summary = summarize([{"first_display_ms": 450, "usable_home_ms": 1100},
                             {"first_display_ms": 550, "usable_home_ms": None}])
        self.assertEqual(summary["first_display_ms_median"], 500)
        self.assertEqual(summary["usable_home_ms_median"], 1100)
        self.assertEqual(summary["usable_home_missing_or_timed_out"], 1)

    def test_fake_adb_entire_capture_neither_persists_log_nor_serial(self):
        cases = {("get-state",): "device",
                 ("shell", "dumpsys", "package"): "versionName=12.0.0\nversionCode=120000",
                 ("shell", "cmd", "package"): "Activities\napp.spotless.music/.Main",
                 ("shell", "am", "force-stop"): "",
                 ("shell", "date", "+%s"): "101",
                 ("shell", "am", "start"): "Status: ok\nLaunchState: COLD\nTotalTime: 517",
                 ("shell", "pidof", "app.spotless.music"): "812",
                 ("logcat", "-d", "-v"): "private-body\n" + event("101.500", "1400")}

        def fake_run(command, **kwargs):
            args = tuple(command[3:])
            return SimpleNamespace(stdout=cases.get(args[:3], cases.get(args)), returncode=0)

        with tempfile.TemporaryDirectory() as tmp:
            args = SimpleNamespace(package="app.spotless.music", dedicated_test_device=True,
                                   iterations=3, ready_timeout=15, apk_sha256="0"*64,
                                   out=Path(tmp) / "out.json", adb="adb", serial="private-test-serial",
                                   condition="cache", fixture="1", active_hz=120, device_label="unit-test")
            with patch("sonnet_startup.subprocess.run", side_effect=fake_run), contextlib.redirect_stdout(io.StringIO()):
                self.assertEqual(capture(args), 0)
            raw = args.out.read_text()
            self.assertNotIn("private", raw)
            report = json.loads(raw)
            self.assertEqual(report["summary"]["usable_home_samples"], 3)
            self.assertEqual(report["summary"]["usable_home_ms_median"], 1400)
