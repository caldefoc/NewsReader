package com.newsreader.ui.main

import androidx.lifecycle.SavedStateHandle
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArticleListViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun articlesEmitBeforeFeedNames() = runTest(dispatcher) {
        val articleFlow = MutableSharedFlow<List<Article>>(replay = 1)
        val feedNameFlow = MutableSharedFlow<List<Feed>>(replay = 1)
        val repository = mockk<NewsRepository>()
        every { repository.getAllArticles() } returns articleFlow
        every { repository.getAllFeeds() } returns feedNameFlow
        val articles = listOf(article(id = 1, title = "Ready before feed names"))
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        val states = collectStates(viewModel)
        runCurrent()
        assertEquals(ArticleListUiState.Loading, states.last())

        articleFlow.emit(articles)
        runCurrent()

        assertEquals(ArticleListUiState.Content(articles), states.last())
    }

    @Test
    fun rapidSourceChangesOnlyEmitLatestSelection() = runTest(dispatcher) {
        val allArticles = MutableStateFlow<List<Article>>(emptyList())
        val firstFeedArticles = MutableStateFlow(listOf(article(id = 1, title = "First feed")))
        val latestArticles = listOf(article(id = 2, title = "Latest feed"))
        val latestFeedArticles = MutableStateFlow(latestArticles)
        val repository = mockk<NewsRepository>()
        every { repository.getAllArticles() } returns allArticles
        every { repository.getArticlesByFeed(1L) } returns firstFeedArticles
        every { repository.getArticlesByFeed(2L) } returns latestFeedArticles
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        val states = collectStates(viewModel)
        runCurrent()

        viewModel.setSource(ArticleQuery.Source.Feed(1L))
        runCurrent()

        assertEquals(ArticleListUiState.Content(firstFeedArticles.value), states.last())

        viewModel.setSource(ArticleQuery.Source.Feed(2L))
        runCurrent()

        assertEquals(ArticleListUiState.Content(latestArticles), states.last())
        val stateCountAfterLatestSelection = states.size

        firstFeedArticles.value = listOf(article(id = 3, title = "Stale first-feed update"))
        allArticles.value = listOf(article(id = 4, title = "Stale all-feeds update"))
        runCurrent()

        assertEquals(stateCountAfterLatestSelection, states.size)
        assertEquals(ArticleListUiState.Content(latestArticles), states.last())
    }

    @Test
    fun emptyDatabaseEmitsEmptyState() = runTest(dispatcher) {
        val repository = mockk<NewsRepository>()
        every { repository.getAllArticles() } returns flowOf(emptyList())
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        val states = collectStates(viewModel)

        runCurrent()

        assertEquals(ArticleListUiState.Loading, states.first())
        assertEquals(ArticleListUiState.Empty, states.last())
    }

    @Test
    fun processRestorationRestoresQuery() = runTest(dispatcher) {
        val newestUnread = article(id = 1, feedId = 7L, title = "Newest unread", pubDate = 300L)
        val oldestUnread = article(id = 2, feedId = 7L, title = "Oldest unread", pubDate = 100L)
        val readArticle = article(
            id = 3,
            feedId = 7L,
            title = "Read article",
            pubDate = 200L,
            isRead = true
        )
        val repository = mockk<NewsRepository>()
        every { repository.getArticlesByFeed(7L) } returns flowOf(
            listOf(newestUnread, readArticle, oldestUnread)
        )
        val savedStateHandle = SavedStateHandle()
        val initialViewModel = ArticleListViewModel(repository, savedStateHandle)

        initialViewModel.setSource(ArticleQuery.Source.Feed(7L))
        initialViewModel.setFilter(ArticleQuery.Filter.UNREAD)
        initialViewModel.setNewestFirst(false)
        runCurrent()

        assertEquals("FEED", savedStateHandle.get<String>("source_type"))
        assertEquals(7L, savedStateHandle.get<Long>("source_id"))
        assertEquals("UNREAD", savedStateHandle.get<String>("filter"))
        assertEquals(false, savedStateHandle.get<Boolean>("newest_first"))

        val restoredViewModel = ArticleListViewModel(repository, savedStateHandle)
        val states = collectStates(restoredViewModel)
        runCurrent()

        assertEquals(
            ArticleListUiState.Content(listOf(oldestUnread, newestUnread)),
            states.last()
        )
        verify(exactly = 1) { repository.getArticlesByFeed(7L) }
    }

    @Test
    fun sortingUsesArticleIdTieBreakerAndStableUndatedPlacement() = runTest(dispatcher) {
        val undatedFirstId = article(id = 1, title = "Undated first ID", pubDate = 0L)
        val undatedSecondId = article(id = 2, title = "Undated second ID", pubDate = 0L)
        val oldest = article(id = 3, title = "Oldest dated", pubDate = 100L)
        val tiedFirstId = article(id = 4, title = "Tied first ID", pubDate = 200L)
        val tiedSecondId = article(id = 5, title = "Tied second ID", pubDate = 200L)
        val repository = mockk<NewsRepository>()
        every { repository.getAllArticles() } returns flowOf(
            listOf(tiedFirstId, undatedSecondId, oldest, tiedSecondId, undatedFirstId)
        )
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        val states = collectStates(viewModel)
        runCurrent()

        assertEquals(
            ArticleListUiState.Content(
                listOf(tiedSecondId, tiedFirstId, oldest, undatedSecondId, undatedFirstId)
            ),
            states.last()
        )

        viewModel.setNewestFirst(false)
        runCurrent()

        assertEquals(
            ArticleListUiState.Content(
                listOf(undatedFirstId, undatedSecondId, oldest, tiedFirstId, tiedSecondId)
            ),
            states.last()
        )
    }

    @Test
    fun restoredMultiFeedSourceFiltersSavedIdsAndLiveUpdates() = runTest(dispatcher) {
        val a = article(1, feedId = 7, title = "A")
        val b = article(2, feedId = 9, title = "B")
        val unrelated = article(3, feedId = 11, title = "Other")
        val flow = MutableStateFlow(listOf(a, b, unrelated))
        val repository = mockk<NewsRepository>()
        every { repository.getAllArticles() } returns flow
        every { repository.getArticlesByFeed(7L) } returns flowOf(listOf(a))
        val handle = SavedStateHandle(mapOf("source_type" to "FEEDS", "source_ids" to longArrayOf(7, 9)))
        val viewModel = ArticleListViewModel(repository, handle)
        val states = collectStates(viewModel)
        runCurrent()
        assertEquals(ArticleListUiState.Content(listOf(b, a)), states.last())
        val next = article(4, feedId = 9, title = "New")
        flow.value += next
        runCurrent()
        assertEquals(ArticleListUiState.Content(listOf(next, b, a)), states.last())
        viewModel.setNewestFirst(false)
        org.junit.Assert.assertArrayEquals(longArrayOf(7, 9), handle.get<LongArray>("source_ids"))
        assertEquals("FEEDS", handle.get<String>("source_type"))
        val restored = ArticleListViewModel(repository, handle)
        val restoredStates = collectStates(restored)
        runCurrent()
        assertEquals(ArticleListUiState.Content(listOf(a, b, next)), restoredStates.last())
        viewModel.setSource(ArticleQuery.Source.Feed(7))
        org.junit.Assert.assertNull(handle.get<LongArray>("source_ids"))
    }

    private fun TestScope.collectStates(
        viewModel: ArticleListViewModel
    ): MutableList<ArticleListUiState> {
        val states = mutableListOf<ArticleListUiState>()
        backgroundScope.launch {
            viewModel.uiState.collect { states += it }
        }
        return states
    }

    private fun article(
        id: Long,
        feedId: Long = 1L,
        title: String,
        pubDate: Long = id,
        isRead: Boolean = false
    ) = Article(
        id = id,
        feedId = feedId,
        title = title,
        link = "https://example.com/articles/$id",
        pubDate = pubDate,
        isRead = isRead
    )
}
