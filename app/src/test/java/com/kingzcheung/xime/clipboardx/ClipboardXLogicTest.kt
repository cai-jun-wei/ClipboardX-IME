package com.kingzcheung.xime.clipboardx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardXLogicTest {
    private fun item(id: Long, text: String, ts: Long, remote: Boolean = true) =
        ClipboardXItem(id, text, ClipboardXContract.sha256Hex(text), if (remote) "PC" else null, ts, remote)

    @Test fun receivedTextIsNotForwardedBackWithinWindow() {
        val guard = ClipboardXEchoGuard(windowMs = 10_000, repeatMs = 1_000)
        val h = ClipboardXContract.sha256Hex("from pc")
        guard.noteReceived(h, 1_000)
        assertFalse(guard.shouldForward(h, 5_000))
        assertTrue(guard.shouldForward(h, 11_001))
    }

    @Test fun sameCopyReportedTwiceIsForwardedOnce() {
        val guard = ClipboardXEchoGuard(windowMs = 10_000, repeatMs = 3_000)
        val h = ClipboardXContract.sha256Hex("hello")
        assertTrue(guard.shouldForward(h, 100))
        assertFalse(guard.shouldForward(h, 900))
        assertTrue(guard.shouldForward(h, 4_000))
        assertTrue(guard.shouldForward(ClipboardXContract.sha256Hex("other"), 4_100))
    }

    @Test fun guardForgetsOldestBeyondCapacity() {
        val guard = ClipboardXEchoGuard(windowMs = 60_000, capacity = 2)
        guard.noteReceived("a", 0); guard.noteReceived("b", 0); guard.noteReceived("c", 0)
        assertTrue(guard.shouldForward("a", 10))
        assertFalse(guard.shouldForward("c", 10))
    }

    @Test fun firstImportTakesOnlyRecentRemoteItemsOldestFirst() {
        val now = 100L * 3_600_000
        val items = listOf(item(3, "new", now - 1_000), item(2, "local", now - 2_000, remote = false),
            item(1, "older", now - 60_000), item(0, "ancient", now - 48 * 3_600_000L))
        val plan = planClipboardXImport(items, watermark = -1, now = now)
        assertEquals(listOf("older", "new"), plan.items.map { it.text })
        assertEquals(now - 1_000, plan.watermark)
    }

    @Test fun laterImportsTakeOnlyNewerRemoteItems() {
        val items = listOf(item(5, "b", 5_000), item(4, "a", 4_000), item(6, "mine", 6_000, remote = false))
        val plan = planClipboardXImport(items, watermark = 4_000, now = 10_000)
        assertEquals(listOf("b"), plan.items.map { it.text })
        assertEquals(5_000, plan.watermark)
        val again = planClipboardXImport(items, plan.watermark, now = 11_000)
        assertTrue(again.items.isEmpty())
        assertEquals(5_000, again.watermark)
    }

    @Test fun emptyFirstImportStillMovesWatermark() {
        val plan = planClipboardXImport(emptyList(), -1, now = 1_000_000_000)
        assertTrue(plan.items.isEmpty())
        assertTrue(plan.watermark > 0)
    }
}
