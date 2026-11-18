package com.newsreader.ui.main

import com.newsreader.data.model.Article

data class ArticleQuery(
    val source: Source = Source.All,
    val filter: Filter = Filter.ALL,
    val newestFirst: Boolean = true
) {
    enum class Filter { ALL, UNREAD, FAVORITES }

    sealed interface Source {
        data object All : Source
        data object Uncategorized : Source
        data class Feed(val id: Long) : Source
        data class Feeds(val ids: List<Long>) : Source
        data class Category(val id: Long) : Source
    }
}

sealed interface ArticleListUiState {
    data object Loading : ArticleListUiState
    data object Empty : ArticleListUiState
    data class Content(val articles: List<Article>) : ArticleListUiState
}
