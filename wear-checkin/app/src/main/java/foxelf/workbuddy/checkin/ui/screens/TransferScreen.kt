package foxelf.workbuddy.checkin.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import foxelf.workbuddy.checkin.data.ImportSummary
import foxelf.workbuddy.checkin.ui.ActionButton
import foxelf.workbuddy.checkin.ui.InfoCard
import foxelf.workbuddy.checkin.ui.QrImage
import foxelf.workbuddy.checkin.ui.SectionHeader
import foxelf.workbuddy.checkin.ui.StatusLine
import foxelf.workbuddy.checkin.ui.UiState
import foxelf.workbuddy.checkin.ui.WearListScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TransferScreen(
    state: UiState,
    onStartServer: () -> String?,
    onStopServer: () -> Unit,
    onImportText: (String) -> Result<ImportSummary>,
    onExport: () -> String,
    onNotify: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (text.isNullOrBlank()) {
                onNotify("读取文件失败")
                return@launch
            }
            val result = onImportText(text)
            onNotify(
                result.fold(
                    onSuccess = { "导入完成：新增 ${it.imported}，覆盖 ${it.overwritten}，跳过 ${it.skipped}" },
                    onFailure = { "导入失败：${it.message}" },
                )
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose { onStopServer() }
    }

    val scrollState = androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState()
    LaunchedEffect(state.importServerUrl) {
        if (state.importServerUrl != null) scrollState.scrollToItem(0)
    }

    val saver = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(onExport().toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            }
            onNotify(if (ok) "已导出备份" else "导出失败")
        }
    }

    WearListScreen("导入 / 导出", scrollState = scrollState) {
        if (state.importServerUrl == null) {
            surfaceItem(key = "hint") {
                StatusLine("手表没有文件管理器，用手机浏览器中转：手表开一个小网页，手机上传备份文件即可。")
            }
            surfaceItem(key = "start") {
                ActionButton(
                    label = "开启手机传输",
                    secondary = "同一 Wi-Fi 下用手机打开",
                    icon = Icons.Rounded.Wifi,
                    primary = true,
                    onClick = {
                        val url = onStartServer()
                        onNotify(if (url != null) "服务已开启" else "开启失败，请检查 Wi-Fi")
                    },
                )
            }
        } else {
            item(key = "qr") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    QrImage(content = state.importServerUrl, size = 112.dp)
                }
            }
            surfaceItem(key = "url") {
                Text(
                    text = state.importServerUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                )
            }
            surfaceItem(key = "tip") {
                InfoCard(
                    title = "手机上打开这个地址",
                    description = "页面里可以选择备份 JSON 上传，也可以点「下载」把手表里的账号导出。",
                )
            }
            surfaceItem(key = "stop") {
                ActionButton(
                    label = "停止传输",
                    icon = Icons.Rounded.CloudUpload,
                    onClick = onStopServer,
                )
            }
        }

        surfaceItem(key = "picker-header") { SectionHeader("其他方式") }
        surfaceItem(key = "picker") {
            ActionButton(
                label = "从文件导入",
                secondary = "系统文件选择器（若可用）",
                icon = Icons.Rounded.QrCode2,
                onClick = {
                    runCatching { picker.launch(arrayOf("application/json", "text/plain", "*/*")) }
                        .onFailure { onNotify("此设备没有文件选择器") }
                },
            )
        }
        surfaceItem(key = "export") {
            ActionButton(
                label = "导出为文件",
                secondary = "保存到系统文件（若可用）",
                icon = Icons.Rounded.Download,
                onClick = {
                    runCatching { saver.launch("wb-accounts.json") }
                        .onFailure { onNotify("此设备没有文件保存器，请用手机传输") }
                },
            )
        }

        surfaceItem(key = "count") {
            InfoCard(
                title = "当前账号 ${state.accounts.size} 个",
                description = state.importResult?.let {
                    "上次导入：新增 ${it.imported}，覆盖 ${it.overwritten}，跳过 ${it.skipped}"
                } ?: "备份格式与原项目 workbuddy-switch 完全兼容。",
            )
        }
    }
}
