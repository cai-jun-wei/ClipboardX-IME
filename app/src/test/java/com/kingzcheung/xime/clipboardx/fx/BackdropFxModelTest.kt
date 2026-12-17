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
        assertEquals(BackdropFxIntensity.STANDARD, c.intensity)
    }

    @Test fun intensityLevelsAndMigrationFromKeycapSwitch() {
        assertEquals(listOf("柔和", "标准", "强烈"), BackdropFxIntensity.entries.map { it.title })
        assertEquals(BackdropFxIntensity.STANDARD, BackdropFxIntensity.DEFAULT)
        assertEquals(BackdropFxIntensity.STRONG, BackdropFxPreferences.parse("paint", null, "strong").intensity)
        assertEquals(BackdropFxIntensity.SOFT, BackdropFxPreferences.parse("paint", null, "soft", legacyOnCaps = true).intensity)
        // 0.2.2 users who switched 「键帽上也显示」 off start on 柔和; everyone else on 标准.
        assertEquals(BackdropFxIntensity.SOFT, BackdropFxPreferences.parse("paint", null, null, legacyOnCaps = false).intensity)
        assertEquals(BackdropFxIntensity.STANDARD, BackdropFxPreferences.parse("paint", null, null, legacyOnCaps = true).intensity)
        assertEquals(BackdropFxIntensity.STANDARD, BackdropFxPreferences.parse("paint", null, "bogus").intensity)
        // Keycap tint gets stronger with each level, and 标准/强烈 tint light keys 55–90 %.
        val caps = BackdropFxIntensity.entries.map { it.cap * it.boost }
        assertTrue(caps.zipWithNext().all { (a, b) -> a < b })
        assertTrue(BackdropFxIntensity.STANDARD.cap in 0.55f..0.75f)
        assertTrue(BackdropFxIntensity.entries.all { it.layer in 0.5f..1f && it.cap < 1f })
        assertTrue(BackdropFxIntensity.DARK_CAP in 0.5f..0.9f)
    }

    @Test fun paletteKeyIsNewSoEveryoneGetsTheNewDefaultOnce() {
        // 0.2.0 stored "vivid" under cx_backdrop_fx_palette for everyone who opened the page.
        assertEquals("cx_backdrop_fx_palette_v2", BackdropFxPreferences.PALETTE)
        assertEquals(BackdropFxPalette.VIVID, BackdropFxPalette.of("vivid"))
        assertEquals(listOf("极光", "霓虹", "日落", "海洋", "糖果", "彩虹", "跟随主题"), BackdropFxPalette.entries.map { it.title })
        assertEquals(BackdropFxPalette.entries.size, BackdropFxPalette.entries.map { it.id }.toSet().size)
    }

    @Test fun parsesStoredIds() {
        val c = BackdropFxPreferences.parse("ripple", "theme", "soft")
        assertEquals(BackdropFxStyle.RIPPLE, c.style)
        assertEquals(BackdropFxPalette.THEME, c.palette)
        assertEquals(BackdropFxIntensity.SOFT, c.intensity)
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
        // Long enough to see the colour spread across the whole keyboard (0.2.3).
        assertTrue(BackdropFxStyle.entries.filter { it.enabled }.all { it.durationMs in 1000..1300 })
        assertTrue(BackdropFxPreferences.keys.containsAll(listOf(BackdropFxPreferences.STYLE,
            BackdropFxPreferences.PALETTE, BackdropFxPreferences.INTENSITY, BackdropFxPreferences.LEGACY_ON_CAPS)))
        assertEquals("cx_backdrop_fx_intensity", BackdropFxPreferences.INTENSITY)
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
        assertEquals(0.5f, e.progress(slot, 5_600 * ms), 1e-4f)
        assertTrue(e.advance(6_199 * ms))
        assertFalse(e.advance(6_200 * ms))
        assertTrue(e.isIdle)
    }

    @Test fun eachStyleKeepsItsOwnDuration() {
        val e = BackdropFxEngine()
        e.spawn(0f, 0f, BackdropFxStyle.RGB)     // 1150 ms
        e.spawn(0f, 0f, BackdropFxStyle.PAINT)   // 1200 ms
        e.spawn(0f, 0f, BackdropFxStyle.RIPPLE)  // 1250 ms
        e.advance(0)
        assertTrue(e.advance(1_160 * ms))
        assertEquals(2, e.count)
        assertTrue(e.advance(1_210 * ms))
        assertEquals(1, e.count)
        assertFalse(e.advance(1_250 * ms))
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

    @Test fun capacityIsSmallAndOlderEffectsKnowHowManyAreNewer() {
        assertTrue(BackdropFxEngine.DEFAULT_CAPACITY in 4..6)
        val e = BackdropFxEngine(capacity = 4)
        repeat(3) { e.spawn(it.toFloat(), 0f, BackdropFxStyle.PAINT) }
        val byX = (0 until 3).associateBy { e.x(it) }
        assertEquals(2, e.newerCount(byX.getValue(0f)))
        assertEquals(1, e.newerCount(byX.getValue(1f)))
        assertEquals(0, e.newerCount(byX.getValue(2f)))
        // A finished effect no longer counts as newer.
        e.advance(0)
        e.advance(2_000 * ms)
        assertTrue(e.isIdle)
        e.spawn(5f, 0f, BackdropFxStyle.RIPPLE)
        val slot = (0 until 4).first { e.x(it) == 5f }
        assertEquals(0, e.newerCount(slot))
    }

    @Test fun reachCoversTheWholeKeyboardFromAnyTap() {
        val w = 1080f; val h = 760f
        for ((x, y) in listOf(0f to 0f, 540f to 380f, 1080f to 760f, 100f to 700f)) {
            val r = BackdropFxMath.reach(x, y, w, h, 240f)
            for ((cx, cy) in listOf(0f to 0f, w to 0f, 0f to h, w to h)) {
                assertTrue("corner within reach", kotlin.math.hypot(cx - x, cy - y) <= r + 1e-3f)
            }
        }
        assertEquals(240f, BackdropFxMath.reach(5f, 5f, 10f, 10f, 240f), 0f)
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
        for (profile in listOf<(Float) -> Float>(BackdropFxMath::glowProfile, BackdropFxMath::dropProfile,
                BackdropFxMath::washProfile)) {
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
