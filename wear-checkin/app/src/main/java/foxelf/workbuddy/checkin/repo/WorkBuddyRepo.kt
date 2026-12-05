package foxelf.workbuddy.checkin.repo

import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.data.AccountStore
import foxelf.workbuddy.checkin.data.CheckinOutcome
import foxelf.workbuddy.checkin.data.CheckinResult
import foxelf.workbuddy.checkin.data.CreditSummary
import foxelf.workbuddy.checkin.data.LogEntry
import foxelf.workbuddy.checkin.data.LogStore
import foxelf.workbuddy.checkin.data.SettingsStore
import foxelf.workbuddy.checkin.data.TravelStatus
import foxelf.workbuddy.checkin.net.ApiException
import foxelf.workbuddy.checkin.net.CheckinState
import foxelf.workbuddy.checkin.net.UnauthorizedException
import foxelf.workbuddy.checkin.net.WbApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 旅行同步结果。 */
data class TravelOutcome(
    val status: TravelStatus?,
    val message: String,
    val claimed: Boolean = false,
    val reward: Double? = null,
)

/**
 * 业务编排：token 保活、签到、旅行、积分，并负责落库与写日志。
 */
class WorkBuddyRepo(
    private val accountStore: AccountStore,
    private val logStore: LogStore,
    private val settings: SettingsStore,
) {

    val api: WbApi = WbApi(settings.timeoutSeconds)

    fun accounts(): List<Account> = accountStore.load()

    // ---------------------------------------------------------------------
    // token 保活
    // ---------------------------------------------------------------------

    /**
     * 保证 token 可用：临近过期才刷新。
     *
     * 刷新失败**不写 needs_relogin**：备份里的 refresh token 很可能已经被桌面端轮换掉，
     * 但 access token 本身通常还能用；写死标记会让账号永久显示「登录已失效」。
     */
    private fun ensureFresh(account: Account): Account {
        if (!account.tokenExpiring() || account.refreshToken.isBlank()) return account
        return try {
            val refreshed = api.refresh(account)
            accountStore.update(refreshed)
            refreshed
        } catch (e: Exception) {
            throw UnauthorizedException(e.message ?: "刷新登录状态失败")
        }
    }

    private fun forceRefresh(account: Account): Account {
        val refreshed = api.refresh(account)
        accountStore.update(refreshed)
        return refreshed
    }

    private inline fun <T> withAuthRetry(account: Account, block: (Account) -> T): T {
        val fresh = ensureFresh(account)
        return try {
            block(fresh)
        } catch (e: UnauthorizedException) {
            if (fresh.refreshToken.isBlank()) throw e
            block(forceRefresh(fresh))
        }
    }

    // ---------------------------------------------------------------------
    // 积分
    // ---------------------------------------------------------------------

    suspend fun loadCredits(account: Account): CreditSummary = withContext(Dispatchers.IO) {
        withAuthRetry(account) { api.credits(it) }
    }

    /** 诊断：返回接口原始状态与响应片段，不抛异常。 */
    suspend fun diagnose(account: Account): String = withContext(Dispatchers.IO) {
        api.probe(account)
    }

    // ---------------------------------------------------------------------
    // 签到
    // ---------------------------------------------------------------------

    suspend fun checkin(account: Account): CheckinResult = withContext(Dispatchers.IO) {
        if (!account.variant.supportsCheckin) {
            return@withContext CheckinResult(
                CheckinOutcome.SKIPPED,
                "国际版没有签到接口"
            )
        }
        val result = try {
            withAuthRetry(account) { acc ->
                val state = api.checkinState(acc)
                if (state?.checkedIn == true) {
                    CheckinResult(
                        outcome = CheckinOutcome.ALREADY,
                        message = buildString {
                            append("今天已签到")
                            if (state.streakDays > 0) append("，连续 ${state.streakDays} 天")
                        },
                        days = state.streakDays,
                        credit = state.todayCredit,
                    )
                } else {
                    api.checkin(acc)
                }
            }
        } catch (e: Exception) {
            CheckinResult(CheckinOutcome.ERROR, friendly(e))
        }
        logStore.append(
            LogEntry(
                ts = System.currentTimeMillis(),
                accountId = account.id,
                accountName = account.displayName,
                kind = "checkin",
                result = when (result.outcome) {
                    CheckinOutcome.SUCCESS -> "success"
                    CheckinOutcome.ALREADY -> "already"
                    CheckinOutcome.INACTIVE -> "inactive"
                    CheckinOutcome.SKIPPED -> "skipped"
                    CheckinOutcome.ERROR -> "error"
                },
                message = result.message,
            )
        )
        result
    }

    /** 一键签到：逐个账号执行，返回每个账号的结果。 */
    suspend fun checkinAll(accounts: List<Account>): Map<String, CheckinResult> {
        val results = LinkedHashMap<String, CheckinResult>()
        accounts.forEach { account ->
            results[account.id] = checkin(account)
        }
        return results
    }

    // ---------------------------------------------------------------------
    // 旅行
    // ---------------------------------------------------------------------

    suspend fun travelStatus(account: Account): TravelStatus = withContext(Dispatchers.IO) {
        withAuthRetry(account) { api.travelStatus(it) }
    }

    /** 只读查询今日签到状态，供进入应用时的自动同步使用。 */
    suspend fun checkinState(account: Account): CheckinState? = withContext(Dispatchers.IO) {
        if (!account.variant.supportsCheckin) return@withContext null
        withAuthRetry(account) { api.checkinState(it) }
    }

    /**
     * 一键旅行：按服务端状态自动完成「领奖 → 等待 → 派发」。
     */
    suspend fun syncTravel(account: Account): TravelOutcome = withContext(Dispatchers.IO) {
        if (!account.variant.supportsTravel) {
            return@withContext TravelOutcome(null, "国际版没有成长中心")
        }
        val outcome = try {
            withAuthRetry(account) { acc -> runTravel(acc) }
        } catch (e: Exception) {
            TravelOutcome(null, friendly(e))
        }
        logStore.append(
            LogEntry(
                ts = System.currentTimeMillis(),
                accountId = account.id,
                accountName = account.displayName,
                kind = "travel",
                result = if (outcome.message.isBlank()) "success" else "error",
                message = outcome.message,
            )
        )
        outcome
    }

    private fun runTravel(account: Account): TravelOutcome {
        val status = api.travelStatus(account)
        return when (status.state) {
            "arrived" -> {
                val reward = api.travelClaim(account, status.recordId)
                val claimedStatus = runCatching { api.travelStatus(account) }.getOrNull()
                TravelOutcome(
                    status = claimedStatus ?: status.copy(state = "idle"),
                    message = reward?.let { "已领取 ${formatCredit(it)} 积分" } ?: "已领取旅行奖励",
                    claimed = true,
                    reward = reward,
                )
            }

            "traveling" -> TravelOutcome(status, travelWaitMessage(status))

            "idle" -> {
                if (status.dailyLimitReached) {
                    TravelOutcome(status, "今日已派发，明天再来")
                } else {
                    depart(account, status)
                }
            }

            else -> TravelOutcome(status, "未知状态：${status.state}")
        }
    }

    private fun depart(account: Account, prior: TravelStatus): TravelOutcome {
        val locations = api.travelConfig(account)
        if (locations.isEmpty()) return TravelOutcome(prior, "没有可用的旅行地点")
        var lastError = ""
        locations.forEach { location ->
            try {
                api.travelDepart(account, location.id)
                val status = runCatching { api.travelStatus(account) }.getOrNull()
                val name = location.name.ifBlank { status?.locationName.orEmpty() }
                return TravelOutcome(
                    status = status,
                    message = if (name.isBlank()) "已出发" else "已出发前往 $name",
                )
            } catch (e: ApiException) {
                val raw = (e.message ?: "").lowercase()
                when {
                    raw.contains("already traveling") -> {
                        val status = runCatching { api.travelStatus(account) }.getOrNull()
                        return TravelOutcome(status, "已经在旅行中")
                    }

                    raw.contains("daily limit") || raw.contains("daily_limit") ->
                        return TravelOutcome(prior, "今日已派发，明天再来")

                    raw.contains("no active buddy") ->
                        return TravelOutcome(prior, "还没有 Buddy，先在官网领养一只")

                    raw.contains("location not available") -> lastError = "地点不可用"

                    else -> throw e
                }
            }
        }
        return TravelOutcome(prior, lastError.ifBlank { "派发失败" })
    }

    private fun travelWaitMessage(status: TravelStatus): String {
        val place = status.locationName.ifBlank { "旅途中" }
        val remain = status.remainingMs()
        if (!status.hasArrivalInfo) return "旅行中（$place）"
        if (remain <= 0) return "$place · 即将到达，稍后领取奖励"
        val minutes = remain / 60_000
        val text = if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分" else "$minutes 分钟"
        return "$place · 约 $text 后到达"
    }

    // ---------------------------------------------------------------------
    // 日志
    // ---------------------------------------------------------------------

    fun logs(): List<LogEntry> = logStore.load()

    fun clearLogs() = logStore.clear()

    private fun friendly(e: Exception): String = when (e) {
        is UnauthorizedException -> e.message ?: "登录状态已失效，请重新登录"
        is ApiException -> e.message ?: "请求失败"
        else -> e.message ?: e.javaClass.simpleName
    }
}

internal fun formatCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else String.format("%.1f", value)
