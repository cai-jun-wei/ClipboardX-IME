package com.kingzcheung.xime.clipboardx

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The user-facing line for each bridge state (pure, so it is unit-tested). */
internal fun clipboardXStatusText(status: ClipboardXStatus): Pair<String, String?> = when (status.state) {
    ClipboardXBridgeState.CONNECTED -> "已连接 ClipboardX" to
        listOfNotNull(status.deviceName?.let { "本机名称：$it" }, "复制的文字会经 ClipboardX 加密同步到其他设备；其他设备的内容在剪贴板「ClipboardX」分类里。")
            .joinToString("\n")
    ClipboardXBridgeState.CONNECTED_UNPAIRED -> "已连接 ClipboardX（尚未配对）" to "在 ClipboardX 里输入配对码后，复制的文字会同步到其他设备。"
    ClipboardXBridgeState.NOT_DEFAULT_IME -> "ClipboardX 只接受默认输入法" to "把「ClipboardX 输入法」设为默认输入法后即可同步。"
    ClipboardXBridgeState.SIGNATURE_MISMATCH -> "无法连接 ClipboardX：签名不一致" to
        "请从 github.com/cai-jun-wei/ClipboardX 和 github.com/cai-jun-wei/ClipboardX-IME 的 Releases 安装两者的正式版（同一签名）。若先装了输入法，装好 ClipboardX 后再重新安装一次输入法。"
    ClipboardXBridgeState.NOT_INSTALLED -> "未安装 ClipboardX" to
        "安装 ClipboardX（github.com/cai-jun-wei/ClipboardX）后，复制的文字可以在手机和电脑之间加密同步。"
    ClipboardXBridgeState.UNKNOWN -> "正在检查 ClipboardX…" to null
}

/** ClipboardX-IME fork: status card at the top of 剪贴板同步 settings. */
@Composable
fun ClipboardXStatusPanel() {
    val context = LocalContext.current
    val status by ClipboardXBridge.status.collectAsState()
    val scope = rememberCoroutineScope()
    // Checked on every return to this screen: the user may have just installed ClipboardX or switched keyboards.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch { withContext(Dispatchers.IO) { ClipboardXBridge.probe(context) } }
    }
    val (title, detail) = clipboardXStatusText(status)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("ClipboardX 同步", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
            if (status.lastSyncAt > 0) Text("上次同步：" + DateUtils.getRelativeTimeSpanString(status.lastSyncAt),
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            val launch = context.packageManager.getLaunchIntentForPackage(ClipboardXContract.APP_PACKAGE)
            if (launch != null) TextButton(onClick = {
                runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }) { Text("打开 ClipboardX") }
        }
    }
}
