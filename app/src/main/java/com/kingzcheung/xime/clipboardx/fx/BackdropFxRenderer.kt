package com.kingzcheung.xime.clipboardx.fx

import android.graphics.ComposeShader
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.SweepGradient
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ClipboardX-IME fork: draws the 键盘背景特效 from a [BackdropFxEngine].
//
// v0.2.3: each tap spreads from the finger until it covers the whole keyboard surface (the distance to its
// farthest corner, [BackdropFxMath.reach]), on the layer under the candidate bar and the keys and, through
// [BackdropFxField.drawCap], on every keycap. Older live effects are dimmed (RANK_DIM per newer tap).
//
// Every element is soft light: a radial gradient with a smooth falloff (BackdropFxMath profiles), drawn
// with one cached shader per palette colour that is moved and scaled with the canvas transform. Rings are
// one radial gradient whose stops form a soft band (no stroke edges); the RGB ring multiplies a sweep of
// the palette by that band. Shaders are rebuilt only when the palette changes, so drawing a frame
// allocates nothing, and the same shader works on every keycap whatever its size. Works on every API
// level the app supports (no RenderEffect needed: the softness is in the gradients).
//
// An offline numpy preview (fxpreview.py, kept outside the repo) mirrors these numbers.

/** A brush whose shader never depends on the drawing size (Compose would otherwise rebuild it per size). */
private class FixedShaderBrush(private val shader: Shader) : ShaderBrush() {
    override fun createShader(size: Size): Shader = shader
}

internal class BackdropFxRenderer {
    private var cachedPalette: IntArray? = null
    private val glow = arrayOfNulls<Brush>(BackdropFxPalettes.SIZE)
    private val wash = arrayOfNulls<Brush>(BackdropFxPalettes.SIZE)
    private val drop = arrayOfNulls<Brush>(BackdropFxPalettes.SIZE)
    private val rippleRing = arrayOfNulls<Brush>(BackdropFxPalettes.SIZE)
    private var rgbRing: Brush? = null

    private fun ensureBrushes(palette: IntArray) {
        if (palette === cachedPalette) return
        cachedPalette = palette
        val (gx, gy) = BackdropFxMath.profileStops(BackdropFxMath::glowProfile)
        val (wx, wy) = BackdropFxMath.profileStops(BackdropFxMath::washProfile)
        val (dx, dy) = BackdropFxMath.profileStops(BackdropFxMath::dropProfile)
        val (rx, ry) = BackdropFxMath.ringStops(RIPPLE_K, RIPPLE_SHEEN)
        for (i in 0 until BackdropFxPalettes.SIZE) {
            val c = palette[i % palette.size]
            glow[i] = radial(c, gx, gy)
            wash[i] = radial(c, wx, wy)
            drop[i] = radial(c, dx, dy)
            rippleRing[i] = radial(c, rx, ry)
        }
        // RGB: the palette swept around the circle (c0 → c3 → c0), masked by a soft band with a lit inside,
        // so keys the wave has passed keep glowing in the palette's colours.
        val sweepColors = IntArray(BackdropFxPalettes.SIZE + 1) { palette[it % BackdropFxPalettes.SIZE] }
        val sweep = SweepGradient(0f, 0f, sweepColors, null)
        val (mx, my) = BackdropFxMath.ringStops(RGB_K, RGB_SHEEN)
        val mask = RadialGradient(0f, 0f, R0, IntArray(mx.size) { alphaOf(0xFFFFFFFF.toInt(), my[it]) }, mx,
            android.graphics.Shader.TileMode.CLAMP)
        rgbRing = FixedShaderBrush(ComposeShader(sweep, mask, PorterDuff.Mode.DST_IN))
    }

    private fun radial(color: Int, xs: FloatArray, ys: FloatArray): Brush = FixedShaderBrush(
        RadialGradient(0f, 0f, R0, IntArray(xs.size) { alphaOf(color, ys[it]) }, xs,
            android.graphics.Shader.TileMode.CLAMP))

