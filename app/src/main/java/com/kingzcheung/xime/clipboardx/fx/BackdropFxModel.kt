package com.kingzcheung.xime.clipboardx.fx

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// ClipboardX-IME fork: 「键盘背景特效」, Samsung Keys Cafe-style colour effects that play behind the keys
// when you tap. This file is pure Kotlin (no Android or Compose types) so the lifecycle, the cap on
// simultaneous effects, preference parsing, palettes and the light profiles are unit-tested on the JVM.
//
// v0.2.3: every tap spreads over the WHOLE keyboard (candidate bar, keys, bottom row, to the farthest
// corner), like Samsung's whole-keyboard colour wash, and tints the keycaps themselves at a strength the
// user picks (柔和 / 标准 / 强烈), so it shows on opaque white keys too.
//
// v0.2.2 look: soft glowing light instead of hard discs and rings. Every element is a radial gradient
// with a smooth falloff (no hard edge), a quick fade-in and a long soft fade-out, a restrained number of
// elements and curated gradient palettes. The watercolour cloud (lobe offsets and sizes), the 78-80 dp
// effect radius, the ~0.8 s durations and the Ocean/Pastel palettes follow GboardSamsung's Keys Cafe
// underlay engine (https://github.com/vortexnode/GboardSamsung, GPL-3.0, extensions/.../keyeffects/
// GboardKeyEffectsBackgroundDrawable.java and GboardKeyEffectsSettings.java). The code here is a fresh
// Kotlin implementation.

/** Which effect plays behind the keys. [id] is what is stored in preferences. */
enum class BackdropFxStyle(val id: String, val title: String, val subtitle: String, val durationMs: Int) {
    OFF("off", "关闭", "点按时键盘背景不变。", 0),
    PAINT("paint", "颜料迸溅", "一团多色柔光颜料从手指处晕开，铺满整块键盘，色点溅到各处再淡去。", 1200),
    RGB("rgb", "RGB 光流", "一道渐变彩光从手指处扫到键盘最远的角，扫过的按键都被染上颜色。", 1150),
    RIPPLE("ripple", "水波纹", "三圈柔和的光波从手指处荡开，一直漫到键盘边缘。", 1250);

    val enabled: Boolean get() = this != OFF

    companion object {
        fun of(id: String?): BackdropFxStyle = entries.firstOrNull { it.id == id } ?: OFF
    }
}

/** Colours the effects use. */
enum class BackdropFxPalette(val id: String, val title: String, val subtitle: String) {
    AURORA("aurora", "极光", "青绿、天蓝到紫，最接近三星默认。"),
    NEON("neon", "霓虹", "品红、紫、蓝、青，适合深色主题。"),
    SUNSET("sunset", "日落", "珊瑚、橙、金、粉。"),
    OCEAN("ocean", "海洋", "深蓝到青绿。"),
    CANDY("candy", "糖果", "浅蓝、粉、薄荷、柠檬黄，适合浅色主题。"),
    VIVID("vivid", "彩虹", "红、黄、绿、蓝，柔和后的四色。"),
    THEME("theme", "跟随主题", "主题强调色和相邻色；黑白主题用极光。");

