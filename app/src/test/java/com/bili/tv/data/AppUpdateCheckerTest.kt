package com.bili.tv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

class AppUpdateCheckerTest {
    @Test
    fun higherMinorVersion_isNewer() {
        assertTrue(AppUpdateChecker.isNewerVersion("1.11", "1.10"))
    }

    @Test
    fun higherPatchVersion_isNewer() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.10.1", "1.10"))
    }

    @Test
    fun lowerVersion_isNotNewer() {
        assertFalse(AppUpdateChecker.isNewerVersion("1.9", "1.10"))
    }

    @Test
    fun sameVersion_isNotNewer() {
        assertFalse(AppUpdateChecker.isNewerVersion("v1.10", "1.10"))
    }

    @Test
    fun stableVersion_isNewerThanSamePrerelease() {
        assertTrue(AppUpdateChecker.isNewerVersion("1.10", "1.10-beta02"))
    }

    @Test
    fun prereleaseIsNotNewerThanSameStableVersion() {
        assertFalse(AppUpdateChecker.isNewerVersion("1.10-rc1", "1.10"))
    }

    @Test
    fun betaBuild_doesNotConsumeFormalReleaseChannel() {
        assertFalse(AppUpdateChecker.supportsFormalReleaseUpdates("1.20.9-beta"))
        val result = AppUpdateChecker.parseRelease(
            JSONObject(
                """{"tag_name":"v1.21.0","prerelease":false,"draft":false}""",
            ),
            currentVersion = "1.20.9-beta",
        )
        assertEquals(AppUpdateCheckResult.ChannelUnavailable, result)
    }

    @Test
    fun invalidVersion_isNotNewer() {
        assertFalse(AppUpdateChecker.isNewerVersion("latest", "1.10"))
    }

    @Test
    fun releasePrefixVersion_isRecognized() {
        assertTrue(AppUpdateChecker.isNewerVersion("release-v1.11.0", "1.10.1"))
    }

    @Test
    fun newerRelease_isParsedWithApkDownload() {
        val result = AppUpdateChecker.parseRelease(
            JSONObject(
                """
                {
                  "tag_name": "v1.11",
                  "name": "BILI 1.11",
                  "body": "## 更新内容\n- 新功能",
                  "html_url": "https://example.com/release",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {
                      "name": "BILI-1.11-release.apk",
                      "url": "https://api.example.com/releases/assets/123",
                      "browser_download_url": "https://example.com/BILI-1.11-release.apk"
                    }
                  ]
                }
                """.trimIndent(),
            ),
            currentVersion = "1.10",
        )
        assertTrue(result is AppUpdateCheckResult.Available)
        val update = (result as AppUpdateCheckResult.Available).update
        assertEquals("1.11", update.versionName)
        assertEquals("https://example.com/BILI-1.11-release.apk", update.downloadUrl)
        assertEquals("https://api.example.com/releases/assets/123", update.installUrl)
        assertEquals("更新内容\n- 新功能", update.notes)
    }

    @Test
    fun sameRelease_isReportedAsUpToDate() {
        val result = AppUpdateChecker.parseRelease(
            JSONObject(
                """{"tag_name":"v1.10","name":"BILI 1.10","html_url":"https://example.com"}""",
            ),
            currentVersion = "1.10",
        )
        assertEquals(AppUpdateCheckResult.UpToDate, result)
    }

    @Test
    fun releaseList_ignoresPrereleaseAndFindsNewestStableVersion() {
        val result = AppUpdateChecker.parseReleases(
            JSONArray(
                """
                [
                  {"tag_name":"v2.0-beta01","prerelease":true,"draft":false},
                  {"tag_name":"release-v1.12.0","name":"BILI 1.12","prerelease":false,"draft":false},
                  {"tag_name":"v1.11.0","prerelease":false,"draft":false}
                ]
                """.trimIndent(),
            ),
            currentVersion = "1.10.1",
        )

        assertTrue(result is AppUpdateCheckResult.Available)
        assertEquals("1.12.0", (result as AppUpdateCheckResult.Available).update.versionName)
    }
}
