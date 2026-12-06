package foxelf.workbuddy.checkin.net

import foxelf.workbuddy.checkin.data.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 检查结果。 */
sealed interface UpdateResult {
    data class Available(val info: UpdateInfo) : UpdateResult
    data object UpToDate : UpdateResult
    /** 仓库可访问，但还没有发布任何版本。 */
    data object NoRelease : UpdateResult
    data class Failed(val message: String) : UpdateResult
}

data class UpdateInfo(
    val version: String,
    val notes: String,
    val pageUrl: String,
    /** 有 APK 资产时给直链，否则为 null（只能引导到发布页）。 */
    val downloadUrl: String?,
    val source: String,
) {
    val hasDownload: Boolean get() = !downloadUrl.isNullOrBlank()
}

/**
 * 版本更新检查：先问 GitHub，再问 Gitee（国内网络下 GitHub API 常被墙）。
 *
 * 只读公开 API，不需要 token。
 */
object UpdateChecker {

    const val GITHUB_REPO = "Foxelf-Studio/WBCheckin"
    const val GITEE_REPO = "Foxelf-Studio/WBCheckin"

    private const val UA =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/152.0.0.0 Safari/537.36"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", UA)
                        .header("Accept", "application/json")
                        .build()
                )
            }
            .build()
    }

    /**
     * 返回比 [currentVersion] 更新的版本；已是最新返回 [UpdateResult.UpToDate]。
     *
     * 两个源并行请求：GitHub 在国内网络下经常很慢，串行会让启动多等几十秒。
     */
    suspend fun check(currentVersion: String): UpdateResult = coroutineScope {
        val githubDeferred = async(Dispatchers.IO) { runCatching { fetchGitHub() } }
        val giteeDeferred = async(Dispatchers.IO) { runCatching { fetchGitee() } }
        val github = githubDeferred.await()
        val gitee = giteeDeferred.await()

        val candidates = listOfNotNull(github.getOrNull(), gitee.getOrNull())
        val newest = candidates.maxWithOrNull { a, b -> compareVersions(a.version, b.version) }
        if (newest != null && isNewer(newest.version, currentVersion)) {
            return@coroutineScope UpdateResult.Available(newest)
        }
        if (newest != null) return@coroutineScope UpdateResult.UpToDate

        // 两个源都失败：优先把 GitHub 的错误抛出来（更常见的是网络不可达）。
        val error = github.exceptionOrNull() ?: gitee.exceptionOrNull()
        if (error is NoReleaseException) return@coroutineScope UpdateResult.NoRelease
        UpdateResult.Failed(error?.message ?: "检查更新失败")
    }

    private fun fetchGitHub(): UpdateInfo {
        val body = get("https://api.github.com/repos/$GITHUB_REPO/releases/latest")
            ?: throw NoReleaseException()
        val json = JSONObject(body)
        val tag = json.str("tag_name").ifBlank { json.str("name") }
        val assets = json.optJSONArray("assets")
        val apkUrl = (0 until (assets?.length() ?: 0))
            .mapNotNull { assets?.optJSONObject(it) }
            .firstOrNull { it.str("name").endsWith(".apk", true) }
            ?.str("browser_download_url")
        return UpdateInfo(
            version = tag,
            notes = json.str("body").take(600),
            pageUrl = json.str("html_url").ifBlank { "https://github.com/$GITHUB_REPO/releases" },
            downloadUrl = apkUrl?.takeIf { it.isNotBlank() },
            source = "GitHub",
        )
    }

    private fun fetchGitee(): UpdateInfo {
        val body = get("https://gitee.com/api/v5/repos/$GITEE_REPO/releases/latest")
            ?: throw NoReleaseException()
        val json = JSONObject(body)
        val tag = json.str("tag_name").ifBlank { json.str("name") }
        val assets = json.optJSONArray("assets")
        val apkUrl = (0 until (assets?.length() ?: 0))
            .mapNotNull { assets?.optJSONObject(it) }
            .firstOrNull { it.str("name").endsWith(".apk", true) }
            ?.str("browser_download_url")
        return UpdateInfo(
            version = tag,
            notes = json.str("body").take(600),
            // Gitee 的 /releases/tag/<tag> 会 302 到源码归档页，用列表页更稳。
            pageUrl = "https://gitee.com/$GITEE_REPO/releases",
            downloadUrl = apkUrl?.takeIf { it.isNotBlank() },
            source = "Gitee",
        )
    }

    /** 返回 body；404 视为「还没有发布版本」。 */
    private fun get(url: String): String? {
        val request = Request.Builder().url(url).get().build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
            return response.body?.string()
        }
    }

    private class NoReleaseException : Exception("仓库还没有发布版本")

    // ---------------------------------------------------------------------
    // 版本号比较
    // ---------------------------------------------------------------------

    fun encode(info: UpdateInfo): String = JSONObject().apply {
        put("version", info.version)
        put("notes", info.notes)
        put("pageUrl", info.pageUrl)
        put("downloadUrl", info.downloadUrl ?: "")
        put("source", info.source)
    }.toString()

    fun decode(raw: String): UpdateInfo? {
        if (raw.isBlank()) return null
        return runCatching {
            val json = JSONObject(raw)
            val version = json.str("version")
            if (version.isBlank()) return null
            UpdateInfo(
                version = version,
                notes = json.str("notes"),
                pageUrl = json.str("pageUrl"),
                downloadUrl = json.str("downloadUrl").takeIf { it.isNotBlank() },
                source = json.str("source"),
            )
        }.getOrNull()
    }

    fun parseVersion(raw: String): List<Int> {
        val digits = raw.trim().removePrefix("v").removePrefix("V")
        return digits.split('.', '-', '+', '_')
            .map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            .ifEmpty { listOf(0) }
    }

    fun compareVersions(a: String, b: String): Int {
        val x = parseVersion(a)
        val y = parseVersion(b)
        val size = maxOf(x.size, y.size)
        for (i in 0 until size) {
            val p = x.getOrElse(i) { 0 }
            val q = y.getOrElse(i) { 0 }
            if (p != q) return p.compareTo(q)
        }
        return 0
    }

    fun isNewer(candidate: String, current: String): Boolean =
        compareVersions(candidate, current) > 0
}
