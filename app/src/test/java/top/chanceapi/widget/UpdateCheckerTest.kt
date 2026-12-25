package top.chanceapi.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test fun comparesVersionNumbersNumerically() {
        assertTrue(UpdateChecker.isNewer("2.17", "2.16"))
        assertTrue(UpdateChecker.isNewer("v2.16.1", "2.16"))
        assertTrue(UpdateChecker.isNewer("v3.0", "2.16"))
        assertFalse(UpdateChecker.isNewer("v2.16", "2.16"))
        assertFalse(UpdateChecker.isNewer("2.9", "2.16"))
        assertFalse(UpdateChecker.isNewer("", "2.16"))
    }

    @Test fun parsesLatestReleaseWithApkAsset() {
        val info = UpdateChecker.parseRelease("""{
          "tag_name": "v2.16",
          "html_url": "https://github.com/Yilei7/sub2api-widget/releases/tag/v2.16",
          "assets": [
            {"name": "notes.txt", "browser_download_url": "https://example.invalid/notes.txt"},
            {"name": "sub2api-widget-v2.16-debug.apk", "browser_download_url": "https://example.invalid/app.apk"}
          ]
        }""")
        assertEquals("2.16", info?.version)
        assertEquals("https://github.com/Yilei7/sub2api-widget/releases/tag/v2.16", info?.url)
        assertEquals("https://example.invalid/app.apk", info?.apkUrl)
    }

    @Test fun fallsBackToReleasePageWithoutApk() {
        val info = UpdateChecker.parseRelease("""{
          "tag_name": "v2.17",
          "html_url": "https://github.com/Yilei7/sub2api-widget/releases/tag/v2.17",
          "assets": []
        }""")
        assertEquals("2.17", info?.version)
        assertNull(info?.apkUrl)
    }

    @Test fun rejectsMalformedOrInsecureReleases() {
        assertNull(UpdateChecker.parseRelease("""{"tag_name":"v2.17"}"""))
        assertNull(UpdateChecker.parseRelease("""{"tag_name":"","html_url":"https://example.invalid"}"""))
        assertNull(UpdateChecker.parseRelease("not json"))
    }
}
