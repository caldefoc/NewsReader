package com.newsreader.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class FeedDateParserTest {

    @Test
    fun rfc1123WithSecondsAndNumericOffsetReturnsExactEpoch() {
        assertEquals(1704110400000L, parse("Mon, 01 Jan 2024 12:00:00 +0000"))
    }

    @Test
    fun rfc822WithoutSecondsReturnsExactEpoch() {
        assertEquals(1793730300000L, parse("Tue, 03 Nov 2026 18:25 +0000"))
    }

    @Test
    fun rfcWithoutWeekdayReturnsExactEpoch() {
        assertEquals(1704110400000L, parse("01 Jan 2024 12:00:00 +0000"))
    }

    @Test
    fun rfcWithWrongWeekdayStillReturnsExactEpoch() {
        // 2026-11-03 is a Tuesday; real feeds regularly emit a stale or off-by-one weekday.
        // A wrong weekday must not discard an otherwise valid publication date.
        val correctWeekday = parse("Tue, 03 Nov 2026 18:25:45 +0000")
        val wrongWeekday = parse("Mon, 03 Nov 2026 18:25:45 +0000")

        assertEquals(1793730345000L, correctWeekday)
        assertEquals(1793730345000L, wrongWeekday)
        assertEquals(correctWeekday, wrongWeekday)
    }

    @Test
    fun rfcWithGarbledOrAbsentWeekdayStillReturnsExactEpoch() {
        listOf(
            "Mon 03 Nov 2026 18:25:45 +0000",
            "Xyz, 03 Nov 2026 18:25:45 +0000",
            "Tuesday, 03 Nov 2026 18:25:45 +0000",
            "03 Nov 2026 18:25:45 +0000"
        ).forEach { value ->
            assertEquals("Weekday in '$value' must not gate the parse", 1793730345000L, parse(value))
        }
    }

    @Test
    fun rfcNumericOffsetIsApplied() {
        assertEquals(1793748345000L, parse("Tue, 03 Nov 2026 18:25:45 -0500"))
    }

    @Test
    fun obsoleteNorthAmericanZonesUseTheirHistoricalFixedOffsets() {
        val fixtures = mapOf(
            "EST" to 1793748345000L,
            "EDT" to 1793744745000L,
            "CST" to 1793751945000L,
            "CDT" to 1793748345000L,
            "MST" to 1793755545000L,
            "MDT" to 1793751945000L,
            "PST" to 1793759145000L,
            "PDT" to 1793755545000L
        )

        fixtures.forEach { (zone, expectedEpoch) ->
            assertEquals(
                "Unexpected epoch for $zone",
                expectedEpoch,
                parse("Tue, 03 Nov 2026 18:25:45 $zone")
            )
        }
    }

    @Test
    fun iso8601UtcReturnsExactEpoch() {
        assertEquals(1718440200000L, parse("2024-06-15T08:30:00Z"))
    }

    @Test
    fun rfc3339OffsetIsApplied() {
        assertEquals(1718420400000L, parse("2024-06-15T08:30:00+05:30"))
    }

    @Test
    fun iso8601FractionalSecondsArePreserved() {
        assertEquals(1718440200123L, parse("2024-06-15T08:30:00.123Z"))
        assertEquals(1718454600123L, parse("2024-06-15T08:30:00.123456-04:00"))
    }

    @Test
    fun iso8601WithoutOffsetUsesUtcRatherThanDefaultTimezone() {
        val originalLocale = Locale.getDefault()
        val originalTimeZone = TimeZone.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            TimeZone.setDefault(TimeZone.getTimeZone("GMT+09:00"))

            assertEquals(1704110400000L, parse("2024-01-01T12:00:00"))
            assertEquals(1704110400000L, parse("Mon, 01 Jan 2024 12:00:00 GMT"))
        } finally {
            Locale.setDefault(originalLocale)
            TimeZone.setDefault(originalTimeZone)
        }
    }

    @Test
    fun blankAndInvalidInputReturnNull() {
        assertNull(parse(null))
        assertNull(parse(""))
        assertNull(parse("   "))
        assertNull(parse("not-a-date"))
        assertNull(parse("Tue, 03 Nov 2026 18:25 XYZ"))
        assertNull(parse("2024-02-30T10:15:00Z"))
    }

    @Test
    fun instantsBeyondTheMillisecondRangeReturnNullWithoutThrowing() {
        // A far-future date must become undated, not an exception that empties the whole feed.
        assertNull(parse("+999999999-06-15T08:30:00Z"))
        assertNull(parse("+999999999-06-15T08:30:00"))
        assertNull(parse("Mon, 15 Jun +999999999 08:30:00 +0000"))
    }

    @Test
    fun rssEntityBoundaryPreservesDatesAndUsesZeroForUnknownDates() {
        assertEquals(
            1793730300000L,
            parseArticlePubDate("Tue, 03 Nov 2026 18:25 +0000")
        )
        assertEquals(0L, parseArticlePubDate("not-a-date"))
        assertEquals(0L, parseArticlePubDate(null))
    }

    private fun parse(value: String?): Long? = FeedDateParser.parseToEpochMillis(value)

    private fun parseArticlePubDate(value: String?): Long {
        val item = mutableMapOf(
            "title" to "Article",
            "link" to "https://example.com/article"
        )
        value?.let { item["pubDate"] = it }
        val method = RssParser::class.java.getDeclaredMethod(
            "convertMapToArticle",
            Map::class.java,
            Long::class.javaPrimitiveType
        )
        method.isAccessible = true
        val article = method.invoke(RssParser(), item, 1L) as com.newsreader.data.model.Article
        return article.pubDate
    }
}
