package foxelf.workbuddy.checkin.net

import foxelf.workbuddy.checkin.data.Account
import foxelf.workbuddy.checkin.data.CheckinOutcome
import foxelf.workbuddy.checkin.data.CheckinResult
import foxelf.workbuddy.checkin.data.CreditResource
import foxelf.workbuddy.checkin.data.CreditSummary
import foxelf.workbuddy.checkin.data.TravelLocation
import foxelf.workbuddy.checkin.data.TravelStatus
import foxelf.workbuddy.checkin.data.WbVariant
import foxelf.workbuddy.checkin.data.str
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 接口返回了业务错误。 */
class ApiException(message: String, val code: Int = -1) : Exception(message)

/** 鉴权失败（token 过期 / 失效），调用方可以刷新后重试一次。 */
class UnauthorizedException(message: String) : Exception(message)

data class OAuthStart(val state: String, val authUrl: String)

data class OAuthToken(val token: JSONObject, val profile: JSONObject)

/** 今日签到状态。 */
data class CheckinState(
    val checkedIn: Boolean,
    val streakDays: Int = 0,
    val todayCredit: Double? = null,
)

/**
 * 派发旅行的请求体。
 *
 * 服务端对 `location_id` 做严格类型校验：发字符串 `"1"` 会返回 400 invalid request，
 * 必须按配置里给的原类型（数字）发。非数字 id 才退化成字符串。
 */
internal fun departBody(locationId: String): JSONObject {
    val value: Any = locationId.trim().toLongOrNull() ?: locationId
    return JSONObject().put("location_id", value)
}

/** 桌面 Chrome UA：官方网关按客户端指纹放行，默认的 okhttp UA 会被拦。 */
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/152.0.0.0 Safari/537.36"

/**
 * WorkBuddy 官方接口封装（与原项目 workbuddy-switch 的调用口径一致）。
 *
 * 所有方法都是阻塞的，调用方负责切到 IO 线程。
 */
