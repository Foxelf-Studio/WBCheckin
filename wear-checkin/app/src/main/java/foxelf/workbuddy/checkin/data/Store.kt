package foxelf.workbuddy.checkin.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 账号库：`SharedPreferences` 中一段 JSON 数组，字段与原项目
 * `~/.wb-switch/accounts.json` 完全一致，方便备份互导。
 */
class AccountStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("wb_checkin_accounts", Context.MODE_PRIVATE)

    fun load(): List<Account> {
        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching {
            JSONArray(raw).toJsonList().mapNotNull { Account.fromJson(JSONObject(it.toString())) }
        }.getOrDefault(emptyList())
    }

    fun save(accounts: List<Account>) {
        val array = JSONArray()
        accounts.forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_ACCOUNTS, array.toString()).apply()
    }

    fun add(account: Account): List<Account> {
        val accounts = load().toMutableList()
        // 同 uid 视为同一账号：覆盖而不是新增。
        val index = accounts.indexOfFirst { it.uid.isNotBlank() && it.uid == account.uid }
        if (index >= 0) accounts[index] = account else accounts.add(account)
        save(accounts)
        return accounts
    }

    fun update(account: Account): List<Account> {
        val accounts = load().map { if (it.id == account.id) account else it }
        save(accounts)
        return accounts
    }

    fun delete(id: String): List<Account> {
        val accounts = load().filterNot { it.id == id }
        save(accounts)
        return accounts
    }

    fun clear() {
        prefs.edit().remove(KEY_ACCOUNTS).apply()
    }

    /** 导出为原项目可直接导入的 JSON 数组文本。 */
    fun exportJson(): String = BackupCodec.export(load().map { it.toJson() })

    /**
     * 导入备份文本（兼容原项目导出格式）。
     *
     * 解析与合并逻辑见 [BackupCodec]；同 `uid` 覆盖、无 token 跳过。
     */
    fun importJson(text: String): ImportSummary {
        val incoming = BackupCodec.parse(text)
        val (merged, summary) = BackupCodec.merge(load().map { it.toJson() }, incoming)
        save(merged.mapNotNull { Account.fromJson(it) })
        return summary
    }

    private companion object {
        const val KEY_ACCOUNTS = "accounts"
    }
}

/** 操作日志（最近 100 条）。 */
class LogStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("wb_checkin_logs", Context.MODE_PRIVATE)

    fun load(): List<LogEntry> {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            JSONArray(raw).toJsonList().map { LogEntry.fromJson(it) }
        }.getOrDefault(emptyList())
    }

    fun append(entry: LogEntry): List<LogEntry> {
        val logs = (listOf(entry) + load()).take(MAX_RECORDS)
        val array = JSONArray()
        logs.forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_LOGS, array.toString()).apply()
        return logs
    }

    fun clear() {
        prefs.edit().remove(KEY_LOGS).apply()
    }

    private companion object {
        const val KEY_LOGS = "logs"
        const val MAX_RECORDS = 100
    }
}

/** 设置项。 */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("wb_checkin_settings", Context.MODE_PRIVATE)

    var defaultVariant: WbVariant
        get() = WbVariant.parse(prefs.getString(KEY_VARIANT, "cn"))
        set(value) = prefs.edit().putString(KEY_VARIANT, value.id).apply()

    var refreshOnOpen: Boolean
        get() = prefs.getBoolean(KEY_REFRESH_ON_OPEN, true)
        set(value) = prefs.edit().putBoolean(KEY_REFRESH_ON_OPEN, value).apply()

    var timeoutSeconds: Int
        get() = prefs.getInt(KEY_TIMEOUT, 30)
        set(value) = prefs.edit().putInt(KEY_TIMEOUT, value.coerceIn(10, 120)).apply()

    /** 首页是否展示旅行入口（部分用户只关心签到）。 */
    var showTravel: Boolean
        get() = prefs.getBoolean(KEY_SHOW_TRAVEL, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_TRAVEL, value).apply()

    /** 进入应用时顺带检查更新。 */
    var autoUpdateCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_UPDATE, value).apply()

    /** 上次检查更新的时间戳（毫秒），用于节流。 */
    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_LAST_UPDATE, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_UPDATE, value).apply()

    /** 上次发现的可用更新（JSON），让「发现新版本」在重启后仍然显示。 */
    var lastUpdateJson: String
        get() = prefs.getString(KEY_UPDATE_JSON, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_UPDATE_JSON, value).apply()

    private companion object {
        const val KEY_VARIANT = "default_variant"
        const val KEY_REFRESH_ON_OPEN = "refresh_on_open"
        const val KEY_TIMEOUT = "timeout_seconds"
        const val KEY_SHOW_TRAVEL = "show_travel"
        const val KEY_AUTO_UPDATE = "auto_update_check"
        const val KEY_LAST_UPDATE = "last_update_check"
        const val KEY_UPDATE_JSON = "last_update_json"
    }
}
