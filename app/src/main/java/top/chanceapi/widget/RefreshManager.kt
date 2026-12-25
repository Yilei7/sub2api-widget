package top.chanceapi.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

/**
 * 统一刷新链路：保存配置、添加组件、手动刷新、系统周期刷新都走这里。
 *
 * 设计要点：
 * - 刷新状态用持久化的“开始时间戳”表达，界面是否处于刷新中由时间戳推导；
 *   超过 [REFRESH_TIMEOUT_MS] 自动失效，进程被冻结/回收后也不会永久停在“刷新中”。
 * - 真正的网络请求交给 JobScheduler（[RefreshJobService]），由系统调度并保证任务执行。
 * - 配置变化后旧请求的结果会被丢弃；只有成功响应才写入快照并推进更新时间。
 */
object RefreshManager {
    const val REFRESH_TIMEOUT_MS = 20_000L
    private const val HEAL_ALARM_DELAY_MS = 24_000L
    private const val JOB_ID = 0x5744

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    // 只把当前进程中确实已启动的请求显示为“刷新中”。持久化时间戳只能用于超时自愈，
    // 不能单独作为 UI 状态，否则小米桌面/进程重启后可能长期显示旧的刷新中。
    @Volatile private var activeMarker: Long = 0L

    /** 配置页等前台界面订阅刷新状态变化（回调在主线程） */
    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        if (listeners.isEmpty()) return
        mainHandler.post { listeners.forEach { it() } }
    }

    private fun renderOnMain(context: Context) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching { UsageWidgetProvider.renderLegacy(context) }
        } else {
            mainHandler.post { runCatching { UsageWidgetProvider.renderLegacy(context) } }
        }
    }

    /** 当前是否处于刷新中：刷新标记未过期 */
    fun isRefreshing(context: Context): Boolean {
        val app = context.applicationContext
        val startedAt = Prefs.getRefreshStartedAt(app)
        if (startedAt <= 0L || activeMarker != startedAt) return false
        val elapsed = System.currentTimeMillis() - startedAt
        if (elapsed >= REFRESH_TIMEOUT_MS || elapsed < 0L) {
            // 读到过期持久化标记时立即自愈，不能只返回 false 而把旧标记留在磁盘。
            Prefs.setRefreshStartedAt(app, 0L)
            Prefs.setRefreshConfig(app, null)
            activeMarker = 0L
            if (Prefs.getLastError(app) == null) {
                Prefs.setLastError(app, app.getString(R.string.msg_timeout))
            }
            cancelHealAlarm(app)
            return false
        }
        return true
    }

    fun lastError(context: Context): String? = Prefs.getLastError(context)

    /** 用户明确点击刷新：同一配置已有合法请求时合并。 */
    @Synchronized
    fun forceRefresh(context: Context) {
        val app = context.applicationContext
        if (isRefreshing(app) && Prefs.getRefreshConfig(app) == Prefs.configKey(app)) return
        refresh(app)
    }

    @Synchronized
    fun refresh(context: Context) {
        val app = context.applicationContext
        // 先清理旧版本/进程重启遗留的持久化刷新状态。
        val stale = Prefs.getRefreshStartedAt(app)
        if (stale > 0L && (System.currentTimeMillis() - stale >= REFRESH_TIMEOUT_MS || activeMarker != stale)) {
            Prefs.setRefreshStartedAt(app, 0L)
            Prefs.setRefreshConfig(app, null)
            activeMarker = 0L
        }
        val url = Prefs.getUrl(app)
        val token = Prefs.getToken(app)

        if (url.isBlank() || token.isBlank()) {
            Prefs.setRefreshStartedAt(app, 0L)
            Prefs.setRefreshConfig(app, null)
            Prefs.setLastError(app, null)
            renderOnMain(app)
            notifyListeners()
            return
        }

        val cfgKey = Prefs.configKey(url, token)
        // 同一配置正在刷新时合并；配置已变更则废弃旧任务，立即允许新配置接管。
        if (isRefreshing(app) && Prefs.getRefreshConfig(app) == cfgKey) return
        if (isRefreshing(app)) {
            Prefs.setRefreshStartedAt(app, 0L)
            cancelHealAlarm(app)
        }

        val marker = System.currentTimeMillis()
        // 先写入完整刷新代次，再绘制 UI；这样桌面收到重绘时不会读到半成品状态。
        Prefs.setRefreshConfig(app, cfgKey)
        Prefs.setRefreshStartedAt(app, marker)
        activeMarker = marker
        Prefs.setLastError(app, null)
        renderOnMain(app)
        notifyListeners()

        scheduleJob(app, marker)
        scheduleWatchdog(app, marker)
        scheduleHealAlarm(app)
    }

    private fun scheduleJob(app: Context, marker: Long) {
        // 小组件点击刷新时必须立即发起请求。部分小米系统会接受 JobScheduler.schedule()
        // 但长时间不启动 JobService，导致 UI 一直停留在“刷新中”。这里改为直接后台线程，
        // 由 marker 校验、20 秒看门狗和超时兜底共同保证不会重复写入或永久卡住。
        Thread {
            try {
                executeFetch(app, marker)
            } catch (t: Throwable) {
                android.util.Log.e("RefreshManager", "refresh worker crashed", t)
                if (Prefs.getRefreshStartedAt(app) == marker) {
                    Prefs.setRefreshStartedAt(app, 0L)
                    Prefs.setRefreshConfig(app, null)
                    Prefs.setLastError(app, app.getString(R.string.msg_network))
                    cancelHealAlarm(app)
                    renderOnMain(app)
                    notifyListeners()
                }
            }
        }.apply {
            name = "usage-widget-refresh"
            isDaemon = true
            start()
        }
    }

    /** 由 RefreshJobService 在后台线程调用：真正执行网络请求并更新快照/状态 */
    fun executeFetch(context: Context, marker: Long) {
        val app = context.applicationContext
        val url = Prefs.getUrl(app)
        val token = Prefs.getToken(app)
        if (url.isBlank() || token.isBlank()) {
            clearMarkerIfMatch(app, marker)
            renderOnMain(app)
            notifyListeners()
            return
        }

        // JobScheduler 可能延迟启动；若本轮标记已被超时/新任务替换，旧任务不得再访问网络或写回结果。
        if (Prefs.getRefreshStartedAt(app) != marker) return

        val cfgKey = Prefs.configKey(url, token)
        val result = try {
            Api.fetch(url, token)
        } catch (t: Throwable) {
            FetchResult.NetworkError
        }

        // 配置已变化：丢弃旧结果，并释放旧任务标记；不能让旧请求把新配置卡在“刷新中”。
        if (Prefs.configKey(app) != cfgKey) {
            clearMarkerIfMatch(app, marker)
            cancelHealAlarm(app)
            renderOnMain(app)
            notifyListeners()
            return
        }

        // 请求可能在超时后才返回；超时后的旧结果不得覆盖用户稍后发起的新刷新。
        if (Prefs.getRefreshStartedAt(app) != marker) return

        when (result) {
            is FetchResult.Success -> {
                try {
                    Prefs.saveSnapshot(
                        app,
                        cfgKey,
                        Api.accountsToJson(result.accounts),
                        System.currentTimeMillis()
                    )
                    Prefs.setLastError(app, null)
                } catch (t: Throwable) {
                    Prefs.setLastError(app, app.getString(R.string.msg_parse))
                }
            }
            else -> Prefs.setLastError(app, errorMessage(app, result))
        }

        clearMarkerIfMatch(app, marker)
        cancelHealAlarm(app)
        renderOnMain(app)
        notifyListeners()
    }

    private fun clearMarkerIfMatch(app: Context, marker: Long) {
        if (Prefs.getRefreshStartedAt(app) == marker) {
            Prefs.setRefreshStartedAt(app, 0L)
            Prefs.setRefreshConfig(app, null)
            activeMarker = 0L
        }
    }

    /** 看门狗：刷新标记超时后清理并恢复界面 */
    private fun scheduleWatchdog(app: Context, marker: Long) {
        mainHandler.postDelayed({
            val startedAt = Prefs.getRefreshStartedAt(app)
            if (startedAt == marker && System.currentTimeMillis() - startedAt >= REFRESH_TIMEOUT_MS) {
                Prefs.setRefreshStartedAt(app, 0L)
                Prefs.setRefreshConfig(app, null)
                activeMarker = 0L
                Prefs.setLastError(app, app.getString(R.string.msg_timeout))
                cancelHealAlarm(app)
                renderOnMain(app)
                notifyListeners()
            }
        }, REFRESH_TIMEOUT_MS + 300L)
    }

    /** 进程被系统回收时内存回调会丢，用闹钟触发一次重绘并清理过期标记 */
    fun expireIfStale(context: Context) {
        val app = context.applicationContext
        val startedAt = Prefs.getRefreshStartedAt(app)
        if (startedAt > 0L && System.currentTimeMillis() - startedAt >= REFRESH_TIMEOUT_MS) {
            Prefs.setRefreshStartedAt(app, 0L)
            Prefs.setRefreshConfig(app, null)
            Prefs.setLastError(app, app.getString(R.string.msg_timeout))
            cancelHealAlarm(app)
            renderOnMain(app)
            notifyListeners()
        }
    }

    private fun scheduleHealAlarm(app: Context) {
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            am.set(
                AlarmManager.RTC,
                System.currentTimeMillis() + HEAL_ALARM_DELAY_MS,
                healPendingIntent(app)
            )
        } catch (_: Throwable) {
        }
    }

    private fun cancelHealAlarm(app: Context) {
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            am.cancel(healPendingIntent(app))
        } catch (_: Throwable) {
        }
    }

    private fun healPendingIntent(app: Context): PendingIntent = PendingIntent.getBroadcast(
        app,
        3,
        Intent(app, UsageWidgetProvider::class.java).setAction(UsageWidgetProvider.ACTION_RERENDER),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    internal fun errorMessage(context: Context, result: FetchResult): String = when (result) {
        is FetchResult.Success -> ""
        is FetchResult.HttpError -> context.getString(R.string.msg_server, result.code)
        FetchResult.AuthError -> context.getString(R.string.msg_auth)
        FetchResult.NetworkError -> context.getString(R.string.msg_network)
        FetchResult.ParseError -> context.getString(R.string.msg_parse)
        FetchResult.InvalidUrl -> context.getString(R.string.msg_invalid_url)
        FetchResult.Unconfigured -> context.getString(R.string.msg_unconfigured)
    }
}
