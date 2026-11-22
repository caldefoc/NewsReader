package com.newsreader.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Behavioural tests for the JSON Feed 1.0/1.1 reader. The fixtures under `test/resources/feeds`
 * exercise the shapes real publishers emit: a healthy document, an expired feed, attachments,
 * `external_url`, a single broken item and a wholly broken document.
 */
class JsonFeedParserTest {

    private fun fixture(name: String): ByteArray =
        javaClass.getResourceAsStream("/feeds/$name")?.readBytes()
            ?: error("Missing fixture /feeds/$name")

    private fun parse(
        bytes: ByteArray,
        feedUrl: String = "https://example.com/feed.json",
        feedId: Long = 1L
    ): ParseResult = JsonFeedParser.parse(bytes, feedUrl, feedId, nowMillis = 0L)

    private fun parse(json: String, feedUrl: String = "https://example.com/feed.json"): ParseResult =
        parse(json.toByteArray(Charsets.UTF_8), feedUrl)

    @Test
    fun validFeedNormalizesEnvelopeItemsAndInheritedAuthor() {
        val result = parse(fixture("jsonfeed_valid.json"), feedId = 7L)

        assertTrue(result.success)
        val feed = result.feed!!
        assertEquals("Example JSON Feed", feed.name)
        assertEquals("https://example.com/feed.json", feed.url)
        assertEquals(2, result.articles.size)

        val first = result.articles[0]
        assertEquals(7L, first.feedId)
        // "<b>" in the title must be flattened to text, never stored as markup.
        assertEquals("First modern entry", first.title)
        assertEquals("https://example.com/articles/1", first.link)
        assertEquals("<p>Hello from JSON Feed.</p>", first.content)
        assertEquals("A short summary.", first.description)
        // A relative image path is resolved against the feed URL.
        assertEquals("https://example.com/img/one.png", first.imageUrl)
        assertEquals("Grace Hopper", first.author)
        assertEquals(1793527200000L, first.pubDate)
        assertEquals("https://example.com/articles/1", first.guid)
        assertNull(first.externalUrl)
        assertEquals("", first.enclosureUrl)

        val second = result.articles[1]
        assertEquals("Second entry", second.title)
        assertEquals("Plain text content.", second.content)
        assertEquals("Plain text content.", second.description)
        // No per-item author: falls back to the feed-level author.
        assertEquals("Ada Lovelace", second.author)
        assertEquals(1793619000000L, second.pubDate)
        assertEquals("second-entry", second.guid)
        assertEquals("", second.imageUrl)
    }

    @Test
    fun expiredFeedIsAcceptedWithNoArticles() {
        val result = parse(fixture("jsonfeed_expired.json"))

        assertTrue(result.success)
        // The publisher is telling us it stopped updating, not that the document is invalid.
        assertEquals("Retired Feed", result.feed!!.name)
        assertTrue(result.articles.isEmpty())
    }

    @Test
    fun itemAttachmentsYouTubeAndFeedDefaultsBecomeEnclosures() {
        val articles = parse(
            fixture("jsonfeed_attachments.json"),
            "https://example.com/media.json"
        ).articles
        assertEquals(3, articles.size)

        val ownEnclosure = articles[0]
        assertEquals("https://cdn.example.com/episode-1.mp3", ownEnclosure.enclosureUrl)
        assertEquals("audio/mpeg", ownEnclosure.enclosureType)
        assertEquals(3_725_500L, ownEnclosure.mediaDurationMillis)

        // No item-level attachment: the feed-level default applies.
        val inherited = articles[1]
        assertEquals("https://cdn.example.com/feed-default.mp3", inherited.enclosureUrl)
        assertEquals("audio/mpeg", inherited.enclosureType)
        assertEquals(65_000L, inherited.mediaDurationMillis)

        // An item-level `_youtube` beats the inherited feed default.
        val video = articles[2]
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", video.enclosureUrl)
        assertEquals("video/youtube", video.enclosureType)
        assertEquals(0L, video.mediaDurationMillis)
    }

    @Test
    fun externalUrlIsStoredAndUsedAsLinkWhenNoOwnUrl() {
        val article = parse(
            fixture("jsonfeed_external_url.json"),
            "https://example.com/external.json"
        ).articles.single()

        assertEquals("https://elsewhere.example.org/story", article.externalUrl)
        assertEquals("https://elsewhere.example.org/story", article.link)
        assertEquals("Only an external destination", article.title)
    }

    @Test
    fun malformedItemIsDroppedWhileSiblingsSurvive() {
        val result = parse(fixture("jsonfeed_malformed_item.json"))

        assertTrue(result.success)
        assertEquals(
            listOf("A good entry", "Another good entry"),
            result.articles.map { it.title }
        )
    }

    @Test
    fun malformedDocumentFailsWithoutPartialFeed() {
        val result = parse(fixture("jsonfeed_malformed_document.json"))

        assertFalse(result.success)
        assertNull(result.feed)
        assertTrue(result.articles.isEmpty())
    }

    @Test
    fun articleListIsCappedAtTheSharedLimit() {
        val items = (0 until FeedLimits.MAX_ARTICLES_PER_FEED + 100).joinToString(",") { index ->
            """{"id":"item-$index","url":"https://example.com/$index","title":"Entry $index"}"""
        }
        val result = parse(
            """{"version":"https://jsonfeed.org/version/1.1","title":"Big","items":[$items]}"""
        )

        assertTrue(result.success)
        assertEquals(FeedLimits.MAX_ARTICLES_PER_FEED, result.articles.size)
        assertEquals("Entry 0", result.articles.first().title)
    }

    @Test
    fun relativeFeedUrlResolvesAgainstTheRequestUrl() {
        val result = parse(
            """{"title":"Relative","feed_url":"alt.json","items":[]}""",
            "https://example.com/dir/feed"
        )

        assertTrue(result.success)
        assertEquals("https://example.com/dir/alt.json", result.feed!!.url)
    }

    @Test
    fun documentWithoutATitleKeepsItsArticlesButHasNoFeedRecord() {
        val result = parse(
            """{"version":"https://jsonfeed.org/version/1.1","items":[
                {"id":"1","url":"https://example.com/1","title":"Only item"}]}"""
        )

        assertTrue(result.success)
        assertNull(result.feed)
        assertEquals("Only item", result.articles.single().title)
    }

    @Test
    fun itemWithoutATitleFallsBackToItsTextContent() {
        val article = parse(
            """{"version":"https://jsonfeed.org/version/1.1","title":"F","items":[
                {"id":"1","url":"https://example.com/1","content_text":"<p>Body text</p>"}]}"""
        ).articles.single()

        assertEquals("Body text", article.title)
    }

    @Test
    fun jsonDetectionUsesTheContentTypeAndLeadingBrace() {
        assertTrue(looksLikeJsonFeed("   {".toByteArray(Charsets.UTF_8)))
        // A UTF-8 BOM must not hide the opening brace.
        assertTrue(looksLikeJsonFeed(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "{}".toByteArray()))
        assertFalse(looksLikeJsonFeed("<rss".toByteArray(Charsets.UTF_8)))

        assertTrue(isJsonFeedContentType("application/json; charset=utf-8"))
        assertTrue(isJsonFeedContentType("application/feed+json"))
        assertTrue(isJsonFeedContentType("application/vnd.example+json"))
        assertFalse(isJsonFeedContentType("text/xml"))
        assertFalse(isJsonFeedContentType(null))
    }
}
