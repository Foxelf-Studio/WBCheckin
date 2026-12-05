package foxelf.workbuddy.checkin.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `parses versions with prefix and suffixes`() {
        assertEquals(listOf(1, 2, 3), UpdateChecker.parseVersion("v1.2.3"))
        assertEquals(listOf(1, 2, 3), UpdateChecker.parseVersion("V1.2.3"))
        assertEquals(listOf(1, 2), UpdateChecker.parseVersion("1.2"))
        // 预发布/构建元数据不参与比较：2.0.0-rc1、2.0.0+build7 都等价于 2.0.0
        assertFalse(UpdateChecker.isNewer("2.0.0-rc1", "2.0.0"))
        assertFalse(UpdateChecker.isNewer("1.0.0+build7", "1.0.0"))
    }

    @Test
    fun `compares numerically not lexically`() {
        // 字符串比较会把 "1.10.0" 排在 "1.9.0" 前面，这里必须是数字比较
        assertTrue(UpdateChecker.isNewer("1.10.0", "1.9.0"))
        assertFalse(UpdateChecker.isNewer("1.9.0", "1.10.0"))
    }

    @Test
    fun `detects newer patch minor and major`() {
        assertTrue(UpdateChecker.isNewer("1.0.3", "1.0.2"))
        assertTrue(UpdateChecker.isNewer("1.1.0", "1.0.9"))
        assertTrue(UpdateChecker.isNewer("2.0.0", "1.99.99"))
        assertFalse(UpdateChecker.isNewer("1.0.2", "1.0.2"))
        assertFalse(UpdateChecker.isNewer("1.0.1", "1.0.2"))
    }

    @Test
    fun `handles v prefix on both sides and missing segments`() {
        assertTrue(UpdateChecker.isNewer("v1.0.3", "1.0.2"))
        assertTrue(UpdateChecker.isNewer("1.0.3", "v1.0.2"))
        assertFalse(UpdateChecker.isNewer("1.0", "1.0.0"))
        assertTrue(UpdateChecker.isNewer("1.0.1", "1.0"))
    }

    @Test
    fun `compare returns ordering`() {
        assertEquals(0, UpdateChecker.compareVersions("1.2.3", "v1.2.3"))
        assertTrue(UpdateChecker.compareVersions("1.2.4", "1.2.3") > 0)
        assertTrue(UpdateChecker.compareVersions("1.2.2", "1.2.3") < 0)
    }
}
