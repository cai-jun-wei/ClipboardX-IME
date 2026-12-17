package com.kingzcheung.xime.clipboardx.update

import com.kingzcheung.xime.BuildConfig
import com.kingzcheung.xime.update.AppRelease
import com.kingzcheung.xime.update.AppReleaseAsset
import com.kingzcheung.xime.update.ReleaseNote
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ClipboardX-IME fork: in-app updates come ONLY from this fork's own GitHub Releases
 * (github.com/cai-jun-wei/ClipboardX-IME), never from upstream CyIME or its ModelScope mirror,
 * which ship a different app (com.cyletix.cyime) and would replace the ClipboardX bridge.
 *
 * Versions: the fork's versionName is `<fork semver>-cyime<upstream versionName>`, e.g. `0.2.0-cyime1.16.11`;
 * release tags are `v<fork semver>`. Only the leading fork semver is compared. versionCode follows upstream,
 * so a fork-only release can keep the same versionCode (Android accepts an update with an equal versionCode).
 *
 * Release assets: `ClipboardX-IME-<fork semver>-cyime<upstream>-<abi>.apk` (CI builds arm64-v8a only).
 *
 * Everything here except [active] and [label] is pure, so it is covered by unit tests.
 */
object ForkUpdate {
    const val FORK_APPLICATION_ID = "com.cai.clipboardx.ime"
    const val UPSTREAM_APPLICATION_ID = "com.cyletix.cyime"
    const val REPO = "cai-jun-wei/ClipboardX-IME"
    const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"
    const val RELEASES_PAGE = "https://github.com/$REPO/releases"
    const val APP_LABEL = "ClipboardX 输入法"

    /** This build is the fork (installs as com.cai.clipboardx.ime). */
    fun isFork(applicationId: String): Boolean = applicationId == FORK_APPLICATION_ID

    val active: Boolean get() = isFork(BuildConfig.APPLICATION_ID)

    /** App name shown in update texts. */
    val label: String get() = if (active) APP_LABEL else "CyIME"

    /** Which builds may use the in-app updater at all: stock CyIME (its own releases) or this fork (fork releases). */
    fun updaterAllowed(applicationId: String): Boolean = applicationId == UPSTREAM_APPLICATION_ID || isFork(applicationId)

    private val semver = Regex("""^v?(\d+)\.(\d+)\.(\d+)""")
    private val tag = Regex("""^v(\d+\.\d+\.\d+)$""")
    // ClipboardX-IME-0.2.1-cyime1.16.11-arm64-v8a.apk
    private val apkName = Regex("""^ClipboardX-IME-(\d+\.\d+\.\d+)-cyime([0-9A-Za-z.]+)-(arm64-v8a|armeabi-v7a|armeabi|x86_64|x86|universal)\.apk$""")
    private val json = Json { ignoreUnknownKeys = true }

    /** Leading fork semver of a versionName or tag (`0.2.0-cyime1.16.11` -> [0, 2, 0], `v0.2.1` -> [0, 2, 1]); null when there is none. */
    fun forkVersion(text: String?): List<Int>? {
        val m = semver.find(text?.trim() ?: return null) ?: return null
        return m.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
    }

    /**
     * The fork semver of the INSTALLED versionName, as `x.y.z`. A build without the `-cyime` suffix
     * (a local build carrying upstream's bare versionName such as `1.16.11`) is not a fork release: treat it as 0.0.0
     * so any fork release is offered, rather than mistaking upstream's 1.16.11 for a fork version.
     */
    fun installedForkVersion(versionName: String?): String {
        val v = versionName?.trim().orEmpty()
        if (!v.contains("-cyime")) return "0.0.0"
        return forkVersion(v)?.joinToString(".") ?: "0.0.0"
    }

    /** Compares the leading fork semver of two versions; a missing one sorts lowest. */
    fun compare(a: String?, b: String?): Int {
        val x = forkVersion(a)
        val y = forkVersion(b)
        if (x == null || y == null) return (if (x == null) 0 else 1) - (if (y == null) 0 else 1)
        for (i in 0 until 3) {
            val d = x[i].compareTo(y[i])
            if (d != 0) return d
        }
        return 0
    }

