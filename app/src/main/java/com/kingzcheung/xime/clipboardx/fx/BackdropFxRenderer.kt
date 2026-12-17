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
import kotlin.math.sin

// ClipboardX-IME fork: draws the 键盘背景特效 from a [BackdropFxEngine].
//
// Every element is soft light: a radial gradient with a smooth falloff (BackdropFxMath profiles), drawn
// with one cached shader per palette colour that is moved and scaled with the canvas transform. Rings are
// one radial gradient whose stops form a soft band (no stroke edges); the RGB ring multiplies a sweep of
// the palette by that band. Shaders are rebuilt only when the palette changes, so drawing a frame
// allocates nothing, and the same shader works on every keycap whatever its size. Works on every API
// level the app supports (no RenderEffect needed: the softness is in the gradients).

/** A brush whose shader never depends on the drawing size (Compose would otherwise rebuild it per size). */
private class FixedShaderBrush(private val shader: Shader) : ShaderBrush() {
    override fun createShader(size: Size): Shader = shader
}

internal class BackdropFxRenderer {
    private var cachedPalette: IntArray? = null
    private val glow = arrayOfNulls<Brush>(BackdropFxPalettes.SIZE)
    private val drop = arrayOfNulls<Brush>(BackdropFxPalettes.SIZE)
    private val rippleRing = arrayOfNulls<Brush>(BackdropFxPalettes.SIZE)
    private var rgbRing: Brush? = null

