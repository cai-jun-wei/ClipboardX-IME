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

// ClipboardX-IME fork: 键盘背景特效 wiring. Upstream files only get three marked one-liners per keyboard
// layout (remember + provide, the layer, the touch watcher) and one line in keyGlow for the keycaps.

/** SharedPreferences side of [BackdropFxPreferences]. */
object BackdropFxStore {
    fun read(prefs: SharedPreferences): BackdropFxConfig = BackdropFxPreferences.parse(
        prefs.getString(BackdropFxPreferences.STYLE, null),
        prefs.getString(BackdropFxPreferences.PALETTE, null),
        if (prefs.contains(BackdropFxPreferences.ON_CAPS)) prefs.getBoolean(BackdropFxPreferences.ON_CAPS, true) else null,
    )

    fun save(prefs: SharedPreferences, config: BackdropFxConfig) {
        prefs.edit()
            .putString(BackdropFxPreferences.STYLE, config.style.id)
            .putString(BackdropFxPreferences.PALETTE, config.palette.id)
            .putBoolean(BackdropFxPreferences.ON_CAPS, config.onCaps)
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
        renderer.draw(scope, engine, frameNanos, palette, unit, 0f, 0f,
            scope.size.width, scope.size.height, alpha = 1f, cap = false)
    }

    fun drawCap(scope: androidx.compose.ui.graphics.drawscope.DrawScope, cap: LayoutCoordinates?) {
        val frame = frameNanos // subscribe even when idle, so the next tap redraws this key
        if (!config.onCaps || engine.isIdle) return
        val layer = layer ?: return
        if (cap == null || !cap.isAttached || !layer.isAttached) return
        val offset = layer.localPositionOf(cap, Offset.Zero)
        renderer.draw(scope, engine, frame, palette, unit, offset.x, offset.y,
            layerWidth, layerHeight, alpha = CAP_ALPHA, cap = true)
    }

    private companion object {
        /**
         * Keycaps get a light wash, like light through frosted keys; the full colour shows in the gaps.
         * 0.36 (was 0.5 in 0.2.0) keeps the keys and labels clean.
         */
        const val CAP_ALPHA = 0.36f
    }
}

internal val LocalBackdropFx = compositionLocalOf<BackdropFxField?> { null }

/** The field for this keyboard, or null while 键盘背景特效 is 关闭. */
@Composable
internal fun rememberBackdropFx(): BackdropFxField? {
    val config = rememberBackdropFxConfig()
    if (!config.enabled) return null
    val field = remember { BackdropFxField() }
    val accent = (LocalKeyboardPalette.current?.accent ?: MaterialTheme.colorScheme.primary).toArgb()
    val motion = com.kingzcheung.xime.ui.theme.rememberSystemAllowsBackgroundMotion(listen = true)
    val unit = with(LocalDensity.current) { UNIT_DP * density }
    SideEffect {
        field.config = config
        field.palette = BackdropFxPalettes.resolve(config.palette, accent)
        field.motionAllowed = motion
        field.unit = unit
        if (!motion) field.engine.clear()
    }
    return field
}

private const val UNIT_DP = 80f

/**
 * The effect layer. Put it first in the keyboard's root Box (drawn first = under every key), the size
 * of the key area. It has its own graphics layer, so a frame only redraws this layer.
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
 * Watches (never consumes) touches on the keyboard root Box and starts an effect at each finger that
 * goes down. Add it last in that Box's modifier chain so its coordinates match [BackdropFxLayer].
 */
internal fun backdropFxTouches(field: BackdropFxField?): Modifier {
    if (field == null) return Modifier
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
 * Empty when there is no field (setting off) or the keycap option is off.
 */
@Composable
internal fun backdropFxCap(): Modifier {
    val field = LocalBackdropFx.current ?: return Modifier
    if (!field.config.onCaps) return Modifier
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return Modifier
        .onGloballyPositioned { holder[0] = it }
        .drawWithContent {
            field.drawCap(this, holder[0])
            drawContent()
        }
}
