/* SPDX-License-Identifier: GPL-3.0-only */
package app.myspoti.host.android

import android.app.ActivityManager.RunningAppProcessInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class LastExitTest {
    private val app = "app.spotless.music"

    @Test fun musicCutOffReadsAsPlaying() {
        assertEquals(
            "the app playing or downloading, 300 MB",
            LastExit.exitDetail(app, app, RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE, 307_200),
        )
    }

    @Test fun aReclaimedIdleCopyReadsAsNotInUse() {
        assertEquals("the app not in use", LastExit.exitDetail(app, app, RunningAppProcessInfo.IMPORTANCE_CACHED, 0))
    }

    @Test fun thePageRendererIsNamed() {
        val renderer = "com.google.android.webview:sandboxed_process0:org.chromium.content.app.SandboxedProcessService0:0"
        assertEquals(
            "a web page's process on screen, 120 MB",
            LastExit.exitDetail(renderer, app, RunningAppProcessInfo.IMPORTANCE_FOREGROUND, 122_880),
        )
    }
}
