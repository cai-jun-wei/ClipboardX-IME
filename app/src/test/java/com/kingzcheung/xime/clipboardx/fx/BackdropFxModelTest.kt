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
        assertEquals(BackdropFxPalette.AURORA, c.palette)
        assertTrue(c.onCaps)
    }

    @Test fun paletteKeyIsNewSoEveryoneGetsTheNewDefaultOnce() {
        // 0.2.0 stored "vivid" under cx_backdrop_fx_palette for everyone who opened the page.
        assertEquals("cx_backdrop_fx_palette_v2", BackdropFxPreferences.PALETTE)
        assertEquals(BackdropFxPalette.VIVID, BackdropFxPalette.of("vivid"))
        assertEquals(listOf("极光", "霓虹", "日落", "海洋", "糖果", "彩虹", "跟随主题"), BackdropFxPalette.entries.map { it.title })
        assertEquals(BackdropFxPalette.entries.size, BackdropFxPalette.entries.map { it.id }.toSet().size)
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
        assertEquals(BackdropFxPalette.AURORA, BackdropFxPalette.of("sparkles"))
        assertEquals(BackdropFxPalette.NEON, BackdropFxPalette.of("neon"))
    }

    @Test fun idsAreUniqueAndLabelsChinese() {
        assertEquals(BackdropFxStyle.entries.size, BackdropFxStyle.entries.map { it.id }.toSet().size)
        assertEquals(listOf("关闭", "颜料迸溅", "RGB 光流", "水波纹"), BackdropFxStyle.entries.map { it.title })
        assertTrue(BackdropFxStyle.entries.filter { it.enabled }.all { it.durationMs in 600..1000 })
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
        assertEquals(0.5f, e.progress(slot, 5_410 * ms), 1e-4f)
        assertTrue(e.advance(5_819 * ms))
        assertFalse(e.advance(5_820 * ms))
        assertTrue(e.isIdle)
    }

    @Test fun eachStyleKeepsItsOwnDuration() {
        val e = BackdropFxEngine()
        e.spawn(0f, 0f, BackdropFxStyle.PAINT)   // 820 ms
        e.spawn(0f, 0f, BackdropFxStyle.RGB)     // 950 ms
        e.advance(0)
        assertTrue(e.advance(900 * ms))
        assertEquals(1, e.count)
        assertFalse(e.advance(950 * ms))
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
    @Test fun everyPaletteHasFourDistinctOpaqueColours() {
        val all = listOf(BackdropFxPalettes.AURORA, BackdropFxPalettes.NEON, BackdropFxPalettes.SUNSET,
            BackdropFxPalettes.OCEAN, BackdropFxPalettes.CANDY, BackdropFxPalettes.VIVID)
        for (p in all) {
            assertEquals(BackdropFxPalettes.SIZE, p.size)
            assertTrue(p.all { it ushr 24 == 0xFF })
            assertEquals(4, p.toSet().size)
        }
        for (palette in BackdropFxPalette.entries) {
            assertEquals(4, BackdropFxPalettes.resolve(palette, 0xFF2196F3.toInt()).size)
        }
    }

    @Test fun themePaletteIsAnalogousAroundTheAccent() {
        val p = BackdropFxPalettes.themed(0xFF2196F3.toInt())
        assertNotNull(p)
        p!!
        assertEquals(4, p.size)
        val accentHue = BackdropFxPalettes.argbToHsv(0xFF2196F3.toInt())[0]
        assertEquals(accentHue, BackdropFxPalettes.argbToHsv(p[0])[0], 2f)
        for (c in p) {
            val hsv = BackdropFxPalettes.argbToHsv(c)
            var d = kotlin.math.abs(hsv[0] - accentHue) % 360f
            if (d > 180f) d = 360f - d
            assertTrue("hue within 60° of the accent", d <= 60f)
            assertTrue(hsv[1] in 0.45f..0.8f)
        }
    }

    @Test fun greyAccentFallsBackToAurora() {
        assertNull(BackdropFxPalettes.themed(0xFF808080.toInt()))
        assertArrayEquals(BackdropFxPalettes.AURORA, BackdropFxPalettes.resolve(BackdropFxPalette.THEME, 0xFFFFFFFF.toInt()))
        assertArrayEquals(BackdropFxPalettes.AURORA, BackdropFxPalettes.resolve(BackdropFxPalette.THEME, null))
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

    @Test fun envelopeFadesInQuicklyAndOutSoftly() {
        assertEquals(0f, BackdropFxMath.envelope(0f, 0.06f, 1.4f), 0f)
        assertEquals(0f, BackdropFxMath.envelope(1f, 0.06f, 1.4f), 1e-6f)
        val peak = BackdropFxMath.envelope(0.06f, 0.06f, 1.4f)
        assertTrue(peak > 0.9f)
        // Monotonic fade-out after the fade-in.
        var last = peak
        var t = 0.1f
        while (t < 1f) {
            val v = BackdropFxMath.envelope(t, 0.06f, 1.4f)
            assertTrue(v <= last + 1e-6f)
            last = v
            t += 0.05f
        }
        assertEquals(1f, BackdropFxMath.fadeIn(2f, 0.1f), 0f)
    }

    @Test fun lightProfilesAreSoftWithNoHardEdge() {
        for (profile in listOf<(Float) -> Float>(BackdropFxMath::glowProfile, BackdropFxMath::dropProfile)) {
            assertEquals(1f, profile(0f), 1e-6f)
            assertEquals(0f, profile(1f), 1e-6f)
            // Falls monotonically and reaches the edge smoothly (small last step).
            var prev = 1f
            for (i in 1..100) {
                val v = profile(i / 100f)
                assertTrue(v <= prev + 1e-6f)
                prev = v
            }
            assertTrue(profile(0.97f) < 0.06f)
        }
        val (xs, ys) = BackdropFxMath.profileStops(BackdropFxMath::glowProfile)
        assertEquals(BackdropFxMath.PROFILE_STOPS, xs.size)
        assertEquals(0f, xs.first(), 0f)
        assertEquals(1f, xs.last(), 0f)
        assertEquals(0f, ys.last(), 1e-6f)
    }

    @Test fun ringStopsFormASoftBandAtTheRadius() {
        val k = 0.3f
        val (xs, ys) = BackdropFxMath.ringStops(k, 0.16f)
        assertEquals(xs.size, ys.size)
        for (i in 1 until xs.size) assertTrue("positions ascend", xs[i] > xs[i - 1])
        assertEquals(1f, xs.last(), 1e-5f)
        assertEquals(0f, ys.last(), 0f)
        // Peak sits at r = 1/(1+k) of the gradient radius.
        val peak = ys.indices.maxByOrNull { ys[it] }!!
        assertEquals(1f / (1f + k), xs[peak], 0.06f)
        // Inside the ring only the faint sheen.
        assertTrue(ys[0] <= 0.16f)
        val (_, hollow) = BackdropFxMath.ringStops(0.38f, 0f)
        assertEquals(0f, hollow[0], 0f)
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
