package com.newsreader.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.newsreader.data.model.ReaderContent

/**
 * Reader-only persistence. Kept separate from [ArticleDao] so routine feed refreshes never rewrite
 * extracted text and the reader payload can be dropped independently of the article row.
 */
@Dao
interface ReaderContentDao {
    @Query("SELECT * FROM reader_content WHERE articleId = :articleId")
    suspend fun getByArticleId(articleId: Long): ReaderContent?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(content: ReaderContent)

    @Query("DELETE FROM reader_content WHERE articleId = :articleId")
    suspend fun deleteByArticleId(articleId: Long)
}
