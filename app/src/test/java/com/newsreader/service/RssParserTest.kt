package com.newsreader.service

import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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

    /**
     * Channel versus item ownership must be decided by XML nesting, not by whether the accumulated
     * channel value is still empty. A feed with no channel <description> previously had its first
     * item's description absorbed into the Feed, leaving that article stored with an empty
     * description and, because content mirrors it, an empty body.
     */
    @Test
    fun itemDescriptionIsNotStolenByAChannelThatHasNoDescription() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>Feed</title>
            <item>
                <title>First</title>
                <link>https://example.com/1</link>
                <description>&lt;p&gt;HTML body of the first item&lt;/p&gt;</description>
                <guid>g1</guid>
            </item>
            <item>
                <title>Second</title>
                <link>https://example.com/2</link>
                <description>second body</description>
                <guid>g2</guid>
            </item>
            </channel></rss>"""

        val (feed, articles) = parse(xml)

        assertEquals("Feed", feed!!.name)
        assertEquals("", feed.description)
        assertEquals(2, articles.size)
        assertEquals("<p>HTML body of the first item</p>", articles[0].description)
        assertEquals("second body", articles[1].description)
        // content is derived from description, so the first item must not lose its body text either.
        assertEquals("<p>HTML body of the first item</p>", articles[0].content)
    }

    @Test
    fun channelTitleIsNotTakenFromTheFirstItemWhenTheFeedHasNoTitle() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel>
            <item>
                <title>Only item</title>
                <link>https://example.com/1</link>
                <description>body</description>
                <guid>g1</guid>
            </item>
            </channel></rss>"""

        val (feed, articles) = parse(xml)

        assertEquals("Only item", articles.single().title)
        // No channel title means no feed record; the item's title must not be promoted to one.
        assertNull(feed)
    }
}
