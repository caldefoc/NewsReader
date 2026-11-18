package com.newsreader.ui.main

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.newsreader.data.model.Article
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
            val articles = when (val source = currentQuery.source) {
                ArticleQuery.Source.All -> repository.getAllArticles()
                is ArticleQuery.Source.Feed -> repository.getArticlesByFeed(source.id)
                is ArticleQuery.Source.Feeds -> repository.getAllArticles().map { articles ->
                    articles.filter { it.feedId in source.ids }
                }
                is ArticleQuery.Source.Category -> repository.getArticlesByCategory(source.id)
                ArticleQuery.Source.Uncategorized -> repository.getArticlesWithoutCategory()
            }

            articles.map { articleList ->
                val filteredArticles = articleList.filter { article ->
                    when (currentQuery.filter) {
                        ArticleQuery.Filter.ALL -> true
                        ArticleQuery.Filter.UNREAD -> !article.isRead
                        ArticleQuery.Filter.FAVORITES -> article.isFavorite
                    }
                }
                val sortedArticles = filteredArticles.sortedWith(
                    if (currentQuery.newestFirst) {
                        compareByDescending<Article> { it.pubDate }.thenByDescending { it.id }
                    } else {
                        compareBy<Article> { it.pubDate }.thenBy { it.id }
                    }
                )

                if (sortedArticles.isEmpty()) {
                    ArticleListUiState.Empty
                } else {
                    ArticleListUiState.Content(sortedArticles)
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

    fun setNewestFirst(newestFirst: Boolean) {
        updateQuery(_query.value.copy(newestFirst = newestFirst))
    }

    private fun updateQuery(newQuery: ArticleQuery) {
        _query.value = newQuery
        savedStateHandle[SOURCE_TYPE] = when (newQuery.source) {
            ArticleQuery.Source.All -> SOURCE_ALL
            ArticleQuery.Source.Uncategorized -> SOURCE_UNCATEGORIZED
            is ArticleQuery.Source.Feed -> SOURCE_FEED
            is ArticleQuery.Source.Feeds -> SOURCE_FEEDS
            is ArticleQuery.Source.Category -> SOURCE_CATEGORY
        }
        when (val source = newQuery.source) {
            is ArticleQuery.Source.Feed -> savedStateHandle[SOURCE_ID] = source.id
            is ArticleQuery.Source.Category -> savedStateHandle[SOURCE_ID] = source.id
            else -> savedStateHandle.remove<Long>(SOURCE_ID)
        }
        val source = newQuery.source
        if (source is ArticleQuery.Source.Feeds) {
            savedStateHandle[SOURCE_IDS] = source.ids.toLongArray()
        } else {
            savedStateHandle.remove<LongArray>(SOURCE_IDS)
        }
        savedStateHandle[FILTER] = newQuery.filter.name
        savedStateHandle[NEWEST_FIRST] = newQuery.newestFirst
    }

    private fun restoreQuery(): ArticleQuery {
        val sourceId = savedStateHandle.get<Long>(SOURCE_ID)
        val source = when (savedStateHandle.get<String>(SOURCE_TYPE)) {
            SOURCE_UNCATEGORIZED -> ArticleQuery.Source.Uncategorized
            SOURCE_FEED -> sourceId?.let { ArticleQuery.Source.Feed(it) } ?: ArticleQuery.Source.All
            SOURCE_FEEDS -> ArticleQuery.Source.Feeds(
                savedStateHandle.get<LongArray>(SOURCE_IDS)?.filter { it > 0L }?.distinct().orEmpty()
            )
            SOURCE_CATEGORY -> sourceId?.let { ArticleQuery.Source.Category(it) } ?: ArticleQuery.Source.All
            else -> ArticleQuery.Source.All
        }
        val filter = savedStateHandle.get<String>(FILTER)
            ?.let { name -> runCatching { ArticleQuery.Filter.valueOf(name) }.getOrNull() }
            ?: ArticleQuery.Filter.ALL

        return ArticleQuery(
            source = source,
            filter = filter,
            newestFirst = savedStateHandle.get<Boolean>(NEWEST_FIRST) ?: true
        )
    }

    private companion object {
        const val SOURCE_TYPE = "source_type"
        const val SOURCE_ID = "source_id"
        const val SOURCE_IDS = "source_ids"
        const val SOURCE_FEEDS = "FEEDS"
        const val FILTER = "filter"
        const val NEWEST_FIRST = "newest_first"

        const val SOURCE_ALL = "ALL"
        const val SOURCE_UNCATEGORIZED = "UNCATEGORIZED"
        const val SOURCE_FEED = "FEED"
        const val SOURCE_CATEGORY = "CATEGORY"
    }
}
