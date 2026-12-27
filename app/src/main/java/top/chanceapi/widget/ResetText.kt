package top.chanceapi.widget

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/**
 * 重置剩余时间文案。只在组件重绘时计算一次，不做秒级倒计时。
 * 优先用接口里的 reset_at，按当前时间重新换算；缺失或解析失败时回退到 reset_in 文本。
 */
object ResetText {
    fun left(resetAt: String?, fallback: String?, now: Instant = Instant.now()): String {
        val end = resetAt?.takeIf { it.isNotBlank() }?.let {
            runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull()
        }
        if (end != null) {
            val duration = Duration.between(now, end)
            if (duration.isNegative || duration.isZero) return "已重置"
            return human(duration)
        }
        return fallback?.takeIf { it.isNotBlank() } ?: "—"
    }

    internal fun human(duration: Duration): String {
        val totalMinutes = duration.toMinutes()
        if (totalMinutes <= 0) return "<1分"
        val days = totalMinutes / 1440
        val hours = (totalMinutes % 1440) / 60
        val minutes = totalMinutes % 60
        return when {
            days > 0 -> if (hours > 0) "${days}天${hours}小时" else "${days}天"
            hours > 0 -> if (minutes > 0) "${hours}小时${minutes}分" else "${hours}小时"
            else -> "${minutes}分"
        }
    }
}
