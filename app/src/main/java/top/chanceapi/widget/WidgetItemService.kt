package top.chanceapi.widget

import android.content.Context
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService

class WidgetItemService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val accounts = intent.getStringExtra(EXTRA_ACCOUNTS)?.let(Api::accountsFromJson).orEmpty()
        val expandedKeys = intent.getStringArrayListExtra(EXTRA_EXPANDED).orEmpty().toSet()
        val style = intent.getStringExtra(EXTRA_STYLE) ?: Prefs.STYLE_SYSTEM
        val compact = intent.getBooleanExtra(EXTRA_COMPACT, false)
        val dense = intent.getBooleanExtra(EXTRA_DENSE, false)
        return ItemFactory(applicationContext, accounts, expandedKeys, style, compact, dense)
    }

    companion object {
        const val EXTRA_ACCOUNTS = "accounts_snapshot"
        const val EXTRA_EXPANDED = "expanded_snapshot"
        const val EXTRA_STYLE = "widget_style"
        const val EXTRA_COMPACT = "widget_compact"
        const val EXTRA_DENSE = "widget_dense"
    }
}

private class ItemFactory(
    private val context: Context,
    private val items: List<Account>,
    private val expandedKeys: Set<String>,
    private val style: String,
    private val compact: Boolean,
    private val dense: Boolean
) : RemoteViewsService.RemoteViewsFactory {
    override fun onCreate() {}
    override fun onDataSetChanged() {}
    override fun onDestroy() {}
    override fun getCount(): Int = items.size
    override fun getViewAt(position: Int): RemoteViews? = items.getOrNull(position)?.let {
        WidgetRow.render(context, it, it.key in expandedKeys, style, dense = dense, compact = compact)
    }
    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount(): Int = 1
    override fun getItemId(position: Int): Long = position.toLong()
    override fun hasStableIds(): Boolean = false
}

internal object WidgetRow {
    fun render(
        context: Context,
        a: Account,
        expanded: Boolean,
        style: String = Prefs.STYLE_SYSTEM,
        dense: Boolean = false,
        compact: Boolean = false
    ): RemoteViews {
        val itemLayout = when (style) {
            Prefs.STYLE_DARK -> R.layout.widget_item_dark
            Prefs.STYLE_LIGHT -> R.layout.widget_item_light
            else -> R.layout.widget_item
        }
        val v = RemoteViews(context.packageName, itemLayout)

        v.setTextViewText(R.id.it_name, a.short)

        val accountKey = a.key
        v.setTextViewText(R.id.it_hint, if (expanded) "收起" else "详情")
        v.setViewVisibility(R.id.it_full_name, if (expanded) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.it_details, if (expanded) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.it_full_name, a.name)
        val platform = a.platform.orEmpty().lowercase()
        val grok = platform.contains("grok") || platform.contains("xai") ||
            a.grokBilling != null || a.grokLimits.isNotEmpty()
        v.setViewVisibility(R.id.it_dot, if (dense) View.GONE else View.VISIBLE)
        v.setTextColor(R.id.it_dot, platformColor(platform, grok))
        val quotaWindows = a.quota?.windows.orEmpty()
        val genericWindow = !grok && quotaWindows.isNotEmpty()
        val quotaH5 = quotaWindows.firstOrNull { it.key == "5h" || it.key == "session" }
        val quotaD7 = quotaWindows.firstOrNull { it.key == "7d" || it.key == "weekly" }
        val h5 = a.h5 ?: quotaH5?.toWindow(a.quota?.stale == true)
        val d7 = a.d7 ?: quotaD7?.toWindow(a.quota?.stale == true)
        val codex = !grok && (h5 != null || d7 != null || platform == "openai" || platform == "codex" || genericWindow)
        val stale = h5?.stale == true || d7?.stale == true || a.quota?.stale == true
        val empty = h5 == null && d7 == null && quotaWindows.isEmpty()
        val note = when {
            stale -> "额度采样时间：${compactDate(a.quotaSnapshotAt ?: a.quota?.observedAt)} · 等待更新"
            !grok && a.quota?.available == false && a.quota?.unavailableReason == "unsupported_account_type" -> "无内置窗口额度"
            !grok && a.quota?.balances?.isNotEmpty() == true -> "余额 ${formatBalances(a.quota.balances)}"
            !grok && quotaWindows.any { it.key == "7d_oi" } -> "OI 7d ${quotaPercent(quotaWindows.first { it.key == "7d_oi" })}"
            !grok && empty -> "暂无用量数据"
            else -> ""
        }
        v.setTextViewText(R.id.it_status, note)
        // 收起时只保留名称与额度条，状态说明统一收进详情，避免桌面信息过载。
        v.setViewVisibility(R.id.it_status, if (expanded && note.isNotEmpty()) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.it_h5_row, if (codex && !empty) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.it_d7_row, if (codex && !empty) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.it_h5_label, windowLabel(h5, "5 小时"))
        v.setTextViewText(R.id.it_d7_label, windowLabel(d7, "7 天"))
        v.setTextViewText(R.id.it_h5_reset, resetText(windowLabel(h5, "5 小时"), h5))
        v.setTextViewText(R.id.it_d7_reset, resetText(windowLabel(d7, "7 天"), d7))
        listOf(R.id.it_h5_reset, R.id.it_d7_reset).forEach {
            v.setViewVisibility(it, if (expanded && codex && !empty) View.VISIBLE else View.GONE)
        }
        if (grok) {
            bindGrok(v, a, expanded)
        } else {
            v.setViewVisibility(R.id.it_grok_limits, View.GONE)
            v.setViewVisibility(R.id.it_grok_billing, View.GONE)
            bind(
                v, h5, R.id.it_h5_pct,
                R.id.it_pb_h5_green, R.id.it_pb_h5_orange, R.id.it_pb_h5_red
            )
            bind(
                v, d7, R.id.it_d7_pct,
                R.id.it_pb_d7_green, R.id.it_pb_d7_orange, R.id.it_pb_d7_red
            )
        }

        // 卡片整体点击只切换本地详情，不发起网络请求。
        val clickIntent = Intent().apply {
            action = UsageWidgetProvider.ACTION_ITEM_CLICK
            putExtra(UsageWidgetProvider.EXTRA_ACCOUNT_KEY, accountKey)
            putExtra(UsageWidgetProvider.EXTRA_TOGGLE_DETAILS, true)
        }
        v.setOnClickFillInIntent(R.id.item_root, clickIntent)

        if (compact) applyCompact(context, v)

        return v
    }

