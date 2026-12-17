package com.kingzcheung.xime.clipboardx.fx

import androidx.compose.foundation.background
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
                Spacer(Modifier.height(4.dp))
                Column(Modifier.selectableGroup()) {
                    BackdropFxPalette.entries.forEach { palette ->
                        TierRow(palette.title, when (palette) {
                            BackdropFxPalette.VIVID -> "红、黄、绿、蓝四色轮换。"
                            BackdropFxPalette.THEME -> "取主题强调色和相邻色；黑白主题仍用四色。"
                        }, config.palette == palette) { save(config.copy(palette = palette)) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(value = config.onCaps, role = Role.Switch) { save(config.copy(onCaps = it)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("键帽上也显示", style = MaterialTheme.typography.bodyLarge)
                        Text("关掉后只在键缝和键盘底色上显示，更省电。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = config.onCaps, onCheckedChange = null)
                }
                Spacer(Modifier.height(12.dp))
                Text("点按下方按键预览。系统关闭动画或开启省电模式时不播放；性能预设选中配、低配会关掉它。",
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
        Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(backdropFxTouches(field))) {
            BackdropFxLayer(field, Modifier.matchParentSize())
            Column(Modifier.fillMaxSize().padding(4.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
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
