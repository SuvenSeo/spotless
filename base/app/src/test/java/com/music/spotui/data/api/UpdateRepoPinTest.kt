/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRepoPinTest {
    private val shaA = "a".repeat(64)
    private val shaB = "b".repeat(64)

    @Test fun rejectsAssetsFromUnexpectedRepository() {
        val apkUrl = "https://github.com/other/repo/releases/download/v17.0.0/Spotless-ARMv8-v17.0.0.apk"
        val assets = JSONArray().put(
            JSONObject()
                .put("name", "Spotless-ARMv8-v17.0.0.apk.xz")
                .put("browser_download_url", "$apkUrl.xz")
                .put("digest", "sha256:$shaB")
                .put("size", 10_000L)
                .put("state", "uploaded"),
        )
        assertTrue(UpdatePayloads.fromAssets(assets, apkUrl, 20_000L, shaA, expectedRepo = "SuvenSeo/spotless").isEmpty())
    }

    @Test fun acceptsAssetsFromExpectedRepositoryCaseInsensitively() {
        val apkUrl = "https://github.com/SuvenSeo/spotless/releases/download/v17.0.0/Spotless-ARMv8-v17.0.0.apk"
        val assets = JSONArray().put(
            JSONObject()
                .put("name", "Spotless-ARMv8-v17.0.0.apk.xz")
                .put("browser_download_url", "$apkUrl.xz")
                .put("digest", "sha256:$shaB")
                .put("size", 10_000L)
                .put("state", "uploaded"),
        )
        val parsed = UpdatePayloads.fromAssets(assets, apkUrl, 20_000L, shaA, expectedRepo = "suvenseo/spotless")
        assertEquals(1, parsed.size)
        val restored = UpdatePayloads.restore(UpdatePayloads.encode(parsed), apkUrl, 20_000L, shaA, expectedRepo = "SuvenSeo/spotless")
        assertEquals(1, restored.size)
        assertTrue(UpdatePayloads.restore(UpdatePayloads.encode(parsed), apkUrl, 20_000L, shaA, expectedRepo = "evil/fork").isEmpty())
    }
}
