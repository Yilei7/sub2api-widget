package top.chanceapi.widget

import android.appwidget.AppWidgetManager
import android.os.Build
import android.os.Bundle
import android.util.SizeF

/**
 * 组件尺寸自适应：组件占多少格子完全由桌面启动器决定，系统只会通过
 * AppWidgetManager.getAppWidgetOptions() 把当前宽高（dp）告诉我们。
 * 这里根据宽度换算账号列数，手机竖屏 1 列，横屏/平板自动变 2~3 列。
 */
internal object WidgetLayout {
    /** 单列卡片的最小可读宽度（dp），窄于两列阈值时只用一列。 */
    private const val COLUMN_WIDTH_DP = 230
    private const val MAX_COLUMNS = 3

    /** 列数由组件宽度决定；账号超过 8 个时至少两列，与手机端原有行为一致。 */
    fun columns(widthDp: Int, accountCount: Int): Int {
        val byWidth = (widthDp.coerceAtLeast(0) / COLUMN_WIDTH_DP).coerceIn(1, MAX_COLUMNS)
        val byCount = if (accountCount > 8) 2 else 1
        return maxOf(byWidth, byCount)
    }

    /** 多列时卡片变窄，隐藏平台圆点等次要元素（沿用原“超过 8 个账号用紧凑行”的规则）。 */
    fun dense(columns: Int): Boolean = columns >= 2

    fun widthDp(options: Bundle?): Int {
        if (options == null) return 0
        var width = maxOf(
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0),
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val sizes: ArrayList<SizeF>? = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            sizes?.forEach { width = maxOf(width, it.width.toInt()) }
        }
        return width
    }

    fun heightDp(options: Bundle?): Int {
        if (options == null) return 0
        var height = maxOf(
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0),
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val sizes: ArrayList<SizeF>? = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            sizes?.forEach { height = maxOf(height, it.height.toInt()) }
        }
        return height
    }
}
