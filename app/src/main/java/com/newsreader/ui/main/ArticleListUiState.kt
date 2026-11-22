package com.newsreader.ui.main

import com.newsreader.data.model.Article

data class ArticleQuery(
    val source: Source = Source.All,
    val filter: Filter = Filter.ALL,
    val search: String = "",
    val newestFirst: Boolean = true
) {
    enum class Filter { ALL, UNREAD, FAVORITES }

    /**
     * One closed set of sources. [key] is the token the Room query matches; keeping it on the model
     * means the UI never invents a second, parallel representation of where articles come from.
     */
    sealed interface Source {
        val key: String

        data object All : Source {
            override val key = KEY_ALL
        }

        data object Uncategorized : Source {
            override val key = KEY_UNCATEGORIZED
        }

        data class Feed(val id: Long) : Source {
            override val key = KEY_FEED
        }

        data class Feeds(val ids: List<Long>) : Source {
            override val key = KEY_FEEDS
        }

        data class Category(val id: Long) : Source {
            override val key = KEY_CATEGORY
        }

        /** Articles from feeds the user starred, independent of article favorites. */
        data object FavoriteFeeds : Source {
            override val key = KEY_FAVORITE_FEEDS
        }

        companion object {
            const val KEY_ALL = "ALL"
            const val KEY_UNCATEGORIZED = "UNCATEGORIZED"
            const val KEY_FEED = "FEED"
            const val KEY_FEEDS = "FEEDS"
            const val KEY_CATEGORY = "CATEGORY"
            const val KEY_FAVORITE_FEEDS = "FAVORITE_FEEDS"
        }
    }
}

sealed interface ArticleListUiState {
    data object Loading : ArticleListUiState
    data object Empty : ArticleListUiState
    data class Content(val articles: List<Article>) : ArticleListUiState
}
