package com.newsreader.service

import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.lang.reflect.Method

/**
 * JVM regression for the guid a sync writes. Routine sync now updates the row stored under
 * `(guid, feedId)`, so a blank `<guid></guid>` must not collapse two distinct items onto one row:
 * it has to fall back to a value that keeps them apart.
 */
@RunWith(RobolectricTestRunner::class)
class RssParserTest {

    private lateinit var parser: RssParser
    private lateinit var parseRssFeedMethod: Method

    @Before
    fun setup() {
        parser = RssParser()
        parseRssFeedMethod = RssParser::class.java.getDeclaredMethod(
            "parseRssFeed",
            InputStream::class.java,
            String::class.java,
            Long::class.javaPrimitiveType
        ).also { it.isAccessible = true }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parse(xml: String, feedId: Long = 1L): Pair<Feed?, List<Article>> =
        parseRssFeedMethod.invoke(
            parser,
            ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)),
            "https://example.com/feed.xml",
            feedId
        ) as Pair<Feed?, List<Article>>

    @Test
    fun blankGuidIsTreatedAsAbsentSoDistinctItemsStayDistinct() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item>
                <title>First</title>
                <link>https://example.com/one</link>
                <guid></guid>
            </item>
            <item>
                <title>Second</title>
                <link>https://example.com/two</link>
                <guid>   </guid>
            </item>
            </channel></rss>"""

        val (_, articles) = parse(xml)

        assertEquals(2, articles.size)
        assertEquals("https://example.com/one", articles[0].guid)
        assertEquals("https://example.com/two", articles[1].guid)
        assertNotEquals(articles[0].guid, articles[1].guid)
    }

    @Test
    fun blankGuidWithBlankLinkFallsBackToTitleAndDate() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item>
                <title>Undated post</title>
                <link></link>
                <guid></guid>
            </item>
            </channel></rss>"""

        val (_, articles) = parse(xml)

        assertEquals("Undated post_0", articles.single().guid)
    }

    @Test
    fun presentGuidIsUsedVerbatim() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item>
                <title>Kept</title>
                <link>https://example.com/ignored</link>
                <guid>urn:uuid:0a3c</guid>
            </item>
            </channel></rss>"""

        val (_, articles) = parse(xml)

        assertEquals("urn:uuid:0a3c", articles.single().guid)
    }
}
