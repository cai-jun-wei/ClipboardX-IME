package com.kingzcheung.xime.clipboardx.fx

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.theme.LocalKeyboardPalette

// ClipboardX-IME fork: 键盘背景特效 wiring. Since 0.2.3 the effect is hosted once, on the keyboard card
// in KeyboardView (the box that holds the candidate bar, every keyboard layout, panels and the bottom row):
// marked one-liners there (remember + provide, the layer, the touch watcher) and one line in keyGlow
// for the keycaps. Before 0.2.3 each keyboard layout hosted its own, under its key grid only.

/** SharedPreferences side of [BackdropFxPreferences]. */
object BackdropFxStore {
    fun read(prefs: SharedPreferences): BackdropFxConfig = BackdropFxPreferences.parse(
        prefs.getString(BackdropFxPreferences.STYLE, null),
        prefs.getString(BackdropFxPreferences.PALETTE, null),
        prefs.getString(BackdropFxPreferences.INTENSITY, null),
        if (prefs.contains(BackdropFxPreferences.LEGACY_ON_CAPS))
            prefs.getBoolean(BackdropFxPreferences.LEGACY_ON_CAPS, true) else null,
    )

    fun save(prefs: SharedPreferences, config: BackdropFxConfig) {
        prefs.edit()
            .putString(BackdropFxPreferences.STYLE, config.style.id)
            .putString(BackdropFxPreferences.PALETTE, config.palette.id)
            .putString(BackdropFxPreferences.INTENSITY, config.intensity.id)
            .apply()
    }

    /** Medium/low performance presets switch it off, like 键缝动效 (only ever off, never on). */
    fun turnOff(prefs: SharedPreferences) {
        if (prefs.getString(BackdropFxPreferences.STYLE, null) != null &&
            BackdropFxStyle.of(prefs.getString(BackdropFxPreferences.STYLE, null)).enabled) {
            prefs.edit().putString(BackdropFxPreferences.STYLE, BackdropFxStyle.OFF.id).apply()
        }
    }
}

