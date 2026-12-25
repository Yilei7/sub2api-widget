package top.chanceapi.widget

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.URL
import java.net.URLEncoder

data class Window(
    val usedPercent: Double?,
    val resetIn: String,
    val stale: Boolean = false,
    val windowMinutes: Int? = null,
    val resetAt: String? = null
)

data class GrokLimit(val kind: String, val model: String, val used: Double?, val limit: Double?, val remaining: Double?, val observedAt: String? = null, val usedPercent: Double? = null, val resetIn: String? = null)
data class GrokBilling(val periodType: String?, val periodStart: String?, val periodEnd: String?, val updatedAt: String?, val monthlyLimit: Double?, val monthlyUsed: Double?, val usagePercent: Double? = null)
data class QuotaWindow(
    val key: String,
    val label: String,
    val usedPercent: Double?,
    val remainingPercent: Double?,
    val resetAt: String? = null,
    val windowMinutes: Int? = null
)
data class QuotaBalance(val amount: Double?, val currency: String?, val available: Double? = null)
data class AccountQuota(
    val available: Boolean,
    val source: String?,
    val observedAt: String?,
    val stale: Boolean,
    val windows: List<QuotaWindow> = emptyList(),
    val balances: List<QuotaBalance> = emptyList(),
    val unavailableReason: String? = null
)

data class Account(
    val name: String,
    val short: String,
    val h5: Window?,
    val d7: Window?,
    val id: Long? = null,
    val platform: String? = null,
    val quotaSnapshotAt: String? = null,
    val grokLimits: List<GrokLimit> = emptyList(),
    val grokBilling: GrokBilling? = null,
    val quota: AccountQuota? = null
) {
    val key: String get() = id?.toString() ?: "$name|$short"
}

data class WidgetGroup(
    val id: Long,
    val name: String,
    val platform: String? = null,
    val accountCount: Int = 0
)

sealed class FetchResult {
    data class Success(val accounts: List<Account>, val group: WidgetGroup? = null) : FetchResult()
    data class HttpError(val code: Int) : FetchResult()
    object AuthError : FetchResult()
    object NetworkError : FetchResult()
    object ParseError : FetchResult()
    object InvalidUrl : FetchResult()
    object Unconfigured : FetchResult()
}

sealed class GroupsResult {
    data class Success(val groups: List<WidgetGroup>) : GroupsResult()
    data class Failure(val error: FetchResult) : GroupsResult()
}

object Api {
    fun fetch(url: String, token: String): FetchResult = fetch(url, token, null)

    fun fetch(url: String, token: String, groupId: Long?): FetchResult {
        if (url.isBlank() || token.isBlank()) return FetchResult.Unconfigured
        if (!url.startsWith("https://", ignoreCase = true)) return FetchResult.InvalidUrl
        val target = try { buildUrl(url, token, groupId) } catch (_: Exception) { return FetchResult.InvalidUrl }
        val conn: HttpURLConnection = try { URL(target).openConnection() as HttpURLConnection }
        catch (_: MalformedURLException) { return FetchResult.InvalidUrl }
        catch (_: Exception) { return FetchResult.NetworkError }
        conn.instanceFollowRedirects = false
        conn.requestMethod = "GET"; conn.connectTimeout = 10000; conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/json")
        return try {
            val code = conn.responseCode
            when {
                code == 401 || code == 403 -> FetchResult.AuthError
                code != 200 -> FetchResult.HttpError(code)
                else -> {
                    val parsed = parseBody(conn.inputStream.bufferedReader().use(BufferedReader::readText), groupId)
                    FetchResult.Success(parsed.first, parsed.second)
                }
            }
        } catch (_: JSONException) { FetchResult.ParseError }
        catch (_: Exception) { FetchResult.NetworkError }
        finally { conn.disconnect() }
    }

    fun fetchGroups(url: String, token: String): GroupsResult {
        if (url.isBlank() || token.isBlank()) return GroupsResult.Failure(FetchResult.Unconfigured)
        if (!url.startsWith("https://", ignoreCase = true)) return GroupsResult.Failure(FetchResult.InvalidUrl)
        val target = try { buildGroupsUrl(url, token) } catch (_: Exception) { return GroupsResult.Failure(FetchResult.InvalidUrl) }
        val conn = try { URL(target).openConnection() as HttpURLConnection } catch (_: Exception) { return GroupsResult.Failure(FetchResult.NetworkError) }
        conn.instanceFollowRedirects = false; conn.requestMethod = "GET"; conn.connectTimeout = 10000; conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/json")
        return try {
            val code = conn.responseCode
            if (code == 401 || code == 403) GroupsResult.Failure(FetchResult.AuthError)
            else if (code != 200) GroupsResult.Failure(FetchResult.HttpError(code))
            else GroupsResult.Success(parseGroups(conn.inputStream.bufferedReader().use(BufferedReader::readText)))
        } catch (_: JSONException) { GroupsResult.Failure(FetchResult.ParseError) }
        catch (_: Exception) { GroupsResult.Failure(FetchResult.NetworkError) }
        finally { conn.disconnect() }
    }

