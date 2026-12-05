package foxelf.workbuddy.checkin.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 备份兼容性测试：样本结构取自原项目 workbuddy-switch 的导出字段
 * （id / uid / nickname / email / access_token / refresh_token / domain / variant ...）。
 */
class BackupCodecTest {

    private fun account(
        id: String = "",
        uid: String = "",
        nickname: String = "小明",
        token: String = "at-1",
        note: String? = null,
    ): JSONObject = JSONObject().apply {
        if (id.isNotEmpty()) put("id", id)
        if (uid.isNotEmpty()) put("uid", uid)
        put("nickname", nickname)
        put("email", "user@example.com")
        put("access_token", token)
        put("refresh_token", "rt-1")
        put("token_type", "Bearer")
        put("domain", "www.codebuddy.cn")
        put("variant", "cn")
        put("expiresAt", 1767225600000L)
        put("refreshExpiresAt", 1769904000000L)
        put("auth_raw", JSONObject().put("accessToken", token))
        put("profile_raw", JSONObject().put("uid", uid))
        put("createdAt", 1764547200000L)
        if (note != null) put("note", note)
    }

    @Test
    fun `parse accepts the original array export`() {
        val text = "[${account(id = "a1", uid = "u1")}, ${account(id = "a2", uid = "u2")}]"
        val parsed = BackupCodec.parse(text)
        assertEquals(2, parsed.size)
        assertEquals("u1", parsed[0].optString("uid"))
        assertEquals("www.codebuddy.cn", parsed[1].optString("domain"))
    }

    @Test
    fun `parse accepts wrapped accounts object`() {
        val text = """{"accounts":[${account(uid = "u1")}]}"""
        assertEquals(1, BackupCodec.parse(text).size)
    }

    @Test
    fun `parse rejects non array payload`() {
        assertTrue(runCatching { BackupCodec.parse("""{"foo":1}""") }.isFailure)
        assertTrue(runCatching { BackupCodec.parse("not json") }.isFailure)
        assertTrue(runCatching { BackupCodec.parse("   ") }.isFailure)
    }

    @Test
    fun `merge appends new accounts and counts them`() {
        val (accounts, summary) = BackupCodec.merge(
            emptyList(),
            listOf(account(uid = "u1"), account(uid = "u2")),
        )
        assertEquals(2, accounts.size)
        assertEquals(2, summary.imported)
        assertEquals(0, summary.overwritten)
        assertEquals(0, summary.skipped)
        assertTrue(accounts.all { it.optString("id").isNotBlank() })
    }

    @Test
    fun `merge overwrites same uid and keeps local id and note`() {
        val local = account(id = "local-id", uid = "u1", nickname = "旧名字", note = "本地备注")
        val incoming = account(uid = "u1", nickname = "新名字")

        val (accounts, summary) = BackupCodec.merge(listOf(local), listOf(incoming))

        assertEquals(1, accounts.size)
        assertEquals(1, summary.overwritten)
        assertEquals("local-id", accounts[0].optString("id"))
        assertEquals("新名字", accounts[0].optString("nickname"))
        assertEquals("本地备注", accounts[0].optString("note"))
    }

    @Test
    fun `merge keeps imported note when backup carries one`() {
        val local = account(id = "local-id", uid = "u1", note = "本地备注")
        val incoming = account(uid = "u1", note = "备份备注")
        val (accounts, _) = BackupCodec.merge(listOf(local), listOf(incoming))
        assertEquals("备份备注", accounts[0].optString("note"))
    }

    @Test
    fun `merge skips records without usable token`() {
        val noToken = JSONObject().put("uid", "u9").put("nickname", "缺 token")
        val envelope = JSONObject()
            .put("uid", "u10")
            .put("access_token", JSONObject().put("\$wbEncrypted", true).put("envelope", "x"))
        val (accounts, summary) = BackupCodec.merge(emptyList(), listOf(noToken, envelope))
        assertEquals(0, accounts.size)
        assertEquals(2, summary.skipped)
    }

