package com.newsreader.service

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class RssParserNetworkTest {

    @Test
    fun parseFeedPropagatesTransientIo() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
            server.start()

            assertThrows(IOException::class.java) {
                runBlocking { RssParser().parseFeed(server.url("/feed.xml").toString()) }
            }
        }
    }

}
