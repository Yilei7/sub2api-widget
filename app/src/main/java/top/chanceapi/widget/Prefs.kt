package top.chanceapi.widget

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

data class Snapshot(val accountsJson: String, val fetchedAt: Long)

object Prefs {
    private const val NAME = "widget_prefs"
    private const val KEY_URL = "url"
    private const val KEY_TOKEN = "token"
    private const val KEY_SNAPSHOT_CFG = "snapshot_cfg"
    private const val KEY_SNAPSHOT = "snapshot_accounts"
    private const val KEY_SNAPSHOT_AT = "snapshot_at"
    private const val KEY_EXPANDED = "expanded_accounts"
    private const val KEY_REFRESH_STARTED_AT = "refresh_started_at"
    private const val KEY_LAST_ERROR = "last_error"
    private const val KEY_REFRESH_CFG = "refresh_cfg"
    private const val KEY_STYLE = "widget_style"
    private const val KEY_DENSITY = "widget_density"

    const val STYLE_SYSTEM = "system"
    const val STYLE_LIGHT = "light"
    const val STYLE_DARK = "dark"

    const val DENSITY_STANDARD = "standard"
    const val DENSITY_COMPACT = "compact"

    private fun sp(c: Context): SharedPreferences =
        c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getUrl(c: Context): String = sp(c).getString(KEY_URL, "") ?: ""
    fun getToken(c: Context): String = sp(c).getString(KEY_TOKEN, "") ?: ""

    fun getStyle(c: Context): String = sp(c).getString(KEY_STYLE, STYLE_SYSTEM) ?: STYLE_SYSTEM

    fun getDensity(c: Context): String = normalizeDensity(sp(c).getString(KEY_DENSITY, DENSITY_STANDARD))

    fun saveDensity(c: Context, density: String) {
        sp(c).edit().putString(KEY_DENSITY, normalizeDensity(density)).apply()
    }

    fun normalizeDensity(density: String?): String =
        if (density == DENSITY_COMPACT) DENSITY_COMPACT else DENSITY_STANDARD

    fun saveStyle(c: Context, style: String) {
        val normalized = style.takeIf { it == STYLE_SYSTEM || it == STYLE_LIGHT || it == STYLE_DARK } ?: STYLE_SYSTEM
        sp(c).edit().putString(KEY_STYLE, normalized).apply()
    }

    fun save(c: Context, url: String, token: String) {
        sp(c).edit().putString(KEY_URL, url).putString(KEY_TOKEN, token).apply()
    }

    fun configKey(c: Context): String = configKey(getUrl(c), getToken(c))

    fun configKey(url: String, token: String): String =
        sha256("$url\u0000$token")

    fun saveSnapshot(c: Context, cfgKey: String, accountsJson: String, fetchedAt: Long) {
        sp(c).edit()
            .putString(KEY_SNAPSHOT_CFG, cfgKey)
            .putString(KEY_SNAPSHOT, accountsJson)
            .putLong(KEY_SNAPSHOT_AT, fetchedAt)
            .apply()
    }

    /** 快照只在配置未变化时有效 */
    fun readSnapshot(c: Context): Snapshot? {
        val s = sp(c)
        if (s.getString(KEY_SNAPSHOT_CFG, null) != configKey(c)) return null
        val json = s.getString(KEY_SNAPSHOT, null) ?: return null
        val at = s.getLong(KEY_SNAPSHOT_AT, 0L)
        if (at <= 0L) return null
        return Snapshot(json, at)
    }

    fun expandedKeys(c: Context): Set<String> =
        sp(c).getStringSet(KEY_EXPANDED, emptySet()).orEmpty().toSet()

    fun saveExpandedKeys(c: Context, keys: Set<String>) {
        val editor = sp(c).edit()
        if (keys.isEmpty()) editor.remove(KEY_EXPANDED) else editor.putStringSet(KEY_EXPANDED, keys)
        editor.apply()
    }

    /** 本轮刷新的开始时间（0 表示当前没有刷新任务）；用于跨进程判断刷新状态与超时自愈 */
    fun getRefreshStartedAt(c: Context): Long =
        sp(c).getLong(KEY_REFRESH_STARTED_AT, 0L)

    fun setRefreshStartedAt(c: Context, at: Long) {
        sp(c).edit().putLong(KEY_REFRESH_STARTED_AT, at).apply()
    }

    fun getRefreshConfig(c: Context): String? = sp(c).getString(KEY_REFRESH_CFG, null)

    fun setRefreshConfig(c: Context, cfgKey: String?) {
        val editor = sp(c).edit()
        if (cfgKey == null) editor.remove(KEY_REFRESH_CFG) else editor.putString(KEY_REFRESH_CFG, cfgKey)
        editor.apply()
    }

    fun getLastError(c: Context): String? =
        sp(c).getString(KEY_LAST_ERROR, null)

    fun setLastError(c: Context, message: String?) {
        val editor = sp(c).edit()
        if (message == null) editor.remove(KEY_LAST_ERROR) else editor.putString(KEY_LAST_ERROR, message)
        editor.apply()
    }

    private fun sha256(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
