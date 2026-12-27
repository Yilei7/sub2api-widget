package top.chanceapi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.util.Log
import java.security.MessageDigest
import org.json.JSONArray
import android.view.View
import android.widget.RemoteViews

open class UsageWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val app = context.applicationContext
        appWidgetIds.forEach { render(app, it) }
        requestRefresh(app, appWidgetIds)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { WidgetGroups.remove(context, it) }
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        WidgetGroups.restore(context, oldWidgetIds, newWidgetIds)
    }

    /**
     * 桌面上拖动边框改变组件尺寸后，系统会回调这里。旧代码没有处理这个回调，
     * 即使桌面已经换了尺寸，组件内容也不会按新宽高重排。现在按新尺寸重新渲染，
     * 并记录尺寸日志（adb logcat -s Sub2APIWidget），便于在平板上确认回调是否到达。
     */
    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle
    ) {
        val app = context.applicationContext
        val width = WidgetLayout.widthDp(newOptions)
        val height = WidgetLayout.heightDp(newOptions)
        Log.d(
            "Sub2APIWidget",
            "options changed id=$appWidgetId size=${width}x${height}dp " +
                "minW=${newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)} " +
                "maxW=${newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)} " +
                "minH=${newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)} " +
                "maxH=${newOptions.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)}"
        )
        render(app, appWidgetId)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        when (intent.action) {
            ACTION_REFRESH -> {
                if (WidgetGroups.owns(app, id)) requestRefresh(app, intArrayOf(id))
                // Android can retain legacy click intents without an ID across app upgrades.
                else if (id == AppWidgetManager.INVALID_APPWIDGET_ID) requestRefresh(app,
                    WidgetGroups.ids(app).filter { WidgetGroups.binding(app, it) == null }.toIntArray())
            }
            ACTION_ITEM_CLICK -> {
                if (!WidgetGroups.owns(app, id)) return
                val key = intent.getStringExtra(EXTRA_ACCOUNT_KEY)
                if (intent.getBooleanExtra(EXTRA_TOGGLE_DETAILS, false) && !key.isNullOrBlank()) {
                    updateExpansion(app, id) { it.toggle(key) }
                }
            }
            ACTION_EXPAND_ALL, ACTION_COLLAPSE_ALL, ACTION_TOGGLE_ALL -> {
                if (!WidgetGroups.owns(app, id)) return
                updateExpansion(app, id) { state ->
                    state.apply(when (intent.action) {
                        ACTION_EXPAND_ALL -> ExpansionState.Action.EXPAND
                        ACTION_COLLAPSE_ALL -> ExpansionState.Action.COLLAPSE
                        else -> state.action
                    })
                }
            }
            ACTION_REFRESH_ALL -> requestRefresh(app, WidgetGroups.ids(app))
            ACTION_RERENDER -> {
                RefreshManager.expireIfStale(app)
                WidgetGroups.expireStaleRefreshes(app)
                renderAll(app)
            }
            else -> super.onReceive(context, intent)
        }
    }

    private fun requestRefresh(app: Context, ids: IntArray) {
        if (ids.isEmpty()) return
        val bindings = ids.map { WidgetGroups.binding(app, it) }
        val groups = bindings.mapNotNull { it?.id }.distinct()
        val legacy = bindings.any { it == null }
        val pending = goAsync()
        val remaining = java.util.concurrent.atomic.AtomicInteger(groups.size + if (legacy) 1 else 0)
        fun work(action: () -> Unit) {
            Thread {
                try { action() } finally { if (remaining.decrementAndGet() == 0) pending.finish() }
            }.start()
        }
        groups.forEach { groupId -> work { WidgetGroups.fetch(app, groupId) } }
        if (legacy) work {
            RefreshManager.forceRefresh(app)
            val deadline = android.os.SystemClock.elapsedRealtime() + RefreshManager.REFRESH_TIMEOUT_MS
            while (RefreshManager.isRefreshing(app) && android.os.SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(150L)
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "top.chanceapi.widget.ACTION_REFRESH"
        const val ACTION_ITEM_CLICK = "top.chanceapi.widget.ACTION_ITEM_CLICK"
        const val ACTION_TOGGLE_ALL = "top.chanceapi.widget.ACTION_TOGGLE_ALL"
        private const val ACTION_EXPAND_ALL = "top.chanceapi.widget.ACTION_EXPAND_ALL"
        private const val ACTION_COLLAPSE_ALL = "top.chanceapi.widget.ACTION_COLLAPSE_ALL"
        const val ACTION_REFRESH_ALL = "top.chanceapi.widget.ACTION_REFRESH_ALL"
        const val ACTION_RERENDER = "top.chanceapi.widget.ACTION_RERENDER"
        const val EXTRA_ACCOUNT_KEY = "account_key"
        const val EXTRA_TOGGLE_DETAILS = "toggle_details"

        private data class WidgetData(
            val configured: Boolean,
            val snapshot: Snapshot?,
            val accounts: List<Account>,
            val hasSnapshotError: Boolean,
            val latestError: String?,
            val savedKeys: Set<String>,
            val style: String,
            val groupName: String?,
            val groupId: Long?
        ) {
            fun expansion() = ExpansionState(accounts.map(Account::key), savedKeys)
        }

        private fun loadData(context: Context, widgetId: Int): WidgetData {
            val configured = Prefs.getUrl(context).isNotBlank() && Prefs.getToken(context).isNotBlank()
            val binding = WidgetGroups.binding(context, widgetId)
            val group = binding?.let { WidgetGroups.display(context, it) }
            val snapshot = when {
                !configured -> null
                group != null -> group.snapshot
                else -> Prefs.readSnapshot(context)
            }
            val parsedAccounts = snapshot?.let { Api.accountsFromJson(it.accountsJson) }
            val hasSnapshotError = snapshot != null && parsedAccounts == null
            val fetchError = if (group != null) group.error else RefreshManager.lastError(context)
            val latestError = fetchError ?: if (hasSnapshotError) context.getString(R.string.msg_parse) else null
            return WidgetData(configured, snapshot, parsedAccounts.orEmpty(), hasSnapshotError,
                latestError, WidgetGroups.expanded(context, widgetId),
                binding?.style ?: Prefs.getStyle(context), group?.name, binding?.id)
        }

        private fun updateExpansion(context: Context, widgetId: Int, update: (ExpansionState) -> Set<String>) {
            val data = loadData(context, widgetId)
            val next = update(data.expansion())
            if (next != data.savedKeys) WidgetGroups.saveExpanded(context, widgetId, next)
            render(context, widgetId, data.copy(savedKeys = next))
        }

        fun renderAll(context: Context) = WidgetGroups.ids(context).forEach { render(context, it) }

        fun renderLegacy(context: Context) = WidgetGroups.ids(context)
            .filter { WidgetGroups.binding(context, it) == null }.forEach { render(context, it) }

        fun render(context: Context, widgetId: Int) = render(context, widgetId, loadData(context, widgetId))

        private fun render(context: Context, widgetId: Int, data: WidgetData) {
            AppWidgetManager.getInstance(context).updateAppWidget(widgetId,
                buildViews(context, widgetId, data, data.expansion()))
        }

        private fun action(context: Context, widgetId: Int, action: String, mutable: Boolean = false): PendingIntent =
            PendingIntent.getBroadcast(context, widgetId,
                Intent(context, UsageWidgetProvider::class.java).setAction(action)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE))

        private fun buildViews(
            context: Context, widgetId: Int, data: WidgetData, expansion: ExpansionState
        ): RemoteViews {
            val layoutId = when (data.style) {
                Prefs.STYLE_DARK -> R.layout.widget_layout_dark
                Prefs.STYLE_LIGHT -> R.layout.widget_layout_light
                else -> R.layout.widget_layout
            }
            val views = RemoteViews(context.packageName, layoutId)
            val (configured, snapshot, accounts, hasSnapshotError, latestError) = data

            // 正在刷新时把按钮前面的圆形箭头替换成旋转动画（ProgressBar 的 indeterminate 动画，
            // 由桌面进程自己驱动，刷新结束重新下发 RemoteViews 后停回静态箭头）。
            val refreshing = data.groupId?.let { WidgetGroups.isRefreshing(context, it) }
                ?: RefreshManager.isRefreshing(context)
            views.setViewVisibility(R.id.iv_refresh, if (refreshing) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.pb_refresh, if (refreshing) View.VISIBLE else View.GONE)

            val status: String = when {
                latestError != null && snapshot != null ->
                    context.getString(R.string.status_failed_last, TimeText.short(snapshot.fetchedAt))
                latestError != null -> context.getString(R.string.status_failed)
                snapshot != null ->
                    context.getString(R.string.status_updated, TimeText.short(snapshot.fetchedAt))
                else -> context.getString(R.string.status_never_updated)
            }
            val displayCount = if (hasSnapshotError) 0 else accounts.size
            val title = data.groupName?.let { "$it · $displayCount" }
                ?: context.getString(R.string.widget_title, displayCount)
            views.setTextViewText(R.id.tv_title, title)
            views.setContentDescription(R.id.tv_title, "$title，点此设置分组和风格")
            val configure = Intent(context, WidgetConfigActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            views.setOnClickPendingIntent(R.id.tv_title, PendingIntent.getActivity(context, widgetId, configure,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            views.setTextViewText(R.id.tv_status, status)
            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val darkStyle = data.style == Prefs.STYLE_DARK ||
                (data.style == Prefs.STYLE_SYSTEM && systemDark)
            views.setTextColor(R.id.tv_status, when {
                latestError != null -> if (darkStyle) 0xFFF87171.toInt() else 0xFFDC2626.toInt()
                else -> if (darkStyle) 0x80FFFFFF.toInt() else 0x61000000.toInt()
            })
            // 列数跟随组件实际宽度：手机竖屏 1 列；横屏/平板自动 2~3 列；超过 8 个账号至少 2 列。
            val widgetOptions = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
            val columns = WidgetLayout.columns(WidgetLayout.widthDp(widgetOptions), accounts.size)
            val dense = WidgetLayout.dense(columns)
            views.setInt(R.id.lv_accounts, "setNumColumns", columns)
            views.setTextViewText(R.id.tv_refresh, context.getString(R.string.widget_refresh))
            views.setContentDescription(R.id.btn_refresh, context.getString(R.string.widget_refresh))
            // 不调用 setEnabled：部分桌面启动器会缓存 RemoteViews 的 disabled 状态，
            // 造成按钮后续看似“点不动”。只用文字显示刷新状态，重复点击由 RefreshManager 去重。

            val (expandLabel, expandAction) = when (expansion.action) {
                ExpansionState.Action.EXPAND -> R.string.widget_expand_all to ACTION_EXPAND_ALL
                ExpansionState.Action.COLLAPSE -> R.string.widget_collapse_all to ACTION_COLLAPSE_ALL
                ExpansionState.Action.NONE -> R.string.widget_no_accounts to null
            }
            views.setTextViewText(R.id.btn_expand_all, context.getString(expandLabel))
            views.setViewVisibility(R.id.btn_expand_all, View.VISIBLE)

            val emptyText: String = when {
                !configured -> context.getString(R.string.msg_unconfigured)
                latestError != null && snapshot == null -> latestError
                hasSnapshotError -> context.getString(R.string.msg_parse)
                snapshot == null -> context.getString(R.string.msg_loading)
                accounts.isEmpty() -> context.getString(R.string.msg_empty)
                else -> ""
            }
            views.setTextViewText(R.id.tv_empty, emptyText)
            views.setEmptyView(R.id.lv_accounts, R.id.tv_empty)

            val compact = Prefs.getDensity(context) == Prefs.DENSITY_COMPACT
            if (compact) applyCompact(context, views)
            bindAccounts(context, widgetId, views, accounts, expansion.expandedKeys, data.style, compact, dense)

            val refreshPi = action(context, widgetId, ACTION_REFRESH)
            views.setOnClickPendingIntent(R.id.btn_refresh, refreshPi)
            views.setOnClickPendingIntent(R.id.root, refreshPi)
            views.setOnClickPendingIntent(R.id.btn_expand_all, expandAction?.let { action(context, widgetId, it) })
            views.setPendingIntentTemplate(R.id.lv_accounts, action(context, widgetId, ACTION_ITEM_CLICK, mutable = true))

            return views
        }

        /** 紧凑密度：收紧组件外层留白，卡片内部间距由 WidgetRow 单独处理。 */
        private fun applyCompact(context: Context, views: RemoteViews) {
            fun px(dp: Int): Int = (dp * context.resources.displayMetrics.density).toInt()
            views.setViewPadding(R.id.root, px(10), px(8), px(10), px(8))
            views.setViewPadding(R.id.lv_accounts, 0, px(4), 0, px(2))
            views.setViewPadding(R.id.btn_expand_all, px(9), px(3), px(9), px(3))
        }

        private fun bindAccounts(
            context: Context, widgetId: Int, views: RemoteViews,
            accounts: List<Account>, expandedKeys: Set<String>, style: String,
            compact: Boolean = false, dense: Boolean = false
        ) {
            val json = Api.accountsToJson(accounts)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && accounts.size <= 40 && json.length <= 24_000) {
                // 小列表直接随按钮一起发送，不再依赖桌面异步请求卡片或刷新缓存。
                val items = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
                accounts.forEachIndexed { index, account ->
                    items.addItem(index.toLong(), WidgetRow.render(context, account, account.key in expandedKeys, style, dense = dense, compact = compact))
                }
                views.setRemoteAdapter(R.id.lv_accounts, items.build())
                return
            }

            // 旧系统或大列表：服务只读取本次发布的数据，不读实时偏好。
            // Intent extras 不参与 adapter 缓存键，因此将快照指纹编码进 data URI。
            val keys = expandedKeys.sorted()
            val digest = MessageDigest.getInstance("SHA-256").apply {
                update(json.toByteArray(Charsets.UTF_8))
                update(0.toByte())
                update(JSONArray(keys).toString().toByteArray(Charsets.UTF_8))
                update(0.toByte())
                update(style.toByteArray(Charsets.UTF_8))
                update(0.toByte())
                update((if (compact) Prefs.DENSITY_COMPACT else Prefs.DENSITY_STANDARD).toByteArray(Charsets.UTF_8))
                update(0.toByte())
                update((if (dense) 1 else 0).toByte())
            }.digest().joinToString("") { "%02x".format(it) }
            val serviceIntent = Intent(context, WidgetItemService::class.java).apply {
                data = Uri.parse("widget-accounts://${context.packageName}/$widgetId/$digest")
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(WidgetItemService.EXTRA_ACCOUNTS, json)
                putStringArrayListExtra(WidgetItemService.EXTRA_EXPANDED, ArrayList(keys))
                putExtra(WidgetItemService.EXTRA_STYLE, style)
                putExtra(WidgetItemService.EXTRA_COMPACT, compact)
                putExtra(WidgetItemService.EXTRA_DENSE, dense)
            }
            views.setRemoteAdapter(R.id.lv_accounts, serviceIntent)
        }
    }
}
