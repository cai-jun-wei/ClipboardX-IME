package com.kingzcheung.xime.clipboardx.fx

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// ClipboardX-IME fork: 键盘背景特效 pure logic.
class BackdropFxModelTest {
    private val ms = 1_000_000L

    // ── preferences ──
    @Test fun defaultsAreOffSoExistingUsersSeeNoChange() {
        val c = BackdropFxPreferences.parse(null, null, null)
        assertEquals(BackdropFxStyle.OFF, c.style)
        assertFalse(c.enabled)
        assertEquals(BackdropFxPalette.VIVID, c.palette)
        assertTrue(c.onCaps)
    }

    @Test fun parsesStoredIds() {
        val c = BackdropFxPreferences.parse("ripple", "theme", false)
        assertEquals(BackdropFxStyle.RIPPLE, c.style)
        assertEquals(BackdropFxPalette.THEME, c.palette)
        assertFalse(c.onCaps)
        assertEquals(BackdropFxStyle.PAINT, BackdropFxStyle.of("paint"))
        assertEquals(BackdropFxStyle.RGB, BackdropFxStyle.of("rgb"))
    }

    @Test fun unknownIdsFallBackSafely() {
        assertEquals(BackdropFxStyle.OFF, BackdropFxStyle.of("sparkles"))
        assertEquals(BackdropFxStyle.OFF, BackdropFxStyle.of(""))
        assertEquals(BackdropFxPalette.VIVID, BackdropFxPalette.of("neon"))
    }

    @Test fun idsAreUniqueAndLabelsChinese() {
        assertEquals(BackdropFxStyle.entries.size, BackdropFxStyle.entries.map { it.id }.toSet().size)
        assertEquals(listOf("关闭", "颜料迸溅", "RGB 光流", "水波纹"), BackdropFxStyle.entries.map { it.title })
        assertTrue(BackdropFxStyle.entries.filter { it.enabled }.all { it.durationMs in 600..1500 })
        assertTrue(BackdropFxPreferences.keys.containsAll(listOf(BackdropFxPreferences.STYLE,
            BackdropFxPreferences.PALETTE, BackdropFxPreferences.ON_CAPS)))
    }

    // ── engine lifecycle ──
    @Test fun offSpawnsNothing() {
        val e = BackdropFxEngine()
        assertFalse(e.spawn(1f, 2f, BackdropFxStyle.OFF))
        assertTrue(e.isIdle)
        assertFalse(e.advance(0))
    }

    @Test fun effectStartsOnNextFrameAndEndsAfterItsDuration() {
        val e = BackdropFxEngine()
        assertTrue(e.spawn(10f, 20f, BackdropFxStyle.PAINT))
        assertEquals(1, e.count)
        // Pending until the first frame.
        val slot = (0 until e.capacity).first { e.x(it) == 10f }
        assertFalse(e.isLive(slot))
        assertTrue(e.advance(5_000 * ms))
        assertTrue(e.isLive(slot))
        assertEquals(0f, e.progress(slot, 5_000 * ms), 0f)
        assertEquals(0.5f, e.progress(slot, 5_500 * ms), 1e-4f)
        assertTrue(e.advance(5_999 * ms))
        assertFalse(e.advance(6_000 * ms))
        assertTrue(e.isIdle)
    }

    @Test fun eachStyleKeepsItsOwnDuration() {
        val e = BackdropFxEngine()
        e.spawn(0f, 0f, BackdropFxStyle.PAINT)   // 1000 ms
        e.spawn(0f, 0f, BackdropFxStyle.RIPPLE)  // 1200 ms
        e.advance(0)
        assertTrue(e.advance(1_100 * ms))
        assertEquals(1, e.count)
        assertFalse(e.advance(1_200 * ms))
    }

    @Test fun simultaneousTapsAreCappedAndOldestMakesRoom() {
        val e = BackdropFxEngine(capacity = 3)
        for (i in 0 until 3) e.spawn(i.toFloat(), 0f, BackdropFxStyle.RIPPLE)
        assertEquals(3, e.count)
        e.spawn(99f, 0f, BackdropFxStyle.RIPPLE)
        assertEquals(3, e.count)
        val xs = (0 until 3).map { e.x(it) }.toSet()
        assertEquals(setOf(1f, 2f, 99f), xs)
        // Fast typing never grows past the cap.
        repeat(50) { e.spawn(it.toFloat(), 0f, BackdropFxStyle.PAINT) }
        assertEquals(3, e.count)
    }

