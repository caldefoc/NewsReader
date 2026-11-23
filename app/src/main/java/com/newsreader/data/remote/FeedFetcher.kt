package com.newsreader.data.remote

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okio.Buffer
import okio.ForwardingSource
import okio.GzipSource
import okio.buffer
import java.io.IOException
import java.io.InterruptedIOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** HTTPS-only production transport. The internal cleartext allowance is only for local server tests. */
class FeedFetcher internal constructor(
    private val allowCleartextForTests: Boolean = false,
    connectTimeoutMillis: Long = 10_000,
    readTimeoutMillis: Long = 10_000,
    callTimeoutMillis: Long = 30_000,
    private val maxRedirects: Int = 5,
    transport: OkHttpClient = OkHttpClient()
) {
    init {
        require(connectTimeoutMillis > 0 && readTimeoutMillis > 0 && callTimeoutMillis > 0)
        require(maxRedirects >= 0)
    }

    // Retain injected TLS trust/listeners, but always enforce the fetcher's transport bounds.
    private val client = transport.newBuilder()
        .connectTimeout(connectTimeoutMillis, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMillis, TimeUnit.MILLISECONDS)
        .callTimeout(callTimeoutMillis, TimeUnit.MILLISECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    /**
     * Fetches a feed document. [etag]/[lastModified] are the validators persisted from the previous
     * successful fetch; when present they are sent as conditional headers and a `304` is returned as a
     * [FeedResponse] with [FeedResponse.notModified] set rather than as an error.
     */
    suspend fun fetchFeed(url: String, etag: String? = null, lastModified: String? = null): FeedResponse =
        fetch(url, FEED_MAX_BYTES, FEED_TYPES, etag, lastModified)

    suspend fun fetchArticle(url: String): FeedResponse = fetch(url, ARTICLE_MAX_BYTES, HTML_TYPES, null, null)

    private suspend fun fetch(
        input: String,
        limit: Int,
        acceptedTypes: Set<String>,
        etag: String?,
        lastModified: String?
    ): FeedResponse {
        var url = FeedUrlPolicy.parse(input)
        FeedUrlPolicy.checkFetchAllowed(url, allowCleartextForTests)
        var redirects = 0
        var retries = 0
        while (true) {
            val hop = request(url, limit, acceptedTypes, etag, lastModified)
            hop.document?.let { return it }
            val location = hop.location
            if (location != null) {
                val next = FeedUrlPolicy.redirect(url, location)
                FeedUrlPolicy.checkFetchAllowed(next, allowCleartextForTests, url)
                if (redirects++ >= maxRedirects) throw FeedFetchException(FeedFetchException.Reason.REDIRECT_LIMIT)
                url = next
                continue
            }

            val status = hop.retryStatus
            if (status != null) {
                // OkHttp answers a 503 carrying a short Retry-After with a follow-up inside the same
                // Call, so that send counts against the one retry instead of stacking beneath it.
                if (hop.transportRetried) retries++
                // At most one automatic retry for 429/503. The wait honours Retry-After but is clamped
                // so a hostile server cannot pin the caller for an hour.
                if (retries < MAX_AUTO_RETRIES && status in RETRY_STATUSES) {
                    retries++
                    delay(
                        (hop.retryAfterMillis ?: DEFAULT_RETRY_BACKOFF_MILLIS)
                            .coerceIn(0L, MAX_RETRY_WAIT_MILLIS)
                    )
                    continue
                }
                throw FeedFetchException(FeedFetchException.Reason.HTTP_STATUS, status)
            }
            // Defensive: every Hop that is neither a document, redirect nor retry status is a bug.
            throw FeedFetchException(FeedFetchException.Reason.HTTP_STATUS, 0)
        }
    }

    private class Hop(
        val document: FeedResponse? = null,
        val location: String? = null,
        val retryStatus: Int? = null,
        val retryAfterMillis: Long? = null,
        val transportRetried: Boolean = false
    )

    private suspend fun request(
        url: HttpUrl,
        limit: Int,
        acceptedTypes: Set<String>,
        etag: String?,
        lastModified: String?
    ): Hop = suspendCancellableCoroutine { continuation ->
        val builder = Request.Builder().url(url)
            .header("Accept", acceptedTypes.joinToString(", "))
            // Decode ourselves so both compressed framing errors and decompressed limits are
            // explicit. No unbounded body.string()/bytes(), including on error responses.
            .header("Accept-Encoding", "gzip")
        if (!etag.isNullOrBlank()) builder.header("If-None-Match", etag)
        if (!lastModified.isNullOrBlank()) builder.header("If-Modified-Since", lastModified)
        val call = client.newCall(builder.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(safeIoFailure(e, readingBody = false))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val hop = response.use {
                        when {
                            it.code == NOT_MODIFIED -> Hop(
                                document = FeedResponse(
                                    ByteArray(0),
                                    contentTypeFor(it),
                                    it.header("ETag"),
                                    it.header("Last-Modified"),
                                    notModified = true
                                )
                            )
                            // An absent Location stays an empty string rather than null so the loop below
                            // treats it as the redirect it is, and the policy rejects it as an invalid
                            // target instead of falling through as an unclassified status.
                            it.code in REDIRECT_CODES -> Hop(location = it.header("Location").orEmpty())
                            it.code in RETRY_STATUSES -> Hop(
                                retryStatus = it.code,
                                retryAfterMillis = parseRetryAfterMillis(it.header("Retry-After")),
                                // A follow-up send from the transport is recorded as the prior response
                                // of the one handed back, which is the only visible trace it leaves.
                                transportRetried = it.priorResponse != null
                            )
                            else -> {
                                if (!it.isSuccessful) throw FeedFetchException(FeedFetchException.Reason.HTTP_STATUS, it.code)
                                Hop(document = readDocument(it, limit, acceptedTypes))
                            }
                        }
                    }
                    continuation.resume(hop)
                } catch (error: IOException) {
                    continuation.resumeWithException(safeIoFailure(error, readingBody = true))
                }
            }
        })
    }

    private fun contentTypeFor(response: Response): MediaType =
        response.header("Content-Type")?.toMediaTypeOrNull()
            ?: "application/octet-stream".toMediaTypeOrNull()!!

    private fun readDocument(response: Response, limit: Int, acceptedTypes: Set<String>): FeedResponse {
        val type = response.header("Content-Type")?.toMediaTypeOrNull()
            ?: throw FeedFetchException(FeedFetchException.Reason.CONTENT_TYPE)
        if ("${type.type}/${type.subtype}" !in acceptedTypes) throw FeedFetchException(FeedFetchException.Reason.CONTENT_TYPE)
        val encoding = response.header("Content-Encoding")?.trim().orEmpty()
        val gzip = encoding.equals("gzip", ignoreCase = true)
        if (encoding.isNotEmpty() && !gzip && !encoding.equals("identity", ignoreCase = true)) {
            throw FeedFetchException(FeedFetchException.Reason.CONTENT_TYPE)
        }
        val body = response.body ?: throw FeedFetchException(FeedFetchException.Reason.TRUNCATED)
        val wireLimit = limit.toLong() + if (gzip) GZIP_OVERHEAD_BYTES else 0
        if (body.contentLength() > wireLimit) throw FeedFetchException(FeedFetchException.Reason.TOO_LARGE)
        val source = if (gzip) {
            // GzipSource buffers optional headers before emitting decoded bytes, so cap its input too.
            val compressed = object : ForwardingSource(body.source()) {
                private var bytesRead = 0L

                override fun read(sink: Buffer, byteCount: Long): Long {
                    val read = super.read(sink, minOf(byteCount, wireLimit - bytesRead + 1))
                    if (read > 0) {
                        bytesRead += read
                        if (bytesRead > wireLimit) throw FeedFetchException(FeedFetchException.Reason.TOO_LARGE)
                    }
                    return read
                }
            }
            GzipSource(compressed).buffer()
        } else body.source()
        source.use {
            val result = Buffer()
            // At most cap+1 bytes in the output buffer. Read through EOF even at the exact limit to
            // verify framing/gzip trailer and distinguish an exact-size body from an oversized one.
            while (true) {
                val read = it.read(result, minOf(8192L, limit.toLong() + 1 - result.size))
                if (read == -1L) break
                if (result.size > limit) throw FeedFetchException(FeedFetchException.Reason.TOO_LARGE)
            }
            return FeedResponse(
                result.readByteArray(),
                type,
                response.header("ETag"),
                response.header("Last-Modified")
            )
        }
    }

    private fun safeIoFailure(error: IOException, readingBody: Boolean): FeedFetchException = when (error) {
        is FeedFetchException -> error
        is InterruptedIOException -> FeedFetchException(FeedFetchException.Reason.TIMEOUT)
        else -> FeedFetchException(if (readingBody) FeedFetchException.Reason.TRUNCATED else FeedFetchException.Reason.NETWORK)
    }

    /**
     * Accepts both `Retry-After` forms from RFC 7231: delta-seconds and an HTTP-date. Returns null when
     * the header is absent or unreadable, so the caller falls back to its own bounded backoff.
     */
    internal fun parseRetryAfterMillis(value: String?): Long? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toLongOrNull()?.let { return (it * 1_000L).coerceAtLeast(0L) }
        return try {
            val target = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli()
            (target - System.currentTimeMillis()).coerceAtLeast(0L)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val FEED_MAX_BYTES = 2 * 1024 * 1024
        const val ARTICLE_MAX_BYTES = 5 * 1024 * 1024
        private const val GZIP_OVERHEAD_BYTES = 64 * 1024
        private const val NOT_MODIFIED = 304
        private const val MAX_AUTO_RETRIES = 1
        private const val DEFAULT_RETRY_BACKOFF_MILLIS = 1_000L
        private const val MAX_RETRY_WAIT_MILLIS = 10_000L
        private val RETRY_STATUSES = setOf(429, 503)
        private val FEED_TYPES = setOf(
            "application/rss+xml", "application/atom+xml", "application/rdf+xml",
            "application/xml", "text/xml",
            // JSON Feed, accepted by MIME as well as by the leading-brace probe in the parser.
            "application/json", "application/feed+json"
        )
        private val HTML_TYPES = setOf("text/html", "application/xhtml+xml")
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
