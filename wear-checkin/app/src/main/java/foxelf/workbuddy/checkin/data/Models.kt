package foxelf.workbuddy.checkin.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** WorkBuddy 档位：国内版有签到与成长中心，国际版只有积分。 */
enum class WbVariant(val id: String, val label: String) {
    CN("cn", "国内版"),
    AI("ai", "国际版");

    val endpoint: String
        get() = if (this == CN) "https://www.codebuddy.cn" else "https://www.workbuddy.ai"

    val oauthPlatform: String
        get() = if (this == CN) "workbuddy" else "workbuddy-ai"

    /** 签到接口仅国内版存在。 */
    val supportsCheckin: Boolean get() = this == CN

    /** 成长中心（派猫猫旅行）仅国内版存在。 */
    val supportsTravel: Boolean get() = this == CN

    companion object {
        fun parse(raw: String?): WbVariant = when (raw?.trim()?.lowercase()) {
            "ai", "intl", "global" -> AI
            else -> CN
        }

        fun fromAccount(json: JSONObject): WbVariant {
            val explicit = json.str("variant").trim()
            if (explicit.isNotEmpty()) return parse(explicit)
            val domain = json.str("domain").trim().lowercase()
            return if (domain.endsWith(".workbuddy.ai")) AI else CN
        }
    }
}

/**
 * 读取字符串字段，把 JSON `null` 归一成空串。
 *
 * Android 的 `optString` 对 `JSONObject.NULL` 返回字符串 "null"，直接用会把
 * `"enterpriseId": null` 判成「企业账号」，进而带 `X-Enterprise-Id: null`
 * 请求企业接口并被网关拒绝（表现就是登录失效）。
 */
internal fun JSONObject.str(key: String): String {
    val value = opt(key)
    return when (value) {
        null, JSONObject.NULL -> ""
        is String -> value
        else -> value.toString()
    }
}

/**
 * 一个 WorkBuddy 账号。
 *
 * 内部保留原始 JSON（[json]），因此导入 / 导出的字段与原项目
 * （workbuddy-switch 的 `accounts.json`）完全一致：未知字段原样透传，
 * 备份可以双向往返而不丢信息。
 */
class Account private constructor(private val json: JSONObject) {

    val id: String get() = json.str("id")
    val uid: String get() = json.str("uid")
    val nickname: String get() = json.str("nickname")
    val email: String get() = json.str("email")
    val accessToken: String get() = json.str("access_token")
    val refreshToken: String get() = json.str("refresh_token")
    val tokenType: String get() = json.str("token_type").ifBlank { "Bearer" }
    val domain: String get() = json.str("domain")
    val enterpriseId: String get() = json.str("enterpriseId")
    val enterpriseName: String get() = json.str("enterpriseName")
    val note: String get() = json.str("note")
    val variant: WbVariant get() = WbVariant.fromAccount(json)
    val expiresAt: Long get() = json.optLong("expiresAt", 0L)
    val refreshExpiresAt: Long get() = json.optLong("refreshExpiresAt", 0L)
    val needsRelogin: Boolean get() = json.optBoolean("needs_relogin", false)
    val reloginReason: String get() = json.str("needs_relogin_reason")
    val isEnterprise: Boolean
        get() = enterpriseId.isNotBlank() || json.str("type").contains("enterprise", true)

    /** 展示名：备注 > 昵称 > 邮箱 > uid 后四位。 */
    val displayName: String
        get() = note.ifBlank { nickname }.ifBlank { email }.ifBlank {
            uid.takeIf { it.isNotBlank() }?.let { "用户 ${it.takeLast(4)}" } ?: "未命名账号"
        }

    /** 副标题：邮箱或昵称，用于区分同名账号。 */
    val subtitle: String
        get() = when {
            email.isNotBlank() && email != displayName -> email
            uid.isNotBlank() -> "uid ${uid.take(6)}…"
            else -> variant.label
        }

    val hasToken: Boolean get() = accessToken.isNotBlank()

    /** token 是否已过期（或 5 分钟内过期）。 */
    fun tokenExpiring(now: Long = System.currentTimeMillis(), skewMs: Long = 5 * 60_000L): Boolean =
        expiresAt > 0 && expiresAt - skewMs <= now

    fun toJson(): JSONObject = JSONObject(json.toString())

    fun withNote(value: String): Account = mutate { it.put("note", value) }

    fun withToken(
        access: String,
        refresh: String?,
        expiresAt: Long,
        refreshExpiresAt: Long,
    ): Account = mutate {
        it.put("access_token", access)
        if (!refresh.isNullOrBlank()) it.put("refresh_token", refresh)
        if (expiresAt > 0) it.put("expiresAt", expiresAt)
        if (refreshExpiresAt > 0) it.put("refreshExpiresAt", refreshExpiresAt)
        it.remove("needs_relogin")
        it.remove("needs_relogin_reason")
    }

    fun withRelogin(reason: String): Account = mutate {
        it.put("needs_relogin", true)
        it.put("needs_relogin_reason", reason)
    }

    fun withEnterpriseId(value: String): Account = mutate { it.put("enterpriseId", value) }

    private fun mutate(block: (JSONObject) -> Unit): Account {
        val copy = JSONObject(json.toString())
        block(copy)
        return Account(copy)
    }