    @Test fun clearStopsEverything() {
        val e = BackdropFxEngine()
        repeat(5) { e.spawn(0f, 0f, BackdropFxStyle.RGB) }
        e.clear()
        assertTrue(e.isIdle)
        assertFalse(e.advance(1))
    }

    @Test fun consecutiveEffectsRotateThroughThePalette() {
        val e = BackdropFxEngine(capacity = 4)
        repeat(4) { e.spawn(it.toFloat(), 0f, BackdropFxStyle.PAINT) }
        assertEquals(setOf(0, 1, 2, 3), (0 until 4).map { e.colorStart(it) }.toSet())
        assertEquals(4, (0 until 4).map { e.seed(it) }.toSet().size)
    }

    // ── palette ──
    @Test fun vividPaletteHasFourOpaqueColours() {
        assertEquals(BackdropFxPalettes.SIZE, BackdropFxPalettes.VIVID.size)
        assertTrue(BackdropFxPalettes.VIVID.all { it ushr 24 == 0xFF })
        assertEquals(4, BackdropFxPalettes.VIVID.toSet().size)
    }

    @Test fun themePaletteFollowsAccentHue() {
        val p = BackdropFxPalettes.themed(0xFF2196F3.toInt())
        assertNotNull(p)
        p!!
        assertEquals(4, p.size)
        val accentHue = BackdropFxPalettes.argbToHsv(0xFF2196F3.toInt())[0]
        assertEquals(accentHue, BackdropFxPalettes.argbToHsv(p[0])[0], 2f)
        assertTrue(p.all { BackdropFxPalettes.argbToHsv(it)[1] >= 0.55f })
    }

    @Test fun greyAccentFallsBackToVivid() {
        assertNull(BackdropFxPalettes.themed(0xFF808080.toInt()))
        assertArrayEquals(BackdropFxPalettes.VIVID, BackdropFxPalettes.resolve(BackdropFxPalette.THEME, 0xFFFFFFFF.toInt()))
        assertArrayEquals(BackdropFxPalettes.VIVID, BackdropFxPalettes.resolve(BackdropFxPalette.THEME, null))
        assertArrayEquals(BackdropFxPalettes.VIVID, BackdropFxPalettes.resolve(BackdropFxPalette.VIVID, 0xFF2196F3.toInt()))
    }

    @Test fun hsvRoundTrips() {
        assertEquals(0xFFFF0000.toInt(), BackdropFxPalettes.hsvToArgb(0f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), BackdropFxPalettes.hsvToArgb(120f, 1f, 1f))
        assertEquals(0xFF0000FF.toInt(), BackdropFxPalettes.hsvToArgb(-120f, 1f, 1f))
        assertEquals(0xFFFF0000.toInt(), BackdropFxPalettes.hsvToArgb(720f, 1f, 1f))
        val hsv = BackdropFxPalettes.argbToHsv(0xFF40C4FF.toInt())
        assertEquals(0xFF40C4FF.toInt(), BackdropFxPalettes.hsvToArgb(hsv[0], hsv[1], hsv[2]))
    }

    // ── math ──
    @Test fun easingAndFadeAreBounded() {
        assertEquals(0f, BackdropFxMath.easeOutCubic(0f), 0f)
        assertEquals(1f, BackdropFxMath.easeOutCubic(1f), 0f)
        assertEquals(1f, BackdropFxMath.easeOutQuad(2f), 0f)
        assertEquals(1f, BackdropFxMath.fadeAfter(0.3f, 0.5f), 0f)
        assertEquals(0f, BackdropFxMath.fadeAfter(1f, 0.5f), 1e-6f)
        for (i in 0 until 1000) {
            val h = BackdropFxMath.hash01(12345, i)
            assertTrue(h >= 0f && h < 1f)
        }
        assertEquals(BackdropFxMath.hash01(7, 3), BackdropFxMath.hash01(7, 3), 0f)
    }

    @Test fun cullingHelpers() {
        assertTrue(BackdropFxMath.circleHitsRect(-5f, 5f, 6f, 0f, 0f, 10f, 10f))
        assertFalse(BackdropFxMath.circleHitsRect(-5f, 5f, 4f, 0f, 0f, 10f, 10f))
        // Rectangle entirely inside the ring's hole.
        assertFalse(BackdropFxMath.ringHitsRect(5f, 5f, 100f, 4f, 0f, 0f, 10f, 10f))
        assertTrue(BackdropFxMath.ringHitsRect(5f, 5f, 6f, 2f, 0f, 0f, 10f, 10f))
        assertEquals(kotlin.math.sqrt(100f * 100f + 50f * 50f), BackdropFxMath.farthestCorner(0f, 0f, 100f, 50f), 1e-3f)
    }
}
