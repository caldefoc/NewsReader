package com.newsreader.service

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertThrows
import org.junit.Test
import com.newsreader.data.remote.FeedFetchException
import com.newsreader.data.remote.FeedFetcher
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RssParserNetworkTest {

    @Test
    fun defaultTransportRejectsCleartextArticleFetch() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("secret page"))
            server.start()
            org.junit.Assert.assertEquals("", runBlocking {
                RssParser().fetchFullContent(server.url("/article?token=secret").toString())
            })
            org.junit.Assert.assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun parseFeedPropagatesTransientIo() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            server.start()

            val error = assertThrows(FeedFetchException::class.java) {
                runBlocking { RssParser(FeedFetcher(allowCleartextForTests = true)).parseFeed(server.url("/feed.xml").toString()) }
            }
            org.junit.Assert.assertTrue(error.retryable)
            org.junit.Assert.assertEquals(FeedFetchException.Reason.NETWORK, error.reason)
        }
    }

    @Test
    fun successfulNetworkXmlKeepsCurrentParsingBehavior() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/rss+xml").setBody(
                "<rss><channel><title>Feed</title><description>About</description>" +
                    "<item><title>Story</title><link>https://example.com/story</link><description>Body</description></item>" +
                    "</channel></rss>"))
            val url = server.url("/feed/?token=secret").toString()
            val (feed, articles) = runBlocking { RssParser(FeedFetcher(allowCleartextForTests = true)).parseFeed(url, 7) }
            org.junit.Assert.assertEquals("Feed", feed?.name)
            org.junit.Assert.assertEquals("About", feed?.description)
            org.junit.Assert.assertEquals(url, feed?.url)
            org.junit.Assert.assertEquals(7L, articles.single().feedId)
            org.junit.Assert.assertEquals("Body", articles.single().content)
        }
    }

    @Test
    fun malformedXmlRetainsEmptyResultWithoutLeakingTokensToLogs() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/xml").setBody("<rss>"))
            org.robolectric.shadows.ShadowLog.clear()
            val (feed, articles) = runBlocking {
                RssParser(FeedFetcher(allowCleartextForTests = true)).parseFeed(server.url("/?token=secret").toString())
            }
            org.junit.Assert.assertNull(feed)
            org.junit.Assert.assertTrue(articles.isEmpty())
            org.robolectric.shadows.ShadowLog.getLogsForTag("RssParser").forEach {
                org.junit.Assert.assertFalse(it.msg.contains("secret"))
                org.junit.Assert.assertNull(it.throwable)
            }
        }
    }

    @Test
    fun fullContentUsesBoundedHtmlTransport() {
        MockWebServer().use { server ->
            val parser = RssParser(com.newsreader.data.remote.FeedFetcher(allowCleartextForTests = true))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>article</html>"))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("x".repeat(5 * 1024 * 1024 + 1)))
            org.junit.Assert.assertEquals("<html>article</html>", runBlocking { parser.fetchFullContent(server.url("/").toString()) })
            org.junit.Assert.assertEquals("", runBlocking { parser.fetchFullContent(server.url("/").toString()) })
        }
    }

}