/** The current config, updated live when the setting changes. */
@Composable
internal fun rememberBackdropFxConfig(): BackdropFxConfig {
    val context = LocalContext.current
    val prefs = remember(context) { SettingsPreferences.getPrefsPublic(context) }
    var config by remember(prefs) { mutableStateOf(BackdropFxStore.read(prefs)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == null || key in BackdropFxPreferences.keys) config = BackdropFxStore.read(p)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        config = BackdropFxStore.read(prefs)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return config
}

/** Keyboard-wide effect state. One per keyboard layout; null when the setting is off. */
@Stable
internal class BackdropFxField {
    val engine = BackdropFxEngine()
    val renderer = BackdropFxRenderer()
    var config by mutableStateOf(BackdropFxConfig())
    var palette: IntArray = BackdropFxPalettes.AURORA
    /** System animations off or battery saver on: no effects. */
    var motionAllowed = true
    /** The theme's letter keys are dark: keycap tint × [BackdropFxIntensity.DARK_CAP]. */
    var darkKeys = false

    var layer: LayoutCoordinates? = null
    var layerWidth = 0f
    var layerHeight = 0f
    /** Effect size unit in px (80 dp). */
    var unit = 240f

    /** Frame clock; reading it in draw makes the layer and keycaps redraw each frame while running. */
    var frameNanos by mutableLongStateOf(0L)
        private set
    var running by mutableStateOf(false)
        private set

    fun spawn(x: Float, y: Float) {
        if (!motionAllowed || !config.enabled) return
        if (engine.spawn(x, y, config.style)) running = true
    }

    fun advance(nanos: Long) {
        val alive = engine.advance(nanos)
        frameNanos = nanos
        if (!alive) running = false
    }

    fun drawLayer(scope: androidx.compose.ui.graphics.drawscope.DrawScope) {
        val i = config.intensity
        renderer.draw(scope, engine, frameNanos, palette, unit, 0f, 0f,
            scope.size.width, scope.size.height, alpha = i.layer * i.boost, cap = false)
    }

    /**
     * The effect on one keycap, over its fill and under its label. Since 0.2.3 every key is tinted (the
     * effect covers the whole keyboard), at the intensity's cap alpha: opaque white keys turn clearly
     * coloured while dark labels stay readable on top.
     */
    fun drawCap(scope: androidx.compose.ui.graphics.drawscope.DrawScope, cap: LayoutCoordinates?) {
        val frame = frameNanos // subscribe even when idle, so the next tap redraws this key
        if (engine.isIdle) return
        val layer = layer ?: return
        if (cap == null || !cap.isAttached || !layer.isAttached) return
        val offset = layer.localPositionOf(cap, Offset.Zero)
        val i = config.intensity
        val capAlpha = i.cap * i.boost * (if (darkKeys) BackdropFxIntensity.DARK_CAP else 1f)
        renderer.draw(scope, engine, frame, palette, unit, offset.x, offset.y,
            layerWidth, layerHeight, alpha = capAlpha, cap = true)
    }
}

internal val LocalBackdropFx = compositionLocalOf<BackdropFxField?> { null }

/** The field for this keyboard, or null while 键盘背景特效 is 关闭. */
@Composable
internal fun rememberBackdropFx(): BackdropFxField? {
    val config = rememberBackdropFxConfig()
    if (!config.enabled) return null
    val field = remember { BackdropFxField() }
    val keyboardPalette = LocalKeyboardPalette.current
    val accent = (keyboardPalette?.accent ?: MaterialTheme.colorScheme.primary).toArgb()
    val darkKeys = (keyboardPalette?.key ?: MaterialTheme.colorScheme.surface).luminance() < 0.45f
    val motion = com.kingzcheung.xime.ui.theme.rememberSystemAllowsBackgroundMotion(listen = true)
    val unit = with(LocalDensity.current) { UNIT_DP * density }
    SideEffect {
        field.config = config
        field.palette = BackdropFxPalettes.resolve(config.palette, accent)
        field.motionAllowed = motion
        field.darkKeys = darkKeys
        field.unit = unit
        if (!motion) field.engine.clear()
    }
    return field
}

private const val UNIT_DP = 80f

/**
 * The effect layer. Put it first in the keyboard card's Box (drawn first = above the card background,
 * under the candidate bar, every key and panel), the size of the whole card. It has its own graphics
 * layer, so a frame only redraws this layer; the card's own rounded clip clips it.
 */
@Composable
internal fun BackdropFxLayer(field: BackdropFxField?, modifier: Modifier = Modifier) {
    if (field == null) return
    LaunchedEffect(field) {
        // Ask for frames only while an effect is playing.
        snapshotFlow { field.running }.collect { running ->
            if (running) while (field.running) withFrameNanos { field.advance(it) }
        }
    }
    Spacer(modifier
        .onGloballyPositioned {
            field.layer = it
            field.layerWidth = it.size.width.toFloat()
            field.layerHeight = it.size.height.toFloat()
        }
        .graphicsLayer { clip = true }
        .drawBehind { field.drawLayer(this) })
}

/**
 * Watches (never consumes) touches on the keyboard card Box and starts an effect at each finger that
 * goes down, anywhere on the card (keys, candidate bar, bottom row). Add it last in that Box's modifier
 * chain so its coordinates match [BackdropFxLayer]. [enabled] false (handwriting) watches nothing.
 */
internal fun backdropFxTouches(field: BackdropFxField?, enabled: Boolean = true): Modifier {
    if (field == null || !enabled) return Modifier
    return Modifier.pointerInput(field) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val changes = event.changes
                for (i in changes.indices) {
                    val change = changes[i]
                    if (change.changedToDownIgnoreConsumed()) field.spawn(change.position.x, change.position.y)
                }
            }
        }
    }
}

/**
 * On a keycap, after its fill and clip and before its label: shows the effect on the cap itself.
 * Empty when there is no field (setting off).
 */
@Composable
internal fun backdropFxCap(): Modifier {
    val field = LocalBackdropFx.current ?: return Modifier
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return Modifier
        .onGloballyPositioned { holder[0] = it }
        .drawWithContent {
            field.drawCap(this, holder[0])
            drawContent()
        }
}
