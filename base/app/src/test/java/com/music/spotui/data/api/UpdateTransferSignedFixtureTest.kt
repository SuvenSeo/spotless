/* SPDX-License-Identifier: GPL-3.0-only */
package com.music.spotui.data.api

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.source
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Optional signed fixture, not a network or installer test. Generate wire assets with
 * tools/prepare_android_update_transports.py from the two recorded public APKs.
 */
class UpdateTransferSignedFixtureTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun signedArm64ReleaseRebuildsExactlyThroughTheUpdaterBeforeInstallerHandoff() {
        val fixture = System.getenv("SPOTLESS_UPDATE_SIGNED_FIXTURES")
        assumeTrue("Set SPOTLESS_UPDATE_SIGNED_FIXTURES to use the public signed fixture.", !fixture.isNullOrBlank())
        val root = File(checkNotNull(fixture))
        val baseVersion = System.getenv("SPOTLESS_UPDATE_FIXTURE_BASE_VERSION") ?: "15.0.12"
        val targetVersion = System.getenv("SPOTLESS_UPDATE_FIXTURE_TARGET_VERSION") ?: "15.0.13"
        val before = File(root, "Spotless-$baseVersion-ARMv8.apk")
        val target = File(root, "Spotless-$targetVersion-ARMv8.apk")
        val baseHash = System.getenv("SPOTLESS_UPDATE_FIXTURE_BASE_SHA256")
            ?: "e353bc227c5a20b7f390591503eea475260c2617f11bcb6036e6b31c6a604b81"
        val targetHash = System.getenv("SPOTLESS_UPDATE_FIXTURE_TARGET_SHA256")
            ?: "5fd79ddcd799eeb14415f1388aba82bb3cef10868997a67fce9555b2fa13ec99"
        assertEquals(baseHash, UpdateReconstruction.sha256(before))
        assertEquals(targetHash, UpdateReconstruction.sha256(target))
        val url = "https://github.com/SuvenSeo/spotless/releases/download/v$targetVersion/${target.name}"
        val full = File(root, "wire/${target.name}.xz")
        val patch = File(root, "wire/${target.name}.from-$baseHash.spdelta.xz")
        val preferred = mapOf(
            UpdatePayload("$url.xz", UpdateReconstruction.sha256(full), full.length(), null) to full,
            UpdatePayload("$url.from-$baseHash.spdelta.xz", UpdateReconstruction.sha256(patch), patch.length(), baseHash) to patch,
        )
        val release = UpdateChecker.Release(targetVersion, "", apkUrl = url, apkBytes = target.length(),
            apkSha256 = targetHash, transports = preferred.keys.toList())
        for ((asset, fixtureFile) in preferred) {
            val requests = mutableListOf<String>()
            val route = UpdateTransfer(UpdateDownload(OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                requests.add(request.url.toString())
                assertEquals(asset.url, request.url.toString())
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Offline signed fixture")
                    .body(fixtureFile.source().buffer().asResponseBody(contentLength = fixtureFile.length())).build()
            }.build()))
            val result = route.prepare(temp.newFolder(), release, before.takeIf { asset.baseSha256 != null }, {}, { _, _ -> }, {}, {})
            assertEquals(listOf(asset.url), requests)
            assertEquals(targetHash, UpdateReconstruction.sha256(result))
            target.inputStream().use { expected ->
                result.inputStream().use { actual ->
                    val a = ByteArray(64 * 1024)
                    val b = ByteArray(64 * 1024)
                    while (true) {
                        val length = expected.readNBytes(a, 0, a.size)
                        assertEquals(length, actual.readNBytes(b, 0, b.size))
                        if (length == 0) break
                        check(a.copyOf(length).contentEquals(b.copyOf(length)))
                    }
                }
            }
        }
    }
}
