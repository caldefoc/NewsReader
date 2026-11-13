package com.newsreader.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.newsreader.data.dao.ArticleDao
import com.newsreader.data.dao.CategoryDao
import com.newsreader.data.dao.FeedDao
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed

@Database(
    entities = [Category::class, Feed::class, Article::class],
    version = 5,
    exportSchema = true
)
abstract class NewsReaderDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    
    companion object {
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE feeds ADD COLUMN addRequestId TEXT")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_feeds_addRequestId " +
                        "ON feeds (addRequestId)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE categories ADD COLUMN addRequestId TEXT")
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_categories_addRequestId " +
                        "ON categories (addRequestId)"
                )
            }
        }

        @Volatile
        private var INSTANCE: NewsReaderDatabase? = null
        
        fun getDatabase(context: Context): NewsReaderDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    NewsReaderDatabase::class.java,
                    "newsreader_database"
                )
                .addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
