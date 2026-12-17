package com.kingzcheung.xime.clipboardx.fx

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.kingzcheung.xime.ui.theme.LocalKeyboardPalette
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.i18n.Text
import com.kingzcheung.xime.ui.keyboard.KeyButton
import com.kingzcheung.xime.ui.keyboard.LocalKeyCornerRadius
import com.kingzcheung.xime.ui.settings.SettingsRowDivider
import com.kingzcheung.xime.ui.settings.SettingsSection
import com.kingzcheung.xime.ui.settings.TierRow

// ClipboardX-IME fork: 「按键效果」 → 「键盘背景特效」 section, with a live preview.

@Composable
internal fun BackdropFxSettings() {
    val context = LocalContext.current
    val prefs = remember(context) { SettingsPreferences.getPrefsPublic(context) }
    val config = rememberBackdropFxConfig()
    fun save(next: BackdropFxConfig) = BackdropFxStore.save(prefs, next)

    SettingsSection(title = "键盘背景特效") {
        Column(Modifier.selectableGroup()) {
            BackdropFxStyle.entries.forEachIndexed { index, style ->
                if (index > 0) SettingsRowDivider()
                TierRow(style.title, style.subtitle, config.style == style) { save(config.copy(style = style)) }
            }
        }
        if (config.enabled) {
            SettingsRowDivider()
            Column(Modifier.padding(16.dp)) {
                Text("颜色", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                BackdropFxPaletteChips(config.palette) { save(config.copy(palette = it)) }
                Spacer(Modifier.height(4.dp))
                Text(config.palette.subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text("强度", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(8.dp))
                BackdropFxIntensityChips(config.intensity) { save(config.copy(intensity = it)) }
                Spacer(Modifier.height(4.dp))
                Text(config.intensity.subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text("每次点按，颜色都会从手指处铺满整块键盘（候选栏、按键和底部一行）。点按下方按键预览。系统关闭动画或开启省电模式时不播放；性能预设选中配、低配会关掉它。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                BackdropFxPreview()
            }
        }
    }
}

/** Two rows of keys over the effect layer, wired exactly like the keyboard. */
@Composable
private fun BackdropFxPreview() {
    val field = rememberBackdropFx()
    CompositionLocalProvider(LocalBackdropFx provides field,
        LocalKeyCornerRadius provides KeysConfigHelper.getKeyboardKeyConfig().cornerRadius.dp) {
        Box(Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(backdropFxTouches(field))) {
            BackdropFxLayer(field, Modifier.matchParentSize())
            Column(Modifier.fillMaxSize().padding(4.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                // A candidate strip, so the preview shows the colour reaching the candidate bar too.
                Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    listOf("以", "又", "戏", "邓", "双", "参", "能").forEach {
                        Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
                listOf(listOf("Q", "W", "E", "R", "T"), listOf("A", "S", "D", "F", "G")).forEach { row ->
                    Row(Modifier.fillMaxWidth().weight(1f)) {
                        row.forEach { label ->
                            KeyButton(label, {}, MaterialTheme.colorScheme.surface,
                                MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** 柔和 / 标准 / 强烈 as three equal segments; the chosen one is filled. */
@Composable
private fun BackdropFxIntensityChips(selected: BackdropFxIntensity, onSelect: (BackdropFxIntensity) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BackdropFxIntensity.entries.forEach { level ->
            val isSelected = level == selected
            Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .border(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(20.dp))
                .selectable(isSelected, role = Role.RadioButton) { onSelect(level) },
                contentAlignment = Alignment.Center) {
                Text(level.title, style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** One round gradient swatch per palette, with its name under it; the chosen one gets a ring. */
@Composable
private fun BackdropFxPaletteChips(selected: BackdropFxPalette, onSelect: (BackdropFxPalette) -> Unit) {
    val accent = (LocalKeyboardPalette.current?.accent ?: MaterialTheme.colorScheme.primary).toArgb()
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BackdropFxPalette.entries.forEach { palette ->
            val colors = BackdropFxPalettes.resolve(palette, accent)
            val brush = remember(palette, accent) {
                Brush.linearGradient(colors.map { Color(it) }, start = Offset.Zero, end = Offset.Infinite)
            }
            val isSelected = palette == selected
            Column(Modifier.width(56.dp)
                .selectable(isSelected, role = Role.RadioButton) { onSelect(palette) },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp)
                    .border(if (isSelected) 2.dp else 0.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
                    .padding(4.dp).clip(CircleShape).background(brush))
                Spacer(Modifier.height(4.dp))
                Text(palette.title, style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1)
            }
        }
    }
}
