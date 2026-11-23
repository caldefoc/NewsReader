package com.newsreader.data.remote

import okhttp3.MediaType
import java.io.IOException

/**
 * Fully consumed, decompressed and size-checked body, plus the cache validators the server returned.
 *
 * A `304 Not Modified` has no body: [bytes] is empty, [notModified] is true, and [etag]/[lastModified]
 * carry whatever the server chose to resend. Contains no request URL, so it is safe to retain.
 */
class FeedResponse internal constructor(
    val bytes: ByteArray,
    val contentType: MediaType,
    val etag: String? = null,
    val lastModified: String? = null,
    val notModified: Boolean = false
) {
    fun text(): String = bytes.toString(contentType.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
}

/** Safe to display/log: neither server text, request URLs nor original exception causes are retained. */
class FeedFetchException internal constructor(
    val reason: Reason,
    val statusCode: Int? = null
) : IOException(when (reason) {
    Reason.INVALID_URL -> "That address is not a valid HTTP or HTTPS URL"
    Reason.CLEARTEXT -> "Unencrypted HTTP is not supported; use HTTPS"
    Reason.REDIRECT_LIMIT -> "The server redirected too many times"
    Reason.CONTENT_TYPE -> "The server returned an unsupported content type or encoding"
    Reason.TOO_LARGE -> "The document exceeds the download size limit"
    Reason.HTTP_STATUS -> "The server returned HTTP $statusCode"
    Reason.TIMEOUT -> "The server took too long to respond"
    Reason.TRUNCATED -> "The server returned an incomplete or damaged response"
    Reason.NETWORK -> "Could not reach the feed"
}) {
    enum class Reason { INVALID_URL, CLEARTEXT, REDIRECT_LIMIT, CONTENT_TYPE, TOO_LARGE, HTTP_STATUS, TIMEOUT, TRUNCATED, NETWORK }

    val retryable: Boolean get() = when (reason) {
        Reason.TIMEOUT, Reason.TRUNCATED, Reason.NETWORK -> true
        Reason.HTTP_STATUS -> statusCode == 408 || statusCode == 429 || statusCode in 500..599
        else -> false
    }
}