    /** 紧凑密度：收紧卡片内边距并略微缩小字号，只使用 RemoteViews 官方支持的接口。 */
    private fun applyCompact(context: Context, v: RemoteViews) {
        fun px(dp: Int): Int = (dp * context.resources.displayMetrics.density).toInt()
        v.setViewPadding(R.id.item_root, px(9), px(7), px(9), px(7))
        v.setTextViewTextSize(R.id.it_name, TypedValue.COMPLEX_UNIT_SP, 12f)
        v.setTextViewTextSize(R.id.it_hint, TypedValue.COMPLEX_UNIT_SP, 9f)
        v.setTextViewTextSize(R.id.it_h5_label, TypedValue.COMPLEX_UNIT_SP, 9.5f)
        v.setTextViewTextSize(R.id.it_d7_label, TypedValue.COMPLEX_UNIT_SP, 9.5f)
        v.setTextViewTextSize(R.id.it_h5_pct, TypedValue.COMPLEX_UNIT_SP, 11f)
        v.setTextViewTextSize(R.id.it_d7_pct, TypedValue.COMPLEX_UNIT_SP, 11f)
    }

    /**
     * RemoteViews 无法在 API 31 以下直接设置 tint，因此布局里预置绿/橙/红三条
     * 进度条，按阈值切换可见性。
     */
    private fun QuotaWindow.toWindow(stale: Boolean): Window = Window(usedPercent, "", stale, windowMinutes, resetAt)

    private fun compactDate(value: String?): String = value?.takeIf { it.isNotBlank() }?.take(10) ?: "未知"

    private fun quotaPercent(w: QuotaWindow): String = w.usedPercent?.let { "${it.toInt()}%" } ?: "—"

    /** 卡片左侧小圆点按平台着色，同一分组内混排不同类型账号时更容易区分。 */
    private fun platformColor(platform: String, grok: Boolean): Int = when {
        grok -> 0xFF8B5CF6.toInt()
        platform.contains("anthropic") || platform.contains("claude") -> 0xFFD97757.toInt()
        platform.contains("openai") || platform.contains("codex") || platform.contains("gpt") -> 0xFF12A594.toInt()
        platform.contains("kimi") || platform.contains("moonshot") -> 0xFF6366F1.toInt()
        platform.contains("zhipu") || platform.contains("glm") -> 0xFF2563EB.toInt()
        platform.contains("deepseek") -> 0xFF4D6BFE.toInt()
        platform.contains("gemini") || platform.contains("google") -> 0xFF4285F4.toInt()
        else -> 0xFF94A3B8.toInt()
    }

    private fun formatBalances(values: List<QuotaBalance>): String = values.joinToString(" / ") {
        val amount = count(it.available ?: it.amount)
        if (it.currency.isNullOrBlank()) amount else "$amount ${it.currency}"
    }

