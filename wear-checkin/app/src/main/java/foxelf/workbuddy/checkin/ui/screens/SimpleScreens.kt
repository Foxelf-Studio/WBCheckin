package foxelf.workbuddy.checkin.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import foxelf.workbuddy.checkin.BuildConfig
import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.data.LogEntry
import foxelf.workbuddy.checkin.net.UpdateInfo
import foxelf.workbuddy.checkin.ui.ActionButton
import foxelf.workbuddy.checkin.ui.EmptyHint
import foxelf.workbuddy.checkin.ui.InfoCard
import foxelf.workbuddy.checkin.ui.SectionHeader
import foxelf.workbuddy.checkin.ui.StatusLine
import foxelf.workbuddy.checkin.ui.QrImage
import foxelf.workbuddy.checkin.ui.ToggleRow
import foxelf.workbuddy.checkin.ui.WearListScreen
import foxelf.workbuddy.checkin.ui.formatTime

@Composable
fun LogsScreen(logs: List<LogEntry>, onClear: () -> Unit) {
    WearListScreen("操作记录") {
        if (logs.isEmpty()) {
            surfaceItem(key = "empty") { EmptyHint("还没有签到或旅行记录。") }
            return@WearListScreen
        }
        surfaceItem(key = "header") { SectionHeader("最近 ${logs.size} 条") }
        logs.take(40).forEachIndexed { index, entry ->
            surfaceItem(key = "log-$index") {
                InfoCard(
                    title = "${entry.accountName} · ${kindLabel(entry.kind)}",
                    description = buildString {
                        append(resultLabel(entry.result))
                        if (entry.message.isNotBlank()) append(" · ").append(entry.message.take(48))
                        append("\n")
                        append(formatTime(entry.ts))
                    },
                )
            }
        }
        surfaceItem(key = "clear") {
            ActionButton(label = "清空记录", icon = Icons.Rounded.Delete, danger = true, onClick = onClear)
        }
    }
}

private fun kindLabel(kind: String): String = when (kind) {
    "checkin" -> "签到"
    "travel" -> "旅行"
    else -> kind
}

private fun resultLabel(result: String): String = when (result) {
    "success" -> "成功"
    "already" -> "已完成"
    "inactive" -> "未开放"
    "skipped" -> "跳过"
    "error" -> "失败"
    else -> result
}

@Composable
fun SettingsScreen(
    refreshOnOpen: Boolean,
    showTravel: Boolean,
    defaultVariantLabel: String,
    timeoutSeconds: Int,
    autoUpdateCheck: Boolean,
    updateChecking: Boolean,
    lastUpdateCheckAt: Long,
    currentVersion: String,
    onRefreshOnOpen: (Boolean) -> Unit,
    onShowTravel: (Boolean) -> Unit,
    onToggleVariant: () -> Unit,
    onTimeout: () -> Unit,
    onToggleAutoUpdate: (Boolean) -> Unit,
    onCheckUpdate: () -> Unit,
    onAbout: () -> Unit,
) {
    WearListScreen("设置") {
        surfaceItem(key = "behavior") { SectionHeader("行为") }
        surfaceItem(key = "refresh") {
            ToggleRow(
                label = "进入时自动同步",
                secondary = "积分 / 签到 / 旅行",
                checked = refreshOnOpen,
                onCheckedChange = onRefreshOnOpen,
            )
        }
        surfaceItem(key = "travel") {
            ToggleRow(
                label = "显示旅行入口",
                secondary = "首页显示一键旅行",
                checked = showTravel,
                onCheckedChange = onShowTravel,
            )
        }

        surfaceItem(key = "account") { SectionHeader("账号") }
        surfaceItem(key = "variant") {
            ActionButton(
                label = "默认登录版本：$defaultVariantLabel",
                secondary = "点按切换",
                icon = Icons.Rounded.Person,
                onClick = onToggleVariant,
            )
        }

        surfaceItem(key = "network") { SectionHeader("网络") }
        surfaceItem(key = "timeout") {
            ActionButton(
                label = "请求超时：$timeoutSeconds 秒",
                secondary = "点按切换 20 / 30 / 60",
                onClick = onTimeout,
            )
        }

        surfaceItem(key = "update-header") { SectionHeader("更新") }
        surfaceItem(key = "auto-update") {
            ToggleRow(
                label = "自动检查更新",
                secondary = "每 12 小时最多一次",
                checked = autoUpdateCheck,
                onCheckedChange = onToggleAutoUpdate,
            )
        }
        surfaceItem(key = "check-update") {
            ActionButton(
                label = if (updateChecking) "检查中…" else "检查更新",
                secondary = buildString {
                    append("当前 v")
                    append(currentVersion)
                    if (lastUpdateCheckAt > 0) {
                        append(" · 上次 ")
                        append(formatTime(lastUpdateCheckAt))
                    }
                },
                icon = Icons.Rounded.Refresh,
                loading = updateChecking,
                enabled = !updateChecking,
                onClick = onCheckUpdate,
            )
        }

        surfaceItem(key = "about-header") { SectionHeader("关于") }
        surfaceItem(key = "about") {
            ActionButton(
                label = "关于 WB 签到",
                secondary = "版本 ${BuildConfig.VERSION_NAME}",
                icon = Icons.Rounded.Info,
                onClick = onAbout,
            )
        }
    }
}

