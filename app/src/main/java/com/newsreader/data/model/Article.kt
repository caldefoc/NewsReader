package com.newsreader.data.model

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
    val guid: String = ""
)