    private fun count(value: Double?): String = value?.let {
        java.text.NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(it)
    } ?: "—"

    private fun bindGrok(v: RemoteViews, a: Account, expanded: Boolean) {
        val billing = a.grokBilling
        val quota = GrokQuota.window(billing)
        val label = windowLabel(quota, "周期额度")
        // 收起态只保留额度条：有周期窗口就展示轨道与百分比，无数据时百分比显示“—”。
        v.setViewVisibility(R.id.it_d7_row, if (quota != null) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.it_d7_label, label)
        bind(v, quota, R.id.it_d7_pct, R.id.it_pb_d7_green, R.id.it_pb_d7_orange, R.id.it_pb_d7_red)
        v.setTextViewText(R.id.it_status, when {
            quota?.stale == true -> "周期已结束 · 等待新额度快照"
            quota?.usedPercent == null -> "暂无周期额度数据"
            else -> "距重置 ${quota.resetIn}"
        })
        v.setViewVisibility(R.id.it_status, if (expanded) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.it_grok_limits, if (expanded && a.grokLimits.isNotEmpty()) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.it_grok_billing, if (expanded) View.VISIBLE else View.GONE)
        val period = when (billing?.periodType?.lowercase()) {
            "weekly" -> "每周"
            "monthly" -> "每月"
            "daily" -> "每日"
            else -> billing?.periodType ?: "未知"
        }
        val billText = if (billing == null) "账单周期：暂无数据" else buildString {
            append("账单周期：$period")
            if (billing.periodEnd != null) append(" · 截至 ${compactDate(billing.periodEnd)}")
            if (expanded && billing.periodStart != null) append("（起于 ${compactDate(billing.periodStart)}）")
        }
        val limitText = a.grokLimits.takeIf { it.isNotEmpty() }?.joinToString("\n") {
            val kind = when (it.kind) { "requests" -> "请求"; "tokens" -> "Token"; else -> it.kind.ifBlank { "用量" } }
            val freshness = runCatching {
                val seen = java.time.OffsetDateTime.parse(it.observedAt ?: return@runCatching "快照").toInstant()
                if (seen.isBefore(java.time.Instant.now().minus(java.time.Duration.ofDays(1)))) "历史快照" else "快照"
            }.getOrDefault("快照")
            "$kind ${it.model}：${count(it.used)} / ${count(it.limit)}（$freshness ${compactDate(it.observedAt)}）"
        } ?: "暂无用量数据"
        v.setTextViewText(R.id.it_grok_limits, limitText)
        v.setTextViewText(R.id.it_grok_billing, billText)
    }

    private fun windowLabel(w: Window?, fallback: String): String = when (val minutes = w?.windowMinutes) {
        null -> fallback
        in Int.MIN_VALUE..0 -> "周期未知"
        else -> when {
            minutes % 1440 == 0 -> "${minutes / 1440} 天"
            minutes % 60 == 0 -> "${minutes / 60} 小时"
            else -> "$minutes 分钟"
        }
    }

    private fun resetText(label: String, w: Window?): String {
        // 不做秒级倒计时：只在重绘时按 reset_at 重新换算一次，缺失时回退到接口的 reset_in。
        val value = if (w?.stale == true) {
            "已过重置时间，等待新快照"
        } else {
            ResetText.left(w?.resetAt, w?.resetIn)
        }
        return "预计${label}重置：$value"
    }

    private fun bind(
        v: RemoteViews,
        w: Window?,
        pctId: Int,
        greenId: Int,
        orangeId: Int,
        redId: Int
    ) {
        val rawPercent = w?.usedPercent
        if (w == null || rawPercent == null || w.stale) {
            v.setViewVisibility(greenId, View.INVISIBLE)
            v.setViewVisibility(orangeId, View.GONE)
            v.setViewVisibility(redId, View.GONE)
            v.setProgressBar(greenId, 100, 0, false)
            // 过期/缺失在收起态只用短横线占位，具体原因放在展开详情里说明；
            // 避免粗体占位词在桌面上显得突兀。
            v.setTextViewText(pctId, "—")
            return
        }
        val pct = rawPercent.coerceIn(0.0, 100.0)
        val level = when {
            pct >= 90 -> 2
            pct >= 70 -> 1
            else -> 0
        }
        val bars = intArrayOf(greenId, orangeId, redId)
        for (i in bars.indices) {
            val visible = i == level
            v.setViewVisibility(bars[i], if (visible) View.VISIBLE else View.GONE)
            v.setProgressBar(bars[i], 100, if (visible) pct.toInt() else 0, false)
        }
        v.setTextViewText(pctId, "${pct.toInt()}%")
    }
}
