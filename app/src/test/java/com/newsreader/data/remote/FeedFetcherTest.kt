package com.newsreader.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.util.concurrent.CompletableFuture
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class FeedFetcherTest {
    private val xml = "<rss><channel><title>Local feed</title></channel></rss>"
    private fun fetcher(read: Long = 1000, call: Long = 3000, redirects: Int = 5) =
        FeedFetcher(allowCleartextForTests = true, connectTimeoutMillis = 1000,
            readTimeoutMillis = read, callTimeoutMillis = call, maxRedirects = redirects)

    private fun xmlResponse(body: String = xml) = MockResponse()
        .setHeader("Content-Type", "application/rss+xml; charset=utf-8").setBody(body)

    private fun failure(reason: FeedFetchException.Reason, block: suspend () -> Unit): FeedFetchException {
        val error = assertThrows(FeedFetchException::class.java) { runBlocking { block() } }
        assertEquals(reason, error.reason)
        assertNull(error.cause)
        return error
    }

    @Test fun canonicalUrlPreservesCredentialsQueryOrderAndFetchSlash() {
        val raw = " HTTPS://User:p%40ss@EXAMPLE.com:443/feed/?token=a%2Fb&token=c+z#fragment "
        assertEquals("https://User:p%40ss@example.com/feed/?token=a%2Fb&token=c+z", FeedUrlPolicy.normalize(raw))
        assertEquals("https://User:p%40ss@example.com/feed?token=a%2Fb&token=c+z", FeedUrlPolicy.deduplicationKey(raw))
        assertEquals(FeedUrlPolicy.deduplicationKey("https://example.com"), FeedUrlPolicy.deduplicationKey("https://example.com/"))
        assertNotEquals(FeedUrlPolicy.deduplicationKey("https://example.com/?token=a"), FeedUrlPolicy.deduplicationKey("https://example.com/?token=b"))
    }

    @Test fun acceptsLocalHttpsAndRecognizesHttpWithoutBlockingPrivateHosts() {
        listOf("https://localhost/rss", "https://192.168.1.2/rss", "https://[::1]/rss", "https://printer.local/rss", "http://10.0.0.2/rss").forEach {
            assertEquals(it, FeedUrlPolicy.normalize(it))
        }
    }

    @Test fun rejectsMalformedHostlessAndNonWebSchemesSafely() {
        listOf("file:///secret", "content://secret", "javascript:secret", "https:///", "https:secret", "https://", "https://host:bad/secret", "https://exa mple.com/secret").forEach { url ->
            val error = failure(FeedFetchException.Reason.INVALID_URL) { FeedUrlPolicy.normalize(url) }
            assertFalse(error.toString().contains("secret"))
        }
    }

    @Test fun defaultRejectsHttpBeforeMakingAnyRequest(): Unit = MockWebServer().use { server ->
        server.start()
        val error = failure(FeedFetchException.Reason.CLEARTEXT) { FeedFetcher().fetchFeed(server.url("/?token=secret").toString()) }
        assertTrue(error.message!!.contains("HTTPS"))
        assertFalse(error.toString().contains("secret"))
        assertEquals(0, server.requestCount)
    }

    @Test fun successfulXmlUsesRealRequestAndPreservesSlashAndQuery(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse())
        val result = runBlocking { fetcher().fetchFeed(server.url("/feed/?token=a%2Fb&token=c+z#ignored").toString()) }
        assertEquals(xml, result.bytes.toString(Charsets.UTF_8))
        assertEquals("/feed/?token=a%2Fb&token=c+z", server.takeRequest().path)
    }

    @Test fun followsRelativeAndAbsoluteRedirects(): Unit = MockWebServer().use { server ->
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/second/"))
        server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/final?token=a%2Fb")))
        server.enqueue(xmlResponse())
        assertEquals(xml, runBlocking { fetcher().fetchFeed(server.url("/first").toString()) }.text())
        assertEquals(3, server.requestCount)
    }

    @Test fun rejectsInvalidRedirectTargetsAndMissingLocation() {
        listOf("file:///secret", "javascript:secret", "https://", "").forEach { target ->
            MockWebServer().use { server ->
                val response = MockResponse().setResponseCode(302)
                if (target.isNotEmpty()) response.setHeader("Location", target)
                server.enqueue(response)
                failure(FeedFetchException.Reason.INVALID_URL) { fetcher().fetchFeed(server.url("/").toString()) }
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun refusesHttpsDowngradeEvenWithTestCleartextAllowance() {
        failure(FeedFetchException.Reason.CLEARTEXT) {
            FeedUrlPolicy.checkFetchAllowed(FeedUrlPolicy.parse("http://localhost/secret"), true,
                FeedUrlPolicy.parse("https://localhost/"))
        }
    }

    @Test fun boundsRedirectChain(): Unit = MockWebServer().use { server ->
        repeat(3) { server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/loop?secret=yes")) }
        val error = failure(FeedFetchException.Reason.REDIRECT_LIMIT) { fetcher(redirects = 2).fetchFeed(server.url("/").toString()) }
        assertFalse(error.retryable)
        assertEquals(3, server.requestCount)
    }

    @Test fun acceptsXmlMediaTypes(): Unit = MockWebServer().use { server ->
        listOf("application/rss+xml", "application/atom+xml", "application/xml", "text/xml", "APPLICATION/XML; charset=UTF-8", "application/rdf+xml").forEach { type ->
            server.enqueue(xmlResponse().setHeader("Content-Type", type))
            assertEquals(xml, runBlocking { fetcher().fetchFeed(server.url("/").toString()) }.text())
        }
    }

    @Test fun acceptsJsonFeedMediaTypes(): Unit = MockWebServer().use { server ->
        listOf("application/json", "application/feed+json", "application/json; charset=utf-8").forEach { type ->
            val body = """{"version":"https://jsonfeed.org/version/1.1","title":"J","items":[]}"""
            server.enqueue(MockResponse().setHeader("Content-Type", type).setBody(body))
            assertEquals(body, runBlocking { fetcher().fetchFeed(server.url("/").toString()) }.text())
        }
    }

    @Test fun rejectsMissingGarbageAndWrongMediaTypes(): Unit = MockWebServer().use { server ->
        listOf(null, "garbage", "text/plain", "text/html", "application/xml-junk").forEach { type ->
            val response = MockResponse().setBody(xml)
            if (type != null) response.setHeader("Content-Type", type)
            server.enqueue(response)
            assertFalse(failure(FeedFetchException.Reason.CONTENT_TYPE) { fetcher().fetchFeed(server.url("/").toString()) }.retryable)
        }
    }

    @Test fun acceptsExactFeedLimit(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse("x".repeat(FeedFetcher.FEED_MAX_BYTES)))
        assertEquals(FeedFetcher.FEED_MAX_BYTES, runBlocking { fetcher().fetchFeed(server.url("/").toString()) }.bytes.size)
    }

    @Test fun rejectsDeclaredAndChunkedFeedOverLimit(): Unit = MockWebServer().use { server ->
        val body = "x".repeat(FeedFetcher.FEED_MAX_BYTES + 1)
        server.enqueue(xmlResponse(body))
        server.enqueue(xmlResponse().setChunkedBody(body, 8192))
        repeat(2) { failure(FeedFetchException.Reason.TOO_LARGE) { fetcher().fetchFeed(server.url("/").toString()) } }
    }

    private fun gzip(body: String): Buffer {
        val buffer = Buffer()
        GzipSink(buffer).buffer().use { it.writeUtf8(body) }
        return buffer
    }

    @Test fun decompressesGzipAndEnforcesDecompressedLimit(): Unit = MockWebServer().use { server ->
        listOf(xml, "x".repeat(FeedFetcher.FEED_MAX_BYTES), "x".repeat(FeedFetcher.FEED_MAX_BYTES + 1)).forEach { body ->
            server.enqueue(xmlResponse().setHeader("Content-Encoding", "gzip").setBody(gzip(body)))
        }
        assertEquals(xml, runBlocking { fetcher().fetchFeed(server.url("/").toString()) }.text())
        assertEquals(FeedFetcher.FEED_MAX_BYTES, runBlocking { fetcher().fetchFeed(server.url("/").toString()) }.bytes.size)
        failure(FeedFetchException.Reason.TOO_LARGE) { fetcher().fetchFeed(server.url("/").toString()) }
    }

    @Test fun oversizedGzipNameAndCommentAreBoundedBeforeDecoding(): Unit = MockWebServer().use { server ->
        for (article in listOf(false, true)) {
            val limit = if (article) FeedFetcher.ARTICLE_MAX_BYTES else FeedFetcher.FEED_MAX_BYTES
            for (flag in listOf(8, 16)) {
                val compressed = gzip(xml).readByteArray()
                val body = Buffer().write(compressed, 0, 3).writeByte(flag)
                    .write(compressed, 4, 6).write(ByteArray(limit + 65_537) { 120 })
                    .writeByte(0).write(compressed, 10, compressed.size - 10)
                server.enqueue(MockResponse()
                    .setHeader("Content-Type", if (article) "text/html" else "application/rss+xml")
                    .setHeader("Content-Encoding", "gzip")
                    .setChunkedBody(body, 8192))
                val error = failure(FeedFetchException.Reason.TOO_LARGE) {
                    if (article) fetcher().fetchArticle(server.url("/").toString())
                    else fetcher().fetchFeed(server.url("/").toString())
                }
                assertFalse(error.retryable)
            }
        }
    }

    @Test fun unterminatedGzipHeaderHitsSizeBoundRatherThanEndOfStream(): Unit = MockWebServer().use { server ->
        val compressed = gzip(xml).readByteArray()
        val body = Buffer().write(compressed, 0, 3).writeByte(8)
            .write(compressed, 4, 6).write(ByteArray(FeedFetcher.FEED_MAX_BYTES + 65_537) { 120 })
        server.enqueue(xmlResponse().setHeader("Content-Encoding", "gzip").setChunkedBody(body, 8192))
        failure(FeedFetchException.Reason.TOO_LARGE) { fetcher().fetchFeed(server.url("/").toString()) }
    }

    @Test fun incompressibleGzipAtDecodedLimitStillFitsTheWireBound(): Unit = MockWebServer().use { server ->
        val original = ByteArray(FeedFetcher.FEED_MAX_BYTES).also { java.util.Random(42).nextBytes(it) }
        val compressed = Buffer()
        GzipSink(compressed).buffer().use { it.write(original) }
        assertTrue(compressed.size > original.size)
        server.enqueue(xmlResponse().setHeader("Content-Encoding", "gzip").setChunkedBody(compressed, 8192))
        assertArrayEquals(original, runBlocking { fetcher().fetchFeed(server.url("/").toString()) }.bytes)
    }

    @Test fun truncatedFixedLengthAndMalformedGzipAreTransient(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse("x".repeat(10000)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        server.enqueue(xmlResponse("not gzip").setHeader("Content-Encoding", "gzip"))
        repeat(2) { assertTrue(failure(FeedFetchException.Reason.TRUNCATED) { fetcher().fetchFeed(server.url("/?token=secret").toString()) }.retryable) }
    }

    @Test fun truncatedChunkedAndGzipTrailerAreTransient(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse().setChunkedBody("x".repeat(10000), 1024)
            .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        val compressed = gzip(xml).readByteArray()
        server.enqueue(xmlResponse().setHeader("Content-Encoding", "gzip")
            .setBody(Buffer().write(compressed, 0, compressed.size - 4)))
        repeat(2) {
            assertTrue(failure(FeedFetchException.Reason.TRUNCATED) { fetcher().fetchFeed(server.url("/").toString()) }.retryable)
        }
    }

    @Test fun exactChunkedLimitsAreAccepted(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse().setChunkedBody("x".repeat(FeedFetcher.FEED_MAX_BYTES), 8192))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html")
            .setChunkedBody("x".repeat(FeedFetcher.ARTICLE_MAX_BYTES), 8192))
        assertEquals(FeedFetcher.FEED_MAX_BYTES, runBlocking { fetcher().fetchFeed(server.url("/").toString()) }.bytes.size)
        assertEquals(FeedFetcher.ARTICLE_MAX_BYTES, runBlocking { fetcher().fetchArticle(server.url("/").toString()) }.bytes.size)
    }

    @Test fun safeHostExcludesUserInfoPathAndQuery() {
        assertEquals("example.com", FeedUrlPolicy.safeHost("https://user:secret@example.com/secret?secret=yes"))
        assertEquals("invalid host", FeedUrlPolicy.safeHost("secret"))
        assertEquals("https://example.com/feed?token=/", FeedUrlPolicy.deduplicationKey("https://example.com/feed/?token=/"))
    }

    @Test fun rejectsUnsupportedEncoding(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse().setHeader("Content-Encoding", "br"))
        failure(FeedFetchException.Reason.CONTENT_TYPE) { fetcher().fetchFeed(server.url("/").toString()) }
    }

    @Test fun readTimeoutIsSafeAndTransient(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse().setBodyDelay(1, TimeUnit.SECONDS))
        val error = failure(FeedFetchException.Reason.TIMEOUT) { fetcher(read = 100).fetchFeed(server.url("/?password=secret").toString()) }
        assertTrue(error.retryable)
        assertFalse(error.toString().contains("secret"))
    }

    @Test fun callTimeoutBoundsSlowTrickle(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse().throttleBody(1, 50, TimeUnit.MILLISECONDS))
        assertTrue(failure(FeedFetchException.Reason.TIMEOUT) { fetcher(read = 1000, call = 150).fetchFeed(server.url("/").toString()) }.retryable)
    }

    @Test fun cancellationDoesNotWaitForReadTimeout(): Unit = MockWebServer().use { server ->
        server.enqueue(xmlResponse().setBodyDelay(2, TimeUnit.SECONDS))
        val canceledCall = CompletableFuture<Call>()
        val transport = OkHttpClient.Builder().eventListener(object : EventListener() {
            override fun canceled(call: Call) { canceledCall.complete(call) }
        }).build()
        val fetcher = FeedFetcher(allowCleartextForTests = true, readTimeoutMillis = 10000,
            callTimeoutMillis = 10000, transport = transport)
        runBlocking {
            val job = launch { fetcher.fetchFeed(server.url("/").toString()) }
            withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)) }
            withTimeout(1000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
            assertTrue("OkHttp call itself must be canceled", canceledCall.get(1, TimeUnit.SECONDS).isCanceled())
        }
    }

    @Test fun realTlsRedirectRejectsHttpWithoutContactingTarget(): Unit = MockWebServer().use { https ->
        MockWebServer().use { http ->
            val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
            val serverCertificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
            val clientCertificates = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
            https.useHttps(serverCertificates.sslSocketFactory(), false)
            https.start(java.net.InetAddress.getByName("localhost"), 0)
            https.enqueue(xmlResponse())
            https.enqueue(MockResponse().setResponseCode(302).setHeader("Location", http.url("/secret")))
            http.enqueue(xmlResponse())
            val tlsFailure = CompletableFuture<java.io.IOException>()
            val transport = OkHttpClient.Builder()
                .eventListener(object : EventListener() {
                    override fun callFailed(call: Call, ioe: java.io.IOException) { tlsFailure.complete(ioe) }
                })
                .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
                .followRedirects(true).followSslRedirects(true).retryOnConnectionFailure(true).build()
            val fetcher = FeedFetcher(allowCleartextForTests = true, transport = transport)
            val baseUrl = https.url("/").newBuilder().host("localhost").build()
            val control = runCatching { runBlocking { fetcher.fetchFeed(baseUrl.resolve("/control").toString()) } }
            assertTrue("TLS control failed: ${tlsFailure.getNow(null)}", control.isSuccess)
            assertEquals(xml, control.getOrThrow().text())
            val error = failure(FeedFetchException.Reason.CLEARTEXT) {
                fetcher.fetchFeed(baseUrl.resolve("/redirect").toString())
            }
            assertFalse(error.retryable)
            assertEquals(2, https.requestCount)
            assertNotNull(https.takeRequest().handshake)
            assertNotNull(https.takeRequest().handshake)
            assertEquals(0, http.requestCount)
        }
    }

    @Test fun defaultTrustRejectsUntrustedTlsCertificate(): Unit = MockWebServer().use { server ->
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val certificates = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        server.useHttps(certificates.sslSocketFactory(), false)
        server.start(java.net.InetAddress.getByName("localhost"), 0)
        server.enqueue(xmlResponse())
        failure(FeedFetchException.Reason.NETWORK) {
            FeedFetcher().fetchFeed(server.url("/").newBuilder().host("localhost").build().toString())
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun injectedClientStillUsesEnforcedTransportSettings(): Unit = MockWebServer().use { server ->
        val startedCall = CompletableFuture<Call>()
        val transport = OkHttpClient.Builder()
            .connectTimeout(0, TimeUnit.MILLISECONDS).readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .followRedirects(true).followSslRedirects(true).retryOnConnectionFailure(true)
            .addInterceptor { chain ->
                assertEquals(1234, chain.connectTimeoutMillis())
                assertEquals(100, chain.readTimeoutMillis())
                chain.proceed(chain.request())
            }
            .eventListener(object : EventListener() {
                override fun callStart(call: Call) { startedCall.complete(call) }
            }).build()
        val fetcher = FeedFetcher(allowCleartextForTests = true, connectTimeoutMillis = 1234,
            readTimeoutMillis = 100, callTimeoutMillis = 500, transport = transport)
        server.enqueue(xmlResponse().setBodyDelay(1, TimeUnit.SECONDS))
        failure(FeedFetchException.Reason.TIMEOUT) { fetcher.fetchFeed(server.url("/").toString()) }
        assertEquals(TimeUnit.MILLISECONDS.toNanos(500), startedCall.get().timeout().timeoutNanos())
        // OkHttp can retry a 408 when retryOnConnectionFailure is enabled.
        server.enqueue(MockResponse().setResponseCode(408))
        server.enqueue(xmlResponse())
        assertEquals(408, failure(FeedFetchException.Reason.HTTP_STATUS) {
            fetcher.fetchFeed(server.url("/").toString())
        }.statusCode)
        assertEquals(2, server.requestCount)
    }

    @Test fun articleHtmlTypesAndExactLimits(): Unit = MockWebServer().use { server ->
        listOf("text/html", "application/xhtml+xml").forEach { type ->
            server.enqueue(MockResponse().setHeader("Content-Type", type).setBody("x".repeat(FeedFetcher.ARTICLE_MAX_BYTES)))
            assertEquals(FeedFetcher.ARTICLE_MAX_BYTES, runBlocking { fetcher().fetchArticle(server.url("/").toString()) }.bytes.size)
        }
        server.enqueue(xmlResponse())
        failure(FeedFetchException.Reason.CONTENT_TYPE) { fetcher().fetchArticle(server.url("/").toString()) }
    }

    @Test fun articleDeclaredChunkedAndGzipCaps(): Unit = MockWebServer().use { server ->
        val body = "x".repeat(FeedFetcher.ARTICLE_MAX_BYTES + 1)
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody(body))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setChunkedBody(body, 8192))
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setHeader("Content-Encoding", "gzip").setBody(gzip(body)))
        repeat(3) { failure(FeedFetchException.Reason.TOO_LARGE) { fetcher().fetchArticle(server.url("/").toString()) } }
    }

    @Test fun statusesHaveExplicitSafeRetryMapping(): Unit = MockWebServer().use { server ->
        listOf(400, 401, 403, 404, 408, 410, 429, 500, 502, 503).forEach { status ->
            val response = MockResponse().setStatus("HTTP/1.1 $status secret reason").setBody("secret body")
            if (status == 429 || status == 503) response.setHeader("Retry-After", "0")
            server.enqueue(response)
            // 429/503 earn exactly one bounded automatic retry, so a second queued response is
            // what lets the retry run and then surface the final failure.
            if (status == 429 || status == 503) {
                server.enqueue(MockResponse().setStatus("HTTP/1.1 $status secret reason")
                    .setHeader("Retry-After", "0").setBody("secret body"))
            }
            val error = failure(FeedFetchException.Reason.HTTP_STATUS) { fetcher().fetchFeed(server.url("/?token=secret").toString()) }
            assertEquals(status, error.statusCode)
            assertEquals("retryable HTTP $status", status == 408 || status == 429 || status in 500..599, error.retryable)
            assertFalse(error.toString().contains("secret"))
        }
    }
}
