package com.newsreader.data.dao

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.model.ReaderContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Stage 9.1 moved source selection, unread/favorite filtering, text search and ordering into one
 * Room query. These tests pin that query against a real SQLite database: the parts previously done in
 * memory are exactly the parts most likely to silently drift.
 */
@RunWith(RobolectricTestRunner::class)
class ArticleQueryDaoTest {

    private lateinit var database: NewsReaderDatabase
    private lateinit var articleDao: ArticleDao
    private lateinit var feedDao: FeedDao
    private lateinit var categoryDao: CategoryDao
    private lateinit var readerDao: ReaderContentDao

    private var categoryA: Long = 0L
    private var categoryB: Long = 0L
    private var feedOne: Long = 0L
    private var feedTwo: Long = 0L
    private var feedThree: Long = 0L
    private var feedFour: Long = 0L

    @Before
    fun setUp() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        articleDao = database.articleDao()
        feedDao = database.feedDao()
        categoryDao = database.categoryDao()
        readerDao = database.readerContentDao()

        categoryA = categoryDao.insertCategory(Category(name = "Category A"))
        categoryB = categoryDao.insertCategory(Category(name = "Category B"))
        feedOne = feedDao.insertFeed(
            Feed(name = "One", url = "https://example.com/one", categoryId = categoryA)
        )
        feedTwo = feedDao.insertFeed(
            Feed(
                name = "Two",
                url = "https://example.com/two",
                categoryId = categoryB,
                isFavorite = true
            )
        )
        feedThree = feedDao.insertFeed(Feed(name = "Three", url = "https://example.com/three"))
        feedFour = feedDao.insertFeed(
            Feed(
                name = "Four",
                url = "https://example.com/four",
                categoryId = categoryA,
                isFavorite = true
            )
        )

