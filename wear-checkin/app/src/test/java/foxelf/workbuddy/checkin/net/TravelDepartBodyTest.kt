package foxelf.workbuddy.checkin.net

import org.junit.Assert.assertEquals
import org.junit.Test

class TravelDepartBodyTest {

    /**
     * 回归：服务端对 location_id 做严格类型校验，字符串会被 400 invalid request 拒掉。
     * 配置里返回的是数字（如 1），请求体必须保持数字类型。
     */
    @Test
    fun `numeric location id is sent as a number`() {
        val body = departBody("1")
        assertEquals(1L, body.get("location_id"))
        assertEquals("{\"location_id\":1}", body.toString())
    }

    @Test
    fun `non numeric id falls back to string`() {
        val body = departBody("coffee")
        assertEquals("coffee", body.get("location_id"))
    }

    @Test
    fun `whitespace around numeric id is trimmed`() {
        assertEquals(5L, departBody(" 5 ").get("location_id"))
    }
}