    override fun equals(other: Any?): Boolean {
        if (other !is Account) return false
        return id == other.id &&
            accessToken == other.accessToken &&
            note == other.note &&
            nickname == other.nickname &&
            needsRelogin == other.needsRelogin
    }

    override fun hashCode(): Int =
        listOf(id, accessToken, note, nickname, needsRelogin).hashCode()

    companion object {
        /** 从备份 / 接口返回的 JSON 构造；缺少凭据时返回 null（与原项目导入口径一致）。 */
        fun fromJson(json: JSONObject): Account? {
            val token = json.opt("access_token")
            if (token !is String || token.isBlank()) return null
            if (json.str("id").isBlank()) {
                json.put("id", UUID.randomUUID().toString())
            }
            return Account(json)
        }

        /** OAuth 成功后构造新账号，字段与原项目 `oauth_poll` 写入的结构对齐。 */
        fun fromOAuth(
            variant: WbVariant,
            token: JSONObject,
            profile: JSONObject,
        ): Account {
            val now = System.currentTimeMillis()
            val expiresAt = token.optLong("expiresAt", 0L)
                .takeIf { it > 0 }
                ?: token.optLong("expiresIn", 0L).takeIf { it > 0 }?.let { now + it * 1000 }
                ?: 0L
            val refreshExpiresAt = token.optLong("refreshExpiresAt", 0L)
                .takeIf { it > 0 }
                ?: token.optLong("refreshExpiresIn", 0L).takeIf { it > 0 }?.let { now + it * 1000 }
                ?: 0L
            val json = JSONObject().apply {
                put("id", UUID.randomUUID().toString())
                put("uid", profile.str("uid"))
                put("nickname", profile.str("nickname"))
                put("email", profile.str("email"))
                if (profile.has("enterpriseName")) put("enterpriseName", profile.opt("enterpriseName"))
                if (profile.has("enterpriseId")) put("enterpriseId", profile.opt("enterpriseId"))
                put("access_token", token.str("accessToken").ifBlank { token.str("access_token") })
                put("refresh_token", token.str("refreshToken").ifBlank { token.str("refresh_token") })
                put("token_type", token.str("tokenType").ifBlank { "Bearer" })
                put("domain", token.str("domain"))
                put("variant", variant.id)
                put("expiresAt", expiresAt)
                put("refreshExpiresAt", refreshExpiresAt)
                put("auth_raw", token)
                put("profile_raw", profile)
                put("createdAt", now)
            }
            return Account(json)
        }
    }
}

/** 单条积分资源（一个套餐包）。 */
data class CreditResource(
    val name: String,
    val remaining: Double,
    val total: Double,
    val expireAt: Long,
    val expiringSoon: Boolean,
    val expired: Boolean,
)

/** 一个账号的积分汇总。 */
data class CreditSummary(
    val totalRemaining: Double,
    val totalCapacity: Double,
    val soonestExpireAt: Long,
    val expiringSoon: Boolean,
    val expired: Boolean,
    val unlimited: Boolean,
    val resources: List<CreditResource>,
    val updatedAt: Long,
)

data class TravelLocation(val id: String, val name: String)

data class TravelStatus(
    val state: String,          // idle / traveling / arrived
    val locationName: String,
    /**
     * 到达时刻，基准是 [android.os.SystemClock.elapsedRealtime]（单调时钟）。
     *
     * 不用墙钟：服务端给的是「到达 - 服务端当前时间」，只要换算成单调时钟的截止点，
     * 手表时区、NTP 校时、系统时间被改动都不会让倒计时错乱。0 表示未知。
     */
    val arriveElapsedAt: Long,
    val durationHours: Double,
    val dailyLimitReached: Boolean,
    val recordId: Long,
    val rewardCredit: Double?,
    val buddyId: Long,
) {
    /** 距离到达还剩多少毫秒；已到达或未知返回 0。 */
    fun remainingMs(nowElapsed: Long = android.os.SystemClock.elapsedRealtime()): Long =
        if (arriveElapsedAt <= 0) 0L else (arriveElapsedAt - nowElapsed).coerceAtLeast(0L)

    val hasArrivalInfo: Boolean get() = arriveElapsedAt > 0
}

/** 签到结果。 */
enum class CheckinOutcome { SUCCESS, ALREADY, INACTIVE, SKIPPED, ERROR }

data class CheckinResult(
    val outcome: CheckinOutcome,
    val message: String = "",
    val days: Int = 0,
    val credit: Double? = null,
)

/** 操作日志（签到 / 旅行）。 */
data class LogEntry(
    val ts: Long,
    val accountId: String,
    val accountName: String,
    val kind: String,   // checkin / travel
    val result: String, // success / already / error / skipped
    val message: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ts", ts)
        put("accountId", accountId)
        put("accountName", accountName)
        put("kind", kind)
        put("result", result)
        put("message", message)
    }

    companion object {
        fun fromJson(json: JSONObject) = LogEntry(
            ts = json.optLong("ts"),
            accountId = json.optString("accountId"),
            accountName = json.optString("accountName"),
            kind = json.optString("kind"),
            result = json.optString("result"),
            message = json.optString("message"),
        )
    }
}

/** 导入结果统计。 */
data class ImportSummary(val imported: Int, val overwritten: Int, val skipped: Int) {
    val total: Int get() = imported + skipped
}

internal fun JSONArray.toJsonList(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }
