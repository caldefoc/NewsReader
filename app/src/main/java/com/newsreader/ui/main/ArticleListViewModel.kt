package com.newsreader.ui.main

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.newsreader.data.repository.NewsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class ArticleListViewModel(
    private val repository: NewsRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _query = MutableStateFlow(restoreQuery())
    val query: StateFlow<ArticleQuery> = _query.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<ArticleListUiState> = query
        .flatMapLatest { currentQuery ->
            val source = currentQuery.source
            // Source selection, unread/favorite filtering, the text query and ordering all execute in
            // ArticleDao.observeArticles; this class only maps the result to the loading/empty/content UI
            // state, so there is no second in-memory filter to drift from what Room returns.
            repository.observeArticles(
                sourceType = source.key,
                sourceId = when (source) {
                    is ArticleQuery.Source.Feed -> source.id
                    is ArticleQuery.Source.Category -> source.id
                    else -> 0L
                },
                sourceIds = (source as? ArticleQuery.Source.Feeds)
                    ?.ids
                    ?.takeIf { it.isNotEmpty() }
                    ?: listOf(NO_SUCH_FEED_ID),
                filterType = currentQuery.filter.name,
                search = currentQuery.search.trim().take(MAX_SEARCH_LENGTH),
                newestFirst = currentQuery.newestFirst
            ).map { articles ->
                if (articles.isEmpty()) {
                    ArticleListUiState.Empty
                } else {
                    ArticleListUiState.Content(articles)
                }
            }
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            ArticleListUiState.Loading
        )

    fun setSource(source: ArticleQuery.Source) {
        updateQuery(_query.value.copy(source = source))
    }

    fun setFilter(filter: ArticleQuery.Filter) {
        updateQuery(_query.value.copy(filter = filter))
    }

    fun setSearch(search: String) {
        updateQuery(_query.value.copy(search = search))
    }

    fun setNewestFirst(newestFirst: Boolean) {
        updateQuery(_query.value.copy(newestFirst = newestFirst))
    }

    private fun updateQuery(newQuery: ArticleQuery) {
        _query.value = newQuery
        // The source's key is the same token the Room query matches, so restoration cannot invent a
        // third representation of "where these articles come from".
        savedStateHandle[SOURCE_TYPE] = newQuery.source.key
        when (val source = newQuery.source) {
            is ArticleQuery.Source.Feed -> savedStateHandle[SOURCE_ID] = source.id
            is ArticleQuery.Source.Category -> savedStateHandle[SOURCE_ID] = source.id
            else -> savedStateHandle.remove<Long>(SOURCE_ID)
        }
        if (newQuery.source is ArticleQuery.Source.Feeds) {
            savedStateHandle[SOURCE_IDS] =
                (newQuery.source as ArticleQuery.Source.Feeds).ids.toLongArray()
        } else {
            savedStateHandle.remove<LongArray>(SOURCE_IDS)
        }
        savedStateHandle[FILTER] = newQuery.filter.name
        savedStateHandle[SEARCH] = newQuery.search
        savedStateHandle[NEWEST_FIRST] = newQuery.newestFirst
    }

    private fun restoreQuery(): ArticleQuery {
        val sourceId = savedStateHandle.get<Long>(SOURCE_ID)
        val source = when (savedStateHandle.get<String>(SOURCE_TYPE)) {
            ArticleQuery.Source.KEY_UNCATEGORIZED -> ArticleQuery.Source.Uncategorized
            ArticleQuery.Source.KEY_FEED ->
                sourceId?.let { ArticleQuery.Source.Feed(it) } ?: ArticleQuery.Source.All
            ArticleQuery.Source.KEY_FEEDS -> ArticleQuery.Source.Feeds(
                savedStateHandle.get<LongArray>(SOURCE_IDS)?.filter { it > 0L }?.distinct().orEmpty()
            )
            ArticleQuery.Source.KEY_CATEGORY ->
                sourceId?.let { ArticleQuery.Source.Category(it) } ?: ArticleQuery.Source.All
            ArticleQuery.Source.KEY_FAVORITE_FEEDS -> ArticleQuery.Source.FavoriteFeeds
            else -> ArticleQuery.Source.All
        }
        val filter = savedStateHandle.get<String>(FILTER)
            ?.let { name -> runCatching { ArticleQuery.Filter.valueOf(name) }.getOrNull() }
            ?: ArticleQuery.Filter.ALL

        return ArticleQuery(
            source = source,
            filter = filter,
            search = savedStateHandle.get<String>(SEARCH).orEmpty(),
            newestFirst = savedStateHandle.get<Boolean>(NEWEST_FIRST) ?: true
        )
    }

    private companion object {
        const val SOURCE_TYPE = "source_type"
        const val SOURCE_ID = "source_id"
        const val SOURCE_IDS = "source_ids"
        const val FILTER = "filter"
        const val SEARCH = "search"
        const val NEWEST_FIRST = "newest_first"

        /** A union with no feeds must match nothing; SQL `IN ()` is not portable. */
        const val NO_SUCH_FEED_ID = -1L

        /** Bounds a pathological paste; the query is a substring scan, not an index lookup. */
        const val MAX_SEARCH_LENGTH = 200
    }
}
