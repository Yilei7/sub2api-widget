package top.chanceapi.widget

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ResetTextTest {
    private val now = Instant.parse("2026-12-25T12:00:00Z")

    @Test
    fun usesResetAtWhenAvailable() {
        assertEquals("5天1小时", ResetText.left("2026-12-30T13:30:00Z", "旧的文本", now))
        assertEquals("3小时20分", ResetText.left("2026-12-25T15:20:00Z", null, now))
        assertEquals("45分", ResetText.left("2026-12-25T12:45:00Z", null, now))
        assertEquals("<1分", ResetText.left("2026-12-25T12:00:30Z", null, now))
    }

    @Test
    fun reportsResetWhenTimeHasPassed() {
        assertEquals("已重置", ResetText.left("2026-12-25T11:59:00Z", "3小时", now))
    }

    @Test
    fun fallsBackToResetInWhenResetAtMissingOrInvalid() {
        assertEquals("2小时5分", ResetText.left(null, "2小时5分", now))
        assertEquals("2小时5分", ResetText.left("", "2小时5分", now))
        assertEquals("2小时5分", ResetText.left("不是时间", "2小时5分", now))
        assertEquals("—", ResetText.left(null, null, now))
        assertEquals("—", ResetText.left(null, " ", now))
    }
}
