package com.music.spotui.ui.screens

import app.myspoti.extensions.ExtensionPackage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KnownSourceUpdateTest {
    private val source = KnownSources.single()

    @Test fun onlyTheOlderOfficialDownloadGetsAnUpdateOffer() {
        assertTrue(source.offersUpdate(source.id, source.legacyUrl, source.versionCode - 1))
        assertTrue(source.offersUpdate(source.id, source.url, source.versionCode - 1))
        assertFalse(source.offersUpdate(source.id, source.legacyUrl, source.versionCode))
        assertFalse(source.offersUpdate(source.id, source.legacyUrl, source.versionCode + 1))
        assertFalse(source.offersUpdate(source.id, "https://example.test/extension.zip", source.versionCode - 1))
        assertFalse(source.offersUpdate("other-flac", source.legacyUrl, source.versionCode - 1))
    }

    @Test fun officialRawAndReleaseArchivesCanUpdateButUnknownOriginsCannot() {
        assertTrue(source.offersUpdate(source.id, "https://raw.githubusercontent.com/SuvenSeo/Myspoti/v12.1.4/extensions/lossless-flac/lossless-flac.zip", 6))
        assertTrue(source.offersUpdate(source.id, "https://raw.githubusercontent.com/SuvenSeo/spotless/v14.1.0/extensions/lossless-flac/lossless-flac.zip", 7))
        for (repo in listOf("Myspoti", "spotless")) {
            for (tag in listOf("v14.0.7", "v14.1.0")) {
                val url = "https://github.com/SuvenSeo/$repo/releases/download/$tag/Lossless-FLAC-1.2.4.zip"
                assertTrue(source.offersUpdate(source.id, url, 7))
                assertFalse(source.offersUpdate(source.id, "$url?custom", 7))
                assertFalse(source.offersUpdate(source.id, url, source.versionCode))
            }
        }
        assertTrue(source.offersUpdate(source.id, "https://raw.githubusercontent.com/SuvenSeo/spotless/v14.1.1/extensions/lossless-flac/lossless-flac.zip", 8))
        assertTrue(source.offersUpdate(source.id, "https://github.com/SuvenSeo/spotless/releases/download/v14.1.3/Lossless-FLAC-1.2.5.zip", 8))
        assertFalse(source.offersUpdate(source.id, "", 7))
        assertFalse(source.offersUpdate(source.id, "content://local/extension.zip", 7))
    }

    @Test fun settingsVerifiesTheActualReleaseArchive() {
        val zip = generateSequence(File(".").canonicalFile) { it.parentFile }
            .map { File(it, "extensions/lossless-flac/lossless-flac.zip") }.first { it.isFile }.readBytes()
        val pkg = ExtensionPackage.read(zip)
        assertEquals("https://raw.githubusercontent.com/SuvenSeo/spotless/v14.1.4/extensions/lossless-flac/lossless-flac.zip", source.url)
        assertEquals("1.2.6", pkg.manifest.version)
        assertEquals(9, pkg.manifest.versionCode)
        assertTrue(source.verifies(pkg))
        val differentZip = zip + 0.toByte()
        assertFalse(source.verifies(ExtensionPackage.read(differentZip)))
    }
}
