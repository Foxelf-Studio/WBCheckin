package foxelf.workbuddy.checkin.ui

import foxelf.workbuddy.checkin.data.TravelStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString()
    else String.format(Locale.US, "%.1f", value)

fun formatTime(ts: Long): String {
    if (ts <= 0) return "—"
    return SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))
}

fun formatClock(ts: Long): String {
    if (ts <= 0) return "—"
    return SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(ts))
}

/** 到期时间的口语化描述。 */
fun expiryText(ts: Long): String {
    if (ts <= 0) return "长期有效"
    val now = System.currentTimeMillis()
    val diff = ts - now
    return when {
        diff <= 0 -> "已过期"
        diff < 3600_000L -> "${diff / 60_000} 分钟后到期"
        diff < 24 * 3600_000L -> "${diff / 3600_000} 小时后到期"
        diff < 30L * 24 * 3600_000 -> "${diff / (24 * 3600_000)} 天后到期"
        else -> "${formatTime(ts)} 到期"
    }
}

fun travelStateLabel(status: TravelStatus?): String = when (status?.state) {
    "traveling" -> "旅行中"
    "arrived" -> "已到达"
    "idle" -> if (status.dailyLimitReached) "今日已派" else "可出发"
    else -> "未同步"
}

fun travelDetail(status: TravelStatus?): String {
    if (status == null) return "点一下同步旅行状态"
    return when (status.state) {
        "traveling" -> {
            val place = status.locationName.ifBlank { "旅途中" }
            val remain = status.remainingMs()
            when {
                !status.hasArrivalInfo -> "旅行中 · $place"
                remain <= 0 -> "$place · 即将到达，点一下领奖"
                else -> "$place · 约 ${durationText(remain)}后到达"
            }
        }

        "arrived" -> buildString {
            append(status.locationName.ifBlank { "已到达" })
            status.rewardCredit?.let { append(" · +${formatCredit(it)} 积分") }
            append(" · 待领取")
        }

        "idle" -> if (status.dailyLimitReached) "今日已派发，明天再来" else "还没有派出猫猫"
        else -> status.state
    }
}

/** 剩余时长的口语化描述。 */
fun durationText(ms: Long): String {
    val minutes = (ms / 60_000).coerceAtLeast(0)
    return if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分" else "$minutes 分钟"
}

fun checkinResultText(outcome: String?, message: String?): String = when (outcome) {
    "SUCCESS" -> message?.ifBlank { "签到成功" } ?: "签到成功"
    "ALREADY" -> "今天已签到"
    "INACTIVE" -> "活动未开放"
    "SKIPPED" -> "不支持签到"
    "ERROR" -> "失败：${message.orEmpty()}"
    else -> "未签到"
}
