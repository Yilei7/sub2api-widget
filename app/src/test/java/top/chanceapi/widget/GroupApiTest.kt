package top.chanceapi.widget

import org.json.JSONException
import org.junit.Assert.*
import org.junit.Test

class GroupApiTest {
    @Test fun derivesSiblingEndpointPreservingOnlyNonReservedParameters() {
        val base = "https://example.invalid/widget/api/accounts?view=compact&t%6fken=old&group_id=7#fragment"
        assertEquals("https://example.invalid/widget/api/groups?view=compact&token=demo%2Btoken",
            Api.buildGroupsUrl(base, "demo+token"))
        assertEquals("https://example.invalid/widget/api/accounts?view=compact&token=demo%2Btoken&group_id=21",
            Api.buildUrl(base, "demo+token", 21L))
        assertEquals("https://example.invalid/widget/api/accounts?view=compact&token=demo",
            Api.buildUrl(base, "demo", null))
    }

    @Test fun findsAllThreeGroups() {
        val groups = Api.parseGroups("""{"groups":[{"id":7,"name":"绘图月套餐","account_count":2},{"id":20,"name":"GPT","account_count":3},{"id":21,"name":"Grok","account_count":2}]}""")
        assertEquals(listOf(7L, 20L, 21L), groups.map { it.id })
        assertEquals(listOf(2, 3, 2), groups.map { it.accountCount })
    }

    @Test(expected = JSONException::class) fun rejectsCrossGroupResponses() {
        Api.parseBody("""{"group":{"id":20,"name":"GPT"},"accounts":[]}""", 21L)
    }

    @Test fun acceptsAnEmptyAuthorizedGroup() {
        val (accounts, group) = Api.parseBody("""{"group":{"id":20,"name":"GPT"},"accounts":[]}""", 20L)
        assertTrue(accounts.isEmpty())
        assertEquals("GPT", group?.name)
    }

    @Test fun preservesStaleWindowAndActualPeriodAcrossCache() {
        val (accounts, _) = Api.parseBody("""{
          "group":{"id":20,"name":"GPT","platform":"openai"},"accounts":[
            {"id":901,"name":"Demo Codex","platform":"openai","quota_snapshot_at":"2026-12-25T10:30:00+08:00",
             "h5":{"used_percent":null,"window_minutes":0,"stale":true,"reset_at":"2026-12-25T11:00:00+08:00"},
             "d7":{"used_percent":41.0,"window_minutes":43200,"stale":false}},
            {"id":902,"name":"No Snapshot","platform":"openai"}]}""", 20L)
        assertEquals(2, accounts.size)
        val a = accounts.first()
        assertNull(a.h5?.usedPercent)
        assertTrue(a.h5?.stale == true)
        assertEquals(0, a.h5?.windowMinutes)
        assertEquals(43200, a.d7?.windowMinutes)
        assertEquals("2026-12-25T10:30:00+08:00", a.quotaSnapshotAt)
        assertEquals(accounts, Api.accountsFromJson(Api.accountsToJson(accounts)))
    }

    @Test fun keepsGrokQuotaAndBillingSeparateAcrossCache() {
        val (accounts, _) = Api.parseBody("""{
          "group":{"id":21,"name":"Grok","platform":"grok"},"accounts":[
           {"id":903,"name":"Demo Grok","platform":"grok","quota_snapshot_at":null,
            "h5":{"used_percent":null,"window_minutes":null},"d7":null,
            "limits":[{"kind":"requests","model":"demo-model","used":0,"limit":60,"remaining":60,"observed_at":"2026-12-10T00:02:03Z"}],
            "billing_period":{"period_type":"weekly","period_end":"2026-12-30T01:32:35Z","monthly_limit":0,"monthly_used":0}}]}""", 21L)
        val a = accounts.single()
        assertNull(a.quotaSnapshotAt)
        assertNull(a.h5?.usedPercent)
        assertNull(a.h5?.windowMinutes)
        assertEquals(60.0, a.grokLimits.single().limit)
        assertEquals("2026-12-10T00:02:03Z", a.grokLimits.single().observedAt)
        assertEquals("weekly", a.grokBilling?.periodType)
        assertEquals(accounts, Api.accountsFromJson(Api.accountsToJson(accounts)))
    }

    @Test fun legacyEndpointDoesNotNeedGroupOrNewFields() {
        val (accounts, group) = Api.parseBody("""{"accounts":[{"name":"Legacy","h5":{"used_percent":0},"d7":{"used_percent":4}}]}""", null)
        assertNull(group)
        assertEquals(0.0, accounts.single().h5?.usedPercent)
        assertEquals(4.0, accounts.single().d7?.usedPercent)
    }
}
