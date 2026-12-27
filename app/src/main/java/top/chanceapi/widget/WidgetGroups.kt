package top.chanceapi.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal data class GroupBinding(val id: Long, val name: String, val style: String)
internal data class GroupDisplay(val name: String, val snapshot: Snapshot?, val error: String?)

/** Bindings and expansion belong to an instance; data belongs to a connection and group. */
internal object WidgetGroups {
    private val lock = Any()
    private val running = mutableMapOf<Pair<String, Long>, CountDownLatch>()
    private val main = Handler(Looper.getMainLooper())

    private fun prefs(c: Context) = c.getSharedPreferences("widget_groups", Context.MODE_PRIVATE)

    /** 默认入口 + 宽版入口共用同一套渲染逻辑，这里要汇总所有入口的实例 ID。 */
    private val providers = listOf(
        UsageWidgetProvider::class.java,
        WideWidgetProvider::class.java
    )

    fun ids(c: Context): IntArray {
        val manager = AppWidgetManager.getInstance(c)
        return providers.flatMap { manager.getAppWidgetIds(ComponentName(c, it)).asList() }
            .distinct().toIntArray()
    }
    fun owns(c: Context, id: Int): Boolean = id != AppWidgetManager.INVALID_APPWIDGET_ID && id in ids(c)

    fun binding(c: Context, widgetId: Int): GroupBinding? = synchronized(lock) {
        val p = prefs(c)
        val id = p.getLong("group:$widgetId", 0)
        if (id <= 0) return@synchronized null
        GroupBinding(id, p.getString("name:$widgetId", null) ?: "分组 $id",
            p.getString("style:$widgetId", null) ?: Prefs.getStyle(c))
    }

    fun bind(c: Context, widgetId: Int, group: WidgetGroup, style: String) = synchronized(lock) {
        val p = prefs(c)
        val editor = p.edit().putLong("group:$widgetId", group.id)
            .putString("name:$widgetId", group.name).putString("style:$widgetId", style)
        if (p.getLong("group:$widgetId", 0L) != group.id) editor.remove("expanded:$widgetId")
        editor.apply()
    }

    fun expanded(c: Context, widgetId: Int): Set<String> =
        prefs(c).getStringSet("expanded:$widgetId", emptySet()).orEmpty().toSet()

    fun saveExpanded(c: Context, widgetId: Int, keys: Set<String>) {
        prefs(c).edit().putStringSet("expanded:$widgetId", keys.toSet()).apply()
    }

    fun remove(c: Context, widgetId: Int) = synchronized(lock) {
        val editor = prefs(c).edit()
        listOf("group", "name", "style", "expanded").forEach { editor.remove("$it:$widgetId") }
        editor.apply()
    }

    fun restore(c: Context, oldIds: IntArray, newIds: IntArray) = synchronized(lock) {
        val old = oldIds.map { binding(c, it) to expanded(c, it) }
        oldIds.forEach { remove(c, it) }
        newIds.zip(old).forEach { (newId, config) ->
            val b = config.first ?: return@forEach
            bind(c, newId, WidgetGroup(b.id, b.name, ""), b.style)
            saveExpanded(c, newId, config.second)
        }
    }

    fun display(c: Context, binding: GroupBinding): GroupDisplay = synchronized(lock) {
        val p = prefs(c)
        val base = "cache:${binding.id}"
        if (p.getString("$base:cfg", null) != Prefs.configKey(c)) {
            return@synchronized GroupDisplay(binding.name, null, null)
        }
        val json = p.getString("$base:json", null)
        val at = p.getLong("$base:time", 0L)
        GroupDisplay(p.getString("$base:name", null) ?: binding.name,
            if (json != null && at > 0L) Snapshot(json, at) else null,
            p.getString("$base:error", null))
    }