        articleDao.insertArticles(
            listOf(
                article("title-match", feedOne, "Needle in the title", pubDate = 300),
                article(
                    "description-match",
                    feedOne,
                    "Plain heading",
                    description = "the body NEEDLE is here",
                    pubDate = 100,
                    isRead = true
                ),
                article(
                    "content-match",
                    feedTwo,
                    "Content heading",
                    content = "<p>needle in content</p>",
                    pubDate = 200
                ),
                article(
                    "author-match",
                    feedTwo,
                    "Author heading",
                    author = "Needle Writer",
                    pubDate = 400
                ),
                article("other", feedThree, "Unrelated", pubDate = 50),
                article(
                    "favorite-feed-match",
                    feedFour,
                    "Fav feed needle",
                    pubDate = 250
                )
            )
        )
        // Reader text lives in its own table, so it only participates because the query joins it.
        val readerArticleId = articleDao.insertArticle(
            article("reader-match", feedOne, "Reader heading", pubDate = 150)
        )
        readerDao.upsert(
            ReaderContent(
                articleId = readerArticleId,
                html = "<p>needle extracted from the page</p>",
                fetchedAt = 1L
            )
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun article(
        guid: String,
        feedId: Long,
        title: String,
        description: String = "",
        content: String = "",
        author: String = "",
        pubDate: Long,
        isRead: Boolean = false,
        isFavorite: Boolean = false
    ) = Article(
        feedId = feedId,
        title = title,
        link = "https://example.com/articles/$guid",
        description = description,
        content = content,
        author = author,
        pubDate = pubDate,
        isRead = isRead,
        isFavorite = isFavorite,
        guid = guid
    )

    private suspend fun titles(
        sourceType: String,
        sourceId: Long = 0L,
        sourceIds: List<Long> = listOf(-1L),
        filterType: String = "ALL",
        search: String = "",
        newestFirst: Boolean = true
    ): List<String> = articleDao.observeArticles(
        sourceType = sourceType,
        sourceId = sourceId,
        sourceIds = sourceIds,
        filterType = filterType,
        search = search,
        sortNewestFirst = if (newestFirst) 1 else 0
    ).first().map { it.title }

    @Test
    fun everySourceTypeSelectsOnlyItsOwnArticles() = runBlocking {
        assertEquals(
            listOf("Needle in the title", "Reader heading", "Plain heading"),
            titles("FEED", sourceId = feedOne)
        )
        assertEquals(
            listOf("Needle in the title", "Fav feed needle", "Reader heading", "Plain heading"),
            titles("CATEGORY", sourceId = categoryA)
        )
        assertEquals(
            listOf("Author heading", "Fav feed needle", "Content heading"),
            titles("FAVORITE_FEEDS")
        )
        assertEquals(listOf("Unrelated"), titles("UNCATEGORIZED"))
        assertEquals(
            listOf(
                "Author heading",
                "Needle in the title",
                "Fav feed needle",
                "Content heading",
                "Reader heading",
                "Plain heading",
                "Unrelated"
            ),
            titles("ALL")
        )
    }

    @Test
    fun multiFeedUnionMatchesOnlyTheRequestedFeeds() = runBlocking {
        assertEquals(
            listOf(
                "Author heading",
                "Needle in the title",
                "Content heading",
                "Reader heading",
                "Plain heading"
            ),
            titles("FEEDS", sourceIds = listOf(feedOne, feedTwo))
        )
    }

    @Test
    fun emptyFeedUnionMatchesNothingRatherThanEveryFeed() = runBlocking {
        assertTrue(titles("FEEDS", sourceIds = listOf(-1L)).isEmpty())
    }

    @Test
    fun unreadAndFavoriteFiltersComposeWithTheSource() = runBlocking {
        assertEquals(
            listOf("Needle in the title", "Reader heading"),
            titles("FEED", sourceId = feedOne, filterType = "UNREAD")
        )
        articleDao.updateFavoriteStatus(
            articleIdByGuid("description-match", feedOne),
            isFavorite = true
        )
        assertEquals(
            listOf("Plain heading"),
            titles("FEED", sourceId = feedOne, filterType = "FAVORITES")
        )
    }

    @Test
    fun searchCoversTitleDescriptionContentAuthorAndReaderText() = runBlocking {
        assertEquals(
            listOf(
                "Author heading",
                "Needle in the title",
                "Fav feed needle",
                "Content heading",
                "Reader heading",
                "Plain heading"
            ),
            titles("ALL", search = "needle")
        )
    }

    @Test
    fun searchTreatsSqlWildcardsAndBackslashesAsLiteralText() = runBlocking {
        articleDao.insertArticles(
            listOf(
                article("percent", feedOne, "100% Growth", pubDate = 450),
                article("underscore", feedOne, "Under_score", pubDate = 440),
                article("backslash", feedOne, "Back\\slash", pubDate = 430)
            )
        )

        assertEquals(listOf("100% Growth"), titles("ALL", search = "100%"))
        assertEquals(listOf("Under_score"), titles("ALL", search = "_"))
        assertEquals(listOf("Back\\slash"), titles("ALL", search = "\\"))
    }

    @Test
    fun filterSearchAndSourceAreComposedTogether() = runBlocking {
        assertEquals(
            listOf("Needle in the title", "Reader heading"),
            titles("FEED", sourceId = feedOne, filterType = "UNREAD", search = "needle")
        )
    }

    @Test
    fun orderingIsNewestFirstOrOldestFirstWithAnIdTieBreaker() = runBlocking {
        // Same timestamp, different ids: the second insert must win the newest-first tie.
        articleDao.insertArticle(
            article("tie", feedThree, "Tie", pubDate = 50)
        )

        assertEquals(
            listOf("Unrelated", "Tie"),
            titles("FEED", sourceId = feedThree, newestFirst = false)
        )
        assertEquals(
            listOf("Tie", "Unrelated"),
            titles("FEED", sourceId = feedThree, newestFirst = true)
        )
        assertEquals(
            listOf(
                "Unrelated",
                "Tie",
                "Plain heading",
                "Reader heading",
                "Content heading",
                "Fav feed needle",
                "Needle in the title",
                "Author heading"
            ),
            titles("ALL", newestFirst = false)
        )
    }

    @Test
    fun unreadCountsArePerFeedAndTotalledIndependently() = runBlocking {
        // Add a second unread row to feed one so counting, not merely presence, is asserted.
        articleDao.insertArticle(article("extra-unread", feedOne, "Extra", pubDate = 10))

        val counts = articleDao.observeUnreadCountsByFeed().first()
            .associate { it.feedId to it.unreadCount }

        assertEquals(3, counts[feedOne])
        assertEquals(2, counts[feedTwo])
        assertEquals(1, counts[feedThree])
        assertEquals(1, counts[feedFour])
        // The read article must not be counted, so the total is the sum of the per-feed unread counts.
        assertEquals(7, articleDao.observeUnreadCount().first())
    }

    @Test
    fun markFeedReadOnlyTouchesThatFeedsUnreadRows() = runBlocking {
        val favoriteId = articleIdByGuid("title-match", feedOne)
        articleDao.updateFavoriteStatus(favoriteId, isFavorite = true)

        assertEquals(2, articleDao.markFeedRead(feedOne))
        assertEquals(0, articleDao.markFeedRead(feedOne))

        assertEquals(
            listOf("Needle in the title", "Reader heading", "Plain heading"),
            titles("FEED", sourceId = feedOne)
        )
        assertEquals(
            listOf("Author heading", "Content heading"),
            titles("FEED", sourceId = feedTwo)
        )
        assertTrue(articleDao.getArticleById(favoriteId)!!.isFavorite)
    }

    @Test
    fun markAllReadReturnsTheCountChangedAndLeavesNothingUnread() = runBlocking {
        val favoriteId = articleIdByGuid("author-match", feedTwo)
        articleDao.updateFavoriteStatus(favoriteId, isFavorite = true)

        assertEquals(6, articleDao.markAllRead())
        assertEquals(0, articleDao.markAllRead())
        assertEquals(0, articleDao.observeUnreadCount().first())
        assertTrue(articleDao.getAllArticles().first().all { it.isRead })
        assertTrue(articleDao.getArticleById(favoriteId)!!.isFavorite)
    }

    private suspend fun articleIdByGuid(guid: String, feedId: Long): Long =
        requireNotNull(articleDao.getArticleByGuid(guid, feedId)).id
}
