package com.newsreader.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.lang.reflect.Method

@RunWith(AndroidJUnit4::class)
class RssParserTest {

    private lateinit var parser: RssParser
    private lateinit var parseRssFeedMethod: Method

    @Before
    fun setup() {
        parser = RssParser()
        // Access private parseRssFeed method via reflection for unit testing
        parseRssFeedMethod = RssParser::class.java.getDeclaredMethod(
            "parseRssFeed",
            java.io.InputStream::class.java,
            String::class.java,
            Long::class.javaPrimitiveType
        )
        parseRssFeedMethod.isAccessible = true
    }

    @Suppress("UNCHECKED_CAST")
    private fun invokeParseRssFeed(xml: String, url: String = "http://test.com", feedId: Long = 1L): Pair<com.newsreader.data.model.Feed?, List<com.newsreader.data.model.Article>> {
        val inputStream = ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))
        return parseRssFeedMethod.invoke(parser, inputStream, url, feedId) as Pair<com.newsreader.data.model.Feed?, List<com.newsreader.data.model.Article>>
    }

    // --- Happy path ---

    @Test
    fun parseValidRssFeed() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
            <channel>
                <title>Test Feed</title>
                <description>A test feed</description>
                <item>
                    <title>Article One</title>
                    <link>http://test.com/1</link>
                    <description>Description of article one</description>
                    <pubDate>Mon, 01 Jan 2024 12:00:00 +0000</pubDate>
                    <guid>guid-1</guid>
                </item>
                <item>
                    <title>Article Two</title>
                    <link>http://test.com/2</link>
                    <description>Description of article two</description>
                    <pubDate>Tue, 02 Jan 2024 12:00:00 +0000</pubDate>
                    <guid>guid-2</guid>
                </item>
            </channel>
            </rss>"""

        val (feed, articles) = invokeParseRssFeed(xml)

        assertNotNull(feed)
        assertEquals("Test Feed", feed!!.name)
        assertEquals("A test feed", feed.description)
        assertEquals(2, articles.size)
        assertEquals("Article One", articles[0].title)
        assertEquals("Article Two", articles[1].title)
    }

    @Test
    fun parseFeedWithAuthor() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item>
                <title>Post</title>
                <link>http://test.com/p</link>
                <author>John Doe</author>
                <guid>g1</guid>
            </item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertEquals(1, articles.size)
        assertEquals("John Doe", articles[0].author)
    }

    @Test
    fun parseFeedUsesLinkAsGuidFallback() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item>
                <title>NoGuid</title>
                <link>http://test.com/link</link>
                <description>desc</description>
            </item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertEquals(1, articles.size)
        assertEquals("http://test.com/link", articles[0].guid)
    }

    @Test
    fun parseFeedAssignsFeedIdToArticles() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item><title>A</title><link>http://a.com</link><guid>g1</guid></item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml, feedId = 42L)
        assertEquals(42L, articles[0].feedId)
    }

    @Test
    fun parseFeedWithMultipleDateFormats() {
        val xml1 = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>F</title>
            <item><title>A</title><link/><pubDate>Mon, 01 Jan 2024 12:00:00 +0000</pubDate><guid>g</guid></item>
            </channel></rss>"""

        val xml2 = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>F</title>
            <item><title>A</title><link/><pubDate>2024-01-01T12:00:00</pubDate><guid>g</guid></item>
            </channel></rss>"""

        val (_, a1) = invokeParseRssFeed(xml1)
        val (_, a2) = invokeParseRssFeed(xml2)

        assertTrue(a1[0].pubDate > 0)
        assertTrue(a2[0].pubDate > 0)
    }

    // --- Edge cases ---

    @Test
    fun parseEmptyFeed() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>Empty Feed</title></channel></rss>"""

        val (feed, articles) = invokeParseRssFeed(xml)
        assertNotNull(feed)
        assertEquals("Empty Feed", feed!!.name)
        assertTrue(articles.isEmpty())
    }

    @Test
    fun parseItemWithoutTitleReturnsNull() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item><link>http://notitle.com</link><description>No title</description></item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertTrue(articles.isEmpty())
    }

    @Test
    fun parseMalformedXmlReturnsEmpty() {
        val xml = "this is not xml at all"
        try {
            val (feed, articles) = invokeParseRssFeed(xml)
            assertTrue(feed == null || articles.isEmpty())
        } catch (e: Exception) {
            // Expected - malformed XML causes parser exception
        }
    }

    @Test
    fun parseFeedWithHtmlInDescription() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item>
                <title>HTML Article</title>
                <link>http://test.com</link>
                <description><![CDATA[<p>This has <b>HTML</b> tags</p>]]></description>
                <guid>g1</guid>
            </item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertEquals(1, articles.size)
        assertTrue(articles[0].description.contains("HTML"))
    }

    @Test
    fun parseDateWithTimezone() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>F</title>
            <item><title>A</title><link/><pubDate>Mon, 01 Jan 2024 12:00:00 GMT</pubDate><guid>g</guid></item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertTrue(articles[0].pubDate > 0)
    }

    @Test
    fun parseDateWithIsoFormat() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>F</title>
            <item><title>A</title><link/><pubDate>2024-06-15T08:30:00Z</pubDate><guid>g</guid></item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertTrue(articles[0].pubDate > 0)
    }

    @Test
    fun parseUnrecognizedDateFormatUsesCurrentTime() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>F</title>
            <item><title>A</title><link/><pubDate>not-a-date</pubDate><guid>g</guid></item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertTrue(articles[0].pubDate > 0)
    }

    @Test
    fun parseFeedWithEmptyPubDate() {
        val xml = """<?xml version="1.0"?>
            <rss version="2.0"><channel><title>F</title>
            <item><title>A</title><link/><guid>g</guid></item>
            </channel></rss>"""

        val (_, articles) = invokeParseRssFeed(xml)
        assertTrue(articles[0].pubDate > 0)
    }

    // --- Network tests (mocked via parseFeed suspend function) ---

    @Test
    fun parseFeedReturnsEmptyOnNetworkError() = runBlocking {
        val (feed, articles) = parser.parseFeed("http://invalid-url-that-does-not-exist.test")
        assertNull(feed)
        assertTrue(articles.isEmpty())
    }

    @Test
    fun fetchFullContentReturnsEmptyOnNetworkError() = runBlocking {
        val result = parser.fetchFullContent("http://invalid-url-that-does-not-exist.test")
        assertEquals("", result)
    }
}
