package foxelf.workbuddy.checkin.net

import foxelf.workbuddy.checkin.data.ImportSummary
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import kotlin.concurrent.thread

/**
 * 手表上的极简 HTTP 服务：让手机浏览器打开一个局域网页面，把备份 JSON
 * 传进手表，或把手表里的账号导出成 JSON 下载。
 *
 * 之所以不用系统文件选择器：Wear OS 没有可靠的文档 UI，手机中转是手表上
 * 唯一顺畅的导入路径。
 */
class ImportServer(
    private val onImport: (String) -> ImportSummary,
    private val exportJson: () -> String,
    private val accountCount: () -> Int,
    private val startPort: Int = 8765,
) {

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var running = false

    var port: Int = startPort
        private set

    val isRunning: Boolean get() = running

    fun start(): Boolean {
        if (running) return true
        for (candidate in startPort until startPort + 8) {
            try {
                serverSocket = ServerSocket(candidate).apply { reuseAddress = true }
                port = candidate
                break
            } catch (_: Exception) {
                // 端口被占用，试下一个
            }
        }
        val socket = serverSocket ?: return false
        running = true
        thread(name = "wb-import-server", isDaemon = true) {
            while (running) {
                val client = try {
                    socket.accept()
                } catch (_: SocketException) {
                    break
                } catch (_: Exception) {
                    continue
                }
                runCatching { handle(client) }
                runCatching { client.close() }
            }
        }
        return true
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun url(): String = "http://${localIpv4() ?: "127.0.0.1"}:$port/"

    // ---------------------------------------------------------------------

    private fun handle(client: Socket) {
        client.soTimeout = 15_000
        val input = client.getInputStream()

        // 头部按字节读到空行为止：备份里常有中文，不能按字符数读 body。
        val headerBytes = java.io.ByteArrayOutputStream()
        var tail = 0
        while (headerBytes.size() < 16 * 1024) {
            val byte = input.read()
            if (byte == -1) break
            headerBytes.write(byte)
            tail = (tail shl 8) or byte
            if (tail == 0x0D0A0D0A) break
        }
        val headerText = headerBytes.toString("UTF-8")
        val lines = headerText.split("\r\n")
        val requestLine = lines.firstOrNull().orEmpty()
        val parts = requestLine.split(' ')
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val path = parts[1].substringBefore('?')

        val contentLength = lines.drop(1)
            .firstOrNull { it.lowercase().startsWith("content-length:") }
            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0

        when {
            method == "GET" && (path == "/" || path == "/index.html") ->
                respond(client, "200 OK", "text/html; charset=utf-8", page())

            method == "GET" && path == "/export" ->
                respond(
                    client,
                    "200 OK",
                    "application/json; charset=utf-8",
                    exportJson(),
                    extraHeaders = mapOf(
                        "Content-Disposition" to "attachment; filename=\"wb-accounts.json\""
                    ),
                )

            method == "POST" && path == "/import" -> {
                val body = readBody(input, contentLength)
                val result = runCatching { onImport(body.trim()) }
                val json = result.map { summary ->
                    """{"ok":true,"imported":${summary.imported},"overwritten":${summary.overwritten},"skipped":${summary.skipped}}"""
                }.getOrElse { error ->
                    """{"ok":false,"error":${quote(error.message ?: "导入失败")}}"""
                }
                respond(client, "200 OK", "application/json; charset=utf-8", json)
            }

            else -> respond(client, "404 Not Found", "text/plain; charset=utf-8", "Not Found")
        }
    }

    private fun readBody(input: java.io.InputStream, length: Int): String {
        if (length <= 0) return ""
        val buffer = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(buffer, read, length - read)
            if (count <= 0) break
            read += count
        }
        return String(buffer, 0, read, Charsets.UTF_8)
    }

    private fun respond(
        client: Socket,
        status: String,
        contentType: String,
        body: String,
        extraHeaders: Map<String, String> = emptyMap(),
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = StringBuilder()
        headers.append("HTTP/1.1 ").append(status).append("\r\n")
        headers.append("Content-Type: ").append(contentType).append("\r\n")
        headers.append("Content-Length: ").append(bytes.size).append("\r\n")
        headers.append("Cache-Control: no-store\r\n")
        headers.append("Connection: close\r\n")
        extraHeaders.forEach { (key, value) ->
            headers.append(key).append(": ").append(value).append("\r\n")
        }
        headers.append("\r\n")
        val out: OutputStream = client.getOutputStream()
        out.write(headers.toString().toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun quote(text: String): String {
        val escaped = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
        return "\"$escaped\""
    }

    private fun page(): String {
        val count = accountCount()
        return """
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>WB 签到 · 导入备份</title>
<style>
  :root { color-scheme: dark; }
  * { box-sizing: border-box; }
  body { margin:0; padding:24px 18px 48px; background:#0B120F; color:#E1E9E3;
         font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC",sans-serif; }
  .wrap { max-width:520px; margin:0 auto; }
  h1 { font-size:20px; margin:0 0 4px; color:#3EDC9B; }
  p.sub { margin:0 0 22px; color:#9FB0A7; font-size:13px; line-height:1.6; }
  .card { background:#15201B; border:1px solid #26332C; border-radius:16px; padding:18px; margin-bottom:16px; }
  .card h2 { font-size:14px; margin:0 0 10px; color:#BFC9C2; font-weight:600; }
  input[type=file] { width:100%; padding:12px; border-radius:12px; border:1px dashed #3A4A42;
                     background:#101815; color:#CFE3D7; font-size:14px; }
  button { width:100%; margin-top:12px; padding:14px; border:0; border-radius:999px;
           background:#3EDC9B; color:#00382A; font-size:15px; font-weight:700; }
  button:disabled { opacity:.5; }
  a.btn { display:block; text-align:center; padding:14px; border-radius:999px;
          background:#1E2C25; color:#9CF3CE; text-decoration:none; font-size:15px; font-weight:600; }
  .hint { font-size:12px; color:#7E8F86; margin-top:10px; line-height:1.6; }
  #out { margin-top:14px; font-size:13px; line-height:1.6; white-space:pre-wrap; }
  .ok { color:#3EDC9B; } .err { color:#FFB4AB; }
  .badge { display:inline-block; padding:2px 10px; border-radius:999px; background:#1E2C25;
           color:#9CF3CE; font-size:12px; }
</style>
</head>
<body>
<div class="wrap">
  <h1>WB 签到 · 备份导入</h1>
  <p class="sub">把 workbuddy-switch 导出的 JSON 备份传到手表。当前手表里已有
     <span class="badge">$count 个账号</span></p>

  <div class="card">
    <h2>导入备份</h2>
    <input id="file" type="file" accept=".json,application/json">
    <button id="send">上传并导入</button>
    <div class="hint">支持原项目导出的 JSON 数组，同 uid 账号会覆盖，缺少 token 的记录自动跳过。</div>
    <div id="out"></div>
  </div>

  <div class="card">
    <h2>导出备份</h2>
    <a class="btn" href="/export">下载当前账号 JSON</a>
    <div class="hint">下载后可再导入原项目 workbuddy-switch。</div>
  </div>
</div>
<script>
  const out = document.getElementById('out');
  const btn = document.getElementById('send');
  btn.addEventListener('click', async () => {
    const file = document.getElementById('file').files[0];
    if (!file) { out.className = 'err'; out.textContent = '请先选择 JSON 文件'; return; }
    btn.disabled = true;
    out.className = ''; out.textContent = '正在上传…';
    try {
      const text = await file.text();
      const resp = await fetch('/import', { method: 'POST', body: text,
        headers: { 'Content-Type': 'application/json' } });
      const data = await resp.json();
      if (data.ok) {
        out.className = 'ok';
        out.textContent = '导入完成：新增 ' + data.imported + ' 个，覆盖 ' + data.overwritten +
          ' 个，跳过 ' + data.skipped + ' 个。\n请回到手表查看账号列表。';
      } else {
        out.className = 'err';
        out.textContent = '导入失败：' + data.error;
      }
    } catch (e) {
      out.className = 'err';
      out.textContent = '上传失败：' + e;
    } finally {
      btn.disabled = false;
    }
  });
</script>
</body>
</html>
""".trimIndent()
    }

    companion object {
        /** 取局域网 IPv4（优先 wlan）。 */
        fun localIpv4(): String? {
            return runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces().toList()
                val candidates = interfaces.filter { it.isUp && !it.isLoopback }
                val ordered = candidates.sortedByDescending { it.name.startsWith("wlan") }
                ordered.firstNotNullOfOrNull { nif ->
                    nif.inetAddresses.toList()
                        .filterIsInstance<Inet4Address>()
                        .firstOrNull { it.isSiteLocalAddress }
                        ?.hostAddress
                }
            }.getOrNull()
        }
    }
}
