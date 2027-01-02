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

def change(path, old, new, what):
    code = path.read_text()
    assert code.count(old) == 1, what
    path.write_text(code.replace(old, new))


for name in sys.argv[2:]:
    if name == "player":
        # The player probe, and a switch in the harness to stop drawing the pages under the player.
        change(test, mark, pathlib.Path(__file__).with_name("probe_player.kt").read_text() + mark, "player probe")
        change(test, "    var player by mutableStateOf(false)\n",
               "    var player by mutableStateOf(false)\n    var hideBehind by mutableStateOf(false)\n", "stage switch")
        code = test.read_text()
        lines = code.split("\n")
        hosts = [i for i, line in enumerate(lines) if "startDestination = stage.screen.route" in line]
        assert len(hosts) == 1, "the nav host"
        lines[hosts[0]] = lines[hosts[0]].replace("modifier = Modifier.fillMaxSize()", "modifier = Modifier.fillMaxSize().behind(stage)")
        code = "\n".join(lines)
        assert code.count("modifier = Modifier.align(Alignment.BottomCenter),") == 1, "the bottom chrome"
        code = code.replace("modifier = Modifier.align(Alignment.BottomCenter),", "modifier = Modifier.align(Alignment.BottomCenter).behind(stage),")
        if "import androidx.compose.ui.graphics.graphicsLayer\n" not in code:
            code = code.replace("import androidx.compose.ui.Modifier\n", "import androidx.compose.ui.Modifier\nimport androidx.compose.ui.graphics.graphicsLayer\n")
        code += "\nprivate fun Modifier.behind(stage: Stage) = graphicsLayer { alpha = if (stage.hideBehind) 0f else 1f }\n"
        test.write_text(code)
        screens = test.with_name("CaptureScreens.kt")
        change(screens, "ImmersivePlayer(made.playing, actions", 'ImmersivePlayer(made.playing.copy(trackId = "capture0"), actions', "the song id")
    elif name == "nofade":
        # Diagnostic only: the artwork's fade is drawn without a layer of its own.
        change(root / "base/app/src/main/java/com/music/spotui/ui/immersive/player/AppleCover.kt",
               "    compositingStrategy = CompositingStrategy.Offscreen\n}.drawWithCache {", "}.drawWithCache {", "artwork fade")
    elif name == "noflip":
        # Diagnostic only: the chrome never samples the page behind it.
        source = root / "base/app/src/main" / shell / "GlassFlip.kt"
        code = source.read_text()
        old = "    if (page != null) {\n        val layer = rememberGraphicsLayer()"
        assert code.count(old) == 1, "GlassFlip sampling"
        source.write_text(code.replace(old, old.replace("page != null", "page != null && SAMPLE_WIDTH < 0")))
    else:
        raise SystemExit(f"unknown experiment {name}")
