package com.newsreader.ui.main

import androidx.lifecycle.SavedStateHandle
import com.newsreader.data.model.Article
import com.newsreader.data.repository.NewsRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import org.junit.Test
import org.junit.Before

/**
 * The ViewModel no longer filters or sorts: every source/filter/search/order combination is a Room
 * parameter. These tests therefore pin the *delegation* contract - which parameters reach the DAO and
 * how results map to the UI state - rather than re-testing sorting, which the DAO test owns.
 */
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
    fun defaultQueryAsksRoomForEverythingWithNoSearch() = runTest(dispatcher) {
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns
            flowOf(emptyList())
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        val states = collectStates(viewModel)

        runCurrent()

        assertEquals(ArticleListUiState.Loading, states.first())
        assertEquals(ArticleListUiState.Empty, states.last())
        verify {
            repository.observeArticles(
                sourceType = ArticleQuery.Source.KEY_ALL,
                sourceId = 0L,
                sourceIds = listOf(-1L),
                filterType = ArticleQuery.Filter.ALL.name,
                search = "",
                newestFirst = true
            )
        }
    }

    @Test
    fun sourceFilterSearchAndOrderArePassedToRoomVerbatim() = runTest(dispatcher) {
        val articles = listOf(article(id = 1, title = "Result"))
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns
            flowOf(articles)
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        val states = collectStates(viewModel)
        runCurrent()

        viewModel.setSource(ArticleQuery.Source.Feed(7L))
        viewModel.setFilter(ArticleQuery.Filter.UNREAD)
        viewModel.setSearch("  needle  ")
        viewModel.setNewestFirst(false)
        runCurrent()

        assertEquals(ArticleListUiState.Content(articles), states.last())
        verify {
            repository.observeArticles(
                sourceType = ArticleQuery.Source.KEY_FEED,
                sourceId = 7L,
                sourceIds = listOf(-1L),
                filterType = ArticleQuery.Filter.UNREAD.name,
                search = "needle",
                newestFirst = false
            )
        }
    }

    @Test
    fun searchIsBoundedBeforeItReachesRoom() = runTest(dispatcher) {
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns
            flowOf(emptyList())
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        collectStates(viewModel)
        runCurrent()

        viewModel.setSearch("x".repeat(300))
        runCurrent()

        verify {
            repository.observeArticles(
                any(),
                any(),
                any(),
                any(),
                search = "x".repeat(200),
                any()
            )
        }
    }

    @Test
    fun rapidSourceChangesOnlyRenderTheLatestRoomStream() = runTest(dispatcher) {
        val firstFeedArticles = MutableStateFlow(listOf(article(id = 1, feedId = 1L, title = "First")))
        val latestArticles = listOf(article(id = 2, feedId = 2L, title = "Latest"))
        val latestFeedArticles = MutableStateFlow(latestArticles)
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns
            flowOf(emptyList())
        every { repository.observeArticles("FEED", 1L, any(), any(), any(), any()) } returns
            firstFeedArticles
        every { repository.observeArticles("FEED", 2L, any(), any(), any(), any()) } returns
            latestFeedArticles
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

        firstFeedArticles.value = listOf(article(id = 3, feedId = 1L, title = "Stale"))
        runCurrent()

        assertEquals(stateCountAfterLatestSelection, states.size)
        assertEquals(ArticleListUiState.Content(latestArticles), states.last())
    }

    @Test
    fun emptyRoomResultEmitsEmptyAndANewResultBecomesContent() = runTest(dispatcher) {
        val flow = MutableStateFlow<List<Article>>(emptyList())
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns flow
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        val states = collectStates(viewModel)

        runCurrent()
        assertEquals(ArticleListUiState.Empty, states.last())

        val articles = listOf(article(id = 5, title = "Arrived"))
        flow.value = articles
        runCurrent()

        assertEquals(ArticleListUiState.Content(articles), states.last())
    }

    @Test
    fun processRestorationRebuildsEveryQueryPart() = runTest(dispatcher) {
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns
            flowOf(emptyList())
        val savedStateHandle = SavedStateHandle()
        val initialViewModel = ArticleListViewModel(repository, savedStateHandle)

        initialViewModel.setSource(ArticleQuery.Source.Feed(7L))
        initialViewModel.setFilter(ArticleQuery.Filter.UNREAD)
        initialViewModel.setSearch("term")
        initialViewModel.setNewestFirst(false)

        assertEquals("FEED", savedStateHandle.get<String>("source_type"))
        assertEquals(7L, savedStateHandle.get<Long>("source_id"))
        assertEquals("UNREAD", savedStateHandle.get<String>("filter"))
        assertEquals("term", savedStateHandle.get<String>("search"))
        assertEquals(false, savedStateHandle.get<Boolean>("newest_first"))

        val restoredViewModel = ArticleListViewModel(repository, savedStateHandle)
        collectStates(restoredViewModel)
        runCurrent()

        verify(exactly = 1) {
            repository.observeArticles(
                sourceType = ArticleQuery.Source.KEY_FEED,
                sourceId = 7L,
                sourceIds = listOf(-1L),
                filterType = ArticleQuery.Filter.UNREAD.name,
                search = "term",
                newestFirst = false
            )
        }
    }

    @Test
    fun favoriteFeedsAndCategoriesUseTheirOwnRoomKeys() = runTest(dispatcher) {
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns
            flowOf(emptyList())
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        collectStates(viewModel)
        runCurrent()

        viewModel.setSource(ArticleQuery.Source.FavoriteFeeds)
        runCurrent()
        verify {
            repository.observeArticles(
                ArticleQuery.Source.KEY_FAVORITE_FEEDS, 0L, listOf(-1L), any(), any(), any()
            )
        }

        viewModel.setSource(ArticleQuery.Source.Category(9L))
        runCurrent()
        verify {
            repository.observeArticles(
                ArticleQuery.Source.KEY_CATEGORY, 9L, listOf(-1L), any(), any(), any()
            )
        }

        viewModel.setSource(ArticleQuery.Source.Uncategorized)
        runCurrent()
        verify {
            repository.observeArticles(
                ArticleQuery.Source.KEY_UNCATEGORIZED, 0L, listOf(-1L), any(), any(), any()
            )
        }
    }

    @Test
    fun emptyFeedUnionUsesANonMatchingSentinelInsteadOfAnEmptyInList() = runTest(dispatcher) {
        val repository = mockk<NewsRepository>()
        every { repository.observeArticles(any(), any(), any(), any(), any(), any()) } returns
            flowOf(emptyList())
        val viewModel = ArticleListViewModel(repository, SavedStateHandle())
        collectStates(viewModel)
        runCurrent()

        viewModel.setSource(ArticleQuery.Source.Feeds(emptyList()))
        runCurrent()

        verify {
            repository.observeArticles(
                ArticleQuery.Source.KEY_FEEDS, 0L, listOf(-1L), any(), any(), any()
            )
        }

        viewModel.setSource(ArticleQuery.Source.Feeds(listOf(4L, 5L)))
        runCurrent()

        verify {
            repository.observeArticles(
                ArticleQuery.Source.KEY_FEEDS, 0L, listOf(4L, 5L), any(), any(), any()
            )
        }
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
