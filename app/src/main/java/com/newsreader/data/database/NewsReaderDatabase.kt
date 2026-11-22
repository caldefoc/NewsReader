package com.newsreader.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.newsreader.data.dao.ArticleDao
import com.newsreader.data.dao.CategoryDao
import com.newsreader.data.dao.DownloadDao
import com.newsreader.data.dao.FeedDao
import com.newsreader.data.dao.ReaderContentDao
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.DownloadConverters
import com.newsreader.data.model.DownloadItem
import com.newsreader.data.model.Feed
import com.newsreader.data.model.ReaderContent

@Database(
    entities = [Category::class, Feed::class, Article::class, ReaderContent::class, DownloadItem::class],
    version = 10,
    exportSchema = true
)
@TypeConverters(DownloadConverters::class)
abstract class NewsReaderDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    abstract fun readerContentDao(): ReaderContentDao
    abstract fun downloadDao(): DownloadDao
    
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
         * Stage 7.1 adds the normalized enclosure/attachment columns to `articles`. Every column is
         * added with a SQL default so the ALTER succeeds on a table that already holds rows and the
         * migrated schema matches the entity Room validates against.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE articles ADD COLUMN enclosureUrl TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE articles ADD COLUMN enclosureType TEXT NOT NULL DEFAULT ''")
                database.execSQL("ALTER TABLE articles ADD COLUMN externalUrl TEXT")
                database.execSQL(
                    "ALTER TABLE articles ADD COLUMN mediaDurationMillis INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        /**
         * Stage 7.2 stores the HTTP cache validators the next conditional request sends. Both columns
         * are nullable (a server may omit either), so no SQL default is needed and the ALTER succeeds
         * on a populated table.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE feeds ADD COLUMN etag TEXT")
                database.execSQL("ALTER TABLE feeds ADD COLUMN lastModified TEXT")
            }
        }

        /**
         * Stage 7.3 gives extracted reader text its own table. It is deliberately separate from
         * `articles.content`, which belongs to the feed and is rewritten on every sync. The foreign
         * key cascades so deleting an article (or its feed) also drops its reader payload.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reader_content` (
                        `articleId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `byline` TEXT NOT NULL,
                        `html` TEXT NOT NULL,
                        `fetchedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`articleId`),
                        FOREIGN KEY(`articleId`) REFERENCES `articles`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Stage 8.1 stores user-requested offline files. The table is deliberately separate from the feed
         * data: removing a download must never touch an article's read/favorite state, and routine syncs
         * never write here. The foreign key cascades so deleting an article also forgets its requests;
         * the byte total is read from COMPLETE rows only.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `downloads` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `articleId` INTEGER NOT NULL,
                        `url` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `localPath` TEXT,
                        `status` TEXT NOT NULL,
                        `bytes` INTEGER NOT NULL,
                        `error` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`articleId`) REFERENCES `articles`(`id`)
                            ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                database.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_downloads_articleId_url` " +
                        "ON `downloads` (`articleId`, `url`)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_downloads_articleId` ON `downloads` (`articleId`)"
                )
                database.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_downloads_status` ON `downloads` (`status`)"
                )
            }
        }

        /**
         * The single list the database builder installs. Tests upgrade a real v5 file through this same
         * array, so a migration that exists but was never registered - which would crash every existing
         * install on upgrade - cannot pass as covered.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
            MIGRATION_9_10
        )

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
