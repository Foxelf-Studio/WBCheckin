package foxelf.workbuddy.checkin.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.ui.ActionButton
import foxelf.workbuddy.checkin.ui.EmptyHint
import foxelf.workbuddy.checkin.ui.SectionHeader
import foxelf.workbuddy.checkin.ui.StatusLine
import foxelf.workbuddy.checkin.ui.UiState
import foxelf.workbuddy.checkin.ui.WearListScreen
import foxelf.workbuddy.checkin.ui.travelDetail
import foxelf.workbuddy.checkin.ui.travelStateLabel

@Composable
fun TravelScreen(
    state: UiState,
    onSyncAll: () -> Unit,
    onSync: (String) -> Unit,
) {
    val accounts = state.accounts.filter { it.variant.supportsTravel }
    WearListScreen("派猫猫旅行") {
        surfaceItem(key = "hint") {
            StatusLine("自动判断状态：已到达就领奖，空闲就派猫猫，旅行中就等待。")
        }
        surfaceItem(key = "sync-all") {
            ActionButton(
                label = if (state.globalBusy == "一键旅行") "处理中…" else "一键旅行",
                secondary = "全部国内版账号",
                icon = Icons.Rounded.FlightTakeoff,
                primary = true,
                loading = state.globalBusy == "一键旅行",
                enabled = state.globalBusy == null && accounts.isNotEmpty(),
                onClick = onSyncAll,
            )
        }

        if (accounts.isEmpty()) {
            surfaceItem(key = "empty") { EmptyHint("没有支持成长中心的国内版账号。") }
            return@WearListScreen
        }

        surfaceItem(key = "header") { SectionHeader("账号 ${accounts.size}") }
        accounts.forEach { account ->
            surfaceItem(key = "travel-${account.id}") {
                TravelAccountRow(
                    account = account,
                    state = state,
                    onSync = { onSync(account.id) },
                )
            }
        }
    }
}

@Composable
private fun TravelAccountRow(
    account: Account,
    state: UiState,
    onSync: () -> Unit,
) {
    val status = state.travels[account.id]
    val note = state.travelNotes[account.id]
    val busy = state.busy.contains(account.id)
    // 有实时状态就按状态渲染，避免上一次操作留下的文案（比如「约 26 分钟后到达」）一直挂着。
    val secondary = if (status != null) {
        "${travelStateLabel(status)} · ${travelDetail(status)}"
    } else {
        note?.takeIf { it.isNotBlank() } ?: travelStateLabel(null)
    }
    ActionButton(
        label = account.displayName,
        secondary = secondary,
        icon = if (busy) Icons.Rounded.Refresh else Icons.Rounded.Person,
        loading = busy,
        enabled = !busy,
        onClick = onSync,
        primary = status?.state == "arrived",
    )
}
