package com.newsreader.service

import android.content.Context
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class RssSyncServiceErrorTest {

    private val feed = Feed(id = 1L, name = "Feed", url = "https://example.com/feed.xml")

    @Test
    fun syncFeedPropagatesTransientIo() {
        withParser(mockk<RssParser>().also { parser ->
            coEvery { parser.parseFeed(feed.url, feed.id) } throws IOException("timeout")
        }) {
            assertThrows(IOException::class.java) {
                runBlocking { RssSyncService.syncFeed(feed, mockk(), mockk<Context>()) }
            }
        }
    }

    @Test
    fun syncFeedRethrowsCancellation() {
        withParser(mockk<RssParser>().also { parser ->
            coEvery { parser.parseFeed(feed.url, feed.id) } throws CancellationException("cancelled")
        }) {
            assertThrows(CancellationException::class.java) {
                runBlocking { RssSyncService.syncFeed(feed, mockk(), mockk<Context>()) }
            }
        }
    }

    private fun withParser(parser: RssParser, block: () -> Unit) {
        val original = RssSyncService.parser
        RssSyncService.parser = parser
        try {
            block()
        } finally {
            RssSyncService.parser = original
        }
    }
}
