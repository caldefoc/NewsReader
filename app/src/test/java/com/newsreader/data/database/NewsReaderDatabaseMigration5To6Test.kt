package com.newsreader.data.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.SQLiteMode
import java.io.File

/**
 * The 5 -> 6 migration, run for real against a v5 database file rather than asserted about.
 *
 * The hazard this test exists for is invisible in a fresh install: adding `lastSyncAttemptTime` as
 * `NOT NULL` without a default is a syntax error the moment the table has rows, and omitting that
 * default from the entity's `@ColumnInfo` makes the migrated table disagree with the schema Room
 * validates. Neither can be caught by opening an in-memory v6 database, which is why every case here
 * starts from a hand-built v5 file that already contains a feed.
 *
 * The negative control is what makes the success case worth reading: with the migration unregistered
 * Room refuses to open the file at all, so a passing test cannot mean the database was silently
 * recreated from scratch.
 */
@RunWith(RobolectricTestRunner::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class NewsReaderDatabaseMigration5To6Test {

    private lateinit var context: Context
    private lateinit var databaseFile: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        databaseFile = File(context.filesDir, "newsreader-migration-5-to-6.db")
        databaseFile.delete()
        buildVersionFiveDatabase()
    }

    @After
    fun tearDown() {
        databaseFile.delete()
    }

    @Test
    fun openingAVersionFiveDatabaseMigratesItAndBackfillsExistingRows() = runBlocking {
        assertTrue(
            "defining a 5 -> 6 migration is not enough; the builder has to install it or every " +
                "existing install throws IllegalStateException on upgrade",
            NewsReaderDatabase.MIGRATIONS.any { it.startVersion == 5 && it.endVersion == 6 }
        )
        val database = migratedDatabase()
        try {
            val migrated = database.feedDao().getFeedById(11L)
            assertTrue("the pre-existing feed must survive the migration", migrated != null)
            assertEquals("Feed", migrated!!.name)
            assertEquals(
                "an existing row is backfilled to never-attempted rather than attempted now",
                0L,
                migrated.lastSyncAttemptTime
            )
            assertNull(migrated.lastSyncError)
            assertEquals(
                "the file must actually be at the current schema version after the whole chain runs",
                CURRENT_DATABASE_VERSION,
                userVersion()
            )

            // The column is only real if the DAO can write it, which also proves the table was altered
            // in place rather than recreated without the rest of the row.
            database.feedDao().recordSyncFailure(11L, attemptTime = 7_000L, error = "Server said 503")
            val afterFailure = database.feedDao().getFeedById(11L)!!
            assertEquals(7_000L, afterFailure.lastSyncAttemptTime)
            assertEquals("Server said 503", afterFailure.lastSyncError)
            assertEquals(1234L, afterFailure.lastUpdateTime)
        } finally {
            database.close()
        }
    }

    @Test
    fun anUnregisteredMigrationRefusesToOpenRatherThanSilentlyRecreatingTheTable() = runBlocking {
        val database = Room.databaseBuilder(context, NewsReaderDatabase::class.java, databaseFile.absolutePath)
            .build()
        try {
            val failure = assertThrows(IllegalStateException::class.java) {
                runBlocking { database.feedDao().getFeedById(11L) }
            }
            assertTrue(
                "expected Room to demand the 5 -> 6 migration, was: ${failure.message}",
                failure.message?.contains("migration") == true || failure.message?.contains("5") == true
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun migrationLeavesTheRestOfTheSchemaUsable() = runBlocking {
        val database = migratedDatabase()
        try {
            val feed = database.feedDao().getFeedById(11L)!!
            assertEquals("https://example.com/feed.xml", feed.url)
            assertEquals(7L, feed.categoryId)
            assertEquals(1, database.feedDao().getAllFeedsSync().size)
            // The unique index added at 4 -> 5 has to have survived the ALTER at 5 -> 6.
            assertEquals("request-11", database.feedDao().getFeedByAddRequestId("request-11")!!.addRequestId)
            assertEquals("Technology", database.categoryDao().getCategoryById(7L)!!.name)
            assertEquals(1, database.articleDao().getAllArticles().first().size)
            val article = database.articleDao().getArticleByGuid("guid-13", 11L)!!
            assertEquals("Article", article.title)
            assertTrue(article.isRead)
        } finally {
            database.close()
        }
    }

    /** Upgrades the file through the exact migration set [NewsReaderDatabase.getDatabase] installs. */
    private fun migratedDatabase() = Room
        .databaseBuilder(context, NewsReaderDatabase::class.java, databaseFile.absolutePath)
        .addMigrations(*NewsReaderDatabase.MIGRATIONS)
        .build()

    private fun userVersion(): Int = SQLiteDatabase.openDatabase(
        databaseFile.absolutePath,
        null,
        SQLiteDatabase.OPEN_READONLY
    ).use { db ->
        db.rawQuery("PRAGMA user_version", null).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }
    }

    /**
     * Hand-builds a v5 database exactly as the shipped schema JSON describes it, including Room's
     * identity row, so opening it is a genuine upgrade and not a first create.
     */
    private fun buildVersionFiveDatabase() {
        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `categories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, `order` INTEGER NOT NULL, `addRequestId` TEXT)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_addRequestId` " +
                    "ON `categories` (`addRequestId`)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `feeds` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, `url` TEXT NOT NULL, `displayName` TEXT NOT NULL, " +
                    "`categoryId` INTEGER, `isFavorite` INTEGER NOT NULL, `retrieveFullText` INTEGER NOT NULL, " +
                    "`downloadAllPictures` INTEGER NOT NULL, `wifiOnly` INTEGER NOT NULL, " +
                    "`lastUpdateTime` INTEGER NOT NULL, `description` TEXT NOT NULL, `addRequestId` TEXT, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) " +
                    "ON UPDATE NO ACTION ON DELETE SET NULL)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_feeds_categoryId` ON `feeds` (`categoryId`)"
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_feeds_addRequestId` ON `feeds` (`addRequestId`)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `articles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`feedId` INTEGER NOT NULL, `title` TEXT NOT NULL, `link` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, `content` TEXT NOT NULL, `pubDate` INTEGER NOT NULL, " +
                    "`author` TEXT NOT NULL, `imageUrl` TEXT NOT NULL, `isRead` INTEGER NOT NULL, " +
                    "`isFavorite` INTEGER NOT NULL, `guid` TEXT NOT NULL, " +
                    "FOREIGN KEY(`feedId`) REFERENCES `feeds`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_feedId` ON `articles` (`feedId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_pubDate` ON `articles` (`pubDate`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isRead` ON `articles` (`isRead`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_articles_isFavorite` ON `articles` (`isFavorite`)")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_articles_guid_feedId` ON `articles` (`guid`, `feedId`)"
            )

            db.execSQL("INSERT INTO categories (id, name, `order`) VALUES (7, 'Technology', 3)")
            db.execSQL(
                "INSERT INTO feeds (id, name, url, displayName, categoryId, isFavorite, retrieveFullText, " +
                    "downloadAllPictures, wifiOnly, lastUpdateTime, description, addRequestId) " +
                    "VALUES (11, 'Feed', 'https://example.com/feed.xml', 'Favorite feed', 7, " +
                    "1, 1, 0, 1, 1234, 'Feed description', 'request-11')"
            )
            db.execSQL(
                "INSERT INTO articles (id, feedId, title, link, description, content, pubDate, author, " +
                    "imageUrl, isRead, isFavorite, guid) " +
                    "VALUES (13, 11, 'Article', 'https://example.com/article', 'Summary', 'Content', " +
                    "5678, 'Author', 'https://example.com/image.jpg', 1, 1, 'guid-13')"
            )

            // Room only treats a database as already existing when its identity row matches, so this is
            // what forces the upgrade path instead of a silent first create. The column is
            // `identity_hash` and the row id is Room's fixed master-table id, not anything invented here -
            // getting either wrong makes Room fail while re-writing its own row rather than migrating.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS room_master_table " +
                    "(id INTEGER PRIMARY KEY, identity_hash TEXT)"
            )
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) " +
                    "VALUES (42, '$V5_IDENTITY_HASH')"
            )

            // user_version is separate from the identity hash: Room reads it to choose the migration path.
            db.execSQL("PRAGMA user_version = 5")
        }
    }

    private companion object {
        /**
         * The branch's schema version. This test upgrades with the full [NewsReaderDatabase.MIGRATIONS]
         * chain, so it advances with every later stage; the 5 -> 6 columns are still what the assertions
         * above exercise, but the file's final `user_version` is the tip version.
         */
        const val CURRENT_DATABASE_VERSION = 10

        /** Taken from schemas/…/5.json, which is what the shipped v5 build recorded. */
        const val V5_IDENTITY_HASH = "43ccb9d068395270fdf621e55aa09ee1"
    }
}
