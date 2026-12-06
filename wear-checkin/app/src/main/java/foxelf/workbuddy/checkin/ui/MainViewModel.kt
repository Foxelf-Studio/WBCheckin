package foxelf.workbuddy.checkin.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import foxelf.workbuddy.checkin.AppContainer
import foxelf.workbuddy.checkin.WbApp
import foxelf.workbuddy.checkin.BuildConfig
import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.data.CheckinOutcome
import foxelf.workbuddy.checkin.data.CheckinResult
import foxelf.workbuddy.checkin.data.CreditSummary
import foxelf.workbuddy.checkin.data.ImportSummary
import foxelf.workbuddy.checkin.data.LogEntry
import foxelf.workbuddy.checkin.data.TravelStatus
import foxelf.workbuddy.checkin.data.WbVariant
import foxelf.workbuddy.checkin.net.ImportServer
import foxelf.workbuddy.checkin.net.OAuthStart
import foxelf.workbuddy.checkin.net.UpdateChecker
import foxelf.workbuddy.checkin.net.UpdateInfo
import foxelf.workbuddy.checkin.net.UpdateResult
import foxelf.workbuddy.checkin.repo.formatCredit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val accounts: List<Account> = emptyList(),
    val credits: Map<String, CreditSummary> = emptyMap(),
    val creditErrors: Map<String, String> = emptyMap(),
    val checkins: Map<String, CheckinResult> = emptyMap(),
    val travels: Map<String, TravelStatus> = emptyMap(),
    val travelNotes: Map<String, String> = emptyMap(),
    val busy: Set<String> = emptySet(),
    val globalBusy: String? = null,
    /** 首次全量同步进行中：聚合数字先不显示，避免先给个 0 再跳。 */
    val initialSync: Boolean = false,
    val syncDone: Int = 0,
    val syncTotal: Int = 0,
    val banner: String? = null,
    val logs: List<LogEntry> = emptyList(),
    val importServerUrl: String? = null,
    val importResult: ImportSummary? = null,
    val updateChecking: Boolean = false,
    val updateInfo: UpdateInfo? = null,
    val lastUpdateCheckAt: Long = 0L,
) {
    fun account(id: String): Account? = accounts.firstOrNull { it.id == id }

    val checkinAccounts: List<Account> get() = accounts.filter { it.variant.supportsCheckin }

    /**
     * 今日已签到数量。
     *
     * 优先用本次会话的结果；重启后回落到当天日志，避免首页显示成 0/N。
     */
    val checkedInToday: Int
        get() = checkinAccounts.count { account ->
            val live = checkins[account.id]?.outcome
            if (live == CheckinOutcome.SUCCESS || live == CheckinOutcome.ALREADY) return@count true
            val logged = logs.firstOrNull {
                it.kind == "checkin" && it.accountId == account.id && isToday(it.ts)
            }?.result
            logged == "success" || logged == "already"
        }

    val totalRemaining: Double get() = credits.values.sumOf { it.totalRemaining }

    val hasLoadedCredits: Boolean get() = credits.isNotEmpty() || creditErrors.isNotEmpty()
}

