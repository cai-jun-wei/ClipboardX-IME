package com.kingzcheung.xime.clipboardx.fx

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ClipboardX-IME fork: draws the 键盘背景特效 from a [BackdropFxEngine]. Nothing here allocates per
// frame: colours are Ints turned into the Color value class, strokes come from a small cache.

internal class BackdropFxRenderer {
    private val strokes = arrayOfNulls<Stroke>(MAX_STROKE_PX + 1)
    private val rainbow: Brush = Brush.sweepGradient(
        List(7) { Color(BackdropFxPalettes.hsvToArgb(it * 60f, 0.85f, 1f)) }, center = Offset.Zero)

    private fun stroke(px: Float): Stroke {
        val i = px.roundToInt().coerceIn(1, MAX_STROKE_PX)
        return strokes[i] ?: Stroke(i.toFloat()).also { strokes[i] = it }
    }

    /**
     * Draws every live effect.
     * @param ox, oy where this drawing surface sits inside the effect layer (0,0 for the layer itself,
     *   the keycap's offset when drawing on a keycap); effect coordinates are in layer pixels.
     * @param layerW, layerH the whole layer, so the RGB flow knows how far it has to travel.
     * @param cap true when drawing on a keycap: culls effects that miss it and uses the per-key LED tint
     *   for the RGB flow.
     */
    fun draw(
        scope: DrawScope, engine: BackdropFxEngine, frameNanos: Long, palette: IntArray,
        unit: Float, ox: Float, oy: Float, layerW: Float, layerH: Float, alpha: Float, cap: Boolean,
    ) {
        if (engine.isIdle || alpha <= 0f) return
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
                BackdropFxStyle.PAINT -> scope.paint(t, cx, cy, unit, palette, c0, seed, alpha, cap, w, h)
                BackdropFxStyle.RGB -> if (cap) scope.rgbCap(t, cx, cy, unit, seed, alpha, w, h, layerW, layerH, ox, oy)
                    else scope.rgbFlow(t, cx, cy, unit, seed, alpha, layerW, layerH)
                BackdropFxStyle.RIPPLE -> scope.ripple(t, cx, cy, unit, palette, c0, alpha, cap, w, h)
                BackdropFxStyle.OFF -> Unit
            }
        }
    }

    // ── 颜料迸溅 ──────────────────────────────────────────────────────────────
    // A soft multi-lobe paint blob at the finger plus droplets that fly out fast, land, and spread a
    // little (splatter), each with a smaller trailing drop and a far speck; all fade in the last 45%.
    private fun DrawScope.paint(t: Float, cx: Float, cy: Float, unit: Float, palette: IntArray, c0: Int,
        seed: Int, alpha: Float, cap: Boolean, w: Float, h: Float) {
        val burst = BackdropFxMath.easeOutCubic(t / 0.42f)
        val settle = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
        val fade = BackdropFxMath.fadeAfter(t, 0.55f) * alpha
        if (fade <= 0.003f) return
        // Core blob.
        val coreR = unit * (0.20f + 0.30f * burst) * (1f + 0.15f * settle)
        val core = palette[c0 % palette.size]
        disc(core, cx, cy, coreR * 1.15f, 0.30f * fade, cap, w, h)
        disc(core, cx, cy, coreR * 0.85f, 0.55f * fade, cap, w, h)
        disc(core, cx, cy, coreR * 0.55f, 0.85f * fade, cap, w, h)
        for (i in 0 until LOBES) {
            val a = (i * 2.0 * PI / LOBES + BackdropFxMath.hash01(seed, 100 + i) * 0.9).toFloat()
            val d = coreR * (0.55f + 0.25f * BackdropFxMath.hash01(seed, 120 + i))
            val col = palette[(c0 + 1 + i % 2) % palette.size]
            disc(col, cx + cos(a) * d, cy + sin(a) * d, coreR * (0.42f + 0.2f * BackdropFxMath.hash01(seed, 140 + i)),
                0.75f * fade, cap, w, h)
        }
        // Droplets.
        for (i in 0 until DROPS) {
            val h1 = BackdropFxMath.hash01(seed, i * 7 + 1)
            val h2 = BackdropFxMath.hash01(seed, i * 7 + 2)
            val a = (i * 2.0 * PI / DROPS + (h1 - 0.5f) * 0.5f).toFloat()
            val dist = unit * (0.30f + (0.85f + 0.95f * h2) * burst)
            val ca = cos(a)
            val sa = sin(a)
            val r = unit * (0.055f + 0.085f * BackdropFxMath.hash01(seed, i * 7 + 3)) *
                (0.7f + 0.3f * burst) * (1f + 0.45f * settle)
            val col = palette[(c0 + i) % palette.size]
            disc(col, cx + ca * dist, cy + sa * dist, r, 0.92f * fade, cap, w, h)
            if (i % 2 == 0) {
                val d2 = dist * 0.62f
                disc(col, cx + ca * d2, cy + sa * d2, r * 0.5f, 0.85f * fade, cap, w, h)
            } else {
                val d3 = dist * 1.22f
                disc(col, cx + ca * d3, cy + sa * d3, r * 0.32f, 0.85f * fade, cap, w, h)
            }
        }
    }

    // ── RGB 光流 (layer) ─────────────────────────────────────────────────────
    // A rainbow band that expands from the finger to the farthest corner while its hues rotate, with a
    // wide soft glow and a second, fainter band trailing behind it.
    private fun DrawScope.rgbFlow(t: Float, cx: Float, cy: Float, unit: Float, seed: Int, alpha: Float,
        layerW: Float, layerH: Float) {
        val fade = BackdropFxMath.fadeAfter(t, 0.35f) * alpha
        if (fade <= 0.003f) return
        val reach = maxOf(unit * 1.5f, BackdropFxMath.farthestCorner(cx, cy, layerW, layerH) * 1.05f)
        val front = unit * 0.15f + (reach - unit * 0.15f) * BackdropFxMath.easeOutQuad(t)
        val band = unit * 0.5f * (1f - 0.35f * t)
        val hue0 = (seed and 0xFF) * 1.4f + t * 300f
        rainbowRing(cx, cy, front, band * 1.9f, hue0, 0.20f * fade)
        rainbowRing(cx, cy, front, band, hue0, 0.55f * fade)
        rainbowRing(cx, cy, front, band * 0.28f, hue0 + 20f, 0.85f * fade)
        val trail = front * 0.58f
        if (trail > unit * 0.1f) rainbowRing(cx, cy, trail, band * 0.6f, hue0 + 120f, 0.32f * fade)
    }

    private fun DrawScope.rainbowRing(cx: Float, cy: Float, radius: Float, width: Float, hue0: Float, a: Float) {
        if (radius <= 0f || a <= 0.003f) return
        // One cached sweep gradient centred at the origin, moved and spun with the canvas transform: the
        // shader is reused as long as the drawing surface keeps its size.
        translate(cx, cy) {
            rotate(hue0, pivot = Offset.Zero) {
                drawCircle(rainbow, radius, Offset.Zero, alpha = a.coerceIn(0f, 1f), style = stroke(width))
            }
        }
    }

    // ── RGB 光流 (keycap) ────────────────────────────────────────────────────
    // On a keycap the flow is one LED-style tint per key: lit while the band passes the key centre, in
    // the hue for the key's direction from the finger.
    private fun DrawScope.rgbCap(t: Float, cx: Float, cy: Float, unit: Float, seed: Int, alpha: Float,
        w: Float, h: Float, layerW: Float, layerH: Float, ox: Float, oy: Float) {
        val fade = BackdropFxMath.fadeAfter(t, 0.35f) * alpha
        if (fade <= 0.003f) return
        val reach = maxOf(unit * 1.5f, BackdropFxMath.farthestCorner(cx + ox, cy + oy, layerW, layerH) * 1.05f)
        val front = unit * 0.15f + (reach - unit * 0.15f) * BackdropFxMath.easeOutQuad(t)
        val band = unit * 0.5f * (1f - 0.35f * t)
        val kx = w / 2f - cx
        val ky = h / 2f - cy
        val d = sqrt(kx * kx + ky * ky)
        val x = (d - front) / band
        var lit = exp(-x * x * 1.6f)
        val trail = front * 0.58f
        val xt = (d - trail) / (band * 0.6f)
        lit = maxOf(lit, 0.45f * exp(-xt * xt * 1.6f))
        if (lit < 0.02f) return
        val angle = (atan2(ky, kx) * 180.0 / PI).toFloat()
        val hue0 = (seed and 0xFF) * 1.4f + t * 300f
        val col = BackdropFxPalettes.hsvToArgb(hue0 + angle, 0.85f, 1f)
        drawRect(Color(col), alpha = (0.75f * lit * fade).coerceIn(0f, 1f))
    }

    // ── 水波纹 ───────────────────────────────────────────────────────────────
    // Three coloured rings leave the finger one after another, thin out as they grow and fade; each has
    // a pale inner sheen, and a soft splash disc marks the touch at the start.
    private fun DrawScope.ripple(t: Float, cx: Float, cy: Float, unit: Float, palette: IntArray, c0: Int,
        alpha: Float, cap: Boolean, w: Float, h: Float) {
        if (t < 0.22f) {
            val e = BackdropFxMath.easeOutQuad(t / 0.22f)
            disc(palette[c0 % palette.size], cx, cy, unit * 0.35f * e, 0.35f * (1f - t / 0.22f) * alpha, cap, w, h)
        }
        for (k in 0 until RINGS) {
            val delay = k * 0.16f
            if (t < delay) continue
            val tk = (t - delay) / (1f - delay)
            val r = unit * (0.12f + 2.3f * BackdropFxMath.easeOutQuad(tk))
            val sw = unit * (0.13f * (1f - tk) + 0.025f)
            val rem = 1f - tk
            val a = 0.8f * rem * sqrt(rem) * alpha
            if (a <= 0.003f) continue
            val col = palette[(c0 + k) % palette.size]
            ring(col, cx, cy, r, sw, a, cap, w, h)
            ring(0xFFFFFFFF.toInt(), cx, cy, r - sw * 0.35f, sw * 0.25f, a * 0.35f, cap, w, h)
        }
    }

    private fun DrawScope.disc(argb: Int, x: Float, y: Float, r: Float, a: Float, cap: Boolean, w: Float, h: Float) {
        if (r <= 0.5f || a <= 0.003f) return
        if (cap && !BackdropFxMath.circleHitsRect(x, y, r, 0f, 0f, w, h)) return
        drawCircle(Color(argb), r, Offset(x, y), alpha = a.coerceIn(0f, 1f))
    }

    private fun DrawScope.ring(argb: Int, x: Float, y: Float, r: Float, sw: Float, a: Float, cap: Boolean, w: Float, h: Float) {
        if (r <= 0.5f || a <= 0.003f) return
        if (cap && !BackdropFxMath.ringHitsRect(x, y, r, sw, 0f, 0f, w, h)) return
        drawCircle(Color(argb), r, Offset(x, y), alpha = a.coerceIn(0f, 1f), style = stroke(sw))
    }

    private companion object {
        const val MAX_STROKE_PX = 256
        const val LOBES = 5
        const val DROPS = 14
        const val RINGS = 3
    }
}
