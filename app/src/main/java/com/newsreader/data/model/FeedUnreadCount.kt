package com.newsreader.data.model

/**
 * One row of `SELECT feedId, COUNT(*) ... GROUP BY feedId`.
 *
 * It is a projection rather than an entity: unread state belongs to articles, and the navigation
 * drawer needs only the number per feed. Column names match the query aliases so Room can construct it.
 */
data class FeedUnreadCount(
    val feedId: Long,
    val unreadCount: Int
)
