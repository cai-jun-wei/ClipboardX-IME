package com.kingzcheung.xime.clipboardx

/**
 * Echo suppression for the ClipboardX bridge (pure, no Android).
 *
 * Text that came from ClipboardX (another device) and is then committed or copied on this phone must
 * not travel back as a new local clip. Like CyIME's ClipboardSyncSession, decisions are by content
 * hash plus a time window: a hash received within [windowMs] is not forwarded, and the same hash is
 * not forwarded twice within [repeatMs] (Android often reports one copy several times).
 * The ClipboardX app dedupes again by content on its side.
 */
class ClipboardXEchoGuard(
    private val windowMs: Long = 10 * 60_000L,
    private val repeatMs: Long = 3_000L,
    private val capacity: Int = 512,
) {
    private val received = object : LinkedHashMap<String, Long>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?) = size > capacity
    }
    private var lastForwardedHash: String? = null
    private var lastForwardedAt = Long.MIN_VALUE

    /** [hash] arrived from ClipboardX (a remote item) at [now]. */
    @Synchronized
    fun noteReceived(hash: String, now: Long) {
        received[hash] = now
    }

    /** True when a local clipboard change with [hash] should be forwarded to ClipboardX. Records it if so. */
    @Synchronized
    fun shouldForward(hash: String, now: Long): Boolean {
        received[hash]?.let { at -> if (now - at in 0 until windowMs) return false }
        if (hash == lastForwardedHash && now - lastForwardedAt in 0 until repeatMs) return false
        lastForwardedHash = hash
        lastForwardedAt = now
        return true
    }
}

/** What to copy from ClipboardX's recent list into CyIME's own history, and the new watermark. */
data class ClipboardXImport(val items: List<ClipboardXItem>, val watermark: Long)

/**
 * Remote items newer than [watermark] are imported into the keyboard's history (as received records),
 * oldest first so the newest ends on top. The first time ([watermark] < 0) only the last
 * [firstRunWindowMs] is taken, so connecting does not flood history with old items. Local items are
 * never imported: the keyboard captured those itself.
 */
fun planClipboardXImport(items: List<ClipboardXItem>, watermark: Long, now: Long,
    firstRunWindowMs: Long = 24 * 60 * 60_000L): ClipboardXImport {
    val floor = if (watermark < 0) now - firstRunWindowMs - 1 else watermark
    val newest = items.filter { it.remote }.maxOfOrNull { it.timestamp } ?: Long.MIN_VALUE
    val take = items.filter { it.remote && it.timestamp > floor }.sortedBy { it.timestamp }.distinctBy { it.hash }
    return ClipboardXImport(take, maxOf(watermark, newest, if (watermark < 0) now - firstRunWindowMs else Long.MIN_VALUE))
}
