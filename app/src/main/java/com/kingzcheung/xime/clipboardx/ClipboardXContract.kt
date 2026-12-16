package com.kingzcheung.xime.clipboardx

import java.security.MessageDigest

/**
 * ClipboardX-IME fork: the IPC contract with the ClipboardX app (com.clipboardx.sync).
 *
 * The keyboard never talks to the network for this. The ClipboardX app owns pairing, encryption,
 * the relay and history; it exposes a ContentProvider protected by a signature-level permission,
 * so only an APK signed with the same key (this fork's CI) can reach it. Keep this file in step with
 * `android/app/src/main/java/com/clipboardx/sync/ime/ImeBridgeContract.kt` in cai-jun-wei/ClipboardX.
 *
 *  - `call(METHOD_HELLO)`: handshake; returns protocol, paired, device name, app version.
 *  - `call(METHOD_PUSH_LOCAL, text, {timestamp})`: a clip copied on this phone; the app saves it as
 *    local and uploads it through its normal path (deduped by content).
 *  - `query(content://AUTHORITY/recent?limit=N)`: recent text history, newest first.
 *  - The app calls notifyChange on [RECENT_URI] whenever history changes (remote items arriving).
 */
object ClipboardXContract {
    const val APP_PACKAGE = "com.clipboardx.sync"
    const val AUTHORITY = "com.clipboardx.sync.imebridge"
    const val PERMISSION = "com.clipboardx.permission.IME_BRIDGE"
    const val PROTOCOL = 1
    /** The label ClipboardX puts on its own clipboard writes (received items, copies from its history). */
    const val APP_CLIP_LABEL = "ClipboardX"

    const val RECENT_URI = "content://$AUTHORITY/recent"
    const val PARAM_LIMIT = "limit"
    const val DEFAULT_LIMIT = 100
    const val MAX_LIMIT = 200
    /** ClipboardX keeps text up to this size inline; larger clips are not bridged. */
    const val MAX_TEXT_BYTES = 64 * 1024

    const val METHOD_HELLO = "hello"
    const val METHOD_PUSH_LOCAL = "push_local"

    const val EXTRA_PROTOCOL = "protocol"
    const val EXTRA_TIMESTAMP = "timestamp"
    const val EXTRA_RESULT = "result"
    const val EXTRA_PAIRED = "paired"
    const val EXTRA_DEVICE_NAME = "device_name"
    const val EXTRA_APP_VERSION = "app_version"
    const val EXTRA_CLIENT_VERSION = "client_version"

    const val COL_ID = "_id"
    const val COL_TEXT = "text"
    const val COL_HASH = "content_hash"
    const val COL_SOURCE = "source_device"
    const val COL_TIMESTAMP = "timestamp"
    const val COL_REMOTE = "is_remote"
    val COLUMNS = arrayOf(COL_ID, COL_TEXT, COL_HASH, COL_SOURCE, COL_TIMESTAMP, COL_REMOTE)

    fun recentUri(limit: Int = DEFAULT_LIMIT): String = "$RECENT_URI?$PARAM_LIMIT=${clampLimit(limit)}"

    fun clampLimit(limit: Int?): Int = (limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Whether [text] may cross the bridge at all. */
    fun bridgeable(text: String?): Boolean =
        !text.isNullOrBlank() && text.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_BYTES

    /**
     * One history row from the cursor, read through [get] (column name → value). Rows that are not
     * usable text are dropped (null) instead of failing the whole list.
     */
    fun parseRow(get: (String) -> Any?): ClipboardXItem? {
        val text = get(COL_TEXT) as? String ?: return null
        if (!bridgeable(text)) return null
        val timestamp = (get(COL_TIMESTAMP) as? Number)?.toLong()?.takeIf { it > 0 } ?: return null
        val id = (get(COL_ID) as? Number)?.toLong() ?: return null
        val remote = when (val r = get(COL_REMOTE)) {
            is Number -> r.toInt() != 0
            is Boolean -> r
            is String -> r == "1" || r.equals("true", ignoreCase = true)
            else -> false
        }
        return ClipboardXItem(id, text, sha256Hex(text), (get(COL_SOURCE) as? String)?.takeIf { it.isNotBlank() },
            timestamp, remote)
    }

    /** Newest first, one row per text. */
    fun normalize(items: List<ClipboardXItem>): List<ClipboardXItem> =
        items.sortedByDescending { it.timestamp }.distinctBy { it.hash }

    fun parsePushResult(raw: String?): PushResult = PushResult.entries.firstOrNull { it.wire == raw } ?: PushResult.ERROR
}

data class ClipboardXItem(
    val id: Long,
    val text: String,
    /** sha256(utf8(text)), computed on this side. */
    val hash: String,
    /** The device it came from (remote items), or null. */
    val sourceDevice: String?,
    /** When it was last copied, ms since epoch. */
    val timestamp: Long,
    /** Received from another device (not copied on this phone). */
    val remote: Boolean,
)

enum class PushResult(val wire: String) {
    SENT("sent"), SAVED("saved"), DUPLICATE("duplicate"), SKIPPED("skipped"), NOT_DEFAULT_IME("not_default_ime"), ERROR("error")
}
