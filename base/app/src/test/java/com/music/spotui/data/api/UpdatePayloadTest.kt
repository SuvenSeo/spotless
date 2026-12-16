/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatePayloadTest {
    private val root = "https://github.com/SuvenSeo/spotless/releases/download/v15.0.14/"
    private val arm = "Spotless-15.0.14-ARMv8.apk"
    private val v7 = "Spotless-15.0.14-ARMv7.apk"
    private val target = "a".repeat(64)
    private val packed = "b".repeat(64)
    private val base = "c".repeat(64)
    private val arm64 = listOf("arm64-v8a", "armeabi-v7a")

    private fun asset(name: String, n: Long, sha: String, url: String = root + name): JSONObject =
        JSONObject().put("name", name).put("size", n).put("digest", "sha256:$sha")
            .put("browser_download_url", url).put("state", "uploaded")

    private fun release(vararg asset: JSONObject): JSONObject =
        JSONObject().put("tag_name", "v15.0.14").put("html_url", "https://github.com/SuvenSeo/spotless/releases/tag/v15.0.14")
            .put("assets", JSONArray(asset.toList()))

    @Test fun onlySmallerSiblingAssetsOfSelectedAbiAreAdvertisedAndPersisted() {
        val packedName = "$arm.xz"
        val patchName = "$arm.from-$base.spdelta.xz"
        val parsed = UpdateChecker.releaseOf(release(asset(v7, 10_000, target),
            asset("$v7.xz", 2, packed), asset(arm, 20_000, target),
            asset(packedName, 8_000, packed.uppercase()), asset(patchName, 3_000, packed)), false, arm64)
        assertEquals(root + arm, parsed.apkUrl)
        val expected = listOf(UpdatePayload(root + patchName, packed, 3_000, base),
            UpdatePayload(root + packedName, packed, 8_000, null))
        assertEquals(expected, parsed.transports)
        assertEquals(expected, UpdatePayloads.restore(UpdatePayloads.encode(parsed.transports), parsed.apkUrl, parsed.apkBytes, parsed.apkSha256))
    }

    @Test fun rejectsBadShaSizesIncompleteAssetsAndRedirectedOrUnexpectedNames() {
        val full = asset(arm, 20_000, target)
        val bad = listOf(
            asset("$arm.xz", 1, "z".repeat(64)),
            asset("$arm.xz", 20_000, packed),
            asset("$arm.xz", 0, packed),
            asset("$arm.xz", 1, packed, "https://attacker.invalid/$arm.xz"),
            asset("$arm.xz", 1, packed, "${root}$arm.xz?redirect=1"),
            asset("$arm.xz", 1, packed).put("state", "starter"),
            asset("$arm.from-$target.spdelta.xz", 1, packed),
            asset("$arm.from-$base.spdelta.xz.exe", 1, packed),
        )
        bad.forEach {
            assertTrue(UpdateChecker.releaseOf(release(full, it), false, arm64).transports.isEmpty())
        }
        assertTrue(UpdatePayloads.restore("not JSON", root + arm, 20_000, target).isEmpty())
        assertTrue(UpdatePayloads.restore(" ".repeat(8193), root + arm, 20_000, target).isEmpty())
    }

    @Test fun oldFullOnlyAndMissingTargetDigestDoNotEnableAlternateTransfers() {
        val full = asset(arm, 20_000, target)
        assertEquals(root + arm, UpdateChecker.releaseOf(release(full), false, arm64).apkUrl)
        assertTrue(UpdateChecker.releaseOf(release(full), false, arm64).transports.isEmpty())
        full.remove("digest")
        assertTrue(UpdateChecker.releaseOf(release(full, asset("$arm.xz", 1, packed)), false, arm64).transports.isEmpty())
        assertTrue(UpdateChecker.releaseOf(release(asset("$arm.xz", 1, packed)), false, arm64).apkUrl.isEmpty())
    }
}
