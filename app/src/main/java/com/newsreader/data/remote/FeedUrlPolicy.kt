package com.newsreader.data.remote

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Shared Add/Edit/OPML validation. HTTP is recognized here, but fetching requires HTTPS. */
object FeedUrlPolicy {
    /** Canonical fetch/storage spelling; preserves path slashes and credential-bearing query bytes. */
    fun normalize(input: String): String = parse(input).toString()

    /** Duplicate key only: drop one terminal PATH slash, never a slash inside the query. */
    fun deduplicationKey(input: String): String {
        val url = parse(input)
        val query = url.encodedQuery?.let { "?$it" }.orEmpty()
        return url.toString().removeSuffix(query).removeSuffix("/") + query
    }

    fun parse(input: String): HttpUrl {
        val value = input.trim()
        // OkHttp deliberately tolerates hostless-looking spellings and backslashes; user input must
        // instead have an explicit authority. Never include rejected input in the exception.
        if (!value.matches(Regex("(?i)https?://[^/\\\\?#]+.*")) ||
            value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
            throw FeedFetchException(FeedFetchException.Reason.INVALID_URL)
        }
        return value.toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build()
            ?: throw FeedFetchException(FeedFetchException.Reason.INVALID_URL)
    }

    /** Host only, safe even when parsing fails. Never use a normalized URL as a log label. */
    fun safeHost(input: String): String = try {
        parse(input).host
    } catch (_: FeedFetchException) {
        "invalid host"
    }

    internal fun checkFetchAllowed(url: HttpUrl, allowCleartextForTests: Boolean, previous: HttpUrl? = null) {
        if (!url.isHttps && (!allowCleartextForTests || previous?.isHttps == true)) {
            throw FeedFetchException(FeedFetchException.Reason.CLEARTEXT)
        }
    }

    internal fun redirect(from: HttpUrl, location: String?): HttpUrl {
        val value = location?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw FeedFetchException(FeedFetchException.Reason.INVALID_URL)
        // Validate explicit schemes before resolution so lenient URL resolution cannot repair a
        // malformed absolute address. Relative targets are resolved then checked with the same policy.
        if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(value)) return parse(value)
        if (value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) {
            throw FeedFetchException(FeedFetchException.Reason.INVALID_URL)
        }
        val resolved = from.resolve(value) ?: throw FeedFetchException(FeedFetchException.Reason.INVALID_URL)
        return parse(resolved.toString())
    }
}
