package com.newsreader.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "articles",
    foreignKeys = [
        ForeignKey(
            entity = Feed::class,
            parentColumns = ["id"],
            childColumns = ["feedId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["feedId"]),
        Index(value = ["pubDate"]),
        Index(value = ["isRead"]),
        Index(value = ["isFavorite"]),
        Index(value = ["guid", "feedId"], unique = true)
    ]
)
data class Article(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val feedId: Long,
    val title: String,
    val link: String,
    val description: String = "",
    val content: String = "",
    val pubDate: Long = 0,
    val author: String = "",
    val imageUrl: String = "",
    val isRead: Boolean = false,
    val isFavorite: Boolean = false,
    val guid: String = "",
    /**
     * First enclosure/attachment URL advertised by the feed (RSS `<enclosure>`, Atom `<link rel=
     * "enclosure">`, JSON Feed `attachments`), or YouTube's watch URL when the item only carries a
     * video id. Never fetched during background sync; Stage 8 downloads it only on explicit request.
     */
    val enclosureUrl: String = "",
    /** MIME type the feed declared for [enclosureUrl], empty when unknown. */
    val enclosureType: String = "",
    /**
     * JSON Feed `external_url`: a destination the publisher marks as NOT the original article page.
     * Null for every RSS/Atom entry. When set without a real [link] the reader must present it as an
     * external destination rather than as the article itself.
     */
    val externalUrl: String? = null,
    /**
     * Media duration in milliseconds when the feed advertised one (`itunes:duration`, `media:content
     * duration`, JSON Feed `duration_in_seconds`). 0 means "not stated", never "zero seconds".
     */
    @ColumnInfo(defaultValue = "0")
    val mediaDurationMillis: Long = 0
)
