package top.chanceapi.widget

import org.json.JSONException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(val version: String, val url: String, val apkUrl: String?)

/**
 * 检查 GitHub Releases 上是否有新版本。
 * 只读公开接口，不上报任何设备或账号信息。
 */
internal object UpdateChecker {
    const val REPO = "Yilei7/sub2api-widget"
    internal const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO/releases/latest"

    /** 阻塞调用，必须在工作线程执行；网络或解析失败返回 null。 */
    fun fetchLatest(): ReleaseInfo? {
        val conn = try {
            URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection
        } catch (_: Exception) {
            return null
        }
        conn.instanceFollowRedirects = false
        conn.requestMethod = "GET"
        conn.connectTimeout = 10000
        conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "sub2api-widget")
        return try {
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            parseRelease(body)
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseRelease(body: String): ReleaseInfo? = try {
        val root = JSONObject(body)
        val version = normalize(root.optString("tag_name"))
        val url = root.optString("html_url").takeIf { it.startsWith("https://") }
        if (version.isBlank() || url == null) {
            null
        } else {
            var apk: String? = null
            val assets = root.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val download = asset.optString("browser_download_url")
                    if (name.endsWith(".apk", ignoreCase = true) && download.startsWith("https://")) {
                        apk = download
                        break
                    }
                }
            }
            ReleaseInfo(version, url, apk)
        }
    } catch (_: JSONException) {
        null
    }

    internal fun normalize(tag: String): String = tag.trim().trimStart('v', 'V').trim()

    /** 分段比较版本号；忽略前缀 v 与非数字后缀。 */
    internal fun isNewer(latest: String, current: String): Boolean {
        val a = parts(latest)
        val b = parts(current)
        if (a.isEmpty() || b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(version: String): List<Int> =
        Regex("\\d+").findAll(normalize(version)).mapNotNull { it.value.toIntOrNull() }.toList()
}
