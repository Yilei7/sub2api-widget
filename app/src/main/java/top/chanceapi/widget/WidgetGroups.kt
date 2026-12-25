package top.chanceapi.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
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
    fun ids(c: Context): IntArray = AppWidgetManager.getInstance(c)
        .getAppWidgetIds(ComponentName(c, UsageWidgetProvider::class.java))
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
            main.post {
                ids(c).filter { binding(c, it)?.id == groupId }.forEach { UsageWidgetProvider.render(c, it) }
            }
        }
    }
}
