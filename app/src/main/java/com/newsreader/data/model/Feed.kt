package com.newsreader.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "feeds",
    foreignKeys = [
        ForeignKey(
            entity = Category::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["categoryId"]),
        Index(value = ["addRequestId"], unique = true)
    ]
)
data class Feed(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val url: String,
    val displayName: String = "", // Custom short name for display
    val categoryId: Long? = null,
    val isFavorite: Boolean = false,
    val retrieveFullText: Boolean = false,
    val downloadAllPictures: Boolean = false,
    val wifiOnly: Boolean = false,
    val lastUpdateTime: Long = 0,
    val description: String = "",
    val addRequestId: String? = null
) {
    /**
     * Returns the display name if set, otherwise falls back to the full name
     */
    fun getEffectiveDisplayName(): String {
        return displayName.takeIf { it.isNotBlank() } ?: name
    }
}