    private fun ensureBrushes(palette: IntArray) {
        if (palette === cachedPalette) return
        cachedPalette = palette
        val (gx, gy) = BackdropFxMath.profileStops(BackdropFxMath::glowProfile)
        val (dx, dy) = BackdropFxMath.profileStops(BackdropFxMath::dropProfile)
        val (rx, ry) = BackdropFxMath.ringStops(RIPPLE_K, RIPPLE_SHEEN)
        for (i in 0 until BackdropFxPalettes.SIZE) {
            val c = palette[i % palette.size]
            glow[i] = radial(c, gx, gy)
            drop[i] = radial(c, dx, dy)
            rippleRing[i] = radial(c, rx, ry)
        }
        // RGB: the palette swept around the circle (c0 → c3 → c0), masked by a soft band.
        val sweepColors = IntArray(BackdropFxPalettes.SIZE + 1) { palette[it % BackdropFxPalettes.SIZE] }
        val sweep = SweepGradient(0f, 0f, sweepColors, null)
        val (mx, my) = BackdropFxMath.ringStops(RGB_K, 0f)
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
     * @param layerW, layerH the whole layer, so the RGB flow knows how far it has to travel.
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
            val cx = engine.x(slot) - ox
            val cy = engine.y(slot) - oy
            val c0 = engine.colorStart(slot)
            val seed = engine.seed(slot)
            when (engine.style(slot)) {
                BackdropFxStyle.PAINT -> scope.paint(t, cx, cy, unit, c0, seed, alpha, cap, w, h)
                BackdropFxStyle.RGB -> scope.rgbFlow(t, cx, cy, unit, c0, seed, alpha, cap, w, h,
                    engine.x(slot), engine.y(slot), layerW, layerH)
                BackdropFxStyle.RIPPLE -> scope.ripple(t, cx, cy, unit, c0, alpha, cap, w, h)
                BackdropFxStyle.OFF -> Unit
            }
        }
    }

    // ── 颜料迸溅 ──────────────────────────────────────────────────────────────
    // A watercolour cloud of four soft lobes in two neighbouring palette colours blooms at the finger
    // (GboardSamsung's lobe layout), and seven paint droplets with a soft core and a glow halo fly out,
    // decelerating. Fades in over 6 %, then (1 − t)^1.4.
    private fun DrawScope.paint(t: Float, cx: Float, cy: Float, unit: Float, c0: Int, seed: Int,
        alpha: Float, cap: Boolean, w: Float, h: Float) {
        val e = BackdropFxMath.envelope(t, 0.06f, 1.4f) * alpha
        if (e <= 0.003f) return
        val burst = BackdropFxMath.easeOutCubic(t / 0.55f)
        val cloud = unit * (0.40f + 0.50f * burst)
        for (i in 0 until LOBES) {
            val j = (BackdropFxMath.hash01(seed, 40 + i) - 0.5f) * 0.18f
            val lx = cx + (LOBE_X[i] + j) * cloud * 0.75f
            val ly = cy + (LOBE_Y[i] - j) * cloud * 0.75f
            light(glow[(c0 + (i and 1)) % BackdropFxPalettes.SIZE], lx, ly, cloud * LOBE_R[i],
                (if (i == 0) 0.80f else 0.66f) * e, cap, w, h)
        }
        for (i in 0 until DROPS) {
            val h1 = BackdropFxMath.hash01(seed, i * 7 + 1)
            val h2 = BackdropFxMath.hash01(seed, i * 7 + 2)
            val h3 = BackdropFxMath.hash01(seed, i * 7 + 3)
            val a = (i * 2.0 * PI / DROPS).toFloat() + (h1 - 0.5f) * 0.7f
            val dist = unit * (0.32f + (0.62f + 0.55f * h2) * burst)
            val r = unit * (0.10f + 0.09f * h3) * (0.75f + 0.25f * burst)
            val x = cx + cos(a) * dist
            val y = cy + sin(a) * dist
            val c = (c0 + 2 + i % 2) % BackdropFxPalettes.SIZE
            light(glow[c], x, y, r * 2.8f, 0.38f * e, cap, w, h)
            light(drop[c], x, y, r, 0.95f * e, cap, w, h)
        }
    }

    // ── RGB 光流 ────────────────────────────────────────────────────────────
    // A soft glow at the finger and a wide soft ring of the palette's colours (swept around the circle and
    // slowly turning) that travels to the farthest corner, decelerating; the ring widens with its radius
    // like spreading light.
    private fun DrawScope.rgbFlow(t: Float, cx: Float, cy: Float, unit: Float, c0: Int, seed: Int,
        alpha: Float, cap: Boolean, w: Float, h: Float, layerX: Float, layerY: Float, layerW: Float, layerH: Float) {
        val e = BackdropFxMath.envelope(t, 0.05f, 1.3f) * alpha
        if (e <= 0.003f) return
        light(glow[c0 % BackdropFxPalettes.SIZE], cx, cy,
            unit * (0.35f + 0.45f * BackdropFxMath.easeOutCubic(t / 0.4f)), 0.45f * e * (1f - t), cap, w, h)
        val reach = maxOf(unit * 1.5f, BackdropFxMath.farthestCorner(layerX, layerY, layerW, layerH) * 1.05f)
        val front = unit * 0.2f + (reach - unit * 0.2f) * BackdropFxMath.easeOutCubic(t)
        val outer = front * (1f + RGB_K)
        if (cap && !BackdropFxMath.ringHitsRect(cx, cy, front, 2f * front * RGB_K, 0f, 0f, w, h)) return
        val rotation = (seed and 0xFF) * 1.4f + t * 160f
        val brush = rgbRing ?: return
        val a = (0.80f * e).coerceIn(0f, 1f)
        if (a <= 0.003f) return
        val s = outer / R0
        withTransform({
            translate(cx, cy)
            rotate(rotation, Offset.Zero)
            scale(s, s, Offset.Zero)
        }) { drawCircle(brush, R0, Offset.Zero, alpha = a) }
    }

    // ── 水波纹 ───────────────────────────────────────────────────────────────
    // A soft bloom at the finger, then two soft light rings (the second fainter, 20 % later) spread out
    // and slow down; each ring carries a faint watery fill inside it.
    private fun DrawScope.ripple(t: Float, cx: Float, cy: Float, unit: Float, c0: Int,
        alpha: Float, cap: Boolean, w: Float, h: Float) {
        if (t < 0.4f) {
            val rem = 1f - t / 0.4f
            light(glow[c0 % BackdropFxPalettes.SIZE], cx, cy,
                unit * (0.25f + 0.35f * BackdropFxMath.easeOutCubic(t / 0.3f)),
                0.5f * BackdropFxMath.fadeIn(t, 0.05f) * rem * kotlin.math.sqrt(rem) * alpha, cap, w, h)
        }
        for (k in 0 until RINGS) {
            val delay = k * 0.2f
            if (t < delay) continue
            val tk = (t - delay) / (1f - delay)
            val r = unit * (0.15f + 2.0f * BackdropFxMath.easeOutCubic(tk))
            val a = (if (k == 0) 0.85f else 0.6f) * BackdropFxMath.envelope(tk, 0.06f, 1.6f) * alpha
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
        const val LOBES = 4
        val LOBE_X = floatArrayOf(0f, -0.36f, 0.38f, -0.26f)
        val LOBE_Y = floatArrayOf(0f, -0.26f, -0.20f, 0.34f)
        val LOBE_R = floatArrayOf(1.0f, 0.78f, 0.74f, 0.72f)
        const val DROPS = 7
        const val RINGS = 2
        /** Ring half-width as a fraction of the ring radius. */
        const val RGB_K = 0.38f
        const val RIPPLE_K = 0.30f
        const val RIPPLE_SHEEN = 0.16f

        fun alphaOf(color: Int, a: Float): Int =
            ((a.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or (color and 0x00FFFFFF)
    }
}
