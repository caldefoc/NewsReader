package com.newsreader.data.model

import androidx.room.ColumnInfo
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
    val addRequestId: String? = null,
    /**
     * When a fetch was last attempted, whether or not it worked. Deliberately separate from
     * [lastUpdateTime], which only ever moves on a successful fetch — together they let the UI say
     * "last updated 2 hours ago, failing since then" instead of going quiet.
     *
     * The SQL default is declared so the schema Room validates matches the `NOT NULL DEFAULT 0` the
     * 5 -> 6 migration has to use; SQLite refuses a NOT NULL column without a default on a populated
     * table, and a Kotlin default is not a SQL default.
     */
    @ColumnInfo(defaultValue = "0")
    val lastSyncAttemptTime: Long = 0,
    /** Concise reason the most recent attempt failed, null while it has never failed since the last success. */
    val lastSyncError: String? = null,
    /**
     * HTTP `ETag` returned by the last successful fetch, sent back as `If-None-Match` so an unchanged
     * document costs a `304` instead of a full download. Null until a server supplies one.
     *
     * Declared after [lastSyncError] so the entity's column order matches the order the 7 -> 8
     * migration appends them in.
     */
    val etag: String? = null,
    /** HTTP `Last-Modified` from the last successful fetch, sent back as `If-Modified-Since`. */
    val lastModified: String? = null
) {
    /** Uses a custom display name verbatim; otherwise decodes URL escapes in the feed-owned title. */
    fun getEffectiveDisplayName(): String {
        return displayName.takeIf { it.isNotBlank() } ?: decodeFeedTitle(name)
    }

    private fun decodeFeedTitle(title: String): String {
        return PERCENT_ENCODED_BYTES.replace(title) { match ->
            val bytes = ByteArray(match.value.length / 3) { index ->
                match.value.substring(index * 3 + 1, index * 3 + 3).toInt(16).toByte()
            }
            String(bytes, Charsets.UTF_8)
        }
    }

    private companion object {
        val PERCENT_ENCODED_BYTES = Regex("(?:%[0-9A-Fa-f]{2})+")
    }
}