    @Test
    fun `merge deduplicates duplicate uids inside one file`() {
        val (accounts, summary) = BackupCodec.merge(
            emptyList(),
            listOf(account(id = "f1", uid = "u9", nickname = "第一个"), account(id = "f2", uid = "u9", nickname = "第二个")),
        )
        assertEquals(1, accounts.size)
        assertEquals(1, summary.overwritten)
        assertEquals("第二个", accounts[0].optString("nickname"))
    }

    @Test
    fun `export round trips through parse and merge`() {
        val source = listOf(account(id = "a1", uid = "u1"), account(id = "a2", uid = "u2"))
        val text = BackupCodec.export(source)

        val parsed = BackupCodec.parse(text)
        assertEquals(2, parsed.size)
        assertEquals("a1", parsed[0].optString("id"))
        assertEquals("rt-1", parsed[1].optString("refresh_token"))
        assertEquals("cn", parsed[0].optString("variant"))

        val (accounts, summary) = BackupCodec.merge(emptyList(), parsed)
        assertEquals(2, summary.imported)
        assertEquals(2, accounts.size)
    }

    @Test
    fun `account model reads the original field names`() {
        val parsed = BackupCodec.parse("[${account(id = "a1", uid = "u1", nickname = "阿明")}]").first()
        val acc = Account.fromJson(parsed)!!
        assertEquals("a1", acc.id)
        assertEquals("u1", acc.uid)
        assertEquals("阿明", acc.displayName)
        assertEquals(WbVariant.CN, acc.variant)
        assertEquals("at-1", acc.accessToken)
        assertEquals("rt-1", acc.refreshToken)
        assertTrue(acc.expiresAt > 0)
    }

    /**
     * 回归：备份里 `"enterpriseId": null` 这类字段不能让账号被误判成企业版。
     *
     * Android 的 optString 会把 JSON null 变成字符串 "null"，一旦这样，
     * 手表会带 `X-Enterprise-Id: null` 去请求企业配额接口并被网关拒绝，
     * 表现为「电脑上正常、手表说登录失效」。
     */
    @Test
    fun `json null fields are normalized to empty`() {
        val parsed = JSONObject()
            .put("uid", "u-9527")
            .put("access_token", "at")
            .put("email", JSONObject.NULL)
            .put("nickname", JSONObject.NULL)
            .put("enterpriseId", JSONObject.NULL)
            .put("enterpriseName", JSONObject.NULL)
            .put("domain", JSONObject.NULL)
            .put("variant", JSONObject.NULL)
            .put("note", JSONObject.NULL)

        val acc = Account.fromJson(parsed)!!
        assertEquals("", acc.email)
        assertEquals("", acc.nickname)
        assertEquals("", acc.enterpriseId)
        assertEquals("", acc.domain)
        assertEquals("", acc.note)
        assertFalse("null 企业 ID 不得判定为企业账号", acc.isEnterprise)
        assertEquals(WbVariant.CN, acc.variant)
        assertFalse("展示名不得出现 null", acc.displayName.contains("null"))
    }

    @Test
    fun `real enterprise id still marks the account as enterprise`() {
        val parsed = JSONObject()
            .put("uid", "u-ent")
            .put("access_token", "at")
            .put("enterpriseId", "ent-123")
        val acc = Account.fromJson(parsed)!!
        assertTrue(acc.isEnterprise)
        assertEquals("ent-123", acc.enterpriseId)
    }

    @Test
    fun `international account is detected from domain suffix`() {
        val parsed = JSONObject()
            .put("uid", "u-ai")
            .put("access_token", "at")
            .put("domain", "www.workbuddy.ai")
        val acc = Account.fromJson(parsed)!!
        assertEquals(WbVariant.AI, acc.variant)
        assertTrue(!acc.variant.supportsCheckin)
        assertTrue(!acc.variant.supportsTravel)
    }
}