    companion object {
        val DEFAULT = AURORA
        fun of(id: String?): BackdropFxPalette = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/**
 * How strongly the effect shows. [layer] is the alpha of the layer under the keys and the candidate bar,
 * [cap] the peak alpha of the tint drawn on each keycap (over its fill, under its label) on light keys;
 * dark keys get [cap] × [DARK_CAP] so white labels stay readable. [boost] scales every element's alpha.
 */
enum class BackdropFxIntensity(val id: String, val title: String, val subtitle: String,
    val layer: Float, val cap: Float, val boost: Float) {
    SOFT("soft", "柔和", "淡淡一层光，按键几乎保持原色，更省电。", 0.70f, 0.42f, 1.0f),
    STANDARD("standard", "标准", "整块键盘和每个按键都染上颜色，文字清楚。", 1.0f, 0.70f, 1.0f),
    STRONG("strong", "强烈", "颜色最浓，白色按键也会被染得很明显。", 1.0f, 0.85f, 1.25f);

    companion object {
        val DEFAULT = STANDARD
        /** Keycap tint on dark keys, relative to light keys. */
        const val DARK_CAP = 0.7f
        fun of(id: String?): BackdropFxIntensity? = entries.firstOrNull { it.id == id }
    }
}

data class BackdropFxConfig(
    val style: BackdropFxStyle = BackdropFxStyle.OFF,
    val palette: BackdropFxPalette = BackdropFxPalette.DEFAULT,
    /** 0.2.3: replaces 0.2.2's on/off 「键帽上也显示」; keycaps are always tinted, at this strength. */
    val intensity: BackdropFxIntensity = BackdropFxIntensity.DEFAULT,
) {
    val enabled: Boolean get() = style.enabled
}

/** Preference keys and parsing. Default is off, so existing users see no change. */
object BackdropFxPreferences {
    const val STYLE = "cx_backdrop_fx_style"
    /**
     * v2 since 0.2.2: the 0.2.0 key stored 缤纷四色 for everyone who opened the page, so a new key gives
     * every user the new default palette (极光) once.
     */
    const val PALETTE = "cx_backdrop_fx_palette_v2"
    const val INTENSITY = "cx_backdrop_fx_intensity"
    /** 0.2.0–0.2.2 「键帽上也显示」; only read to migrate: someone who turned it off starts on 柔和. */
    const val LEGACY_ON_CAPS = "cx_backdrop_fx_on_caps"

    val keys: Set<String> = setOf(STYLE, PALETTE, INTENSITY, LEGACY_ON_CAPS)

    fun parse(style: String?, palette: String?, intensity: String?, legacyOnCaps: Boolean? = null): BackdropFxConfig =
        BackdropFxConfig(
            style = BackdropFxStyle.of(style),
            palette = BackdropFxPalette.of(palette),
            intensity = BackdropFxIntensity.of(intensity)
                ?: if (legacyOnCaps == false) BackdropFxIntensity.SOFT else BackdropFxIntensity.DEFAULT,
        )
}

/** ARGB palettes. Every palette has exactly [SIZE] colours, ordered so neighbours blend well. */
object BackdropFxPalettes {
    const val SIZE = 4

    val AURORA: IntArray = intArrayOf(0xFF5EF2C1.toInt(), 0xFF4FC3F7.toInt(), 0xFF7C8CFF.toInt(), 0xFFC792FF.toInt())
    val NEON: IntArray = intArrayOf(0xFFFF4FD8.toInt(), 0xFF8B5CFF.toInt(), 0xFF3DA9FF.toInt(), 0xFF2EF2FF.toInt())
    val SUNSET: IntArray = intArrayOf(0xFFFF6B6B.toInt(), 0xFFFF9F5A.toInt(), 0xFFFFD36E.toInt(), 0xFFFF7EB6.toInt())
    /** GboardSamsung "Ocean & Teal". */
    val OCEAN: IntArray = intArrayOf(0xFF3E63DD.toInt(), 0xFF4E80EE.toInt(), 0xFF00C2D1.toInt(), 0xFF3CE0B0.toInt())
    /** GboardSamsung "Pastel Pop". */
    val CANDY: IntArray = intArrayOf(0xFFA4D8EC.toInt(), 0xFFF3A6C8.toInt(), 0xFF8FD6B4.toInt(), 0xFFFFCA4B.toInt())
    /** The 0.2.0 red/amber/green/sky set, softened. */
    val VIVID: IntArray = intArrayOf(0xFFFF6B81.toInt(), 0xFFFFC75F.toInt(), 0xFF5EE6A8.toInt(), 0xFF4FC3F7.toInt())

    /**
     * Four analogous hues around the theme accent (accent, +28°, −28°, +56°), softened, so it reads as one
     * gradient rather than clashing primaries. Returns null for a near-grey accent (black/white/glass
     * themes), where the caller falls back to [AURORA].
     */
    fun themed(accentArgb: Int): IntArray? {
        val hsv = argbToHsv(accentArgb)
        if (hsv[1] < 0.18f || hsv[2] < 0.12f) return null
        val s = hsv[1].coerceIn(0.5f, 0.75f)
        return floatArrayOf(0f, 28f, -28f, 56f).let { shifts ->
            IntArray(SIZE) { i -> hsvToArgb(hsv[0] + shifts[i], s, 1f) }
        }
    }

    fun resolve(palette: BackdropFxPalette, accentArgb: Int?): IntArray = when (palette) {
        BackdropFxPalette.AURORA -> AURORA
        BackdropFxPalette.NEON -> NEON
        BackdropFxPalette.SUNSET -> SUNSET
        BackdropFxPalette.OCEAN -> OCEAN
        BackdropFxPalette.CANDY -> CANDY
        BackdropFxPalette.VIVID -> VIVID
        BackdropFxPalette.THEME -> accentArgb?.let(::themed) ?: AURORA
    }

    /** Hue in degrees (any value, wrapped), saturation and value in 0..1. Allocation-free. */
    fun hsvToArgb(hue: Float, saturation: Float, value: Float, alpha: Int = 255): Int {
        val h = ((hue % 360f) + 360f) % 360f / 60f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs(h % 2f - 1f))
        val m = v - c
        val r: Float; val g: Float; val b: Float
        when (h.toInt()) {
            0 -> { r = c; g = x; b = 0f }
            1 -> { r = x; g = c; b = 0f }
            2 -> { r = 0f; g = c; b = x }
            3 -> { r = 0f; g = x; b = c }
            4 -> { r = x; g = 0f; b = c }
            else -> { r = c; g = 0f; b = x }
        }
        fun ch(f: Float) = ((f + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (alpha.coerceIn(0, 255) shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    fun argbToHsv(argb: Int): FloatArray {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == r -> 60f * (((g - b) / d) % 6f)
            mx == g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf((h + 360f) % 360f, if (mx == 0f) 0f else d / mx, mx)
    }
}

/**
 * The live effects: a fixed pool of [capacity] slots, so spawning and drawing allocate nothing.
 * When the pool is full (very fast typing) the oldest effect makes room for the new one.
 *
 * A spawned effect starts on the next frame ([advance]), so its clock is the frame clock and the
 * first drawn frame is progress 0.
 */
class BackdropFxEngine(val capacity: Int = DEFAULT_CAPACITY) {
    init { require(capacity > 0) }

    private val xs = FloatArray(capacity)
    private val ys = FloatArray(capacity)
    private val starts = LongArray(capacity)
    private val styles = IntArray(capacity)
    private val colorStarts = IntArray(capacity)
    private val seeds = IntArray(capacity)
    private val order = LongArray(capacity)
    private val live = BooleanArray(capacity)

    private var sequence = 0L
    private var colorStep = 0

    /** Number of live (or just spawned) effects. */
    var count: Int = 0
        private set

    val isIdle: Boolean get() = count == 0

    /** Adds an effect at ([x], [y]) in layer pixels. Returns false for [BackdropFxStyle.OFF]. */
    fun spawn(x: Float, y: Float, style: BackdropFxStyle): Boolean {
        if (!style.enabled) return false
        var slot = -1
        for (i in 0 until capacity) if (!live[i]) { slot = i; break }
        if (slot < 0) {
            // Pool full: replace the oldest.
            slot = 0
            for (i in 1 until capacity) if (order[i] < order[slot]) slot = i
        } else count++
        xs[slot] = x
        ys[slot] = y
        starts[slot] = PENDING
        styles[slot] = style.ordinal
        colorStarts[slot] = colorStep
        colorStep = (colorStep + 1) % BackdropFxPalettes.SIZE
        seeds[slot] = mix(++sequence)
        order[slot] = sequence
        live[slot] = true
        return true
    }

    /** Starts pending effects at [frameNanos] and drops finished ones. Returns true while any is live. */
    fun advance(frameNanos: Long): Boolean {
        for (i in 0 until capacity) {
            if (!live[i]) continue
            if (starts[i] == PENDING) { starts[i] = frameNanos; continue }
            if (frameNanos - starts[i] >= durationNanos(i)) { live[i] = false; count-- }
        }
        return count > 0
    }

    fun clear() {
        for (i in 0 until capacity) live[i] = false
        count = 0
    }

    fun isLive(slot: Int): Boolean = live[slot] && starts[slot] != PENDING
    fun x(slot: Int): Float = xs[slot]
    fun y(slot: Int): Float = ys[slot]
    fun style(slot: Int): BackdropFxStyle = BackdropFxStyle.entries[styles[slot]]
    fun colorStart(slot: Int): Int = colorStarts[slot]
    fun seed(slot: Int): Int = seeds[slot]

    /**
     * How many live effects started after the one in [slot]. Each tap covers the whole keyboard, so the
     * renderer dims older ones (RANK_DIM^n) and the newest tap always reads clearly instead of turning
     * into a muddy stack while typing fast.
     */
    fun newerCount(slot: Int): Int {
        var n = 0
        val mine = order[slot]
        for (i in 0 until capacity) if (live[i] && order[i] > mine) n++
        return n
    }

    /** 0 at the first frame, 1 when finished. */
    fun progress(slot: Int, frameNanos: Long): Float {
        if (!live[slot] || starts[slot] == PENDING) return 0f
        return ((frameNanos - starts[slot]).toFloat() / durationNanos(slot)).coerceIn(0f, 1f)
    }

    private fun durationNanos(slot: Int): Long = BackdropFxStyle.entries[styles[slot]].durationMs * 1_000_000L

    companion object {
        /**
         * Enough for fast two-thumb typing. 6 since 0.2.3 (was 8): every effect now covers the whole
         * keyboard and older ones are dimmed, so more would only stack faint washes and cost draw time.
         */
        const val DEFAULT_CAPACITY = 6
        private const val PENDING = Long.MIN_VALUE

        private fun mix(v: Long): Int {
            var z = v * -0x61c8864680b583ebL
            z = (z xor (z ushr 31)) * -0x40a7b892e31b1a47L
            return (z xor (z ushr 29)).toInt()
        }
    }
}

/** Easing and noise shared by the renderer; pure and allocation-free. */
object BackdropFxMath {
    /** Smoothstep from 0 at t = 0 to 1 at t = [duration]. */
    fun fadeIn(t: Float, duration: Float): Float {
        val x = (t / duration).coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    /** Quick soft fade-in over [fadeIn], then a long fade-out (1 − t)^[power]. 0 at t = 0 and t = 1. */
    fun envelope(t: Float, fadeIn: Float, power: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return fadeIn(c, fadeIn) * (1f - c).pow(power)
    }

    fun easeOutCubic(t: Float): Float { val r = 1f - t.coerceIn(0f, 1f); return 1f - r * r * r }
    fun easeOutQuad(t: Float): Float { val r = 1f - t.coerceIn(0f, 1f); return 1f - r * r }

    /** How far an effect at (x, y) has to spread to cover a w × h keyboard; at least [min]. */
    fun reach(x: Float, y: Float, w: Float, h: Float, min: Float): Float = max(min, farthestCorner(x, y, w, h))

    /** Fully visible until [hold], then a smooth fade to 0 at t = 1. */
    fun fadeAfter(t: Float, hold: Float): Float {
        if (t <= hold) return 1f
        val x = ((t - hold) / (1f - hold)).coerceIn(0f, 1f)
        return 1f - x * x * (3f - 2f * x)
    }

    /** Deterministic 0..1 noise for effect [seed] and element [i]. */
    fun hash01(seed: Int, i: Int): Float {
        var h = seed xor (i * -0x61c88647)
        h = (h xor (h ushr 16)) * -0x7a143595
        h = (h xor (h ushr 13)) * -0x3d4d51cb
        h = h xor (h ushr 16)
        return (h ushr 8) / 16777216f
    }

    // ── light profiles, baked into gradient stops by the renderer ──

    /** Number of gradient stops used for the glow and droplet profiles. */
    const val PROFILE_STOPS = 9

    /** Soft glow: full at the centre, smooth falloff, 0 with zero slope at the edge (x = 1). */
    fun glowProfile(x: Float): Float { val c = x.coerceIn(0f, 1f); return (1f - c * c).pow(1.6f) }

    /**
     * Whole-keyboard wash: flat-ish centre, then a long smoothstep falloff to 0 at the edge, so the
     * big lobes of 颜料迸溅 blend into each other without any visible rim.
     */
    fun washProfile(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        val y = ((c - 0.28f) / 0.72f).coerceIn(0f, 1f)
        return 1f - y * y * (3f - 2f * y)
    }

    /** Paint droplet: solid core to 42 % of the radius, then a soft edge. */
    fun dropProfile(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        if (c < 0.42f) return 1f
        val y = (c - 0.42f) / 0.58f
        val v = 1f - y * y
        return v * v
    }

    /** Positions 0..1 and values of [PROFILE_STOPS] evenly spaced samples of [profile]. */
    inline fun profileStops(profile: (Float) -> Float): Pair<FloatArray, FloatArray> {
        val xs = FloatArray(PROFILE_STOPS) { it / (PROFILE_STOPS - 1f) }
        return xs to FloatArray(PROFILE_STOPS) { profile(xs[it]) }
    }

    const val RING_STOPS = 12

    /**
     * Gradient stops for a soft ring drawn as one radial gradient: radius 1 is r·(1 + [k]); the band peaks
     * at r (1/(1 + k)) and falls smoothly to 0 at r·(1 ± k). Inside the ring the value stays at [sheen]
     * (a faint watery fill; 0 for a hollow ring). Positions ascend; the last value is 0.
     */
    fun ringStops(k: Float, sheen: Float): Pair<FloatArray, FloatArray> {
        val xc = 1f / (1f + k)
        val hw = k / (1f + k)
        val xs = FloatArray(RING_STOPS + 1)
        val ys = FloatArray(RING_STOPS + 1)
        xs[0] = 0f; ys[0] = sheen * 0.4f
        for (i in 0 until RING_STOPS) {
            val x = xc - hw + 2f * hw * i / (RING_STOPS - 1)
            val o = (x - xc) / hw
            var v = (1f - o * o).let { it * it }
            if (o < 0f) v = max(v, sheen)
            xs[i + 1] = max(x, 1e-4f)
            ys[i + 1] = v
        }
        ys[RING_STOPS] = 0f
        return xs to ys
    }

    /** Distance from (px, py) to the farthest corner of a w × h rectangle at the origin. */
    fun farthestCorner(px: Float, py: Float, w: Float, h: Float): Float {
        val dx = max(px, w - px)
        val dy = max(py, h - py)
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    /** True when a circle (cx, cy, r) can touch the rectangle [l, t, r, b]. */
    fun circleHitsRect(cx: Float, cy: Float, radius: Float, l: Float, t: Float, r: Float, b: Float): Boolean {
        val nx = cx.coerceIn(l, r) - cx
        val ny = cy.coerceIn(t, b) - cy
        return nx * nx + ny * ny <= radius * radius
    }

    /** True when a ring of [radius] and [width] around (cx, cy) can cross the rectangle [l, t, r, b]. */
    fun ringHitsRect(cx: Float, cy: Float, radius: Float, width: Float, l: Float, t: Float, r: Float, b: Float): Boolean {
        val outer = radius + width / 2f
        if (!circleHitsRect(cx, cy, outer, l, t, r, b)) return false
        val inner = radius - width / 2f
        if (inner <= 0f) return true
        // Whole rectangle inside the inner hole?
        val fx = max(abs(l - cx), abs(r - cx))
        val fy = max(abs(t - cy), abs(b - cy))
        return fx * fx + fy * fy >= inner * inner
    }
}
