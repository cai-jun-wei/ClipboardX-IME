package com.kingzcheung.xime.clipboardx.fx

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// ClipboardX-IME fork: 「键盘背景特效」, Samsung Keys Cafe-style colour effects that play behind the keys
// when you tap. This file is pure Kotlin (no Android or Compose types) so the lifecycle, the cap on
// simultaneous effects, preference parsing and palettes are unit-tested on the JVM.
//
// Effect ideas (paint splash droplets, concentric colour waves, the vivid 4-colour palette and the
// "oldest effect makes room" cap) follow GboardSamsung's Keys Cafe underlay engine
// (https://github.com/vortexnode/GboardSamsung, GPL-3.0, extensions/.../keyeffects/
// GboardKeyEffectsBackgroundDrawable.java). The code here is a fresh Kotlin/Compose implementation.

/** Which effect plays behind the keys. [id] is what is stored in preferences. */
enum class BackdropFxStyle(val id: String, val title: String, val subtitle: String, val durationMs: Int) {
    OFF("off", "关闭", "点按时键盘背景不变。", 0),
    PAINT("paint", "颜料迸溅", "多色颜料从手指处炸开、溅满键盘再淡去。", 1000),
    RGB("rgb", "RGB 光流", "彩虹光从手指处流过整块键盘，像电竞键盘灯。", 1100),
    RIPPLE("ripple", "水波纹", "彩色波纹一圈圈从手指处荡开。", 1200);

    val enabled: Boolean get() = this != OFF

    companion object {
        fun of(id: String?): BackdropFxStyle = entries.firstOrNull { it.id == id } ?: OFF
    }
}

/** Colours the effects use. */
enum class BackdropFxPalette(val id: String, val title: String) {
    VIVID("vivid", "缤纷四色"),
    THEME("theme", "跟随主题");

    companion object {
        fun of(id: String?): BackdropFxPalette = entries.firstOrNull { it.id == id } ?: VIVID
    }
}

data class BackdropFxConfig(
    val style: BackdropFxStyle = BackdropFxStyle.OFF,
    val palette: BackdropFxPalette = BackdropFxPalette.VIVID,
    /** Also tint the keycaps (under the labels), not only the gaps between keys. */
    val onCaps: Boolean = true,
) {
    val enabled: Boolean get() = style.enabled
}

/** Preference keys and parsing. Default is off, so existing users see no change. */
object BackdropFxPreferences {
    const val STYLE = "cx_backdrop_fx_style"
    const val PALETTE = "cx_backdrop_fx_palette"
    const val ON_CAPS = "cx_backdrop_fx_on_caps"

    val keys: Set<String> = setOf(STYLE, PALETTE, ON_CAPS)

    fun parse(style: String?, palette: String?, onCaps: Boolean?): BackdropFxConfig = BackdropFxConfig(
        style = BackdropFxStyle.of(style),
        palette = BackdropFxPalette.of(palette),
        onCaps = onCaps ?: true,
    )
}

/** ARGB palettes. Every palette has exactly [SIZE] colours. */
object BackdropFxPalettes {
    const val SIZE = 4

    /** Vivid red / amber / green / sky (the Keys Cafe "rainbow" set). */
    val VIVID: IntArray = intArrayOf(
        0xFFFF5252.toInt(), 0xFFFFD740.toInt(), 0xFF69F0AE.toInt(), 0xFF40C4FF.toInt(),
    )

    /**
     * Four vivid hues around the theme accent (accent, +35°, −35°, complementary). Returns null for a
     * near-grey accent (black/white/glass themes), where the caller falls back to [VIVID].
     */
    fun themed(accentArgb: Int): IntArray? {
        val hsv = argbToHsv(accentArgb)
        if (hsv[1] < 0.18f || hsv[2] < 0.12f) return null
        val s = hsv[1].coerceIn(0.6f, 0.85f)
        return floatArrayOf(0f, 35f, -35f, 180f).let { shifts ->
            IntArray(SIZE) { i -> hsvToArgb(hsv[0] + shifts[i], s, 1f) }
        }
    }

    fun resolve(palette: BackdropFxPalette, accentArgb: Int?): IntArray = when (palette) {
        BackdropFxPalette.VIVID -> VIVID
        BackdropFxPalette.THEME -> accentArgb?.let(::themed) ?: VIVID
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

    /** 0 at the first frame, 1 when finished. */
    fun progress(slot: Int, frameNanos: Long): Float {
        if (!live[slot] || starts[slot] == PENDING) return 0f
        return ((frameNanos - starts[slot]).toFloat() / durationNanos(slot)).coerceIn(0f, 1f)
    }

    private fun durationNanos(slot: Int): Long = BackdropFxStyle.entries[styles[slot]].durationMs * 1_000_000L

    companion object {
        /** Enough for fast two-thumb typing; more would only stack faded tails. */
        const val DEFAULT_CAPACITY = 8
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
    fun easeOutCubic(t: Float): Float { val r = 1f - t.coerceIn(0f, 1f); return 1f - r * r * r }
    fun easeOutQuad(t: Float): Float { val r = 1f - t.coerceIn(0f, 1f); return 1f - r * r }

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
