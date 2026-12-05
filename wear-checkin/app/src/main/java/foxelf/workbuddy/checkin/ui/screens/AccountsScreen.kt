package foxelf.workbuddy.checkin.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.ui.ActionButton
import foxelf.workbuddy.checkin.ui.EmptyHint
import foxelf.workbuddy.checkin.ui.SectionHeader
import foxelf.workbuddy.checkin.ui.UiState
import foxelf.workbuddy.checkin.ui.WearListScreen
import foxelf.workbuddy.checkin.ui.formatCredit
import foxelf.workbuddy.checkin.ui.expiryText
import foxelf.workbuddy.checkin.ui.travelStateLabel

@Composable
fun AccountsScreen(
    state: UiState,
    onAdd: () -> Unit,
    onTransfer: () -> Unit,
    onAccount: (String) -> Unit,
) {
    WearListScreen("账号") {
        surfaceItem(key = "add") {
            ActionButton(
                label = "添加账号",
                secondary = "OAuth 扫码登录",
                icon = Icons.Rounded.Add,
                primary = true,
                onClick = onAdd,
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

        if (state.accounts.isEmpty()) {
            surfaceItem(key = "empty") { EmptyHint("还没有账号。可以扫码登录，或从原项目导出的备份导入。") }
            return@WearListScreen
        }

        surfaceItem(key = "header") { SectionHeader("全部账号 ${state.accounts.size}") }
        state.accounts.forEach { account ->
            surfaceItem(key = "account-${account.id}") {
                AccountItem(
                    account = account,
                    state = state,
                    onClick = { onAccount(account.id) },
                )
            }
        }
    }
}

@Composable
private fun AccountItem(account: Account, state: UiState, onClick: () -> Unit) {
    val credit = state.credits[account.id]
    val error = state.creditErrors[account.id]
    val secondary = buildString {
        append(account.variant.label)
        append(" · ")
        when {
            state.busy.contains(account.id) -> append("查询中…")
            error != null -> append(error.take(28))
            credit != null -> {
                append("${formatCredit(credit.totalRemaining)} 积分")
                if (credit.soonestExpireAt > 0) {
                    append(" · ")
                    append(expiryText(credit.soonestExpireAt))
                }
            }
            else -> append(account.subtitle)
        }
        if (account.variant.supportsTravel) {
            val travel = state.travels[account.id]
            if (travel != null) {
                append(" · ")
                append(travelStateLabel(travel))
            }
        }
    }
    ActionButton(
        label = account.displayName,
        secondary = secondary,
        icon = Icons.Rounded.Person,
        onClick = onClick,
    )
}
