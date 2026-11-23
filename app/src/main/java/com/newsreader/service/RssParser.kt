package com.newsreader.service

import android.util.Log
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.remote.FeedFetcher
import com.newsreader.data.remote.FeedUrlPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/**
 * Feed parser for RSS 2.0, Atom and RDF, plus JSON Feed through [JsonFeedParser].
 *
 * Parsing is transport-independent: [parseRss] consumes bytes and a charset and never touches the
 * network, so fixtures and the sync path exercise exactly the same code. [parseFeed] is the only
 * method that fetches, and it picks a dialect once — a document is never parsed as both XML and JSON.
 */
class RssParser(private val fetcher: FeedFetcher = FeedFetcher()) {

    /**
     * Validators the next [parseFeed] should send. Seeded by the sync service from the stored feed row
     * immediately before the call. Plain fields (not methods) so a MockK-built parser in the existing
     * sync tests is unaffected: reading/writing a field on the proxy never invokes a mocked method.
     */
    @JvmField
    var currentValidators: FetchValidators? = null

    /** Validators and 304 status observed by the most recent [parseFeed]. Null for mocked parsers. */
    @JvmField
    var lastFetch: FetchMetadata? = null

    suspend fun parseFeed(url: String, feedId: Long = 0): Pair<Feed?, List<Article>> =
        withContext(Dispatchers.IO) {
            try {
                val previous = currentValidators
                val response = fetcher.fetchFeed(url, previous?.etag, previous?.lastModified)
                lastFetch = FetchMetadata(
                    etag = response.etag ?: previous?.etag,
                    lastModified = response.lastModified ?: previous?.lastModified,
                    notModified = response.notModified
                )
                // A 304 has no body: the caller is expected to read [lastFetch] and skip ingestion.
                if (response.notModified) return@withContext Pair(null, emptyList())

                val charset = response.contentType.charset(Charsets.UTF_8)?.name() ?: "UTF-8"
                val result = parseDocument(
                    bytes = response.bytes,
                    charset = charset,
                    nowMillis = System.currentTimeMillis(),
                    feedUrl = url,
                    feedId = feedId,
                    declaredJson = isJsonFeedContentType(response.contentType.toString())
                )
                Pair(result.feed, result.articles)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                Log.e("RssParser", "Network error parsing feed at ${FeedUrlPolicy.safeHost(url)}")
                throw error
            } catch (error: Exception) {
                Log.e("RssParser", "Error parsing feed at ${FeedUrlPolicy.safeHost(url)}")
                Pair(null, emptyList())
            }
        }

    /**
     * Chooses the dialect once. The declared content type wins, and a body whose first non-space byte
     * is `{` is treated as JSON even when mislabelled — but a document is then parsed by exactly one
     * reader, so HTML or JSON is never fed to the XML state machine.
     */
    internal fun parseDocument(
        bytes: ByteArray,
        charset: String,
        nowMillis: Long,
        feedUrl: String,
        feedId: Long,
        declaredJson: Boolean
    ): ParseResult {
        val isJson = declaredJson || looksLikeJsonFeed(bytes)
        return if (isJson) {
            JsonFeedParser.parse(bytes, feedUrl, feedId, nowMillis)
        } else {
            parseRss(bytes, charset, nowMillis, feedUrl, feedId)
        }
    }

    /** Transport-independent XML parse. The exact three-argument shape is part of the public contract. */
    fun parseRss(bytes: ByteArray, charset: String, nowMillis: Long): ParseResult =
        parseRss(bytes, charset, nowMillis, "", 0L)

    /** UTF-8 wrapper for callers that already know the encoding. */
    fun parseRssUtf8(bytes: ByteArray, nowMillis: Long): ParseResult =
        parseRss(bytes, "UTF-8", nowMillis)

