package com.newsreader.data.remote

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Transport contract for Stage 7.2: validators round-trip through conditional requests, `304` is a
 * body-less success, and `Retry-After` is honoured with exactly one automatic retry for 429/503.
 *
 * The wait is asserted through [FeedFetcher.parseRetryAfterMillis] rather than by measuring elapsed
 * time, so the suite stays fast and deterministic.
 */
class FeedConditionalRequestTest {

    private val xml = "<rss><channel><title>Feed</title></channel></rss>"

    private fun fetcher() = FeedFetcher(
        allowCleartextForTests = true,
        connectTimeoutMillis = 1000,
        readTimeoutMillis = 1000,
        callTimeoutMillis = 3000
    )

    private fun xmlResponse() = MockResponse()
        .setHeader("Content-Type", "application/rss+xml; charset=utf-8")
        .setBody(xml)

    @Test
    fun firstFetchHasNoConditionalHeadersAndCapturesValidators() = MockWebServer().use { server ->
        val lastModified = "Wed, 21 Oct 2015 07:28:00 GMT"
        server.enqueue(
            xmlResponse().setHeader("ETag", "\"v1\"").setHeader("Last-Modified", lastModified)
        )

        val response = runBlocking { fetcher().fetchFeed(server.url("/feed").toString()) }

        assertEquals("\"v1\"", response.etag)
        assertEquals(lastModified, response.lastModified)
        assertFalse(response.notModified)
        val request = server.takeRequest()
        assertNull(request.getHeader("If-None-Match"))
        assertNull(request.getHeader("If-Modified-Since"))
    }

    @Test
    fun storedValidatorsAreSentBackAsConditionalHeaders() = MockWebServer().use { server ->
        server.enqueue(xmlResponse())
        val url = server.url("/feed").toString()
        runBlocking { fetcher().fetchFeed(url) }
        server.takeRequest()

        val lastModified = "Wed, 21 Oct 2015 07:28:00 GMT"
        server.enqueue(xmlResponse())
        runBlocking { fetcher().fetchFeed(url, etag = "\"v1\"", lastModified = lastModified) }

        val request = server.takeRequest()
        assertEquals("\"v1\"", request.getHeader("If-None-Match"))
        assertEquals(lastModified, request.getHeader("If-Modified-Since"))
    }

    @Test
    fun notModifiedIsABodyLessSuccessWithRotatedValidators() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(304).setHeader("ETag", "\"v2\""))

        val response = runBlocking {
            fetcher().fetchFeed(server.url("/feed").toString(), etag = "\"v1\"")
        }

        assertTrue(response.notModified)
        assertEquals(0, response.bytes.size)
        assertEquals("\"v2\"", response.etag)
    }

    @Test
    fun retryAfterSecondsIsHonouredAndRetriesOnceFor429() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "0"))
        server.enqueue(xmlResponse())

        val response = runBlocking { fetcher().fetchFeed(server.url("/feed").toString()) }

        assertEquals(xml, response.text())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun retryAfterHttpDateIsHonouredAndRetriesOnceFor503() = MockWebServer().use { server ->
        val future = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(1)
            .format(DateTimeFormatter.RFC_1123_DATE_TIME)
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", future))
        server.enqueue(xmlResponse())

        val response = runBlocking { fetcher().fetchFeed(server.url("/feed").toString()) }

        assertEquals(xml, response.text())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun persistentRetryableStatusStopsAfterExactlyOneRetry() = MockWebServer().use { server ->
        repeat(3) { server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "0")) }

        val error = assertThrows(FeedFetchException::class.java) {
            runBlocking { fetcher().fetchFeed(server.url("/feed").toString()) }
        }

        assertEquals(FeedFetchException.Reason.HTTP_STATUS, error.reason)
        assertEquals(503, error.statusCode)
        // The original request plus exactly one automatic retry, never the third queued response.
        assertEquals(2, server.requestCount)
    }

    @Test
    fun nonRetryableStatusIsNotRepeated() = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(xmlResponse())

        val error = assertThrows(FeedFetchException::class.java) {
            runBlocking { fetcher().fetchFeed(server.url("/feed").toString()) }
        }

        assertEquals(FeedFetchException.Reason.HTTP_STATUS, error.reason)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun retryAfterParsesDeltaSecondsAndHttpDatesButRejectsGarbage() {
        val fetcher = fetcher()

        assertEquals(120_000L, fetcher.parseRetryAfterMillis("120"))
        assertEquals(0L, fetcher.parseRetryAfterMillis("0"))
        assertNull(fetcher.parseRetryAfterMillis(null))
        assertNull(fetcher.parseRetryAfterMillis("  "))
        assertNull(fetcher.parseRetryAfterMillis("not a delay"))

        val future = ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(90)
            .format(DateTimeFormatter.RFC_1123_DATE_TIME)
        val parsed = fetcher.parseRetryAfterMillis(future)
        assertTrue(
            "HTTP-date should parse into a near-future delay, was $parsed",
            parsed != null && parsed in 80_000L..95_000L
        )
    }
}
