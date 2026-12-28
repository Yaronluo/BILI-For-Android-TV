package com.bili.tv.player

import com.bili.tv.data.BiliApiClient
import com.bili.tv.data.BiliApiClient.SubtitleCue
import com.bili.tv.data.DefaultPlaybackSpeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 倍速/字幕纯逻辑回归测试（RED→GREEN）：档位严格为 B 站官方常规档位
 * （0.5x/0.75x/1.0x/1.25x/1.5x/2.0x，无 1.75x/3.0x），标签保持官方写法；
 * 字幕 cue 查找基于排序后的 fromMs 二分，区间半开 [from, to)，重叠时最早开始的
 * 仍在播放的 cue 优先；字幕响应竞态守卫（[canCommitSubtitleCues]）确保只有
 * 当前 video.id + 当前选中轨道的最新请求能提交 cue 状态。
 */
class PlayerSpeedAndSubtitleTest {

    @Test
    fun `official speed tiers contain only bilibili standard presets`() {
        assertEquals(
            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f),
            OFFICIAL_PLAYBACK_SPEEDS,
        )
        assertTrue(1.75f !in OFFICIAL_PLAYBACK_SPEEDS)
        assertTrue(3.0f !in OFFICIAL_PLAYBACK_SPEEDS)
    }

    @Test
    fun `official speed label keeps one decimal minimum`() {
        assertEquals("0.5x", officialPlaybackSpeedLabel(0.5f))
        assertEquals("0.75x", officialPlaybackSpeedLabel(0.75f))
        assertEquals("1.0x", officialPlaybackSpeedLabel(1.0f))
        assertEquals("1.25x", officialPlaybackSpeedLabel(1.25f))
        assertEquals("1.5x", officialPlaybackSpeedLabel(1.5f))
        assertEquals("2.0x", officialPlaybackSpeedLabel(2.0f))
    }

    @Test
    fun `default playback speed presets match official tiers exactly`() {
        assertEquals(
            listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f),
            DefaultPlaybackSpeed.entries.map { it.speed },
        )
        assertEquals(
            OFFICIAL_PLAYBACK_SPEEDS,
            DefaultPlaybackSpeed.entries.map { it.speed },
        )
    }

    @Test
    fun `default playback speed labels match official label format`() {
        DefaultPlaybackSpeed.entries.forEach { tier ->
            assertEquals(officialPlaybackSpeedLabel(tier.speed), tier.label)
        }
    }

    @Test
    fun `subtitle auto-enable stays off by default even with official tracks`() {
        val tracks = listOf(
            BiliApiClient.SubtitleTrack("zh", "zh", "中文（自动生成）", "https://example.com/zh.json"),
            BiliApiClient.SubtitleTrack("en", "en", "英文", "https://example.com/en.json"),
        )

        assertNull(subtitleAutoEnableTrack(tracks, defaultEnabled = false))
    }

    @Test
    fun `subtitle auto-enable picks first official track only when explicitly enabled`() {
        val tracks = listOf(
            BiliApiClient.SubtitleTrack("zh", "zh", "中文（自动生成）", "https://example.com/zh.json"),
            BiliApiClient.SubtitleTrack("en", "en", "英文", "https://example.com/en.json"),
        )

        assertEquals("zh", subtitleAutoEnableTrack(tracks, defaultEnabled = true)?.id)
        assertNull(subtitleAutoEnableTrack(emptyList(), defaultEnabled = true))
    }

    private fun cue(fromMs: Long, toMs: Long, content: String) = SubtitleCue(fromMs, toMs, content)

    @Test
    fun `active cue is found by binary search across sorted cues`() {
        val cues = listOf(
            cue(0L, 2_000L, "a"),
            cue(2_000L, 5_000L, "b"),
            cue(5_000L, 9_000L, "c"),
        )

        assertNull(activeSubtitleCue(cues, -100L))
        assertEquals("a", activeSubtitleCue(cues, 0L)?.content)
        assertEquals("a", activeSubtitleCue(cues, 1_999L)?.content)
        assertEquals("b", activeSubtitleCue(cues, 2_000L)?.content)
        assertEquals("c", activeSubtitleCue(cues, 8_999L)?.content)
        // half-open interval: exactly at toMs the cue is gone
        assertNull(activeSubtitleCue(cues, 9_000L))
        assertNull(activeSubtitleCue(cues, 50_000L))
    }

    @Test
    fun `overlapping cues resolve in favour of the earliest still active start`() {
        val cues = listOf(
            cue(0L, 10_000L, "earlier"),
            cue(5_000L, 15_000L, "later"),
        )

        assertEquals("earlier", activeSubtitleCue(cues, 7_000L)?.content)
        // after the earlier cue ends the later cue takes over
        assertEquals("later", activeSubtitleCue(cues, 12_000L)?.content)
    }

    @Test
    fun `empty cue list yields no active cue`() {
        assertNull(activeSubtitleCue(emptyList(), 1_000L))
    }

    @Test
    fun `stale subtitle cue response cannot commit over newer track or video`() {
        // 最新请求（同一 video.id、同一 track.id、token 一致）可以提交。
        assertTrue(canCommitSubtitleCues("v1", "zh", 3, "v1", "zh", 3))
        // 手动快速切换：旧轨道请求 token 落后，不得覆盖新轨道。
        assertFalse(canCommitSubtitleCues("v1", "zh", 2, "v1", "en", 3))
        // 同一轨道被再次选中：旧 token 请求失效，只有最新 token 可提交。
        assertFalse(canCommitSubtitleCues("v1", "zh", 2, "v1", "zh", 3))
        // 选择关闭（当前轨道为 null）使所有在途请求失效。
        assertFalse(canCommitSubtitleCues("v1", "zh", 2, "v1", null, 3))
        // video.id 切换：旧视频请求不得写入新视频状态（即便 token 碰巧相同）。
        assertFalse(canCommitSubtitleCues("v1", "zh", 0, "v2", "zh", 0))
        // 轨道被替换但 token 尚未变化（默认加载被手动选择打断）也不得提交。
        assertFalse(canCommitSubtitleCues("v1", "zh", 2, "v1", "en", 2))
    }
}
