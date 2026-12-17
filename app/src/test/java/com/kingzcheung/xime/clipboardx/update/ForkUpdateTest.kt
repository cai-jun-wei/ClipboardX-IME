package com.kingzcheung.xime.clipboardx.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class ForkUpdateTest {
    private val arm64 = listOf("arm64-v8a", "armeabi-v7a", "armeabi")

    private fun release(
        tag: String = "v0.2.1",
        assets: List<String> = listOf("ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk", "SHA256SUMS.txt"),
        draft: Boolean = false,
        prerelease: Boolean = false,
        body: String = "### 新功能\\n- 应用内更新",
        repo: String = ForkUpdate.REPO,
    ): String {
        val list = assets.joinToString(",") { name ->
            """{"name":"$name","size":83713604,"digest":"sha256:ABCDEF0123",""" +
                """"browser_download_url":"https://github.com/$repo/releases/download/$tag/$name"}"""
        }
        return """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,""" +
            """"html_url":"https://github.com/$repo/releases/tag/$tag","body":"$body","assets":[$list]}"""
    }

    // ---- version parsing / comparison ----

    @Test fun parsesLeadingForkSemverOnly() {
        assertEquals(listOf(0, 2, 0), ForkUpdate.forkVersion("0.2.0-cyime1.16.11"))
        assertEquals(listOf(0, 2, 1), ForkUpdate.forkVersion("v0.2.1"))
        assertEquals(listOf(10, 0, 3), ForkUpdate.forkVersion("10.0.3-cyime2.0.0"))
        assertNull(ForkUpdate.forkVersion("models"))
        assertNull(ForkUpdate.forkVersion(null))
        assertNull(ForkUpdate.forkVersion("1.2"))
    }

    @Test fun installedVersionIgnoresUpstreamPart() {
        assertEquals("0.2.0", ForkUpdate.installedForkVersion("0.2.0-cyime1.16.11"))
        assertEquals("0.10.2", ForkUpdate.installedForkVersion("0.10.2-cyime1.17.0"))
        // A bare upstream versionName is not a fork release: everything is newer than it.
        assertEquals("0.0.0", ForkUpdate.installedForkVersion("1.16.11"))
        assertEquals("0.0.0", ForkUpdate.installedForkVersion(null))
    }

    @Test fun comparesForkSemverNotUpstreamVersion() {
        assertTrue(ForkUpdate.isNewer("0.2.1", "0.2.0"))
        assertTrue(ForkUpdate.isNewer("0.10.0", "0.9.9"))
        assertTrue(ForkUpdate.isNewer("1.0.0", "0.99.99"))
        assertFalse(ForkUpdate.isNewer("0.2.0", "0.2.0"))
        assertFalse(ForkUpdate.isNewer("0.1.9", "0.2.0"))
        // Same fork version on a newer upstream base is not a fork update.
        assertEquals(0, ForkUpdate.compare("0.2.1-cyime1.17.0", "0.2.1-cyime1.16.11"))
        // An older fork version on a newer upstream base is still older.
        assertTrue(ForkUpdate.compare("0.2.0-cyime1.17.0", "0.2.1-cyime1.16.11") < 0)
        assertFalse(ForkUpdate.isNewer("models", "0.0.0"))
        assertTrue(ForkUpdate.isNewer("0.2.1", ForkUpdate.installedForkVersion("1.16.11")))
    }

    @Test fun apkFileVersion() {
        assertEquals("0.2.1", ForkUpdate.versionOfApk("ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk"))
        assertEquals("0.2.1", ForkUpdate.versionOfApk("ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk.part"))
        assertNull(ForkUpdate.versionOfApk("CyIME-1.16.11-arm64-v8a.apk"))
    }

    // ---- asset selection ----

    @Test fun selectsArm64Asset() {
        val names = listOf("SHA256SUMS.txt", "ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk")
        assertEquals("ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk", ForkUpdate.selectAsset(names, "0.2.1", arm64))
    }

    @Test fun followsDeviceAbiPreferenceThenUniversal() {
        val names = listOf(
            "ClipboardX-IME-0.3.0-cyime1.17.0-armeabi-v7a.apk",
            "ClipboardX-IME-0.3.0-cyime1.17.0-universal.apk",
            "ClipboardX-IME-0.3.0-cyime1.17.0-arm64-v8a.apk",
        )
        assertEquals("ClipboardX-IME-0.3.0-cyime1.17.0-arm64-v8a.apk", ForkUpdate.selectAsset(names, "0.3.0", arm64))
        assertEquals("ClipboardX-IME-0.3.0-cyime1.17.0-armeabi-v7a.apk", ForkUpdate.selectAsset(names, "0.3.0", listOf("armeabi-v7a")))
        assertEquals("ClipboardX-IME-0.3.0-cyime1.17.0-universal.apk", ForkUpdate.selectAsset(names, "0.3.0", listOf("x86_64")))
    }

    @Test fun ignoresUpstreamAndOtherVersionAssets() {
        val names = listOf(
            "CyIME-1.16.11-arm64-v8a.apk",
            "ClipboardX-IME-0.2.0-cyime1.16.11-arm64-v8a.apk",
            "ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk.sig",
        )
        assertNull(ForkUpdate.selectAsset(names, "0.2.1", arm64))
        assertNull(ForkUpdate.selectAsset(listOf("ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk"), "0.2.1", listOf("x86_64")))
    }

    // ---- release parsing ----

    @Test fun parsesLatestRelease() {
        val r = ForkUpdate.parseLatest(release(), arm64)!!
        assertEquals("0.2.1", r.version)
        assertEquals("v0.2.1", r.tag)
        assertNotNull(r.asset)
        val asset = r.asset!!
        assertEquals("ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk", asset.name)
        assertEquals("https://github.com/cai-jun-wei/ClipboardX-IME/releases/download/v0.2.1/ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk", asset.url)
        assertEquals(83713604L, asset.sizeBytes)
        assertEquals("abcdef0123", asset.sha256)
        assertTrue(asset.mirrors.isEmpty())
        assertNull(r.otherEdition)
        assertEquals(1, r.notes.size)
        assertTrue(r.notes[0].markdown.contains("应用内更新"))
    }

    @Test fun rejectsDraftsPrereleasesAndOddTags() {
        assertNull(ForkUpdate.parseLatest(release(draft = true), arm64))
        assertNull(ForkUpdate.parseLatest(release(prerelease = true), arm64))
        assertNull(ForkUpdate.parseLatest(release(tag = "1.16.11"), arm64))
        assertNull(ForkUpdate.parseLatest(release(tag = "v0.2.1-rc1"), arm64))
        assertNull(ForkUpdate.parseLatest("""{"message":"Not Found"}""", arm64))
        assertNull(ForkUpdate.parseLatest("[]", arm64))
        assertNull(ForkUpdate.parseLatest("not json", arm64))
    }

    @Test fun neverDownloadsFromAnotherRepository() {
        val r = ForkUpdate.parseLatest(release(repo = "Cyletix/CyIME"), arm64)!!
        assertNull(r.asset)
    }

    @Test fun releaseWithoutFittingApkFallsBackToPage() {
        val r = ForkUpdate.parseLatest(release(assets = listOf("SHA256SUMS.txt")), arm64)!!
        assertNull(r.asset)
        assertEquals("https://github.com/cai-jun-wei/ClipboardX-IME/releases/tag/v0.2.1", r.pageUrl)
    }

    @Test fun onlyForkAndStockCyImeMayUpdate() {
        assertTrue(ForkUpdate.isFork("com.cai.clipboardx.ime"))
        assertTrue(ForkUpdate.updaterAllowed("com.cai.clipboardx.ime"))
        assertTrue(ForkUpdate.updaterAllowed("com.cyletix.cyime"))
        assertFalse(ForkUpdate.updaterAllowed("com.example.other"))
        assertTrue(ForkUpdate.LATEST_API == "https://api.github.com/repos/cai-jun-wei/ClipboardX-IME/releases/latest")
        assertFalse(ForkUpdate.LATEST_API.contains("Cyletix"))
    }

    @Test fun rateLimitTextSaysWhenToRetry() {
        val tz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            // 2026-12-17 03:00:00 UTC = 11:00 Beijing
            assertEquals("GitHub 暂时限制了查询次数，请在 11:00 之后再试", ForkUpdate.rateLimitText(1797476400L, Locale.CHINA))
        } finally {
            TimeZone.setDefault(tz)
        }
        assertEquals("GitHub 暂时限制了查询次数，请过一会儿再试", ForkUpdate.rateLimitText(null))
    }
}
