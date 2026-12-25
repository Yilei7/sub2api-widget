package top.chanceapi.widget

import org.junit.Assert.*
import org.junit.Test

class QuotaApiTest {
    @Test fun parsesAndCachesAnthropicMultipleWindows() {
        val body = """{"group":{"id":30,"name":"Claude"},"accounts":[{"id":1,"name":"Claude A","platform":"anthropic","quota":{"available":true,"source":"extra_snapshot","observed_at":"2026-12-25T08:00:00Z","stale":false,"windows":[{"key":"5h","label":"5 小时","used_percent":4,"remaining_percent":96,"window_minutes":300},{"key":"7d","label":"7 天","used_percent":0,"remaining_percent":100,"window_minutes":10080},{"key":"7d_oi","label":"7d OI","used_percent":12,"remaining_percent":88,"window_minutes":10080}],"balances":[]}}]}"""
        val a = Api.parseBody(body, 30L).first.single()
        assertEquals(3, a.quota?.windows?.size)
        assertEquals(4.0, a.quota?.windows?.first()?.usedPercent)
        assertEquals(0.0, a.quota?.windows?.get(1)?.usedPercent)
        assertEquals(12.0, a.quota?.windows?.get(2)?.usedPercent)
        val cached = Api.accountsFromJson(Api.accountsToJson(listOf(a)))!!.single()
        assertEquals(a.quota, cached.quota)
    }

    @Test fun parsesBalancesAndUnsupportedReason() {
        val body = """{"accounts":[{"id":2,"name":"Kimi","platform":"kimi","quota":{"available":true,"windows":[],"balances":[{"amount":12.5,"currency":"USD","available":12.5}]}},{"id":3,"name":"Key","platform":"api_key","quota":{"available":false,"windows":[],"unavailable_reason":"unsupported_account_type"}}]}"""
        val accounts = Api.parseBody(body, null).first
        assertEquals(12.5, accounts[0].quota?.balances?.single()?.available)
        assertEquals("USD", accounts[0].quota?.balances?.single()?.currency)
        assertEquals("unsupported_account_type", accounts[1].quota?.unavailableReason)
    }

    @Test fun missingQuotaRemainsBackwardCompatible() {
        val a = Api.parseBody("""{"accounts":[{"name":"Old","h5":{"used_percent":0},"d7":{"used_percent":null}}]}""", null).first.single()
        assertNull(a.quota)
        assertEquals(0.0, a.h5?.usedPercent)
    }
}
