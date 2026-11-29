package com.newsreader.data.repository

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.remote.FeedFetchException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class FeedUrlPersistenceTest {
    private lateinit var db: NewsReaderDatabase
    private lateinit var repository: NewsRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), NewsReaderDatabase::class.java)
            .allowMainThreadQueries().build()
        repository = NewsRepository(db.categoryDao(), db.feedDao(), db.articleDao(), db)
    }

    @After fun tearDown() { db.close() }

    @Test fun allWriteBoundariesRejectInvalidUrlsWithoutWrites() = runBlocking {
        val id = db.feedDao().insertFeed(Feed(name = "Legacy", url = "broken"))
        for (url in listOf("", "not a url", "https:///feed", "https://?secret", "file:///feed", "javascript:alert(1)")) {
            val invalid = Feed(name = "Invalid", url = url, addRequestId = url)
            assertThrows(FeedFetchException::class.java) { runBlocking { repository.insertFeed(invalid) } }
            assertThrows(FeedFetchException::class.java) { runBlocking { repository.insertFeedForAddRequest(invalid) } }
            assertThrows(FeedFetchException::class.java) { runBlocking { repository.updateFeed(invalid.copy(id = id)) } }
        }
        assertEquals(listOf(Feed(id = id, name = "Legacy", url = "broken")), repository.getAllFeedsSync())
    }

    @Test fun normalizedWritesAllowSelfAndRepairMalformedLegacy() = runBlocking {
        val id = db.feedDao().insertFeed(Feed(name = "Legacy", url = "broken"))
        repository.updateFeed(Feed(id = id, name = "Repaired", url = " HTTPS://Example.COM:443/a/../feed/#fragment "))
        assertEquals("https://example.com/feed/", repository.getFeedById(id)!!.url)
        repository.updateFeed(repository.getFeedById(id)!!.copy(url = "https://EXAMPLE.com/feed"))
        assertEquals("https://example.com/feed", repository.getFeedById(id)!!.url)
        val lanId = repository.insertFeed(Feed(name = "LAN", url = " HTTP://192.168.1.2:80/rss#fragment "))
        assertEquals("http://192.168.1.2/rss", repository.getFeedById(lanId)!!.url)
    }

    @Test fun duplicatesCannotReplaceExistingFeedOrReadingState() = runBlocking {
        val existing = Feed(id = 12, name = "Existing", url = "HTTPS://Example.COM:443/feed/#old", isFavorite = true)
        db.feedDao().insertFeed(existing)
        val article = Article(id = 22, feedId = 12, title = "Keep", link = "", isRead = true, isFavorite = true)
        db.articleDao().insertArticle(article)
        val otherId = db.feedDao().insertFeed(Feed(name = "Repairable", url = "invalid legacy"))
        val duplicate = Feed(name = "Duplicate", url = "https://example.com/feed", addRequestId = "new")
        for (write in listOf<suspend () -> Unit>(
            { repository.insertFeed(duplicate); Unit },
            { repository.insertFeedForAddRequest(duplicate); Unit },
            { repository.updateFeed(duplicate.copy(id = otherId)) }
        )) {
            val error = assertThrows(Exception::class.java) { runBlocking { write() } }
            assertEquals("A feed with this URL already exists", error.message)
        }
        assertEquals(existing, repository.getFeedById(12))
        assertEquals(article, repository.getArticleById(22))
        assertEquals(2, repository.getAllFeedsSync().size)
    }

    @Test fun requestIdentityWinsEvenAfterEditedUrlIsClaimedByAnotherFeed() = runBlocking {
        val original = Feed(name = "Original", url = "https://example.com/feed", addRequestId = "operation")
        val id = repository.insertFeedForAddRequest(original)
        repository.updateFeed(repository.getFeedById(id)!!.copy(url = "https://example.com/edited"))
        repository.insertFeed(original.copy(name = "Other", addRequestId = null))
        assertEquals(id, repository.insertFeedForAddRequest(original))
        assertEquals(id, repository.insertFeedForAddRequest(original.copy(url = "invalid retry")))
        assertEquals("https://example.com/edited", repository.getFeedById(id)!!.url)
        assertEquals(2, repository.getAllFeedsSync().size)
    }

    @Test fun concurrentAddRequestsSerializeDuplicateCheckWithInsert() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val results = (1..8).map { index -> async(Dispatchers.IO) {
            gate.await()
            runCatching { repository.insertFeedForAddRequest(Feed(name = "Feed $index",
                url = if (index % 2 == 0) "HTTPS://Example.COM:443/rss/#fragment" else "https://example.com/rss",
                addRequestId = "operation-$index")) }
        } }
        gate.complete(Unit)
        val outcomes = results.awaitAll()
        assertEquals(1, outcomes.count { it.isSuccess })
        assertEquals(7, outcomes.count { it.exceptionOrNull()?.message == "A feed with this URL already exists" })
        assertEquals(1, repository.getAllFeedsSync().size)
    }

    @Test fun concurrentInsertAndEditShareTheSameDuplicateBoundary() = runBlocking {
        val editId = repository.insertFeed(Feed(name = "Editable", url = "https://example.com/original"))
        val original = repository.getFeedById(editId)!!
        val gate = CompletableDeferred<Unit>()
        val writes = listOf<suspend () -> Unit>(
            { repository.insertFeed(Feed(name = "New", url = "https://example.com/shared")); Unit },
            { repository.updateFeed(original.copy(url = "HTTPS://Example.COM:443/shared/#fragment")) }
        ).map { write -> async(Dispatchers.IO) { gate.await(); runCatching { write() } } }
        gate.complete(Unit)
        val outcomes = writes.awaitAll()
        assertEquals(1, outcomes.count { it.isSuccess })
        assertEquals(1, outcomes.count { it.exceptionOrNull() is DuplicateFeedUrlException })
        assertEquals(1, repository.getAllFeedsSync().count {
            com.newsreader.data.remote.FeedUrlPolicy.deduplicationKey(it.url) == "https://example.com/shared"
        })
        assertNotNull(repository.getFeedById(editId))
    }

    @Test fun concurrentRetriesOfOneRequestReturnOneNormalizedRow() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val writes = (1..8).map { async(Dispatchers.IO) {
            gate.await()
            repository.insertFeedForAddRequest(Feed(name = "Same request",
                url = " HTTPS://Example.COM:443/rss/?token=a%2Fb&token=c+z#ignored ", addRequestId = "same"))
        } }
        gate.complete(Unit)
        val ids = writes.awaitAll()
        assertEquals(1, ids.toSet().size)
        assertEquals("https://example.com/rss/?token=a%2Fb&token=c+z", repository.getAllFeedsSync().single().url)
    }

    @Test fun credentialsAndQueryBytesRemainDistinct() = runBlocking {
        val urls = listOf("https://alice@example.com/rss?token=x/", "https://bob@example.com/rss?token=x/",
            "https://alice@example.com/rss?token=x", "https://example.com/rss?token=x/")
        urls.forEach { repository.insertFeed(Feed(name = it, url = it)) }
        assertEquals(urls.toSet(), repository.getAllFeedsSync().map { it.url }.toSet())
    }

    @Test fun feedOwnedTitlesDecodePercentEncodedUtf8WithoutChangingCustomDisplayNames() {
        val feed = Feed(name = "BBC%20News", url = "https://feeds.bbci.co.uk/news/rss.xml")
        assertEquals("BBC News", feed.getEffectiveDisplayName())
        assertEquals("Café €", feed.copy(name = "Caf%C3%A9%20%E2%82%AC").getEffectiveDisplayName())
        assertEquals("100% News + More", feed.copy(name = "100% News + More").getEffectiveDisplayName())
        assertEquals("Incomplete%2", feed.copy(name = "Incomplete%2").getEffectiveDisplayName())
        assertEquals("My%20Feed", feed.copy(displayName = "My%20Feed").getEffectiveDisplayName())
    }
}
