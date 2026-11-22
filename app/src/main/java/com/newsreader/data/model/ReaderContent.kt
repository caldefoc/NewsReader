package com.newsreader.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * Sanitized full article text extracted for the reader. This lives in its own table on purpose: the
 * generic article body (`Article.content`) is feed-provided summary/description, and a routine sync
 * may rewrite it. Extracted reader text must never be mixed into that column, so deleting or
 * refreshing an article's feed fields cannot silently corrupt it.
 *
 * [html] is already sanitized by [com.newsreader.service.reader.ReadabilityExtractor]; the original
 * page HTML is never stored or rendered.
 */
@Entity(
    tableName = "reader_content",
    foreignKeys = [
        ForeignKey(
            entity = Article::class,
            parentColumns = ["id"],
            childColumns = ["articleId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ReaderContent(
    @PrimaryKey
    val articleId: Long,
    /** Extracted document title (plain text), kept for future display; may be empty. */
    val title: String = "",
    /** Extracted byline (plain text), kept for future display; may be empty. */
    val byline: String = "",
    /** Sanitized HTML body — the only reader payload ever handed to the WebView. */
    val html: String,
    /** Wall-clock time the extraction happened, in epoch milliseconds. */
    val fetchedAt: Long
)
