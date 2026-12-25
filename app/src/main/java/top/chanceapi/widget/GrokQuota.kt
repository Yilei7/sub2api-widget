package top.chanceapi.widget

import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime

/** Billing quota is independent of request and token rate-limit snapshots. */
internal object GrokQuota {
    fun window(billing: GrokBilling?, now: Instant = Instant.now()): Window? {
        val resetAt = billing?.periodEnd ?: return null
        val end = runCatching { OffsetDateTime.parse(resetAt).toInstant() }.getOrNull() ?: return null
        val minutes = when (billing.periodType?.lowercase()) {
            "weekly" -> 7 * 1440
            "daily" -> 1440
            "monthly" -> {
                val start = runCatching { OffsetDateTime.parse(billing.periodStart ?: "").toInstant() }.getOrNull()
                start?.let { Duration.between(it, end).toMinutes().takeIf { m -> m in 1..Int.MAX_VALUE.toLong() }?.toInt() }
            }
            else -> null
        }
        val stale = !end.isAfter(now)
        val duration = Duration.between(now, end)
        val remaining = when {
            stale -> ""
            duration.toDays() > 0 -> "${duration.toDays()}d${duration.toHours() % 24}h"
            duration.toHours() > 0 -> "${duration.toHours()}h${duration.toMinutes() % 60}m"
            duration.toMinutes() > 0 -> "${duration.toMinutes()}m"
            else -> "<1m"
        }
        return Window(billing.usagePercent?.takeUnless { stale }, remaining, stale, minutes, resetAt)
    }
}
