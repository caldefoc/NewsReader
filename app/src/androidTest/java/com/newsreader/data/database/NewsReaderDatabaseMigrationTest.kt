package com.newsreader.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewsReaderDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        NewsReaderDatabase::class.java
    )

    @Test
    fun migrate3To4PreservesFeedsCategoriesArticlesAndArticleState() {
        helper.createDatabase(TEST_DATABASE_NAME, 3).apply {
            execSQL("INSERT INTO categories (id, name, `order`) VALUES (7, 'Technology', 3)")
            execSQL(
                "INSERT INTO feeds " +
                    "(id, name, url, displayName, categoryId, isFavorite, retrieveFullText, " +
                    "downloadAllPictures, wifiOnly, lastUpdateTime, description) " +
                    "VALUES (11, 'Feed', 'https://example.com/feed.xml', 'Favorite feed', 7, " +
                    "1, 1, 0, 1, 1234, 'Feed description')"
            )
            execSQL(
                "INSERT INTO articles " +
                    "(id, feedId, title, link, description, content, pubDate, author, imageUrl, " +
                    "isRead, isFavorite, guid) " +
                    "VALUES (13, 11, 'Article', 'https://example.com/article', 'Summary', " +
                    "'Content', 5678, 'Author', 'https://example.com/image.jpg', 1, 1, 'guid-13')"
            )
            close()
        }

        helper.runMigrationsAndValidate(
            TEST_DATABASE_NAME,
            4,
            true,
            NewsReaderDatabase.MIGRATION_3_4
        ).apply {
            query("SELECT id, name, `order` FROM categories").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(7L, cursor.getLong(0))
                assertEquals("Technology", cursor.getString(1))
                assertEquals(3, cursor.getInt(2))
            }
            query(
                "SELECT id, name, url, displayName, categoryId, isFavorite, retrieveFullText, " +
                    "downloadAllPictures, wifiOnly, lastUpdateTime, description, addRequestId " +
                    "FROM feeds"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(11L, cursor.getLong(0))
                assertEquals("Feed", cursor.getString(1))
                assertEquals("https://example.com/feed.xml", cursor.getString(2))
                assertEquals("Favorite feed", cursor.getString(3))
                assertEquals(7L, cursor.getLong(4))
                assertEquals(1, cursor.getInt(5))
                assertEquals(1, cursor.getInt(6))
                assertEquals(0, cursor.getInt(7))
                assertEquals(1, cursor.getInt(8))
                assertEquals(1234L, cursor.getLong(9))
                assertEquals("Feed description", cursor.getString(10))
                assertNull(cursor.getString(11))
            }
            query(
                "SELECT id, feedId, title, link, description, content, pubDate, author, " +
                    "imageUrl, isRead, isFavorite, guid FROM articles"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(13L, cursor.getLong(0))
                assertEquals(11L, cursor.getLong(1))
                assertEquals("Article", cursor.getString(2))
                assertEquals("https://example.com/article", cursor.getString(3))
                assertEquals("Summary", cursor.getString(4))
                assertEquals("Content", cursor.getString(5))
                assertEquals(5678L, cursor.getLong(6))
                assertEquals("Author", cursor.getString(7))
                assertEquals("https://example.com/image.jpg", cursor.getString(8))
                assertEquals(1, cursor.getInt(9))
                assertEquals(1, cursor.getInt(10))
                assertEquals("guid-13", cursor.getString(11))
            }
            close()
        }
    }

    @Test
    fun migrate4To5PreservesCategoriesFeedsArticlesAndFeedRequestIds() {
        helper.createDatabase(TEST_DATABASE_NAME, 4).apply {
            execSQL("INSERT INTO categories (id, name, `order`) VALUES (7, 'Technology', 3)")
            execSQL(
                "INSERT INTO feeds " +
                    "(id, name, url, displayName, categoryId, isFavorite, retrieveFullText, " +
                    "downloadAllPictures, wifiOnly, lastUpdateTime, description, addRequestId) " +
                    "VALUES (11, 'Feed', 'https://example.com/feed.xml', 'Favorite feed', 7, " +
                    "1, 1, 0, 1, 1234, 'Feed description', 'feed-request-11')"
            )
            execSQL(
                "INSERT INTO articles " +
                    "(id, feedId, title, link, description, content, pubDate, author, imageUrl, " +
                    "isRead, isFavorite, guid) " +
                    "VALUES (13, 11, 'Article', 'https://example.com/article', 'Summary', " +
                    "'Content', 5678, 'Author', 'https://example.com/image.jpg', 1, 1, 'guid-13')"
            )
            close()
        }

        helper.runMigrationsAndValidate(
            TEST_DATABASE_NAME,
            5,
            true,
            NewsReaderDatabase.MIGRATION_4_5
        ).apply {
            query("SELECT id, name, `order`, addRequestId FROM categories").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(7L, cursor.getLong(0))
                assertEquals("Technology", cursor.getString(1))
                assertEquals(3, cursor.getInt(2))
                assertNull(cursor.getString(3))
            }
            query(
                "SELECT id, name, url, displayName, categoryId, isFavorite, retrieveFullText, " +
                    "downloadAllPictures, wifiOnly, lastUpdateTime, description, addRequestId " +
                    "FROM feeds"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(11L, cursor.getLong(0))
                assertEquals("Feed", cursor.getString(1))
                assertEquals("https://example.com/feed.xml", cursor.getString(2))
                assertEquals("Favorite feed", cursor.getString(3))
                assertEquals(7L, cursor.getLong(4))
                assertEquals(1, cursor.getInt(5))
                assertEquals(1, cursor.getInt(6))
                assertEquals(0, cursor.getInt(7))
                assertEquals(1, cursor.getInt(8))
                assertEquals(1234L, cursor.getLong(9))
                assertEquals("Feed description", cursor.getString(10))
                assertEquals("feed-request-11", cursor.getString(11))
            }
            query(
                "SELECT id, feedId, title, link, description, content, pubDate, author, " +
                    "imageUrl, isRead, isFavorite, guid FROM articles"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(13L, cursor.getLong(0))
                assertEquals(11L, cursor.getLong(1))
                assertEquals("Article", cursor.getString(2))
                assertEquals("https://example.com/article", cursor.getString(3))
                assertEquals("Summary", cursor.getString(4))
                assertEquals("Content", cursor.getString(5))
                assertEquals(5678L, cursor.getLong(6))
                assertEquals("Author", cursor.getString(7))
                assertEquals("https://example.com/image.jpg", cursor.getString(8))
                assertEquals(1, cursor.getInt(9))
                assertEquals(1, cursor.getInt(10))
                assertEquals("guid-13", cursor.getString(11))
            }
            close()
        }
    }

    /**
     * The unit-level 5 -> 6 test runs the migration against a real v5 file, but only
     * `runMigrationsAndValidate` compares the resulting table against the schema Room expects, which is
     * what catches a `@ColumnInfo(defaultValue)` that disagrees with the ALTER statement. Kept here
     * because MigrationTestHelper needs instrumentation.
     */
    @Test
    fun migrate5To6AddsSyncStatusAndBackfillsExistingRows() {
        helper.createDatabase(TEST_DATABASE_NAME, 5).apply {
            execSQL("INSERT INTO categories (id, name, `order`) VALUES (7, 'Technology', 3)")
            execSQL(
                "INSERT INTO feeds " +
                    "(id, name, url, displayName, categoryId, isFavorite, retrieveFullText, " +
                    "downloadAllPictures, wifiOnly, lastUpdateTime, description, addRequestId) " +
                    "VALUES (11, 'Feed', 'https://example.com/feed.xml', 'Favorite feed', 7, " +
                    "1, 1, 0, 1, 1234, 'Feed description', 'feed-request-11')"
            )
            close()
        }

        helper.runMigrationsAndValidate(
            TEST_DATABASE_NAME,
            6,
            true,
            NewsReaderDatabase.MIGRATION_5_6
        ).apply {
            query(
                "SELECT id, name, lastUpdateTime, lastSyncAttemptTime, lastSyncError, addRequestId FROM feeds"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(11L, cursor.getLong(0))
                assertEquals("Feed", cursor.getString(1))
                assertEquals("the last successful update must be untouched", 1234L, cursor.getLong(2))
                assertEquals("an existing row must read as never attempted", 0L, cursor.getLong(3))
                assertNull(cursor.getString(4))
                assertEquals("feed-request-11", cursor.getString(5))
            }
            close()
        }
    }

    private companion object {
        const val TEST_DATABASE_NAME = "newsreader-migration-test"
    }
}