    /**
     * Draws every live effect.
     * @param ox, oy where this drawing surface sits inside the effect layer (0,0 for the layer itself,
     *   the keycap's offset when drawing on a keycap); effect coordinates are in layer pixels.
     * @param layerW, layerH the whole keyboard surface, so each effect knows how far it has to spread.
     * @param alpha intensity for this surface (layer or keycap) × boost; elements coerce to 1.
     * @param cap true when drawing on a keycap: skips elements that miss it.
     */
    fun draw(
        scope: DrawScope, engine: BackdropFxEngine, frameNanos: Long, palette: IntArray,
        unit: Float, ox: Float, oy: Float, layerW: Float, layerH: Float, alpha: Float, cap: Boolean,
    ) {
        if (engine.isIdle || alpha <= 0f) return
        ensureBrushes(palette)
        val w = scope.size.width
        val h = scope.size.height
        for (slot in 0 until engine.capacity) {
            if (!engine.isLive(slot)) continue
            val t = engine.progress(slot, frameNanos)
            if (t >= 1f) continue
            val a = alpha * RANK_DIM.pow(engine.newerCount(slot))
            if (a <= 0.003f) continue
            val lx = engine.x(slot)
            val ly = engine.y(slot)
            val reach = BackdropFxMath.reach(lx, ly, layerW, layerH, unit * 1.5f)
            val cx = lx - ox
            val cy = ly - oy
            val c0 = engine.colorStart(slot)
            val seed = engine.seed(slot)
            when (engine.style(slot)) {
                BackdropFxStyle.PAINT -> scope.paint(t, cx, cy, unit, reach, c0, seed, a, cap, w, h)
                BackdropFxStyle.RGB -> scope.rgbFlow(t, cx, cy, unit, reach, c0, seed, a, cap, w, h)
                BackdropFxStyle.RIPPLE -> scope.ripple(t, cx, cy, unit, reach, c0, a, cap, w, h)
                BackdropFxStyle.OFF -> Unit
            }
        }
    }

    // ── 颜料迸溅 ──────────────────────────────────────────────────────────────
    // A paint cloud blooms from the finger and spreads over the whole keyboard: four big wash lobes in the
    // other palette colours drift outward in four seeded directions, the tap's own colour fills the
    // middle, and ten paint droplets (soft core + halo) splash out across the keyboard. Fades in over 5 %,
    // holds while it spreads, then fades out smoothly from 45 %.
    private fun DrawScope.paint(t: Float, cx: Float, cy: Float, unit: Float, reach: Float, c0: Int, seed: Int,
        alpha: Float, cap: Boolean, w: Float, h: Float) {
        val e = BackdropFxMath.fadeIn(t, 0.05f) * BackdropFxMath.fadeAfter(t, 0.45f) * alpha
        if (e <= 0.003f) return
        val grow = BackdropFxMath.easeOutQuad(t / 0.80f)
        val base = BackdropFxMath.hash01(seed, 50) * (2f * PI.toFloat())
        for (i in 0 until SIDE_LOBES) {
            val ang = base + i * (PI.toFloat() / 2f) + (BackdropFxMath.hash01(seed, 60 + i) - 0.5f) * 0.8f
            val dist = reach * (0.08f + 0.52f * grow) * (0.8f + 0.4f * BackdropFxMath.hash01(seed, 70 + i))
            light(wash[(c0 + 1 + i) % BackdropFxPalettes.SIZE], cx + cos(ang) * dist, cy + sin(ang) * dist,
                reach * (0.06f + 0.72f * grow), 0.62f * e, cap, w, h)
        }
        light(wash[c0 % BackdropFxPalettes.SIZE], cx, cy, reach * (0.06f + 0.60f * grow), 0.70f * e, cap, w, h)
        val burst = BackdropFxMath.easeOutCubic(t / 0.60f)
        for (i in 0 until DROPS) {
            val h1 = BackdropFxMath.hash01(seed, i * 7 + 1)
            val h2 = BackdropFxMath.hash01(seed, i * 7 + 2)
            val h3 = BackdropFxMath.hash01(seed, i * 7 + 3)
            val a = (i * 2.0 * PI / DROPS).toFloat() + (h1 - 0.5f) * 0.6f
            val dist = unit * 0.3f + reach * (0.25f + 0.60f * h2) * burst
            val r = unit * (0.13f + 0.12f * h3) * (0.7f + 0.3f * burst)
            val x = cx + cos(a) * dist
            val y = cy + sin(a) * dist
            val c = (c0 + 2 + i % 3) % BackdropFxPalettes.SIZE
            light(glow[c], x, y, r * 2.6f, 0.40f * e, cap, w, h)
            light(drop[c], x, y, r, 0.92f * e, cap, w, h)
        }
    }

