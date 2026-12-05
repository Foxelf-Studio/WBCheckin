package foxelf.workbuddy.checkin.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.data.WbVariant
import foxelf.workbuddy.checkin.net.OAuthStart
import foxelf.workbuddy.checkin.ui.ActionButton
import foxelf.workbuddy.checkin.ui.QrImage
import foxelf.workbuddy.checkin.ui.StatusLine
import foxelf.workbuddy.checkin.ui.WearListScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AddAccountScreen(
    defaultVariant: WbVariant,
    beginOAuth: suspend (WbVariant) -> Result<OAuthStart>,
    pollOAuth: suspend (WbVariant, String) -> Result<Account?>,
    onAdded: (Account) -> Unit,
) {
    var variant by remember { mutableStateOf(defaultVariant) }
    var session by remember { mutableStateOf<OAuthStart?>(null) }
    var status by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scrollState = androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState()

    // 状态从「选版本」切到「扫码」时内容整体换掉，把列表拉回顶部，
    // 否则二维码会停在上一屏的滚动位置、被表盘顶部裁掉。
    LaunchedEffect(session) {
        if (session != null) scrollState.scrollToItem(0)
    }

    LaunchedEffect(session) {
        val current = session ?: return@LaunchedEffect
        var attempts = 0
        while (attempts < 300 && !saved) {
            delay(2_000)
            attempts++
            val result = pollOAuth(variant, current.state)
            val account = result.getOrNull()
            if (account != null) {
                saved = true
                status = "登录成功，正在保存…"
                onAdded(account)
                break
            }
            if (result.isFailure) {
                failed = true
                status = result.exceptionOrNull()?.message ?: "轮询失败"
            } else {
                failed = false
                status = "等待手机确认… ${attempts * 2}s"
            }
        }
        if (!saved) {
            failed = true
            status = "登录超时，请重新生成二维码"
            session = null
        }
    }

    WearListScreen("添加账号", scrollState = scrollState) {
        if (session == null) {
            surfaceItem(key = "hint") {
                StatusLine("登录使用官方 OAuth：手表显示二维码，用手机扫码完成授权后自动收号。")
            }
            surfaceItem(key = "cn") {
                ActionButton(
                    label = "国内版",
                    secondary = "codebuddy.cn · 支持签到与旅行",
                    icon = Icons.Rounded.Public,
                    primary = variant == WbVariant.CN,
                    onClick = { variant = WbVariant.CN },
                )
            }
            surfaceItem(key = "ai") {
                ActionButton(
                    label = "国际版",
                    secondary = "workbuddy.ai · 仅积分查询",
                    icon = Icons.Rounded.Public,
                    primary = variant == WbVariant.AI,
                    onClick = { variant = WbVariant.AI },
                )
            }
            surfaceItem(key = "start") {
                ActionButton(
                    label = if (starting) "正在申请…" else "生成登录二维码",
                    secondary = status.ifBlank { null },
                    icon = Icons.Rounded.QrCode2,
                    primary = true,
                    loading = starting,
                    enabled = !starting,
                    onClick = {
                        starting = true
                        failed = false
                        status = ""
                        scope.launch {
                            val result = beginOAuth(variant)
                            starting = false
                            result.onSuccess { started ->
                                session = started
                                status = "用手机扫描二维码并确认登录"
                            }.onFailure {
                                failed = true
                                status = it.message ?: "申请登录失败"
                            }
                        }
                    },
                )
            }
        } else {
            item(key = "qr") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    QrImage(content = session!!.authUrl, size = 120.dp)
                }
            }
            surfaceItem(key = "status") {
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (failed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                )
            }
            surfaceItem(key = "tip") {
                StatusLine("版本：${variant.label}\n手机扫码后打开登录页，登录完成手表会自动收号。")
            }
            surfaceItem(key = "cancel") {
                ActionButton(
                    label = "取消登录",
                    onClick = {
                        session = null
                        status = ""
                    },
                )
            }
        }
    }
}