    fun isNewer(candidate: String?, current: String?): Boolean = forkVersion(candidate) != null && compare(candidate, current) > 0

    /** Fork semver in a downloaded APK's file name (also matches `.part`); null for any other file. */
    fun versionOfApk(fileName: String): String? =
        Regex("""^ClipboardX-IME-(\d+\.\d+\.\d+)-cyime""").find(fileName)?.groupValues?.get(1)

    /**
     * Picks the APK for this device from the asset names: the first of [abis] (device preference order) that has an
     * asset for [version], then `universal`. Assets of another fork version are ignored.
     */
    fun selectAsset(names: List<String>, version: String, abis: List<String>): String? {
        val parsed = names.mapNotNull { name -> apkName.matchEntire(name)?.let { name to it } }
            .filter { (_, m) -> m.groupValues[1] == version }
        return (abis + "universal").firstNotNullOfOrNull { abi ->
            parsed.firstOrNull { (_, m) -> m.groupValues[3] == abi }?.first
        }
    }

    /**
     * Parses GET /repos/{fork}/releases/latest. Null for a draft, a prerelease, a tag that is not `v<x.y.z>`,
     * or anything that is not a release object (e.g. `{"message":"Not Found"}` before the first release).
     * [AppRelease.asset] is null when no APK fits this device; then the UI offers the release page.
     */
    fun parseLatest(releaseJson: String, abis: List<String>): AppRelease? {
        val release = runCatching { json.parseToJsonElement(releaseJson) as? JsonObject }.getOrNull() ?: return null
        if (release.flag("draft") || release.flag("prerelease")) return null
        val tagName = release.text("tag_name") ?: return null
        val version = tag.matchEntire(tagName)?.groupValues?.get(1) ?: return null
        val page = release.text("html_url") ?: "$RELEASES_PAGE/tag/$tagName"
        val assets = runCatching { release["assets"]?.jsonArray }.getOrNull().orEmpty().mapNotNull { it as? JsonObject }
        val chosen = selectAsset(assets.mapNotNull { it.text("name") }, version, abis)
        val asset = chosen?.let { name ->
            val a = assets.firstOrNull { it.text("name") == name } ?: return@let null
            val url = a.text("browser_download_url") ?: return@let null
            // Only download from this fork's own release files.
            if (!url.startsWith("https://github.com/$REPO/releases/download/")) return@let null
            val sha = a.text("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
            AppReleaseAsset(name, url, a.number("size") ?: 0L, sha)
        }
        val note = release.text("body")?.trim()?.takeIf { it.isNotEmpty() }?.let { ReleaseNote(version, it) }
        return AppRelease(version, tagName, page, asset, listOfNotNull(note), otherEdition = null)
    }

    /** Message for a GitHub 403/429; [resetEpochSeconds] is the x-ratelimit-reset header when GitHub sent it. */
    fun rateLimitText(resetEpochSeconds: Long?, locale: Locale = Locale.CHINA): String {
        if (resetEpochSeconds == null || resetEpochSeconds <= 0) return "GitHub 暂时限制了查询次数，请过一会儿再试"
        val at = SimpleDateFormat("HH:mm", locale).format(Date(resetEpochSeconds * 1000))
        return "GitHub 暂时限制了查询次数，请在 $at 之后再试"
    }

    private fun JsonObject.text(key: String): String? = runCatching { this[key]?.jsonPrimitive?.contentOrNull }.getOrNull()
    private fun JsonObject.flag(key: String): Boolean = runCatching { this[key]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false
    private fun JsonObject.number(key: String): Long? = runCatching { this[key]?.jsonPrimitive?.longOrNull }.getOrNull()
}

/** Thrown for a GitHub rate limit so the settings row can say when to retry. */
class ForkRateLimitedException(val resetEpochSeconds: Long?) : java.io.IOException("rate-limited")
