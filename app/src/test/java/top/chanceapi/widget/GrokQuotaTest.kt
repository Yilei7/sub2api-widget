package top.chanceapi.widget

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class GrokQuotaTest {
    private val now = Instant.parse("2026-12-25T07:30:00Z")

    private fun account(percentageField: String = ""): Account = Api.parseBody("""{
      "group":{"id":21,"name":"Grok"},"accounts":[{
        "id":56,"name":"SuperGrok","platform":"grok",
        "billing_period":{"period_type":"weekly","period_start":"2026-12-24T05:03:38.292505+00:00",
          "period_end":"2026-12-31T05:03:38.292505+00:00","monthly_limit":0,"monthly_used":0$percentageField},
        "d7":{"used_percent":null,"reset_at":null,"window_minutes":null,"stale":false},
        "limits":[{"kind":"requests","used":0,"limit":8300,"remaining":8300,"observed_at":"2026-09-20T16:55:32Z"}]
      }]}""", 21L).first.single()

    @Test fun productionSnapshotWithoutPercentageDoesNotShowRateLimitZeroAsWeeklyQuota() {
        val a = account()
        assertEquals(0.0, a.grokLimits.single().used)
        assertNull(GrokQuota.window(a.grokBilling, now)!!.usedPercent)
    }

    @Test fun weeklyPercentageAndResetMatchWebAndSurviveCache() {
        val a = account(",\"usage_percent\":4")
        val cached = Api.accountsFromJson(Api.accountsToJson(listOf(a)))!!.single()
        val window = GrokQuota.window(cached.grokBilling, now)!!
        assertEquals(4.0, window.usedPercent)
        assertEquals(10080, window.windowMinutes)
        assertEquals("5d21h", window.resetIn)
    }

    @Test fun measuredZeroIsValidButExpiredOrInvalidPercentageIsNot() {
        val a = account(",\"usage_percent\":0")
        assertEquals(0.0, GrokQuota.window(a.grokBilling, now)!!.usedPercent)
        val expired = GrokQuota.window(a.grokBilling, Instant.parse("2026-12-31T05:04:00Z"))!!
        assertTrue(expired.stale)
        assertNull(expired.usedPercent)
        assertNull(GrokQuota.window(account(",\"usage_percent\":-1").grokBilling, now)!!.usedPercent)
    }
}