    /** Blocking worker entry. Concurrent refreshes for the same connection and group share the result. */
    fun fetch(c: Context, groupId: Long) {
        val (url, token) = Prefs.getUrl(c) to Prefs.getToken(c)
        if (url.isBlank() || token.isBlank()) return
        val cfg = Prefs.configKey(url, token)
        val key = cfg to groupId
        val (latch, owner) = synchronized(lock) {
            running[key]?.let { it to false } ?: (CountDownLatch(1).also { running[key] = it } to true)
        }
        if (!owner) {
            latch.await(26, TimeUnit.SECONDS)
            return
        }
        // 记下本轮开始时间并立刻重绘一次，让组件上的刷新图标转起来；
        // 进程中途被杀时由看门闹钟清理过期标记，避免一直转圈。
        val startedAt = markRefreshing(c, groupId)
        main.post { runCatching { renderGroup(c, groupId) } }
        try {
            val result = runCatching { Api.fetch(url, token, groupId) }.getOrDefault(FetchResult.NetworkError)
            synchronized(lock) {
                if (Prefs.configKey(c) != cfg) return
                val base = "cache:$groupId"
                val p = prefs(c)
                val editor = p.edit().putString("$base:cfg", cfg)
                if (p.getString("$base:cfg", null) != cfg) {
                    editor.remove("$base:name").remove("$base:json").remove("$base:time")
                }
                if (result is FetchResult.Success && result.group?.id == groupId) {
                    editor.putString("$base:name", result.group.name)
                        .putString("$base:json", Api.accountsToJson(result.accounts))
                        .putLong("$base:time", System.currentTimeMillis())
                        .remove("$base:error")
                } else {
                    if (result is FetchResult.HttpError && result.code == 404 || result == FetchResult.AuthError) {
                        editor.remove("$base:json").remove("$base:time").remove("$base:name")
                    }
                    val error = if (result is FetchResult.HttpError && result.code == 404) {
                        "分组不可用，点标题重新选择"
                    } else RefreshManager.errorMessage(c, if (result is FetchResult.Success) FetchResult.ParseError else result)
                    editor.putString("$base:error", error)
                }
                editor.apply()
            }
        } finally {
            synchronized(lock) { running.remove(key); latch.countDown() }
            clearRefreshing(c, groupId, startedAt)
            main.post { runCatching { renderGroup(c, groupId) } }
        }
    }

    private const val REFRESH_TIMEOUT_MS = 30_000L
    private const val HEAL_ALARM_DELAY_MS = 32_000L

    /** 该分组是否正在刷新：开始时间在有效期内才算，超过 [REFRESH_TIMEOUT_MS] 自动视为已结束。 */
    fun isRefreshing(c: Context, groupId: Long): Boolean {
        val startedAt = prefs(c).getLong("refreshing:$groupId", 0L)
        if (startedAt <= 0L) return false
        val elapsed = System.currentTimeMillis() - startedAt
        return elapsed in 0 until REFRESH_TIMEOUT_MS
    }

    /** 清理已超时的分组刷新标记（进程被回收后由闹钟触发重绘时调用）。 */
    fun expireStaleRefreshes(c: Context): Boolean {
        val p = prefs(c)
        val now = System.currentTimeMillis()
        val editor = p.edit()
        var changed = false
        p.all.forEach { (key, value) ->
            if (key.startsWith("refreshing:")) {
                val startedAt = (value as? Long) ?: 0L
                if (startedAt <= 0L || now - startedAt >= REFRESH_TIMEOUT_MS || now < startedAt) {
                    editor.remove(key)
                    changed = true
                }
            }
        }
        if (changed) editor.apply()
        return changed
    }

    private fun markRefreshing(c: Context, groupId: Long): Long {
        val startedAt = System.currentTimeMillis()
        prefs(c).edit().putLong("refreshing:$groupId", startedAt).apply()
        val am = c.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return startedAt
        try {
            am.set(AlarmManager.RTC, startedAt + HEAL_ALARM_DELAY_MS, healIntent(c))
        } catch (_: Throwable) {
        }
        return startedAt
    }

    private fun clearRefreshing(c: Context, groupId: Long, startedAt: Long) {
        val p = prefs(c)
        if (p.getLong("refreshing:$groupId", 0L) == startedAt) p.edit().remove("refreshing:$groupId").apply()
    }

    private fun healIntent(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c,
        5,
        Intent(c, UsageWidgetProvider::class.java).setAction(UsageWidgetProvider.ACTION_RERENDER),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun renderGroup(c: Context, groupId: Long) {
        ids(c).filter { binding(c, it)?.id == groupId }.forEach { UsageWidgetProvider.render(c, it) }
    }
}
