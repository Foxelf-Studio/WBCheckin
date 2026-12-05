package foxelf.workbuddy.checkin.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 备份编解码：与原项目 workbuddy-switch 的 `accounts.json` 双向兼容。
 *
 * 纯 JSON 逻辑，不依赖 Android，便于单测覆盖导入的边界情况。
 */
object BackupCodec {

    /** 解析备份文本：接受 JSON 数组，或 `{ "accounts": [...] }` / `{ "data": [...] }`。 */
    fun parse(text: String): List<JSONObject> {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "文件内容为空" }
        val array = when (trimmed.first()) {
            '[' -> JSONArray(trimmed)
            '{' -> {
                val root = JSONObject(trimmed)
                root.optJSONArray("accounts")
                    ?: root.optJSONArray("data")
                    ?: throw IllegalArgumentException("JSON 中找不到账号数组")
            }

            else -> throw IllegalArgumentException("不是合法的 JSON 备份")
        }
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    /**
     * 把导入记录合并进本地记录。
     *
     * 规则与原项目一致：
     * - 同 `uid` 覆盖本地记录（保留本地 id 与备注，避免列表 key 漂移）；
     * - 无 `uid` 追加为新记录；
     * - 缺少可用 `access_token` 的记录跳过。
     */
    fun merge(
        existing: List<JSONObject>,
        incoming: List<JSONObject>,
    ): Pair<List<JSONObject>, ImportSummary> {
        val accounts = existing.map { JSONObject(it.toString()) }.toMutableList()
        var imported = 0
        var overwritten = 0
        var skipped = 0

        incoming.forEach { item ->
            if (!hasUsableToken(item)) {
                skipped++
                return@forEach
            }
            val uid = item.str("uid").trim()
            val index = if (uid.isEmpty()) -1 else accounts.indexOfFirst {
                it.str("uid").trim() == uid
            }
            if (index >= 0) {
                val merged = JSONObject(item.toString())
                if (merged.str("id").isBlank()) {
                    merged.put("id", accounts[index].str("id"))
                }
                if (!merged.has("note") && accounts[index].has("note")) {
                    merged.put("note", accounts[index].opt("note"))
                }
                accounts[index] = merged
                overwritten++
                imported++
            } else {
                val appended = JSONObject(item.toString())
                if (appended.str("id").isBlank()) {
                    appended.put("id", UUID.randomUUID().toString())
                }
                accounts.add(appended)
                imported++
            }
        }
        return accounts to ImportSummary(imported, overwritten, skipped)
    }

    /** 导出为原项目可直接导入的 JSON 数组文本。 */
    fun export(accounts: List<JSONObject>): String {
        val array = JSONArray()
        accounts.forEach { array.put(it) }
        return array.toString(2)
    }

    /** 明文 token 才算可用；加密信封（$wbEncrypted）手表无法解密，按跳过处理。 */
    private fun hasUsableToken(item: JSONObject): Boolean {
        val token = item.opt("access_token")
        return token is String && token.isNotBlank()
    }
}