    // ── RGB 光流 ────────────────────────────────────────────────────────────
    // A soft glow at the finger and a wide soft band of the palette's colours (swept around the circle and
    // turning) that travels past the farthest corner; inside the band the keys it has passed keep a lit
    // palette sheen, so the colour washes over every key and then fades.
    private fun DrawScope.rgbFlow(t: Float, cx: Float, cy: Float, unit: Float, reach: Float, c0: Int, seed: Int,
        alpha: Float, cap: Boolean, w: Float, h: Float) {
        val e = BackdropFxMath.fadeIn(t, 0.04f) * BackdropFxMath.fadeAfter(t, 0.45f) * alpha
        if (e <= 0.003f) return
        light(glow[c0 % BackdropFxPalettes.SIZE], cx, cy,
            unit * (0.4f + 0.6f * BackdropFxMath.easeOutCubic(t / 0.4f)), 0.5f * e * (1f - t), cap, w, h)
        val front = unit * 0.2f + (reach * 1.12f - unit * 0.2f) * BackdropFxMath.easeOutQuad(t / 0.80f)
        val outer = front * (1f + RGB_K)
        if (cap && !BackdropFxMath.circleHitsRect(cx, cy, outer, 0f, 0f, w, h)) return
        val brush = rgbRing ?: return
        val a = (0.92f * e).coerceIn(0f, 1f)
        if (a <= 0.003f) return
        val rotation = (seed and 0xFF) * 1.4f + t * 220f
        val s = outer / R0
        withTransform({
            translate(cx, cy)
            rotate(rotation, Offset.Zero)
            scale(s, s, Offset.Zero)
        }) { drawCircle(brush, R0, Offset.Zero, alpha = a) }
    }

    // ── 水波纹 ───────────────────────────────────────────────────────────────
    // A soft bloom at the finger, then three soft light rings (each fainter, 14 % apart) that roll out to
    // the farthest corner; each carries a faint watery fill, so the whole keyboard shimmers as they pass.
    private fun DrawScope.ripple(t: Float, cx: Float, cy: Float, unit: Float, reach: Float, c0: Int,
        alpha: Float, cap: Boolean, w: Float, h: Float) {
        if (t < 0.4f) {
            val rem = 1f - t / 0.4f
            light(glow[c0 % BackdropFxPalettes.SIZE], cx, cy,
                unit * (0.3f + 0.4f * BackdropFxMath.easeOutCubic(t / 0.3f)),
                0.55f * BackdropFxMath.fadeIn(t, 0.05f) * rem * sqrt(rem) * alpha, cap, w, h)
        }
        for (k in 0 until RINGS) {
            val delay = k * 0.14f
            if (t < delay) continue
            val tk = (t - delay) / (1f - delay)
            val r = unit * 0.1f + reach * 1.1f * BackdropFxMath.easeOutQuad(tk)
            val a = RING_ALPHA[k] * BackdropFxMath.fadeIn(tk, 0.05f) * BackdropFxMath.fadeAfter(tk, 0.5f) * alpha
            light(rippleRing[(c0 + k) % BackdropFxPalettes.SIZE], cx, cy, r * (1f + RIPPLE_K), a, cap, w, h)
        }
    }

    /** One soft radial light of [radius] at (x, y). */
    private fun DrawScope.light(brush: Brush?, x: Float, y: Float, radius: Float, a: Float,
        cap: Boolean, w: Float, h: Float) {
        if (brush == null || radius <= 0.5f || a <= 0.003f) return
        if (cap && !BackdropFxMath.circleHitsRect(x, y, radius, 0f, 0f, w, h)) return
        val s = radius / R0
        withTransform({
            translate(x, y)
            scale(s, s, Offset.Zero)
        }) { drawCircle(brush, R0, Offset.Zero, alpha = a.coerceIn(0f, 1f)) }
    }

    private companion object {
        /** Radius the cached gradients are built at; drawing scales them to the wanted size. */
        const val R0 = 256f
        const val SIDE_LOBES = 4
        const val DROPS = 10
        const val RINGS = 3
        val RING_ALPHA = floatArrayOf(0.85f, 0.62f, 0.45f)
        /** Ring half-width as a fraction of the ring radius, and the lit fill inside it. */
        const val RGB_K = 0.32f
        const val RGB_SHEEN = 0.40f
        const val RIPPLE_K = 0.24f
        const val RIPPLE_SHEEN = 0.26f
        /** Each newer live effect dims an older one to 60 %. */
        const val RANK_DIM = 0.6f

        fun alphaOf(color: Int, a: Float): Int =
            ((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or (color and 0x00FFFFFF)
    }
}