@Composable
fun AboutScreen(accountCount: Int) {
    WearListScreen("关于") {
        surfaceItem(key = "name") {
            InfoCard(
                title = "WB 签到 ${BuildConfig.VERSION_NAME}",
                description = "Wear OS 上的 WorkBuddy 多账号助手：OAuth 扫码登录、备份导入、积分查询、一键签到与派猫猫旅行。",
            )
        }
        surfaceItem(key = "privacy") {
            InfoCard(
                title = "数据只在本机",
                description = "账号 token 与备份只保存在手表本地（应用私有存储），不上传任何第三方服务器。当前 $accountCount 个账号。",
            )
        }
        surfaceItem(key = "tech") {
            InfoCard(
                title = "实现说明",
                description = "Wear Material 3 + Compose，包名 foxelf.workbuddy.checkin。签到与旅行仅国内版可用；国际版只支持积分查询。",
            )
        }
        surfaceItem(key = "repo") {
            InfoCard(
                title = "开源地址",
                description = "GitHub：github.com/Foxelf-Studio/WBCheckin\n" +
                    "Gitee：gitee.com/Foxelf-Studio/WBCheckin\n" +
                    "问题反馈、版本更新都在这里。",
            )
        }
        surfaceItem(key = "credit") {
            InfoCard(
                title = "致谢",
                description = "接口口径参考 workbuddy-switch（MIT），界面风格参考 Wraive。图标取自 WorkBuddy 客户端。",
            )
        }
    }
}

@Composable
fun UpdateScreen(
    currentVersion: String,
    info: UpdateInfo?,
    checking: Boolean,
    lastCheckAt: Long,
    onCheck: () -> Unit,
) {
    WearListScreen("检查更新") {
        surfaceItem(key = "current") {
            InfoCard(
                title = "当前版本 v$currentVersion",
                description = when {
                    info != null -> "发现新版本 ${info.version}（${info.source}）"
                    lastCheckAt > 0 -> "上次检查 ${formatTime(lastCheckAt)}，没有更新的版本"
                    else -> "还没有检查过"
                },
            )
        }

        if (info != null) {
            val target = info.downloadUrl ?: info.pageUrl
            item(key = "qr") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    QrImage(content = target, size = 108.dp)
                }
            }
            surfaceItem(key = "url") {
                Text(
                    text = target,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                )
            }
            surfaceItem(key = "hint") {
                StatusLine("用手机扫这个码下载新版本；装好后覆盖安装即可，账号数据不会丢。")
            }
            if (info.notes.isNotBlank()) {
                surfaceItem(key = "notes") {
                    InfoCard(title = "更新内容", description = info.notes.take(400))
                }
            }
            surfaceItem(key = "page") {
                InfoCard(title = "发布页", description = info.pageUrl)
            }
        }

        surfaceItem(key = "check") {
            ActionButton(
                label = if (checking) "检查中…" else "重新检查",
                icon = Icons.Rounded.Refresh,
                loading = checking,
                enabled = !checking,
                primary = info == null,
                onClick = onCheck,
            )
        }
    }
}

@Composable
fun NoteScreen(
    account: Account,
    onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf(account.note) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    WearListScreen("备注") {
        item(key = "field") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it.take(24) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    decorationBox = { inner ->
                        if (text.isEmpty()) {
                            Text(
                                "输入备注（可用语音输入）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    },
                )
            }
        }
        surfaceItem(key = "tip") {
            InfoCard(
                title = account.displayName,
                description = "备注会显示在账号列表与首页，也随备份一起导出。",
            )
        }
        surfaceItem(key = "save") {
            ActionButton(
                label = "保存",
                primary = true,
                onClick = {
                    focusManager.clearFocus()
                    onSave(text.trim())
                },
            )
        }
        surfaceItem(key = "clear") {
            ActionButton(label = "清空备注", onClick = { text = "" })
        }
    }
}

@Composable
fun DeleteAccountScreen(
    account: Account,
    onConfirm: () -> Unit,
) {
    WearListScreen("删除账号") {
        surfaceItem(key = "warn") {
            InfoCard(
                title = "删除 ${account.displayName}？",
                description = "只会从手表本地移除这个账号，不影响官方账号本身。删除后可以重新扫码或导入备份恢复。",
            )
        }
        surfaceItem(key = "confirm") {
            ActionButton(
                label = "确认删除",
                icon = Icons.Rounded.Delete,
                danger = true,
                onClick = onConfirm,
            )
        }
        surfaceItem(key = "hint") {
            InfoCard(title = "按左上角返回", description = "可以取消这次操作。")
        }
    }
}
