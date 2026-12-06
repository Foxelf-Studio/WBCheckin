package foxelf.workbuddy.checkin.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.ui.ActionButton
import foxelf.workbuddy.checkin.ui.MetricCard
import foxelf.workbuddy.checkin.ui.SectionHeader
import foxelf.workbuddy.checkin.ui.UiState
import foxelf.workbuddy.checkin.ui.WearListScreen
import foxelf.workbuddy.checkin.ui.formatCredit
import foxelf.workbuddy.checkin.ui.travelStateLabel

@Composable
fun HomeScreen(
    state: UiState,
    showTravel: Boolean,
    onCheckinAll: () -> Unit,
    onTravelAll: () -> Unit,
    onAccount: (String) -> Unit,
    onAccounts: () -> Unit,
    onTransfer: () -> Unit,
    onLogs: () -> Unit,
    onSettings: () -> Unit,
    onTravel: () -> Unit,
    onRefreshAll: () -> Unit,
    updateInfo: foxelf.workbuddy.checkin.net.UpdateInfo? = null,
    onUpdate: () -> Unit = {},
) {
    WearListScreen("WorkBuddy 签到") {
        if (updateInfo != null) {
            surfaceItem(key = "update-available") {
                ActionButton(
                    label = "发现新版本 ${updateInfo.version}",
                    secondary = "点按查看更新内容",
                    icon = Icons.Rounded.Refresh,
                    primary = true,
                    onClick = onUpdate,
                )
            }
        }

        if (state.accounts.isEmpty()) {
            surfaceItem(key = "empty-title") {
                MetricCard(
                    value = "还没有账号",
                    label = "扫码登录或从备份导入",
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            surfaceItem(key = "add") {
                ActionButton(
                    label = "添加账号",
                    secondary = "OAuth 扫码登录",
                    icon = Icons.Rounded.Person,
                    primary = true,
                    onClick = onAccounts,
                )
            }
            surfaceItem(key = "transfer") {
                ActionButton(
                    label = "导入备份",
                    secondary = "从原项目 JSON 导入",
                    icon = Icons.Rounded.SwapVert,
                    onClick = onTransfer,
                )
            }
            // 没有账号时也要能进设置（检查更新、超时等）。
            surfaceItem(key = "settings-empty") {
                ActionButton(label = "设置", icon = Icons.Rounded.Settings, onClick = onSettings)
            }
            return@WearListScreen
        }

        surfaceItem(key = "credit-metric") {
            MetricCard(
                value = when {
                    state.initialSync -> "…"
                    state.hasLoadedCredits -> formatCredit(state.totalRemaining)
                    else -> "—"
                },
                label = when {
                    state.initialSync -> syncProgress(state)
                    state.hasLoadedCredits -> "可用积分合计 · ${state.accounts.size} 个账号"
                    else -> "点击下方「同步全部账号」"
                },
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        surfaceItem(key = "checkin-metric") {
            MetricCard(
                value = if (state.initialSync) "…" else "${state.checkedInToday}/${state.checkinAccounts.size}",
                label = if (state.initialSync) syncProgress(state) else "今日已签到（仅国内版参与）",
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        surfaceItem(key = "checkin-all") {
            ActionButton(
                label = if (state.globalBusy == "一键签到") "签到中…" else "一键签到",
                secondary = "逐个账号查询状态并签到",
                icon = Icons.Rounded.CheckCircle,
                primary = true,
                loading = state.globalBusy == "一键签到",
                enabled = state.globalBusy == null,
                onClick = onCheckinAll,
            )
        }
        if (showTravel) {
            surfaceItem(key = "travel-all") {
                ActionButton(
                    label = if (state.globalBusy == "一键旅行") "处理中…" else "一键旅行",
                    secondary = "自动领奖 / 派猫猫",
                    icon = Icons.Rounded.FlightTakeoff,
                    loading = state.globalBusy == "一键旅行",
                    enabled = state.globalBusy == null,
                    onClick = onTravelAll,
                )
            }
        }

        surfaceItem(key = "accounts-header") { SectionHeader("账号") }
        state.accounts.forEach { account ->
            surfaceItem(key = "account-${account.id}") {
                AccountRow(
                    account = account,
                    state = state,
                    onClick = { onAccount(account.id) },
                )
            }
        }

        surfaceItem(key = "manage-header") { SectionHeader("管理") }
        surfaceItem(key = "refresh-all") {
            ActionButton(
                label = if (state.globalBusy == "同步账号") "同步中…" else "同步全部账号",
                secondary = "积分 / 签到 / 旅行状态",
                icon = Icons.Rounded.Refresh,
                loading = state.globalBusy == "同步账号",
                enabled = state.globalBusy == null,
                onClick = onRefreshAll,
            )
        }
        surfaceItem(key = "manage-accounts") {
            ActionButton(
                label = "账号管理",
                secondary = "添加 / 删除 / 备注",
                icon = Icons.Rounded.ManageAccounts,
                onClick = onAccounts,
            )
        }
        surfaceItem(key = "transfer") {
            ActionButton(
                label = "导入 / 导出",
                secondary = "手机网页传备份",
                icon = Icons.Rounded.SwapVert,
                onClick = onTransfer,
            )
        }
        if (showTravel) {
            surfaceItem(key = "travel-page") {
                ActionButton(
                    label = "旅行",
                    secondary = "逐个账号领奖 / 派猫猫",
                    icon = Icons.Rounded.FlightTakeoff,
                    onClick = onTravel,
                )
            }
        }
        surfaceItem(key = "logs") {
            ActionButton(label = "操作记录", icon = Icons.Rounded.History, onClick = onLogs)
        }
        surfaceItem(key = "settings") {
            ActionButton(label = "设置", icon = Icons.Rounded.Settings, onClick = onSettings)
        }
    }
}

/** 同步进度文案：正在同步 2/3 个账号。 */
private fun syncProgress(state: UiState): String =
    if (state.syncTotal > 0) "正在同步 ${state.syncDone}/${state.syncTotal} 个账号" else "正在同步账号…"

@Composable
private fun AccountRow(account: Account, state: UiState, onClick: () -> Unit) {
    val credit = state.credits[account.id]
    val error = state.creditErrors[account.id]
    val checkin = state.checkins[account.id]
    val travel = state.travels[account.id]
    val secondary = buildString {
        when {
            error != null -> append("积分：$error")
            credit != null -> append("积分 ${formatCredit(credit.totalRemaining)}")
            state.busy.contains(account.id) -> append("查询中…")
            else -> append(account.variant.label)
        }
        if (account.variant.supportsCheckin) {
            append(" · ")
            append(
                when (checkin?.outcome?.name) {
                    "SUCCESS" -> "已签到"
                    "ALREADY" -> "已签到"
                    "ERROR" -> "签到失败"
                    "INACTIVE" -> "活动未开放"
                    else -> "未签到"
                }
            )
        }
        if (account.variant.supportsTravel) {
            append(" · ")
            append(travelStateLabel(travel))
        }
    }
    ActionButton(
        label = account.displayName,
        secondary = secondary,
        icon = Icons.Rounded.Person,
        enabled = true,
        onClick = onClick,
    )
}
