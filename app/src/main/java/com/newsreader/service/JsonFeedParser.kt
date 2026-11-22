package com.newsreader.service

import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.util.Locale

/**
 * JSON Feed 1.0/1.1 parser, producing the same [ParseResult] as the XML readers.
 *
 * The document is decoded in two stages: the envelope once, then each `items[]` entry on its own.
 * That split is what lets one malformed entry be dropped while its siblings survive — decoding the
 * whole array at once would lose the entire document to a single bad field. A document that is not
 * even a JSON object, or whose envelope has a field of the wrong type, is a malformed document and
 * returns [ParseResult.success] == false.
 */
object JsonFeedParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = false
        explicitNulls = false
    }

    fun parse(bytes: ByteArray, feedUrl: String, feedId: Long, nowMillis: Long): ParseResult {
        val envelope = try {
            // A UTF-8 BOM is legal on the wire but not valid JSON syntax, so drop it before decoding.
            val text = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            json.decodeFromString(Envelope.serializer(), text)
        } catch (_: Exception) {
            return ParseResult.failure()
        }

        val resolvedFeedUrl = FeedValues.absoluteUrl(feedUrl, envelope.feed_url)
            .ifEmpty { feedUrl }
        val feed = envelope.title
            ?.let { FeedValues.sanitizedText(it, FeedLimits.MAX_TITLE_CHARS) }
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                Feed(
                    name = it,
                    url = resolvedFeedUrl,
                    description = FeedValues.sanitizedText(envelope.description, FeedLimits.MAX_DESCRIPTION_CHARS)
                )
            }

        // An expired feed is still a well-formed document; the publisher is telling us it stopped
        // updating. Honour it by accepting the feed but ingesting nothing, rather than failing it.
        if (envelope.expired == true) {
            return ParseResult.of(feed, emptyList())
        }

        val feedAuthors = envelope.authors.mapNotNull { it.name }
            .ifEmpty { listOfNotNull(envelope.author?.name) }

        val articles = envelope.items.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(Item.serializer(), element) }.getOrNull()
                ?.let { item ->
                    toArticle(item, feedAuthors, envelope.attachments, resolvedFeedUrl, feedId)
                }
        }
        return ParseResult.of(feed, articles)
    }

    private fun toArticle(
        item: Item,
        feedAuthors: List<String>,
        feedAttachments: List<Attachment>,
        feedUrl: String,
        feedId: Long
    ): Article? {
        val title = FeedValues.sanitizedText(item.title, FeedLimits.MAX_TITLE_CHARS)
        // An item with neither a link nor a title carries nothing a reader could open or label.
        if (title.isEmpty() && item.url.isNullOrBlank() && item.external_url.isNullOrBlank()) return null

        val link = FeedValues.absoluteUrl(feedUrl, item.url)
            .ifEmpty { FeedValues.absoluteUrl(feedUrl, item.external_url) }
        val externalUrl = FeedValues.absoluteUrl(feedUrl, item.external_url).ifEmpty { null }

        val body = item.content_html
            ?: item.content_text
            ?: item.summary
            ?: ""
        val description = item.summary ?: item.content_text ?: ""

        // Precedence: the item's own attachment, then its `_youtube` video, then a feed-level default
        // attachment that publishers use to mean "every entry in this feed carries this media". An
        // item-level `_youtube` beats an inherited default because it is explicitly about this entry.
        val directAttachment = item.attachments.firstOrNull { !it.url.isNullOrBlank() }
        val youTubeId = item.youtube?.video_id
        val inheritedAttachment = feedAttachments.firstOrNull { !it.url.isNullOrBlank() }
        val chosen = directAttachment
            ?: if (youTubeId == null) inheritedAttachment else null
        val enclosureUrl = when {
            chosen != null -> FeedValues.absoluteUrl(feedUrl, chosen.url)
            youTubeId != null -> FeedValues.youTubeWatchUrl(youTubeId)
            else -> ""
        }
        val enclosureType = when {
            chosen?.mime_type != null -> chosen.mime_type
            youTubeId != null && enclosureUrl.isNotEmpty() -> "video/youtube"
            else -> ""
        }
        val durationMillis = chosen?.duration_in_seconds
            ?.let { (it * 1_000).toLong().coerceAtLeast(0L) }
            ?: 0L

        val author = (item.authors.mapNotNull { it.name }.ifEmpty { feedAuthors })
            .firstOrNull()
            ?.let { FeedValues.sanitizedText(it, FeedLimits.MAX_AUTHOR_CHARS) }
            .orEmpty()

        val imageUrl = FeedValues.absoluteUrl(feedUrl, item.image)
            .ifEmpty {
                (item.attachments.ifEmpty { feedAttachments })
                    .firstOrNull { it.mime_type?.startsWith("image/") == true }
                    ?.let { FeedValues.absoluteUrl(feedUrl, it.url) }
                    .orEmpty()
            }

        val pubDate = FeedDateParser.parseToEpochMillis(item.date_published)
            ?: FeedDateParser.parseToEpochMillis(item.date_modified)
            ?: 0L

        val guid = item.id?.takeIf { it.isNotBlank() }
            ?: link.ifEmpty { "${title}_$pubDate" }

        return Article(
            feedId = feedId,
            title = title.ifEmpty { fallbackTitle(body) },
            link = link,
            description = description,
            content = body,
            pubDate = pubDate,
            author = author,
            imageUrl = imageUrl,
            guid = guid,
            enclosureUrl = enclosureUrl,
            enclosureType = enclosureType,
            externalUrl = externalUrl,
            mediaDurationMillis = durationMillis
        )
    }

    private fun fallbackTitle(body: String): String {
        val text = FeedValues.sanitizedText(body, 80)
        return text.ifEmpty { "Untitled" }
    }

    @Serializable
    private data class Envelope(
        val version: String? = null,
        val title: String? = null,
        val home_page_url: String? = null,
        val feed_url: String? = null,
        val description: String? = null,
        val icon: String? = null,
        val favicon: String? = null,
        val expired: Boolean? = null,
        val author: Author? = null,
        val authors: List<Author> = emptyList(),
        val items: List<JsonElement> = emptyList(),
        // Non-standard at the envelope level, but emitted by some podcast feeds to mean "every item".
        val attachments: List<Attachment> = emptyList()
    )

    @Serializable
    private data class Author(
        val name: String? = null,
        val url: String? = null
    )

    @Serializable
    private data class Attachment(
        val url: String? = null,
        val mime_type: String? = null,
        val title: String? = null,
        val size_in_bytes: Long? = null,
        val duration_in_seconds: Double? = null
    )

    @Serializable
    private data class Item(
        val id: String? = null,
        val url: String? = null,
        val external_url: String? = null,
        val title: String? = null,
        val content_html: String? = null,
        val content_text: String? = null,
        val summary: String? = null,
        val image: String? = null,
        val date_published: String? = null,
        val date_modified: String? = null,
        val author: Author? = null,
        val authors: List<Author> = emptyList(),
        val attachments: List<Attachment> = emptyList(),
        @kotlinx.serialization.SerialName("_youtube")
        val youtube: YouTube? = null
    )

    @Serializable
    private data class YouTube(
        val video_id: String? = null,
        val url: String? = null
    )
}

/** True when the document's first non-whitespace byte is `{`, i.e. it can only be JSON Feed. */
internal fun looksLikeJsonFeed(bytes: ByteArray): Boolean {
    var index = 0
    // Skip a UTF-8 byte-order mark, if present, before looking for the opening brace.
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
        index = 3
    }
    while (index < bytes.size && bytes[index].toInt().toChar().isWhitespace()) index++
    return index < bytes.size && bytes[index] == '{'.code.toByte()
}

/** The single lowercase MIME checked against feed HTTP headers for JSON Feed detection. */
internal fun isJsonFeedContentType(contentType: String?): Boolean {
    val type = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: return false
    return type == "application/json" || type == "application/feed+json" || type.endsWith("+json")
}