private fun isToday(ts: Long): Boolean {
    val calendar = java.util.Calendar.getInstance()
    val today = calendar.get(java.util.Calendar.YEAR) * 1000 +
        calendar.get(java.util.Calendar.DAY_OF_YEAR)
    val other = java.util.Calendar.getInstance().apply { timeInMillis = ts }
    val otherDay = other.get(java.util.Calendar.YEAR) * 1000 +
        other.get(java.util.Calendar.DAY_OF_YEAR)
    return today == otherDay
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container: AppContainer = (application as WbApp).container
    private val repo = container.repo
    private val settings = container.settings

    /** 供设置页直接读写（值很小，不需要额外状态层）。 */
    val settingsStore get() = settings

    private var syncJob: Job? = null

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val importServer = ImportServer(
        onImport = { text ->
            val summary = container.accounts.importJson(text)
            refreshAccounts()
            summary
        },
        exportJson = { container.accounts.exportJson() },
        accountCount = { container.accounts.load().size },
    )

    init {
        refreshAccounts()
        _state.update {
            it.copy(
                lastUpdateCheckAt = settings.lastUpdateCheck,
                // 上次发现的更新在重启后继续提示，直到装上为止。
                updateInfo = UpdateChecker.decode(settings.lastUpdateJson)
                    ?.takeIf { info -> UpdateChecker.isNewer(info.version, BuildConfig.VERSION_NAME) },
            )
        }
        val hasAccounts = _state.value.accounts.isNotEmpty()
        val autoSync = settings.refreshOnOpen && hasAccounts
        _state.update { it.copy(logs = repo.logs(), initialSync = autoSync) }
        if (autoSync) syncAll(initial = true)
        maybeAutoCheckUpdate()
    }

    // ---------------------------------------------------------------------
    // 账号
    // ---------------------------------------------------------------------

    fun refreshAccounts() {
        _state.update { it.copy(accounts = container.accounts.load()) }
    }

    fun setNote(account: Account, note: String) {
        val updated = account.withNote(note)
        container.accounts.update(updated)
        refreshAccounts()
    }

    fun deleteAccount(id: String) {
        container.accounts.delete(id)
        _state.update {
            it.copy(
                accounts = container.accounts.load(),
                credits = it.credits - id,
                creditErrors = it.creditErrors - id,
                checkins = it.checkins - id,
                travels = it.travels - id,
                travelNotes = it.travelNotes - id,
            )
        }
        banner("已删除账号")
    }

    fun addAccount(account: Account) {
        container.accounts.add(account)
        refreshAccounts()
        banner("已添加 ${account.displayName}")
        refreshCredits(account.id)
    }

    // ---------------------------------------------------------------------
    // OAuth
    // ---------------------------------------------------------------------

    suspend fun beginOAuth(variant: WbVariant): Result<OAuthStart> = withContext(Dispatchers.IO) {
        runCatching { repo.api.oauthStart(variant) }
    }

    suspend fun pollOAuth(variant: WbVariant, state: String): Result<Account?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = repo.api.oauthPoll(variant, state) ?: return@runCatching null
                Account.fromOAuth(variant, token.token, token.profile)
            }
        }

    // ---------------------------------------------------------------------
    // 积分
    // ---------------------------------------------------------------------

    fun refreshCredits(accountId: String) {
        val account = _state.value.account(accountId) ?: return
        _state.update { it.copy(busy = it.busy + accountId) }
        viewModelScope.launch {
            val result = runCatching { repo.loadCredits(account) }
            _state.update { current ->
                current.copy(
                    busy = current.busy - accountId,
                    credits = result.fold(
                        onSuccess = { current.credits + (accountId to it) },
                        onFailure = { current.credits - accountId },
                    ),
                    creditErrors = result.fold(
                        onSuccess = { current.creditErrors - accountId },
                        onFailure = { current.creditErrors + (accountId to (it.message ?: "查询失败")) },
                    ),
                )
            }
        }
    }

    fun diagnose(accountId: String) {
        val account = _state.value.account(accountId) ?: return
        viewModelScope.launch {
            banner(repo.diagnose(account))
        }
    }

    /**
     * 全量同步：积分 + 今日签到状态 + 旅行状态。
     *
     * 结果先收在局部变量里，全部账号跑完再一次性写进 state——这样首页的
     * 「积分合计 / 今日已签到」只会从「同步中」直接跳到最终值，不会逐个账号跳数字。
     */
    fun syncAll(initial: Boolean = false, announce: Boolean = false) {
        if (syncJob?.isActive == true) return
        val accounts = _state.value.accounts
        if (accounts.isEmpty()) {
            _state.update { it.copy(initialSync = false) }
            return
        }
        val ids = accounts.map { it.id }.toSet()
        syncJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    initialSync = initial,
                    globalBusy = if (initial) it.globalBusy else "同步账号",
                    syncTotal = accounts.size,
                    syncDone = 0,
                    busy = it.busy + ids,
                )
            }

            val credits = mutableMapOf<String, CreditSummary>()
            val errors = mutableMapOf<String, String>()
            val checkins = mutableMapOf<String, CheckinResult>()
            val travels = mutableMapOf<String, TravelStatus>()
            var done = 0

            accounts.forEach { account ->
                runCatching { repo.loadCredits(account) }
                    .onSuccess { credits[account.id] = it }
                    .onFailure { errors[account.id] = it.message ?: "查询失败" }

                if (account.variant.supportsCheckin) {
                    runCatching { repo.checkinState(account) }.getOrNull()?.let { st ->
                        if (st.checkedIn) {
                            checkins[account.id] = CheckinResult(
                                outcome = CheckinOutcome.ALREADY,
                                message = buildString {
                                    append("今天已签到")
                                    if (st.streakDays > 0) append("，连续 ${st.streakDays} 天")
                                },
                                days = st.streakDays,
                                credit = st.todayCredit,
                            )
                        }
                    }
                }
                if (account.variant.supportsTravel) {
                    runCatching { repo.travelStatus(account) }.getOrNull()?.let {
                        travels[account.id] = it
                    }
                }

                done++
                _state.update { it.copy(syncDone = done) }
            }

            _state.update {
                it.copy(
                    credits = credits,
                    creditErrors = errors,
                    checkins = checkins,
                    travels = travels,
                    busy = it.busy - ids,
                    globalBusy = null,
                    initialSync = false,
                    logs = repo.logs(),
                )
            }
            if (announce) banner("已同步 ${accounts.size} 个账号")
        }
    }

    // ---------------------------------------------------------------------
    // 签到
    // ---------------------------------------------------------------------

    fun checkin(accountId: String) {
        val account = _state.value.account(accountId) ?: return
        _state.update { it.copy(busy = it.busy + accountId) }
        viewModelScope.launch {
            val result = repo.checkin(account)
            _state.update {
                it.copy(
                    busy = it.busy - accountId,
                    checkins = it.checkins + (accountId to result),
                    logs = repo.logs(),
                )
            }
            banner(checkinMessage(account, result))
            if (result.outcome == CheckinOutcome.SUCCESS) refreshCredits(accountId)
        }
    }

    fun oneTapCheckin() {
        if (_state.value.globalBusy != null) return
        val accounts = _state.value.checkinAccounts
        if (accounts.isEmpty()) {
            banner("没有可签到的国内版账号")
            return
        }
        _state.update { it.copy(globalBusy = "一键签到") }
        viewModelScope.launch {
            var success = 0
            var already = 0
            var failed = 0
            accounts.forEach { account ->
                _state.update { it.copy(busy = it.busy + account.id) }
                val result = repo.checkin(account)
                when (result.outcome) {
                    CheckinOutcome.SUCCESS -> success++
                    CheckinOutcome.ALREADY -> already++
                    CheckinOutcome.SKIPPED -> Unit
                    else -> failed++
                }
                _state.update {
                    it.copy(
                        busy = it.busy - account.id,
                        checkins = it.checkins + (account.id to result),
                        logs = repo.logs(),
                    )
                }
            }
            _state.update { it.copy(globalBusy = null) }
            banner(
                buildString {
                    append("签到完成：")
                    if (success > 0) append("$success 成功 ")
                    if (already > 0) append("$already 已签 ")
                    if (failed > 0) append("$failed 失败")
                }.trim()
            )
            syncAll()
        }
    }

    private fun checkinMessage(account: Account, result: CheckinResult): String {
        val name = account.displayName
        return when (result.outcome) {
            CheckinOutcome.SUCCESS -> buildString {
                append("$name 签到成功")
                if (result.days > 0) append("，连续 ${result.days} 天")
                result.credit?.let { append("，+${formatCredit(it)} 积分") }
            }

            CheckinOutcome.ALREADY -> "$name 今天已签到"
            CheckinOutcome.INACTIVE -> "$name 签到活动未开放"
            CheckinOutcome.SKIPPED -> "$name 不支持签到"
            CheckinOutcome.ERROR -> "$name 签到失败：${result.message}"
        }
    }

    // ---------------------------------------------------------------------
    // 旅行
    // ---------------------------------------------------------------------

    fun syncTravel(accountId: String) {
        val account = _state.value.account(accountId) ?: return
        _state.update { it.copy(busy = it.busy + accountId) }
        viewModelScope.launch {
            val outcome = repo.syncTravel(account)
            _state.update {
                it.copy(
                    busy = it.busy - accountId,
                    travels = outcome.status?.let { s -> it.travels + (accountId to s) } ?: it.travels,
                    travelNotes = it.travelNotes + (accountId to outcome.message),
                    logs = repo.logs(),
                )
            }
            banner("${account.displayName}：${outcome.message}")
        }
    }

    fun oneTapTravel() {
        if (_state.value.globalBusy != null) return
        val accounts = _state.value.accounts.filter { it.variant.supportsTravel }
        if (accounts.isEmpty()) {
            banner("没有支持旅行的国内版账号")
            return
        }
        _state.update { it.copy(globalBusy = "一键旅行") }
        viewModelScope.launch {
            accounts.forEach { account ->
                _state.update { it.copy(busy = it.busy + account.id) }
                val outcome = repo.syncTravel(account)
                _state.update {
                    it.copy(
                        busy = it.busy - account.id,
                        travels = outcome.status?.let { s -> it.travels + (account.id to s) }
                            ?: it.travels,
                        travelNotes = it.travelNotes + (account.id to outcome.message),
                        logs = repo.logs(),
                    )
                }
            }
            _state.update { it.copy(globalBusy = null) }
            banner("旅行任务已处理")
        }
    }

    // ---------------------------------------------------------------------
    // 更新检查
    // ---------------------------------------------------------------------

    /** 每 12 小时最多自动检查一次；手动检查总是执行。 */
    private fun maybeAutoCheckUpdate() {
        if (!settings.autoUpdateCheck) return
        val last = settings.lastUpdateCheck
        if (last > 0 && System.currentTimeMillis() - last < 12 * 3600_000L) {
            _state.update { it.copy(lastUpdateCheckAt = last) }
            return
        }
        checkUpdate(manual = false)
    }

    fun checkUpdate(manual: Boolean = false) {
        if (_state.value.updateChecking) return
        _state.update { it.copy(updateChecking = true) }
        viewModelScope.launch {
            val current = foxelf.workbuddy.checkin.BuildConfig.VERSION_NAME
            val result = withContext(Dispatchers.IO) { UpdateChecker.check(current) }
            val now = System.currentTimeMillis()
            settings.lastUpdateCheck = now
            val found = (result as? UpdateResult.Available)?.info
            settings.lastUpdateJson = found?.let { UpdateChecker.encode(it) }.orEmpty()
            _state.update {
                it.copy(
                    updateChecking = false,
                    lastUpdateCheckAt = now,
                    updateInfo = found,
                )
            }
            when (result) {
                is UpdateResult.Available -> banner("发现新版本 ${result.info.version}")
                UpdateResult.UpToDate -> if (manual) banner("已是最新版本 v$current")
                UpdateResult.NoRelease -> if (manual) banner("仓库还没有发布版本")
                is UpdateResult.Failed -> if (manual) banner("检查失败：${result.message}")
            }
        }
    }

    // ---------------------------------------------------------------------
    // 导入 / 导出
    // ---------------------------------------------------------------------

    fun importJson(text: String): Result<ImportSummary> = runCatching {
        val summary = container.accounts.importJson(text)
        refreshAccounts()
        _state.update { it.copy(importResult = summary) }
        summary
    }

    fun exportJson(): String = container.accounts.exportJson()

    fun startImportServer(): String? {
        val started = importServer.start()
        if (!started) {
            banner("端口被占用，无法启动导入服务")
            return null
        }
        val url = importServer.url()
        _state.update { it.copy(importServerUrl = url) }
        return url
    }

    fun stopImportServer() {
        importServer.stop()
        _state.update { it.copy(importServerUrl = null) }
    }

    fun clearLogs() {
        repo.clearLogs()
        _state.update { it.copy(logs = emptyList()) }
        banner("记录已清空")
    }

    fun banner(message: String?) {
        _state.update { it.copy(banner = message) }
    }

    fun consumeBanner() {
        _state.update { it.copy(banner = null) }
    }

    override fun onCleared() {
        importServer.stop()
        super.onCleared()
    }
}
