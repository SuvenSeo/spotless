"""Adds the slow-frame probe to a checkout's capture test, plus any named experiment."""
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
shell = "java/com/music/spotui/ui/immersive/shell"
test = root / "base/app/src/androidTest" / shell / "LiquidGlassCaptureTest.kt"
probe = pathlib.Path(__file__).with_name("probe.kt").read_text()
text = test.read_text()
mark = "    private fun settle() ="
assert text.count(mark) == 1, "where to add the probe"
test.write_text(text.replace(mark, probe + mark))

for name in sys.argv[2:]:
    if name == "noflip":
        # Diagnostic only: the chrome never samples the page behind it.
        source = root / "base/app/src/main" / shell / "GlassFlip.kt"
        code = source.read_text()
        old = "    if (page != null) {\n        val layer = rememberGraphicsLayer()"
        assert code.count(old) == 1, "GlassFlip sampling"
        source.write_text(code.replace(old, old.replace("page != null", "page != null && SAMPLE_WIDTH < 0")))
    else:
        raise SystemExit(f"unknown experiment {name}")
