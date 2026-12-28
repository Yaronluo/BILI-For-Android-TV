package com.bili.tv.ui.components

import com.bili.tv.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Deterministic tests for [VideoItem.displayPublishedText]'s cross-year formatting. All timestamps
 * are noon UTC on dates that cannot drift across a year boundary for any plausible timezone
 * offset, and the expected strings are computed from the same local clock the formatter uses — so
 * the only thing under test is that the year decision comes from the passed `nowSeconds` reference
 * clock and never from the real system year.
 */
class DisplayPublishedTextTest {

    private val PUB_2023_06_15 = 1686830400L
    private val PUB_2023_12_30 = 1703937600L
    private val PUB_2024_01_02 = 1704196800L
    private val NOW_2024_01_08 = 1704715200L
    private val NOW_2024_12_30 = 1735560000L
    private val PUB_2030_06_15 = 1907755200L
    private val NOW_2030_07_15 = 1910347200L

    private fun video(publishedAt: Long) = VideoItem(
        id = "BV1test",
        title = "Test",
        subtitle = "",
        description = "",
        duration = "00:00",
        category = "",
        views = "",
        accentStart = 0L,
        accentEnd = 0L,
        videoUrl = "",
        publishedAt = publishedAt,
    )

    /** Renders the same way the production formatter does, minus the year decision. */
    private fun localDateText(epochSeconds: Long, withYear: Boolean): String {
        val pattern = if (withYear) "yyyy-M-d" else "M-d"
        return SimpleDateFormat(pattern, Locale.CHINA).format(Date(epochSeconds * 1000))
    }

    private fun localYear(epochSeconds: Long): Int =
        Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000 }.get(Calendar.YEAR)

    @Test
    fun sameCalendarYearPublishOmitsYearNearYearEnd() {
        val text = video(PUB_2024_01_02).displayPublishedText(nowSeconds = NOW_2024_12_30)

        assertEquals(localDateText(PUB_2024_01_02, withYear = false), text)
        assertTrue("same-year must use M-d without the year: $text", Regex("""^\d{1,2}-\d{1,2}$""").matches(text))
    }

    @Test
    fun publishJustBeforeNewYearIncludesYearAgainstNextYearClock() {
        val text = video(PUB_2023_12_30).displayPublishedText(nowSeconds = NOW_2024_01_08)

        assertEquals(localDateText(PUB_2023_12_30, withYear = true), text)
        assertTrue("cross-year must use yyyy-M-d: $text", Regex("""^\d{4}-\d{1,2}-\d{1,2}$""").matches(text))
    }

    @Test
    fun crossYearPublishInMidYearIncludesYear() {
        val text = video(PUB_2023_06_15).displayPublishedText(nowSeconds = NOW_2024_12_30)

        assertEquals(localDateText(PUB_2023_06_15, withYear = true), text)
        assertTrue(Regex("""^\d{4}-\d{1,2}-\d{1,2}$""").matches(text))
    }

    @Test
    fun yearDecisionUsesPassedReferenceClockNotRealSystemYear() {
        // The reference clock is fixed far in the future. If the formatter read the real system
        // year (2024/2025…), the 2030 publish would be treated as cross-year and printed with a
        // yyyy- prefix — this test trips that regression until the machine's clock reaches 2030.
        val text = video(PUB_2030_06_15).displayPublishedText(nowSeconds = NOW_2030_07_15)

        assertEquals(localDateText(PUB_2030_06_15, withYear = false), text)
        assertTrue(Regex("""^\d{1,2}-\d{1,2}$""").matches(text))
        // Sanity: the fixed reference clock really is in 2030 and the publish in the same year.
        assertEquals(2030, localYear(PUB_2030_06_15))
        assertEquals(2030, localYear(NOW_2030_07_15))
    }
}
