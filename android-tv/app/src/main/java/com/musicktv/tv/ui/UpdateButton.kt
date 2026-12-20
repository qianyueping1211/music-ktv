package com.musicktv.tv.ui

import android.content.Intent
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.musicktv.tv.net.TvUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

@Composable
internal fun UpdateButton(serverUrl: String) {
    val context = LocalContext.current
    var visible by remember(serverUrl) { mutableStateOf(false) }
    AppleTvFocusButton("检查更新", { visible = true }, padding = PaddingValues(12.dp, 8.dp))
    if (!visible) return

    val current = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    var message by remember { mutableStateOf("正在通过 NAS 检查 GitHub 正式版…") }
    var available by remember { mutableStateOf<String?>(null) }
    var download by remember { mutableStateOf(false) }
    val updater = remember(serverUrl) { TvUpdate(serverUrl) }
    DisposableEffect(updater) { onDispose { updater.cancel() } }
    LaunchedEffect(download) {
        try {
            if (!download) {
                val latest = withContext(Dispatchers.IO) { updater.latest() }
                if (TvUpdate.newer(latest, current)) {
                    available = latest
                    message = "发现新版本 v$latest，安装时会中断当前播放。"
                } else message = "当前已是最新正式版。"
            } else {
                message = "正在下载并验证安装包…"
                val version = checkNotNull(available)
                val apk = withContext(Dispatchers.IO) { updater.download(context, version) }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
                context.startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                visible = false
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: IOException) {
            message = "连接失败，请检查 NAS 的 Clash 代理端口 7890 和 GitHub 访问。"
        } catch (error: Exception) {
            message = error.message ?: "无法打开更新，请稍后重试。"
        }
    }
    AlertDialog(
        onDismissRequest = { visible = false },
        title = { Text("Music KTV · 当前版本 v$current") },
        text = { Text(message) },
        confirmButton = {
            if (available != null && !download) {
                val downloadFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    runCatching { downloadFocus.requestFocus() }
                }
                AppleTvFocusButton(
                    text = "下载并安装",
                    onClick = { download = true },
                    modifier = Modifier.focusRequester(downloadFocus),
                    accent = true
                )
            }
        },
        dismissButton = { AppleTvFocusButton("关闭", { visible = false }) }
    )
}
