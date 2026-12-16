package com.kingzcheung.xime.clipboardx

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardXContractTest {
    private fun row(vararg pairs: Pair<String, Any?>): (String) -> Any? = pairs.toMap()::get

    @Test fun parsesAWellFormedRow() {
        val item = ClipboardXContract.parseRow(row("_id" to 7L, "text" to "你好", "content_hash" to "ignored",
            "source_device" to "My PC", "timestamp" to 1_700_000_000_000L, "is_remote" to 1))!!
        assertEquals(7L, item.id)
        assertEquals("你好", item.text)
        assertEquals(ClipboardXContract.sha256Hex("你好"), item.hash)
        assertEquals("My PC", item.sourceDevice)
        assertTrue(item.remote)
    }

    @Test fun localRowHasNoSourceAndIsNotRemote() {
        val item = ClipboardXContract.parseRow(row("_id" to 1, "text" to "x", "source_device" to "",
            "timestamp" to 5L, "is_remote" to "0"))!!
        assertNull(item.sourceDevice)
        assertFalse(item.remote)
    }

    @Test fun dropsUnusableRows() {
        assertNull(ClipboardXContract.parseRow(row("_id" to 1, "text" to "  ", "timestamp" to 5L)))
        assertNull(ClipboardXContract.parseRow(row("_id" to 1, "text" to "a", "timestamp" to 0L)))
        assertNull(ClipboardXContract.parseRow(row("_id" to 1, "timestamp" to 5L)))
        assertNull(ClipboardXContract.parseRow(row("text" to "a", "timestamp" to 5L)))
        val big = "a".repeat(ClipboardXContract.MAX_TEXT_BYTES + 1)
        assertNull(ClipboardXContract.parseRow(row("_id" to 1, "text" to big, "timestamp" to 5L)))
    }

    @Test fun normalizeSortsNewestFirstAndDedupes() {
        val a1 = ClipboardXItem(1, "a", ClipboardXContract.sha256Hex("a"), null, 10, false)
        val b = ClipboardXItem(2, "b", ClipboardXContract.sha256Hex("b"), "PC", 30, true)
        val a2 = a1.copy(id = 3, timestamp = 20)
        assertEquals(listOf(2L, 3L), ClipboardXContract.normalize(listOf(a1, b, a2)).map { it.id })
    }

    @Test fun pushResultsAndLimits() {
        assertEquals(PushResult.SENT, ClipboardXContract.parsePushResult("sent"))
        assertEquals(PushResult.NOT_DEFAULT_IME, ClipboardXContract.parsePushResult("not_default_ime"))
        assertEquals(PushResult.ERROR, ClipboardXContract.parsePushResult(null))
        assertEquals(PushResult.ERROR, ClipboardXContract.parsePushResult("weird"))
        assertEquals("content://com.clipboardx.sync.imebridge/recent?limit=100", ClipboardXContract.recentUri())
        assertEquals(200, ClipboardXContract.clampLimit(5_000))
        assertEquals(1, ClipboardXContract.clampLimit(0))
    }
}

class ClipboardXStatusTextTest {
    @Test fun everyStateHasATitle() {
        ClipboardXBridgeState.entries.forEach { state ->
            assertTrue(clipboardXStatusText(ClipboardXStatus(state)).first.isNotBlank())
        }
    }

    @Test fun connectedShowsDeviceName() {
        val (title, detail) = clipboardXStatusText(ClipboardXStatus(ClipboardXBridgeState.CONNECTED, deviceName = "Honor"))
        assertEquals("已连接 ClipboardX", title)
        assertTrue(detail!!.contains("Honor"))
    }
}
