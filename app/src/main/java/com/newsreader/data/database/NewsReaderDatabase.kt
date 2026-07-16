package com.newsreader.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.newsreader.data.dao.ArticleDao
import com.newsreader.data.dao.CategoryDao
import com.newsreader.data.dao.FeedDao
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed

@Database(
    entities = [Category::class, Feed::class, Article::class],
    version = 3,
    exportSchema = false
)
abstract class NewsReaderDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    
    companion object {
        @Volatile
        private var INSTANCE: NewsReaderDatabase? = null
        
        fun getDatabase(context: Context): NewsReaderDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    NewsReaderDatabase::class.java,
                    "newsreader_database"
                )
                .fallbackToDestructiveMigration()
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