    internal fun buildUrl(url: String, token: String, groupId: Long?): String = appendParams(stripParams(url), token, groupId)
    internal fun buildGroupsUrl(url: String, token: String): String {
        val u = URL(stripParams(url)); val basePath = u.path.trimEnd('/').substringBeforeLast('/', "")
        val path = (if (basePath.isBlank()) "" else basePath) + "/groups"
        val kept = u.query?.let { "?$it" } ?: ""
        return appendParams(URL(u.protocol, u.host, u.port, path).toString() + kept, token, null)
    }
    private fun stripParams(url: String): String {
        val u = URL(url); val kept = u.query?.split('&')?.filter { val k = java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8"); k != "token" && k != "group_id" }?.joinToString("&")
        return URL(u.protocol, u.host, u.port, u.path + (if (kept.isNullOrBlank()) "" else "?$kept")).toString()
    }
    private fun appendParams(url: String, token: String, groupId: Long?): String {
        val sep = if (url.contains("?")) "&" else "?"
        return url + sep + "token=" + URLEncoder.encode(token, "UTF-8") + (groupId?.let { "&group_id=$it" } ?: "")
    }

    internal fun parseBody(body: String, requestedGroupId: Long?): Pair<List<Account>, WidgetGroup?> {
        val root = JSONObject(body); val arr = root.optJSONArray("accounts") ?: throw JSONException("accounts missing")
        val groupObj = root.optJSONObject("group")
        val group = groupObj?.let { parseGroup(it) }
        if (requestedGroupId != null && group?.id != requestedGroupId) throw JSONException("group mismatch")
        return withUniqueShorts(parseArray(arr)) to group
    }
    internal fun parseGroups(body: String): List<WidgetGroup> {
        val arr = JSONObject(body).optJSONArray("groups") ?: throw JSONException("groups missing")
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseGroup) }
    }
    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun JSONObject.numberOrNull(key: String): Double? = optDouble(key).takeIf { it.isFinite() }

    private fun parseGroup(o: JSONObject): WidgetGroup {
        val id = o.getLong("id")
        if (id <= 0L) throw JSONException("invalid group id")
        return WidgetGroup(id, o.stringOrNull("name") ?: "分组 $id", o.stringOrNull("platform"),
            o.optInt("account_count", 0))
    }

    private fun withUniqueShorts(accounts: List<Account>): List<Account> {
        val counts = accounts.groupingBy { it.short }.eachCount()
        val used = counts.keys.toMutableSet()
        return accounts.map { a ->
            if (counts[a.short] == 1) return@map a
            val tail = a.name.substringAfterLast('_').takeIf { it.isNotBlank() && it != a.name }
                ?: a.name.takeLast(4)
            val base = "${a.short}·$tail"
            var candidate = base
            var i = 2
            while (!used.add(candidate)) candidate = "$base(${i++})"
            a.copy(short = candidate)
        }
    }

    private fun parseArray(arr: JSONArray): List<Account> =
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseAccount) }

    private fun parseAccount(a: JSONObject): Account {
        val name = a.stringOrNull("name") ?: "账号"
        return Account(name, a.stringOrNull("short") ?: name.substringBefore('_').take(12),
            window(a.optJSONObject("h5")), window(a.optJSONObject("d7")),
            a.optLong("id").takeIf { it > 0 }, a.stringOrNull("platform"), a.stringOrNull("quota_snapshot_at"),
            parseGrokLimits(a.optJSONArray("limits")), parseGrokBilling(a.optJSONObject("billing_period")),
            parseQuota(a.optJSONObject("quota")))
    }

    private fun parseGrokLimits(a: JSONArray?): List<GrokLimit> = if (a == null) emptyList() else
        (0 until a.length()).mapNotNull { i ->
            a.optJSONObject(i)?.let {
                GrokLimit(it.optString("kind"), it.optString("model"), it.numberOrNull("used"),
                    it.numberOrNull("limit"), it.numberOrNull("remaining"), it.stringOrNull("observed_at"),
                    it.numberOrNull("used_percent") ?: it.numberOrNull("usedPercentage"),
                    it.stringOrNull("reset_in") ?: it.stringOrNull("resetIn"))
            }
        }

    private fun parseGrokBilling(o: JSONObject?): GrokBilling? = o?.let {
        GrokBilling(it.stringOrNull("period_type"), it.stringOrNull("period_start"),
            it.stringOrNull("period_end"), it.stringOrNull("updated_at"),
            it.numberOrNull("monthly_limit"), it.numberOrNull("monthly_used"),
            it.numberOrNull("usage_percent")?.takeIf { percent -> percent in 0.0..100.0 })
    }

    private fun window(o: JSONObject?): Window? = o?.let {
        Window(it.numberOrNull("used_percent"), it.stringOrNull("reset_in").orEmpty(),
            it.optBoolean("stale", false), it.optInt("window_minutes", -1).takeIf { minutes -> minutes >= 0 },
            it.stringOrNull("reset_at"))
    }

    private fun parseQuota(o: JSONObject?): AccountQuota? = o?.let { q ->
        val windows = q.optJSONArray("windows")?.let { arr -> (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { w -> QuotaWindow(
                w.stringOrNull("key") ?: "window", w.stringOrNull("label") ?: "额度",
                w.numberOrNull("used_percent"), w.numberOrNull("remaining_percent"),
                w.stringOrNull("reset_at"), w.optInt("window_minutes", -1).takeIf { it >= 0 })
            }
        } } ?: emptyList()
        val balances = q.optJSONArray("balances")?.let { arr -> (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { b -> QuotaBalance(
                b.numberOrNull("amount") ?: b.numberOrNull("balance"),
                b.stringOrNull("currency"), b.numberOrNull("available"))
            }
        } } ?: emptyList()
        AccountQuota(q.optBoolean("available", false), q.stringOrNull("source"),
            q.stringOrNull("observed_at"), q.optBoolean("stale", false), windows, balances,
            q.stringOrNull("unavailable_reason"))
    }

    fun accountsToJson(accounts: List<Account>): String {
        val result = JSONArray()
        accounts.forEach { a ->
            val o = JSONObject().put("name", a.name).put("short", a.short)
            a.id?.let { o.put("id", it) }
            o.put("platform", a.platform).put("quota_snapshot_at", a.quotaSnapshotAt)
            if (a.grokLimits.isNotEmpty()) {
                o.put("limits", JSONArray().apply {
                    a.grokLimits.forEach { l -> put(JSONObject().put("kind", l.kind).put("model", l.model)
                        .put("used", l.used).put("limit", l.limit).put("remaining", l.remaining)
                        .put("observed_at", l.observedAt).put("used_percent", l.usedPercent).put("reset_in", l.resetIn)) }
                })
            }
            a.quota?.let { q ->
                val qo = JSONObject().put("available", q.available).put("source", q.source)
                    .put("observed_at", q.observedAt).put("stale", q.stale)
                    .put("unavailable_reason", q.unavailableReason)
                qo.put("windows", JSONArray().apply { q.windows.forEach { w -> put(JSONObject()
                    .put("key", w.key).put("label", w.label).put("used_percent", w.usedPercent)
                    .put("remaining_percent", w.remainingPercent).put("reset_at", w.resetAt)
                    .put("window_minutes", w.windowMinutes)) } })
                qo.put("balances", JSONArray().apply { q.balances.forEach { b -> put(JSONObject()
                    .put("amount", b.amount).put("currency", b.currency).put("available", b.available)) } })
                o.put("quota", qo)
            }
            a.grokBilling?.let { b -> o.put("billing_period", JSONObject().put("period_type", b.periodType)
                .put("period_start", b.periodStart).put("period_end", b.periodEnd).put("updated_at", b.updatedAt)
                .put("monthly_limit", b.monthlyLimit).put("monthly_used", b.monthlyUsed)
                .put("usage_percent", b.usagePercent)) }
            a.h5?.let { o.put("h5", windowToJson(it)) }
            a.d7?.let { o.put("d7", windowToJson(it)) }
            result.put(o)
        }
        return result.toString()
    }

    private fun windowToJson(w: Window) = JSONObject().put("used_percent", w.usedPercent)
        .put("reset_in", w.resetIn).put("stale", w.stale).put("reset_at", w.resetAt)
        .apply { w.windowMinutes?.let { put("window_minutes", it) } }

    fun accountsFromJson(json: String): List<Account>? = try { parseArray(JSONArray(json)) }
    catch (_: JSONException) { null }

    fun cachedAccounts(context: Context): List<Account> { val snap = Prefs.readSnapshot(context) ?: return emptyList(); return accountsFromJson(snap.accountsJson) ?: emptyList() }
}
