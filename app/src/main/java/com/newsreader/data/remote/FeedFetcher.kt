package com.newsreader.data.remote

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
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

    suspend fun fetchFeed(url: String): FeedResponse = fetch(url, FEED_MAX_BYTES, XML_TYPES)
    suspend fun fetchArticle(url: String): FeedResponse = fetch(url, ARTICLE_MAX_BYTES, HTML_TYPES)

    private suspend fun fetch(input: String, limit: Int, acceptedTypes: Set<String>): FeedResponse {
        var url = FeedUrlPolicy.parse(input)
        FeedUrlPolicy.checkFetchAllowed(url, allowCleartextForTests)
        var redirects = 0
        while (true) {
            val hop = request(url, limit, acceptedTypes)
            hop.document?.let { return it }
            val next = FeedUrlPolicy.redirect(url, hop.location)
            FeedUrlPolicy.checkFetchAllowed(next, allowCleartextForTests, url)
            if (redirects++ >= maxRedirects) throw FeedFetchException(FeedFetchException.Reason.REDIRECT_LIMIT)
            url = next
        }
    }

    private class Hop(val document: FeedResponse? = null, val location: String? = null)

    private suspend fun request(url: HttpUrl, limit: Int, acceptedTypes: Set<String>): Hop =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(Request.Builder().url(url)
                .header("Accept", acceptedTypes.joinToString(", "))
                // Decode ourselves so both compressed framing errors and decompressed limits are
                // explicit. No unbounded body.string()/bytes(), including on error responses.
                .header("Accept-Encoding", "gzip")
                .build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continuation.resumeWithException(safeIoFailure(e, readingBody = false))
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val hop = response.use {
                            if (it.code in REDIRECT_CODES) {
                                Hop(location = it.header("Location"))
                            } else {
                                if (!it.isSuccessful) throw FeedFetchException(FeedFetchException.Reason.HTTP_STATUS, it.code)
                                Hop(document = readDocument(it, limit, acceptedTypes))
                            }
                        }
                        continuation.resume(hop)
                    } catch (error: IOException) {
                        continuation.resumeWithException(safeIoFailure(error, readingBody = true))
                    }
                }
            })
        }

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
            return FeedResponse(result.readByteArray(), type)
        }
    }

    private fun safeIoFailure(error: IOException, readingBody: Boolean): FeedFetchException = when (error) {
        is FeedFetchException -> error
        is InterruptedIOException -> FeedFetchException(FeedFetchException.Reason.TIMEOUT)
        else -> FeedFetchException(if (readingBody) FeedFetchException.Reason.TRUNCATED else FeedFetchException.Reason.NETWORK)
    }

    companion object {
        const val FEED_MAX_BYTES = 2 * 1024 * 1024
        const val ARTICLE_MAX_BYTES = 5 * 1024 * 1024
        private const val GZIP_OVERHEAD_BYTES = 64 * 1024
        private val XML_TYPES = setOf("application/rss+xml", "application/atom+xml", "application/rdf+xml", "application/xml", "text/xml")
        private val HTML_TYPES = setOf("text/html", "application/xhtml+xml")
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
