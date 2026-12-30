/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import com.music.spotui.ui.immersive.sheets.UpdateNote
import com.music.spotui.ui.immersive.sheets.updateNotes
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdatePresentationTest {
    @Test fun sizeAndDigestComeFromTheSameApkAndMissingSizeIsNotGuessed() {
        val digest = "a".repeat(64)
        val base = "https://github.com/${app.myspoti.engine.BuildConfig.UPDATE_REPO}/releases/download/v14.2.0"
        val json = JSONObject("""{"tag_name":"v14.2.0","html_url":"https://github.com/${app.myspoti.engine.BuildConfig.UPDATE_REPO}/releases/tag/v14.2.0","assets":[
          {"name":"Spotless-14.2.0-universal.apk","browser_download_url":"$base/Spotless-14.2.0-universal.apk","size":75000000},
          {"name":"Spotless-14.2.0-ARMv7.apk","browser_download_url":"$base/Spotless-14.2.0-ARMv7.apk"},
          {"name":"Spotless-14.2.0-ARMv8.apk","browser_download_url":"$base/Spotless-14.2.0-ARMv8.apk",
           "digest":"sha256:$digest","size":45001229}]}""")
        val arm = UpdateChecker.releaseOf(json, beta = false, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals(45_001_229L, arm.apkBytes)
        assertEquals(digest, arm.apkSha256)
        assertEquals(0L, UpdateChecker.releaseOf(json, beta = false, listOf("armeabi-v7a")).apkBytes)
        assertEquals(75_000_000L, UpdateChecker.releaseOf(json, beta = false, listOf("x86_64")).apkBytes)
        assertEquals(0L, UpdateChecker.releaseOf(json, beta = true, listOf("arm64-v8a")).apkBytes)
        val foreign = JSONObject("""{"tag_name":"v14.2.0","html_url":"https://example.invalid/release","assets":[
          {"name":"Spotless-14.2.0-ARMv8.apk","browser_download_url":"https://example.invalid/eight",
           "digest":"sha256:$digest","size":45001229}]}""")
        assertEquals("", UpdateChecker.releaseOf(foreign, beta = false, listOf("arm64-v8a")).apkUrl)
    }

    @Test fun releaseSectionsAreReadFromTheFeedAndPlainNotesSurvive() {
        val notes = UpdateChecker.cleanNotes("- **FLAC only:** New setting: try this.\n- Other details\n\nதொடர்க\n**Full Changelog**: ignored")
        assertEquals(listOf(UpdateNote("FLAC only", "New setting: try this."),
            UpdateNote("", "Other details"), UpdateNote("", "தொடர்க")), updateNotes(notes))
        assertEquals(emptyList<UpdateNote>(), updateNotes(" "))
    }
}