class WbApi(timeoutSeconds: Int = 30) {

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            // 官方网关会按客户端指纹拦截：默认的 "okhttp/x.y" 会换回
            // 401 / 10085（客户端指纹拦截），而同一 token 在桌面端正常。
            // 这里统一伪装成桌面 Chrome，与桌面端 workbuddy-switch 的口径一致。
            val request = chain.request().newBuilder()
                .header("User-Agent", DESKTOP_USER_AGENT)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .build()
            chain.proceed(request)
        }
        .build()

    // ---------------------------------------------------------------------
    // OAuth（设备码 / 扫码登录）
    // ---------------------------------------------------------------------

    /** 申请登录 state，返回需要用户用手机打开的授权地址。 */
    fun oauthStart(variant: WbVariant): OAuthStart {
        val url = "${variant.endpoint}/v2/plugin/auth/state?platform=${variant.oauthPlatform}"
        val resp = execute(Request.Builder().url(url).post("{}".toRequestBody(jsonMedia)).build())
        val data = resp.optJSONObject("data") ?: JSONObject()
        val state = data.optString("state")
        if (state.isBlank()) throw ApiException("未获取到登录 state")
        val authUrl = data.optString("authUrl").ifBlank {
            data.optString("auth_url").ifBlank {
                "${variant.endpoint}/login?platform=${variant.oauthPlatform}&state=$state"
            }
        }
        return OAuthStart(state, authUrl)
    }

    /** 轮询换取 token；未完成授权时返回 null。 */
    fun oauthPoll(variant: WbVariant, state: String): OAuthToken? {
        val url = "${variant.endpoint}/v2/plugin/auth/token?state=$state"
        val resp = execute(Request.Builder().url(url).get().build())
        if (!isSuccess(resp)) return null
        val data = resp.optJSONObject("data") ?: return null
        val access = data.optString("accessToken").ifBlank { data.optString("access_token") }
        if (access.isBlank()) return null

        val domain = data.optString("domain")
        val profileUrl = "${variant.endpoint}/v2/plugin/login/account?state=$state"
        val profileResp = execute(
            Request.Builder().url(profileUrl)
                .addHeader("Authorization", "Bearer $access")
                .apply { if (domain.isNotBlank()) addHeader("X-Domain", domain) }
                .get()
                .build()
        )
        val profile = profileResp.optJSONObject("data") ?: JSONObject()
        return OAuthToken(data, profile)
    }

    // ---------------------------------------------------------------------
    // token 刷新
    // ---------------------------------------------------------------------

    /** 用 refresh token 换新 access token。 */
    fun refresh(account: Account): Account {
        val refreshToken = account.refreshToken
        if (refreshToken.isBlank()) throw UnauthorizedException("缺少 refresh token，需要重新登录")
        val url = "${account.variant.endpoint}/v2/plugin/auth/token/refresh"
        val headers = baseHeaders(account) + mapOf(
            "X-Refresh-Token" to refreshToken,
            "X-Auth-Refresh-Source" to "plugin",
        )
        val resp = execute(
            Request.Builder().url(url)
                .post("{}".toRequestBody(jsonMedia))
                .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
                .build()
        )
        if (!isSuccess(resp)) {
            // 官方会返回 "12153:refresh token failed:..." 这类原始串，
            // 对手表屏幕太长，统一换成可读文案。
            throw UnauthorizedException("登录已失效，请重新登录")
        }
        val data = resp.optJSONObject("data") ?: throw UnauthorizedException("刷新响应为空")
        val access = data.optString("accessToken").ifBlank { data.optString("access_token") }
        if (access.isBlank()) throw UnauthorizedException("刷新响应缺少 accessToken")
        val now = System.currentTimeMillis()
        val expiresAt = data.optLong("expiresAt", 0L).takeIf { it > 0 }
            ?: data.optLong("expiresIn", 0L).takeIf { it > 0 }?.let { now + it * 1000 }
            ?: account.expiresAt
        val refreshExpiresAt = data.optLong("refreshExpiresAt", 0L).takeIf { it > 0 }
            ?: data.optLong("refreshExpiresIn", 0L).takeIf { it > 0 }?.let { now + it * 1000 }
            ?: account.refreshExpiresAt
        val newRefresh = data.optString("refreshToken").ifBlank { data.optString("refresh_token") }
        return account.withToken(
            access = access,
            refresh = newRefresh.ifBlank { null },
            expiresAt = expiresAt,
            refreshExpiresAt = refreshExpiresAt,
        )
    }

    // ---------------------------------------------------------------------
    // 积分
    // ---------------------------------------------------------------------

    /** 查询积分（按档位 / 企业账号分流）。 */
    fun credits(account: Account): CreditSummary {
        if (account.isEnterprise) {
            return enterpriseCredits(account)
        }
        return if (account.variant == WbVariant.CN) {
            cnCredits(account)
        } else {
            legacyCredits(account)
        }
    }

    private fun cnCredits(account: Account): CreditSummary {
        // 套餐页的三个资源接口挂在 /billing/meter 下（不带 /v2），与签到接口不同。
        val summary = postResource(
            account,
            "/get-user-resource-summary",
            JSONObject(),
        )
        val paid = postResource(account, "/get-user-resource-paid-packages", paidPackagesBody())
        val free = postResource(account, "/get-user-resource-free-packages", freePackagesBody())

        val fromSummary = packagesOf(summary)
        val fromDetails = accountsOf(paid) + accountsOf(free)
        if (fromSummary.isEmpty() && fromDetails.isEmpty()) {
            // 新接口不可用时回退旧接口（与原项目一致）。
            return legacyCredits(account)
        }
        // 与原项目一致：明细全量保留（同一个 PackageCode 可能对应多个包，不能按 code 折叠），
        // 只用 code 把 summary 里重复的条目挡掉。
        val detailCodes = fromDetails.mapNotNull { it.str("PackageCode").takeIf(String::isNotBlank) }.toSet()
        val merged = fromDetails.toMutableList()
        fromSummary.forEach { item ->
            val code = item.str("PackageCode")
            if (code.isBlank() || code !in detailCodes) merged.add(item)
        }
        return buildSummary(merged)
    }

    private fun legacyCredits(account: Account): CreditSummary {
        val now = System.currentTimeMillis()
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val end = fmt.format(java.util.Date(now + 101L * 365 * 24 * 3600 * 1000))
        val body = JSONObject().apply {
            put("PageNumber", 1)
            put("PageSize", 100)
            put("ProductCode", "p_tcaca")
            put("Status", JSONArray().put(0).put(3))
            put("PackageEndTimeRangeBegin", fmt.format(java.util.Date(now)))
            put("PackageEndTimeRangeEnd", end)
        }
        val paths = meterPaths(account, "/get-user-resource")
        val resp = requestPaths(account, "POST", paths, body, emptyMap())
        if (!isSuccess(resp)) throw ApiException(errorMessage(resp, "积分查询失败"))
        val accounts = accountsOf(resp)
        if (accounts.isEmpty()) throw ApiException(errorMessage(resp, "暂无积分数据"))
        return buildSummary(accounts)
    }

    private fun enterpriseCredits(account: Account): CreditSummary {
        var acc = account
        if (acc.enterpriseId.isBlank()) {
            val resolved = resolveEnterpriseId(acc)
            if (resolved.isNullOrBlank()) throw ApiException("企业账号缺少企业 ID，无法查询企业配额")
            acc = acc.withEnterpriseId(resolved)
        }
        val url = "${apiBase(acc)}/v2/billing/meter/get-enterprise-user-usage"
        val resp = execute(
            Request.Builder().url(url)
                .post("{}".toRequestBody(jsonMedia))
                .apply { baseHeaders(acc).forEach { (k, v) -> addHeader(k, v) } }
                .build()
        )
        if (!isSuccess(resp)) throw ApiException(errorMessage(resp, "企业配额查询失败"))
        val payload = resp.optJSONObject("data")?.let { it.optJSONObject("data") ?: it } ?: resp
        val limit = payload.number("limitNum", "limit_num")
            ?: throw ApiException("企业配额数据无法解析")
        val used = payload.number("credit", "used_num") ?: 0.0
        val resetAt = parseTime(payload.opt("cycleResetTime") ?: payload.opt("CycleResetTime"))
        if (limit == -1.0) {
            return CreditSummary(
                totalRemaining = 0.0,
                totalCapacity = 0.0,
                soonestExpireAt = 0L,
                expiringSoon = false,
                expired = false,
                unlimited = true,
                resources = emptyList(),
                updatedAt = System.currentTimeMillis(),
            )
        }
        val remaining = (limit - used).coerceAtLeast(0.0)
        return buildSummary(
            listOf(
                JSONObject().apply {
                    put("PackageName", "企业配额")
                    put("CycleCapacitySize", limit)
                    put("CycleCapacityRemain", remaining)
                    put("CycleCapacityUsed", used)
                    put("DeductionEndTime", resetAt)
                }
            )
        )
    }

    private fun resolveEnterpriseId(account: Account): String? {
        val url = "${apiBase(account)}/console/accounts"
        val resp = runCatching {
            execute(
                Request.Builder().url(url)
                    .apply { baseHeaders(account).forEach { (k, v) -> addHeader(k, v) } }
                    .get()
                    .build()
            )
        }.getOrNull() ?: return null
        val accounts = resp.optJSONObject("data")?.optJSONArray("accounts")
            ?: resp.optJSONObject("data")?.optJSONArray("Accounts")
            ?: return null
        val first = accounts.optJSONObject(0) ?: return null
        return first.optString("enterpriseId").ifBlank { first.optString("enterprise_id") }
            .ifBlank { null }
    }

    // ---------------------------------------------------------------------
    // 签到
    // ---------------------------------------------------------------------

    /**
     * 查询今日签到状态；接口不存在时返回 null（由调用方直接尝试签到）。
     *
     * 注意这里传的是**后缀**：`request()` 内部会拼 `/v2/billing/meter` 前缀，
     * 传完整路径会拼成 `/v2/billing/meter/v2/billing/meter/...` 而 404。
     */
    fun checkinState(account: Account): CheckinState? {
        val suffixes = listOf("/checkin-activity-status", "/checkin-status")
        for (suffix in suffixes) {
            val resp = runCatching { request(account, "POST", suffix, JSONObject()) }.getOrNull()
                ?: continue
            if (!isSuccess(resp)) continue
            val data = resp.optJSONObject("data") ?: continue
            // 旧接口 checkin-status 在没有活动时返回 active=false / today_checked_in=false，
            // 用它判定「未签到」会把已签到的账号判成未签，所以只认 active=true 的响应。
            val active = data.optBoolean("active", true)
            if (!active) continue
            val checked = data.optBoolean("today_checked_in", data.optBoolean("todayCheckedIn", false))
            return CheckinState(
                checkedIn = checked,
                streakDays = data.intAny("streak_days", "streakDays", "continuous_days", "continuousDays"),
                todayCredit = data.number("today_credit", "todayCredit", "daily_credit", "dailyCredit"),
            )
        }
        return null
    }

    /** 执行签到（后缀同样不带前缀）。 */
    fun checkin(account: Account): CheckinResult {
        val resp = request(account, "POST", "/daily-checkin", JSONObject())
        if (isSuccess(resp)) {
            val data = resp.optJSONObject("data") ?: JSONObject()
            return CheckinResult(
                outcome = CheckinOutcome.SUCCESS,
                message = resp.str("msg").ifBlank { resp.str("message") },
                days = data.intAny("streak_days", "streakDays", "continuous_days", "days", "checkin_days"),
                credit = data.number("today_credit", "todayCredit", "credit", "reward_credit", "points"),
            )
        }
        val message = friendlyError(resp, "签到失败")
        if (message.contains("已签到") || message.lowercase().contains("repeat")) {
            return CheckinResult(CheckinOutcome.ALREADY, message)
        }
        if (isInactive(message)) {
            return CheckinResult(CheckinOutcome.INACTIVE, message)
        }
        throw ApiException(message)
    }

    private fun isInactive(message: String): Boolean {
        val raw = message.lowercase()
        return listOf("未开启", "未开放", "已过期", "inactive", "not enabled", "not available")
            .any { raw.contains(it) }
    }

    // ---------------------------------------------------------------------
    // 旅行（派猫猫）
    // ---------------------------------------------------------------------

    fun travelConfig(account: Account): List<TravelLocation> {
        val resp = travelRequest(account, "GET", "/config", null)
        if (!isSuccess(resp)) throw ApiException(errorMessage(resp, "读取旅行配置失败"))
        val data = resp.optJSONObject("data") ?: return emptyList()
        if (!data.optBoolean("enabled", true)) return emptyList()
        val locations = data.optJSONArray("locations") ?: return emptyList()
        return (0 until locations.length()).mapNotNull { i ->
            val item = locations.optJSONObject(i) ?: return@mapNotNull null
            val id = item.opt("id")?.toString().orEmpty()
            if (id.isBlank()) null else TravelLocation(id, item.str("name"))
        }
    }

    fun travelStatus(account: Account): TravelStatus {
        val resp = travelRequest(account, "GET", "/status", null)
        if (!isSuccess(resp)) throw ApiException(errorMessage(resp, "查询旅行状态失败"))
        val data = resp.optJSONObject("data") ?: throw ApiException("旅行状态为空")
        val state = data.optString("state").trim().lowercase()
        if (state !in setOf("idle", "traveling", "arrived")) {
            throw ApiException("未知的旅行状态：${data.optString("state")}")
        }
        val location = data.optJSONObject("location")
        // 服务端只给秒级时间戳和 server_now；换算成「还剩多久」并挂到单调时钟上，
        // 这样手表时区不对、系统时间被改也不会显示错的到达时间。
        val serverNow = data.optLong("server_now", data.optLong("serverNow", 0L))
        val arriveRaw = data.optLong("arrive_at", data.optLong("arriveAt", 0L))
        val remainingMs = when {
            arriveRaw <= 0 || serverNow <= 0 -> -1L
            else -> {
                fun toMs(raw: Long) = if (raw > 1_000_000_000_000L) raw else raw * 1000L
                (toMs(arriveRaw) - toMs(serverNow)).coerceAtLeast(0L)
            }
        }
        return TravelStatus(
            state = state,
            locationName = location?.str("name").orEmpty(),
            arriveElapsedAt = if (remainingMs >= 0) {
                android.os.SystemClock.elapsedRealtime() + remainingMs
            } else {
                0L
            },
            durationHours = data.number("duration_hours", "durationHours") ?: 0.0,
            dailyLimitReached = data.optBoolean(
                "daily_limit_reached",
                data.optBoolean("dailyLimitReached", false)
            ),
            recordId = data.optLong("record_id", data.optLong("recordId", 0L)),
            rewardCredit = data.number("reward_credit", "rewardCredit"),
            buddyId = data.optLong("buddy_id", data.optLong("buddyId", 0L)),
        )
    }

    /** 派发旅行；返回服务端状态字符串。 */
    fun travelDepart(account: Account, locationId: String): String {
        val resp = travelRequest(account, "POST", "/depart", departBody(locationId))
        if (isSuccess(resp)) {
            return resp.optJSONObject("data")?.optString("state").orEmpty().ifBlank { "traveling" }
        }
        throw ApiException(friendlyError(resp, "派发旅行失败"))
    }

    /** 领取旅行奖励。 */
    fun travelClaim(account: Account, recordId: Long): Double? {
        val body = JSONObject().apply { if (recordId > 0) put("record_id", recordId) }
        val resp = travelRequest(account, "POST", "/claim", body)
        if (isSuccess(resp)) {
            return resp.optJSONObject("data")?.number("reward_credit", "rewardCredit")
        }
        throw ApiException(errorMessage(resp, "领取奖励失败"))
    }

    /**
     * 诊断：直接打一次资源接口，原样返回 HTTP 状态与响应体片段。
     *
     * 用来区分「token 真失效」「网关指纹拦截」「接口路径不对」，不抛异常。
     */
    fun probe(account: Account): String {
        val url = "${apiBase(account)}/billing/meter/get-user-resource-summary"
        val request = Request.Builder().url(url)
            .post("{}".toRequestBody(jsonMedia))
            .apply { baseHeaders(account).forEach { (k, v) -> addHeader(k, v) } }
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                    .replace(Regex("\\s+"), " ")
                    .take(160)
                "HTTP ${response.code}｜$body"
            }
        } catch (e: Exception) {
            "网络错误：${e.message ?: e.javaClass.simpleName}"
        }
    }

    // ---------------------------------------------------------------------
    // 底层请求
    // ---------------------------------------------------------------------

    private fun travelRequest(account: Account, method: String, path: String, body: JSONObject?): JSONObject {
        val base = apiBase(account)
        val url = "$base/activity/growth/buddy/travel$path"
        val headers = baseHeaders(account) + mapOf(
            "x-client-platform" to "web",
            "origin" to base,
            "referer" to "$base/profile/growth-center",
        )
        return execute(
            Request.Builder().url(url)
                .apply {
                    if (method == "GET") get() else post((body ?: JSONObject()).toString().toRequestBody(jsonMedia))
                    headers.forEach { (k, v) -> addHeader(k, v) }
                }
                .build()
        ).also { ensureAuthorized(it) }
    }

    private fun request(account: Account, method: String, path: String, body: JSONObject?): JSONObject =
        requestPaths(account, method, meterPaths(account, path), body, emptyMap())

    /** 依次尝试路径候选，只有 404 才回落到下一个（与原项目一致）。 */
    private fun requestPaths(
        account: Account,
        method: String,
        paths: List<String>,
        body: JSONObject?,
        extraHeaders: Map<String, String>,
    ): JSONObject {
        var last: JSONObject? = null
        paths.forEachIndexed { index, path ->
            val url = "${apiBase(account)}$path"
            val headers = baseHeaders(account) + extraHeaders
            val request = Request.Builder().url(url)
                .apply {
                    if (method == "GET") get() else post((body ?: JSONObject()).toString().toRequestBody(jsonMedia))
                    headers.forEach { (k, v) -> addHeader(k, v) }
                }
                .build()
            val (resp, httpCode) = executeWithCode(request)
            last = resp
            ensureAuthorized(resp)
            if (httpCode != 404 || index == paths.lastIndex) return resp
        }
        return last ?: JSONObject()
    }

    private fun postResource(account: Account, suffix: String, body: JSONObject): JSONObject =
        requestPaths(account, "POST", resourcePaths(account, suffix), body, emptyMap())

    /** 资源接口：国内版不带 /v2；国际版两种形态都试。 */
    private fun resourcePaths(account: Account, suffix: String): List<String> {
        val plain = "/billing/meter$suffix"
        if (account.variant == WbVariant.CN) return listOf(plain)
        return listOf(plain, "/v2$plain")
    }

    /** 国内版只有一个候选；国际版先试去掉 /v2 的形态，再回落 /v2 形态。 */
    private fun meterPaths(account: Account, suffix: String): List<String> {
        val full = "/v2/billing/meter$suffix"
        if (account.variant == WbVariant.CN) return listOf(full)
        val primary = "/billing/meter$suffix"
        return listOf(primary, full)
    }

    /**
     * 本次请求的基址。
     *
     * 国内版 token 通常签发给 www.codebuddy.cn；若账号的 `domain` 是
     * www.workbuddy.cn，则必须把请求打到那个 origin，否则 X-Domain 与
     * 令牌域不一致会被网关拒绝。
     */
    private fun apiBase(account: Account): String {
        if (account.variant == WbVariant.AI) return account.variant.endpoint
        return when (account.domain.trim().lowercase()) {
            "workbuddy.cn", "www.workbuddy.cn" -> "https://www.workbuddy.cn"
            else -> "https://www.codebuddy.cn"
        }
    }

    private fun baseHeaders(account: Account): Map<String, String> {
        val headers = mutableMapOf(
            "Authorization" to "Bearer ${account.accessToken}",
            "Accept" to "application/json",
            "Content-Type" to "application/json",
        )
        if (account.uid.isNotBlank()) headers["X-User-Id"] = account.uid
        if (account.enterpriseId.isNotBlank()) {
            headers["X-Enterprise-Id"] = account.enterpriseId
            headers["X-Tenant-Id"] = account.enterpriseId
        }
        if (account.domain.isNotBlank()) headers["X-Domain"] = account.domain
        if (account.variant == WbVariant.CN) {
            // 资源 / 签到接口都是站内 web 接口，补上同源标记更像浏览器发起的请求。
            headers["Origin"] = apiBase(account)
        }
        return headers
    }

    private fun execute(request: Request): JSONObject = executeWithCode(request).first

    private fun executeWithCode(request: Request): Pair<JSONObject, Int> {
        try {
            client.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val parsed = runCatching { JSONObject(text) }.getOrElse {
                    when {
                        response.code == 401 || response.code == 403 ->
                            throw UnauthorizedException("登录状态已失效，请重新登录")

                        !response.isSuccessful ->
                            throw ApiException("服务暂时不可用（HTTP ${response.code}）")

                        else -> throw ApiException("响应不是合法 JSON")
                    }
                }
                if (!response.isSuccessful && parsed.optInt("code", 0) == 0) {
                    parsed.put("code", response.code)
                }
                return parsed to response.code
            }
        } catch (e: IOException) {
            throw ApiException("网络错误：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun ensureAuthorized(resp: JSONObject) {
        if (isUnauthorized(resp)) {
            throw UnauthorizedException(friendlyError(resp, "登录状态已失效"))
        }
    }

    /** 把业务码拼进文案：401 与 10085（网关指纹拦截）必须能区分开。 */
    private fun friendlyError(resp: JSONObject, fallback: String): String {
        val code = codeOf(resp)
        if (code == 10085) return "请求被网关拦截（10085），请稍后重试"
        val base = errorMessage(resp, fallback)
        return if (code != null && code != 0 && code != 200) "$base（code=$code）" else base
    }

    private fun isUnauthorized(resp: JSONObject): Boolean {
        val code = codeOf(resp)
        if (code == 10085) return false
        if (code == 401 || code == 403) return true
        val message = errorMessage(resp, "").lowercase()
        return listOf("unauthorized", "401", "登录", "失效", "过期", "token").any { message.contains(it) }
    }

    private fun isSuccess(resp: JSONObject): Boolean {
        val code = codeOf(resp)
        if (code != null) return code == 0 || code == 200
        return resp.has("data") && resp.optBoolean("ok", true)
    }

    private fun codeOf(resp: JSONObject): Int? {
        val raw = resp.opt("code") ?: resp.optJSONObject("data")?.opt("code") ?: return null
        return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }
    }

    private fun errorMessage(resp: JSONObject, fallback: String): String {
        val nested = resp.optJSONObject("data")
        val candidates = listOf(
            resp.optString("message"),
            resp.optString("msg"),
            nested?.optString("message").orEmpty(),
            nested?.optString("msg").orEmpty(),
        )
        return candidates.firstOrNull { it.isNotBlank() }?.take(160) ?: fallback
    }

    // ---------------------------------------------------------------------
    // 积分响应解析
    // ---------------------------------------------------------------------

    private fun packagesOf(resp: JSONObject): List<JSONObject> =
        deepArray(resp, listOf("data", "Packages")) +
            deepArray(resp, listOf("data", "data", "Packages")) +
            deepArray(resp, listOf("data", "Response", "Data", "Packages")) +
            deepArray(resp, listOf("data", "packages"))

    private fun accountsOf(resp: JSONObject): List<JSONObject> =
        deepArray(resp, listOf("data", "Accounts")) +
            deepArray(resp, listOf("data", "data", "Accounts")) +
            deepArray(resp, listOf("data", "Response", "Data", "Accounts")) +
            deepArray(resp, listOf("data", "accounts"))

    private fun deepArray(root: JSONObject, path: List<String>): List<JSONObject> {
        var current: Any? = root
        path.forEach { key ->
            current = (current as? JSONObject)?.opt(key) ?: return emptyList()
        }
        val array = current as? JSONArray ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private fun buildSummary(items: List<JSONObject>): CreditSummary {
        val now = System.currentTimeMillis()
        val resources = items.map { item ->
            val total = item.number(
                "CycleCapacitySizePrecise", "CycleCapacitySize", "CycleTotalCapacity",
                "CapacitySizePrecise", "CapacitySize", "SlicePeriodCapacitySizePrecise",
                "SlicePeriodCapacitySize"
            ) ?: 0.0
            val remaining = item.number(
                "CycleCapacityRemainPrecise", "CycleCapacityRemain", "CycleRemainCapacity",
                "CapacityRemainPrecise", "CapacityRemain", "SlicePeriodCapacityRemainPrecise",
                "SlicePeriodCapacityRemain"
            ) ?: (total - (item.number("CycleCapacityUsed", "CapacityUsed") ?: 0.0)).coerceAtLeast(0.0)
            val used = item.number(
                "CycleCapacityUsedPrecise", "CycleCapacityUsed", "CycleUsedCapacity",
                "CapacityUsedPrecise", "CapacityUsed"
            ) ?: (total - remaining).coerceAtLeast(0.0)
            val expireAt = resolveExpireAt(item, now)
            CreditResource(
                name = item.optString("PackageName").ifBlank {
                    item.optString("packageName").ifBlank { "积分包" }
                },
                remaining = remaining.coerceAtLeast(0.0),
                total = total.coerceAtLeast(0.0).let { if (it == 0.0) used + remaining else it },
                expireAt = expireAt,
                expiringSoon = expireAt > now && expireAt - now <= 7L * 24 * 3600 * 1000,
                expired = expireAt in 1..now,
            )
        }.filter { it.total > 0 || it.remaining > 0 }

        val soonest = resources.filter { it.remaining > 0 && it.expireAt > 0 }
            .minOfOrNull { it.expireAt } ?: 0L
        return CreditSummary(
            totalRemaining = resources.sumOf { it.remaining },
            totalCapacity = resources.sumOf { it.total },
            soonestExpireAt = soonest,
            expiringSoon = soonest > 0 && soonest - now <= 7L * 24 * 3600 * 1000,
            expired = resources.any { it.expired && it.remaining > 0 },
            unlimited = false,
            resources = resources,
            updatedAt = now,
        )
    }

    private fun resolveExpireAt(item: JSONObject, now: Long): Long {
        val deduction = parseTime(item.opt("DeductionEndTime") ?: item.opt("ExpiredTime"))
        val cycle = parseTime(item.opt("CycleEndTime") ?: item.opt("cycleEndTime"))
        var expire = deduction ?: cycle ?: 0L
        if (deduction != null && cycle != null && deduction - cycle > 365L * 24 * 3600 * 1000) {
            expire = cycle
        }
        if (expire > now + 730L * 24 * 3600 * 1000) return 0L
        return expire
    }

    private fun parseTime(value: Any?): Long? = when (value) {
        null -> null
        is Number -> {
            val number = value.toDouble()
            if (number <= 0) null
            else if (number < 10_000_000_000.0) (number * 1000).toLong() else number.toLong()
        }
        is String -> {
            val text = value.trim()
            if (text.isEmpty()) null
            else text.toDoubleOrNull()?.let { parseTime(it) }
                ?: runCatching {
                    java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli()
                }.getOrNull()
                ?: runCatching {
                    java.time.LocalDateTime.parse(text.replace(' ', 'T'))
                        .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                }.getOrNull()
        }
        else -> null
    }

    private fun paidPackagesBody(): JSONObject = JSONObject().apply {
        put("PageNumber", 1)
        put("PageSize", 200)
        put("Status", JSONArray().put(0).put(3))
        put(
            "PackageCodes",
            JSONArray(
                listOf(
                    "TCACA_code_002_AkiJS3ZHF5", "TCACA_code_023_4xbGhMrE6q",
                    "TCACA_code_026_BaESVICNoi", "TCACA_code_027_0FCGVA6vSa",
                    "TCACA_code_009_0XmEQc2xOf", "TCACA_code_038_OhvqZtiPKr",
                    "TCACA_code_003_FAnt7lcmRT", "TCACA_code_036_lupO5WgNdG",
                )
            )
        )
        put("NeedRenewInfo", true)
    }

    private fun freePackagesBody(): JSONObject {
        val now = java.util.Calendar.getInstance()
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val start = (now.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
        }
        val end = (now.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 23)
            set(java.util.Calendar.MINUTE, 59)
            set(java.util.Calendar.SECOND, 59)
        }
        return JSONObject().apply {
            put("PageNumber", 1)
            put("PageSize", 200)
            put("Status", JSONArray().put(0).put(3))
            put("SlicePeriodStartTime", fmt.format(start.time))
            put("SlicePeriodEndTime", fmt.format(end.time))
            put(
                "PackageCodes",
                JSONArray(
                    listOf(
                        "TCACA_code_008_cfWoLwvjU4", "TCACA_code_007_nzdH5h4Nl0",
                        "TCACA_code_028_NtpWi0jzXs", "TCACA_code_029_6wCGEWquYy",
                        "TCACA_code_030_BjSt89qTvr", "TCACA_code_001_PqouKr6QWV",
                        "TCACA_code_006_DbXS0lrypC", "TCACA_code_035_ArVxJcGDsm",
                        "TCACA_code_037_WxOD3MpI2o", "TCACA_code_039_KRcQj7wUat",
                        "TCACA_code_040_mi9rCYg46x",
                    )
                )
            )
        }
    }
}

// -------------------------------------------------------------------------
// JSON 小工具
// -------------------------------------------------------------------------

internal fun JSONObject.number(vararg keys: String): Double? {
    keys.forEach { key ->
        val value = opt(key)
        val parsed = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull()
            else -> null
        }
        if (parsed != null && !parsed.isNaN() && !parsed.isInfinite()) return parsed
    }
    return null
}

internal fun JSONObject.intAny(vararg keys: String): Int {
    keys.forEach { key ->
        val value = opt(key)
        val parsed = when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }
        if (parsed != null) return parsed
    }
    return 0
}
