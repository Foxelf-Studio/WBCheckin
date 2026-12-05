package foxelf.workbuddy.checkin.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.ui.ActionButton
import foxelf.workbuddy.checkin.ui.InfoCard
import foxelf.workbuddy.checkin.ui.MetricCard
import foxelf.workbuddy.checkin.ui.SectionHeader
import foxelf.workbuddy.checkin.ui.StatusLine
import foxelf.workbuddy.checkin.ui.UiState
import foxelf.workbuddy.checkin.ui.WearListScreen
import foxelf.workbuddy.checkin.ui.checkinResultText
import foxelf.workbuddy.checkin.ui.expiryText
import foxelf.workbuddy.checkin.ui.formatCredit
import foxelf.workbuddy.checkin.ui.formatTime
import foxelf.workbuddy.checkin.ui.travelDetail
import foxelf.workbuddy.checkin.ui.travelStateLabel

/**
 * 积分构成摘要：按套餐名聚合，只列前几个，避免几十条明细刷满表盘。
 */
private fun creditDescription(credit: foxelf.workbuddy.checkin.data.CreditSummary): String {
    if (credit.resources.isEmpty()) return "暂无明细"
    val groups = credit.resources
        .groupBy { it.name.ifBlank { "积分包" } }
        .map { (name, items) -> Triple(name, items.sumOf { it.remaining }, items.sumOf { it.total }) }
        .sortedByDescending { it.second }
    val shown = groups.take(3).joinToString("\n") { (name, remaining, total) ->
        buildString {
            append(name.take(14))
            append("：")
            append(formatCredit(remaining))
            if (total > 0) append("/").append(formatCredit(total))
        }
    }
    val rest = groups.drop(3)
    return if (rest.isEmpty()) shown else buildString {
        append(shown)
        append("\n其他 ")
        append(rest.size)
        append(" 个包：")
        append(formatCredit(rest.sumOf { it.second }))
    }
}

@Composable
fun AccountDetailScreen(
    account: Account,
    state: UiState,
    onRefresh: () -> Unit,
    onCheckin: () -> Unit,
    onTravel: () -> Unit,
    onNote: () -> Unit,
    onDelete: () -> Unit,
    onDiagnose: () -> Unit,
) {
    val credit = state.credits[account.id]
    val error = state.creditErrors[account.id]
    val checkin = state.checkins[account.id]
    val travel = state.travels[account.id]
    val note = state.travelNotes[account.id]
    val busy = state.busy.contains(account.id)

    WearListScreen(account.displayName) {
        surfaceItem(key = "credit") {
            MetricCard(
                value = when {
                    credit?.unlimited == true -> "不限量"
                    credit != null -> formatCredit(credit.totalRemaining)
                    busy -> "…"
                    else -> "—"
                },
                label = when {
                    error != null -> error
                    credit != null && credit.unlimited -> "企业配额"
                    credit != null -> "可用积分 / 共 ${formatCredit(credit.totalCapacity)}"
                    else -> "点击下方刷新积分"
                },
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        if (credit != null && credit.resources.isNotEmpty()) {
            surfaceItem(key = "resources") {
                InfoCard(
                    title = "积分构成",
                    description = creditDescription(credit),
                )
            }
        }

        surfaceItem(key = "refresh") {
            ActionButton(
                label = "刷新积分",
                icon = Icons.Rounded.Refresh,
                loading = busy,
                enabled = !busy,
                onClick = onRefresh,
            )
        }

        if (account.variant.supportsCheckin) {
            surfaceItem(key = "checkin") {
                ActionButton(
                    label = if (busy) "处理中…" else "签到",
                    secondary = checkinResultText(checkin?.outcome?.name, checkin?.message),
                    icon = Icons.Rounded.CheckCircle,
                    primary = true,
                    enabled = !busy,
                    onClick = onCheckin,
                )
            }
        }

        if (account.variant.supportsTravel) {
            surfaceItem(key = "travel-header") { SectionHeader("成长中心") }
            surfaceItem(key = "travel") {
                ActionButton(
                    label = "派猫猫旅行",
                    secondary = "${travelStateLabel(travel)} · ${travelDetail(travel)}",
                    icon = Icons.Rounded.FlightTakeoff,
                    enabled = !busy,
                    onClick = onTravel,
                )
            }
            if (!note.isNullOrBlank()) {
                surfaceItem(key = "travel-note") { StatusLine(note) }
            }
        }

        surfaceItem(key = "info") {
            InfoCard(
                title = "账号信息",
                description = buildString {
                    append(account.variant.label)
                    if (account.isEnterprise) append(" · 企业版")
                    append("\n")
                    if (account.email.isNotBlank()) append(account.email).append("\n")
                    if (account.uid.isNotBlank()) append("uid ").append(account.uid).append("\n")
                    append("登录有效期：")
                    append(if (account.expiresAt > 0) formatTime(account.expiresAt) else "未知")
                    if (account.needsRelogin) {
                        append("\n")
                        append("需要重新登录：")
                        append(account.reloginReason.ifBlank { "登录状态已失效" })
                    }
                },
            )
        }

        surfaceItem(key = "diagnose") {
            ActionButton(
                label = "诊断接口",
                secondary = "查看真实 HTTP 状态与错误码",
                icon = Icons.Rounded.Refresh,
                onClick = onDiagnose,
            )
        }

        surfaceItem(key = "note") {
            ActionButton(label = "设置备注", icon = Icons.Rounded.Edit, onClick = onNote)
        }
        surfaceItem(key = "delete") {
            ActionButton(
                label = "删除账号",
                icon = Icons.Rounded.Delete,
                danger = true,
                onClick = onDelete,
            )
        }
    }
}
