package com.newsreader.service

import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import org.jsoup.Jsoup
import java.net.URI
import java.util.Locale

/**
 * The single normalized output of every feed dialect (RSS 2.0, Atom, RDF, JSON Feed). Both parsers
 * produce this from their own wire format, so callers never branch on which format a feed used.
 *
 * A malformed *document* yields [success] == false with no feed; a malformed *item* is dropped while
 * the rest of the document is still returned, because one bad entry must not blank a whole feed.
 */
data class ParseResult(
    val success: Boolean,
    val feed: Feed? = null,
    val articles: List<Article> = emptyList()
) {
    companion object {
        fun failure(): ParseResult = ParseResult(success = false)

        fun of(feed: Feed?, articles: List<Article>): ParseResult = ParseResult(
            success = true,
            feed = feed,
            // The cap is applied at the single ingest point rather than in each parser, so RSS and
            // JSON cannot drift apart on how many entries they will store.
            articles = articles.take(FeedLimits.MAX_ARTICLES_PER_FEED)
        )
    }
}

/** Hard bounds shared by every dialect, so a hostile or runaway document cannot exhaust the device. */
object FeedLimits {    /** Maximum entries accepted from one document. */
    const val MAX_ARTICLES_PER_FEED = 500

    /** Maximum characters retained for a title after sanitization. */
    const val MAX_TITLE_CHARS = 512

    /** Maximum characters retained for an author/byline after sanitization. */
    const val MAX_AUTHOR_CHARS = 256

    /** Maximum characters retained for a feed description. */
    const val MAX_DESCRIPTION_CHARS = 2_000
}

/** Validators stored on a feed row and sent on the next conditional request. */
data class FetchValidators(
    val etag: String?,
    val lastModified: String?
)

/** Validators and status observed by one fetch, used by the sync service to update the feed row. */
data class FetchMetadata(
    val etag: String?,
    val lastModified: String?,
    val notModified: Boolean
)

/**
 * Value normalization shared by the RSS/Atom and JSON Feed readers.
 *
 * Titles and authors arrive as untrusted markup fragments; storing them verbatim would let a feed
 * inject script-bearing text into list rows and notifications. Everything here is deterministic and
 * bounded so the same bytes always produce the same stored value.
 */
object FeedValues {

    /** Strips tags, decodes entities, collapses whitespace and clamps to [limit] characters. */
    fun sanitizedText(raw: String?, limit: Int): String {
        if (raw.isNullOrEmpty()) return ""
        val flattened = Jsoup.parse(raw).text()
            .replace('\u0000', ' ')
            .collapseWhitespace()
            .trim()
        return if (flattened.length <= limit) flattened else flattened.substring(0, limit).trim()
    }

    /**
     * Resolves [reference] against [base]. Only absolute http(s) results survive: a `javascript:` or
     * `data:` target, or an unresolvable relative path, is dropped rather than stored.
     */
    fun absoluteUrl(base: String, reference: String?): String {
        val value = reference?.trim().orEmpty()
        if (value.isEmpty()) return ""
        val resolved = try {
            val ref = URI(value)
            if (ref.isAbsolute) ref else URI(base).resolve(ref)
        } catch (_: Exception) {
            return ""
        }
        val scheme = resolved.scheme?.lowercase(Locale.ROOT) ?: return ""
        if (scheme != "http" && scheme != "https") return ""
        return resolved.toString()
    }

    /**
     * Parses the duration shapes feeds actually emit: plain seconds, `SS`, `MM:SS` and `HH:MM:SS`.
     * Returns 0 ("not stated") rather than guessing when the value is unreadable.
     */
    fun durationMillis(raw: String?): Long {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return 0L
        return try {
            if (value.contains(':')) {
                val parts = value.split(':').map { it.trim().toLong() }
                val seconds = when (parts.size) {
                    2 -> parts[0] * 60 + parts[1]
                    3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                    else -> return 0L
                }
                seconds * 1_000L
            } else {
                value.toDoubleOrNull()?.let { (it * 1_000).toLong() } ?: 0L
            }
        } catch (_: NumberFormatException) {
            0L
        }
    }

    /** YouTube's canonical watch URL for an id, or empty when the id is not a plausible one. */
    fun youTubeWatchUrl(videoId: String?): String {
        val id = videoId?.trim().orEmpty()
        if (id.isEmpty() || !id.matches(Regex("[A-Za-z0-9_-]{6,20}"))) return ""
        return "https://www.youtube.com/watch?v=$id"
    }

    private fun String.collapseWhitespace(): String = replace(Regex("\\s+"), " ")
}