    internal fun parseRss(
        bytes: ByteArray,
        charset: String,
        nowMillis: Long,
        feedUrl: String,
        feedId: Long
    ): ParseResult = try {
        val (feed, articles) = parseRssStream(ByteArrayInputStream(bytes), feedUrl, feedId, charset)
        ParseResult.of(feed, articles)
    } catch (_: Exception) {
        // A malformed document is a parse failure, never an exception that could blank a batch.
        ParseResult.failure()
    }

    /**
     * Retained with its original signature because two test suites reflect on it. It is a thin UTF-8
     * delegate over [parseRssStream] so the state machine below stays in one place.
     */
    private fun parseRssFeed(inputStream: InputStream, url: String, feedId: Long): Pair<Feed?, List<Article>> =
        parseRssStream(inputStream, url, feedId, "UTF-8")

    private fun parseRssStream(
        inputStream: InputStream,
        url: String,
        feedId: Long,
        charset: String
    ): Pair<Feed?, List<Article>> {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = false
        val parser = factory.newPullParser()
        parser.setInput(inputStream, charset)

        var feedTitle = ""
        var feedDescription = ""
        val articles = mutableListOf<Article>()

        var eventType = parser.eventType
        var currentItem: MutableMap<String, String>? = null

        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase(Locale.ROOT)) {
                        "title" -> {
                            // Ownership is decided by nesting, never by whether the channel value is
                            // still empty: a feed without a channel <title> would otherwise swallow the
                            // first item's title.
                            val text = parser.nextText().trim()
                            val item = currentItem
                            if (item != null) {
                                item["title"] = text
                            } else if (feedTitle.isEmpty()) {
                                feedTitle = text
                            }
                        }
                        "description" -> {
                            val text = parser.nextText().trim()
                            val item = currentItem
                            if (item != null) {
                                item["description"] = text
                            } else if (feedDescription.isEmpty()) {
                                feedDescription = text
                            }
                        }
                        "summary" -> {
                            currentItem?.let { item -> if (item["description"].isNullOrEmpty()) item["description"] = parser.nextText().trim() }
                        }
                        "link" -> {
                            currentItem?.let { item ->
                                val href = parser.getAttributeValue(null, "href")
                                val rel = parser.getAttributeValue(null, "rel")?.lowercase(Locale.ROOT)
                                if (!href.isNullOrBlank()) {
                                    when (rel) {
                                        "enclosure" -> {
                                            item["enclosureUrl"] = href
                                            parser.getAttributeValue(null, "type")?.let { item["enclosureType"] = it }
                                        }
                                        null, "alternate" -> if (item["link"].isNullOrEmpty()) item["link"] = href
                                    }
                                } else {
                                    item["link"] = parser.nextText().trim()
                                }
                            }
                        }
                        "pubdate", "published" -> {
                            currentItem?.set("pubDate", parser.nextText().trim())
                        }
                        "updated" -> {
                            currentItem?.let { item ->
                                if (item["pubDate"].isNullOrEmpty()) item["pubDate"] = parser.nextText().trim()
                            }
                        }
                        "author", "dc:creator" -> {
                            currentItem?.let { item ->
                                if (item["author"].isNullOrEmpty()) item["author"] = parser.nextText().trim()
                            }
                        }
                        "name" -> {
                            // Atom wraps the author in <author><name>…</name></author>; the parent tag
                            // yields no text of its own, so the name is what actually carries it.
                            currentItem?.let { item ->
                                if (item["author"].isNullOrEmpty()) item["author"] = parser.nextText().trim()
                            }
                        }
                        "guid", "id" -> {
                            currentItem?.let { item ->
                                if (item["guid"].isNullOrEmpty()) item["guid"] = parser.nextText().trim()
                            }
                        }
                        "content", "content:encoded" -> {
                            currentItem?.set("content", parser.nextText().trim())
                        }
                        "enclosure" -> {
                            currentItem?.let { item ->
                                parser.getAttributeValue(null, "url")?.takeIf { it.isNotBlank() }?.let {
                                    item["enclosureUrl"] = it
                                }
                                parser.getAttributeValue(null, "type")?.takeIf { it.isNotBlank() }?.let {
                                    item["enclosureType"] = it
                                }
                            }
                        }
                        "media:thumbnail" -> {
                            currentItem?.let { item ->
                                parser.getAttributeValue(null, "url")?.let { item["image"] = it }
                            }
                        }
                        "media:content" -> {
                            currentItem?.let { item ->
                                val mediaUrl = parser.getAttributeValue(null, "url")
                                val mediaType = parser.getAttributeValue(null, "type")
                                if (!mediaUrl.isNullOrBlank()) {
                                    if (mediaType?.startsWith("image/") == true) {
                                        if (item["image"].isNullOrEmpty()) item["image"] = mediaUrl
                                    } else if (item["enclosureUrl"].isNullOrEmpty()) {
                                        item["enclosureUrl"] = mediaUrl
                                        if (!mediaType.isNullOrBlank()) item["enclosureType"] = mediaType
                                    }
                                }
                                parser.getAttributeValue(null, "duration")?.let {
                                    item["duration"] = it
                                }
                            }
                        }
                        "item", "entry" -> {
                            currentItem = mutableMapOf()
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("item", ignoreCase = true) || parser.name.equals("entry", ignoreCase = true)) {
                        currentItem?.let { item ->
                            val article = convertMapToArticle(item, feedId, url)
                            article?.let { articles.add(it) }
                        }
                        currentItem = null
                    }
                }
            }
            eventType = parser.next()
        }

        val feed = if (feedTitle.isNotEmpty()) {
            Feed(name = feedTitle, url = url, description = feedDescription)
        } else {
            null
        }

        return Pair(feed, articles)
    }

    /**
     * The two-argument form is reflected on by [FeedDateParserTest]; it delegates with no base URL so
     * an already-absolute link is preserved exactly as before.
     */
    private fun convertMapToArticle(item: Map<String, String>, feedId: Long): Article? =
        convertMapToArticle(item, feedId, "")

    private fun convertMapToArticle(item: Map<String, String>, feedId: Long, feedUrl: String): Article? {
        val title = FeedValues.sanitizedText(item["title"], FeedLimits.MAX_TITLE_CHARS)
        if (title.isEmpty()) return null
        val link = FeedValues.absoluteUrl(feedUrl, item["link"])
        val description = item["description"] ?: ""
        val content = item["content"]?.takeIf { it.isNotEmpty() } ?: description
        val pubDateStr = item["pubDate"] ?: ""
        val pubDate = FeedDateParser.parseToEpochMillis(pubDateStr) ?: 0L
        val author = FeedValues.sanitizedText(item["author"], FeedLimits.MAX_AUTHOR_CHARS)
        // A blank <guid></guid> counts as absent: sync updates rows by (guid, feedId), so an empty
        // guid would collapse every blank-guid item of a feed onto a single row.
        val guid = item["guid"]?.takeIf { it.isNotBlank() } ?: link.ifEmpty { "${title}_$pubDate" }
        val imageUrl = FeedValues.absoluteUrl(feedUrl, item["image"])
        val enclosureUrl = FeedValues.absoluteUrl(feedUrl, item["enclosureUrl"])

        return Article(
            feedId = feedId,
            title = title,
            link = link,
            description = description,
            content = content,
            pubDate = pubDate,
            author = author,
            imageUrl = imageUrl,
            guid = guid,
            enclosureUrl = enclosureUrl,
            enclosureType = item["enclosureType"].orEmpty(),
            mediaDurationMillis = FeedValues.durationMillis(item["duration"])
        )
    }

    suspend fun fetchFullContent(url: String): String = withContext(Dispatchers.IO) {
        try {
            fetcher.fetchArticle(url).text()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.e("RssParser", "Error fetching full content at ${FeedUrlPolicy.safeHost(url)}")
            ""
        }
    }
}
