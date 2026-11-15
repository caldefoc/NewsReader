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
    version = 6,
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

        /**
         * Adds the two sync-status columns. `lastSyncAttemptTime` needs `NOT NULL DEFAULT 0` because
         * SQLite will not add a NOT NULL column to a table that already has rows without one, and the
         * default is what backfills every existing feed to "never attempted".
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE feeds ADD COLUMN lastSyncAttemptTime INTEGER NOT NULL DEFAULT 0"
                )
                database.execSQL("ALTER TABLE feeds ADD COLUMN lastSyncError TEXT")
            }
        }

        /**
         * The single list the database builder installs. Tests upgrade a real v5 file through this same
         * array, so a migration that exists but was never registered - which would crash every existing
         * install on upgrade - cannot pass as covered.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)

        @Volatile
        private var INSTANCE: NewsReaderDatabase? = null
        
        fun getDatabase(context: Context): NewsReaderDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    NewsReaderDatabase::class.java,
                    "newsreader_database"
                )
                .addMigrations(*MIGRATIONS)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
