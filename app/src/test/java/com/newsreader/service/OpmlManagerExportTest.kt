package com.newsreader.service

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/**
 * Export goes through the URI the user picked in the system picker, never a path the app chose:
 * these tests pin the resolver contract (write through "wt", failures surface, nothing is deleted)
 * and the round trip back through the same resolver-backed import.
 */
@RunWith(RobolectricTestRunner::class)
class OpmlManagerExportTest {

    private lateinit var context: Context
    private lateinit var provider: FileDocumentsProvider
    private lateinit var database: NewsReaderDatabase
    private lateinit var uri: Uri

    private val feeds = listOf(
        Feed(id = 1, name = "Ars Technica", url = "https://ars.example.com/rss", categoryId = 1),
        Feed(id = 2, name = "Plain", url = "https://plain.example.com/feed")
    )
    private val categories = listOf(Category(id = 1, name = "Tech"), Category(id = 2, name = "Empty"))

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        provider = Robolectric.buildContentProvider(FileDocumentsProvider::class.java)
            .create(FileDocumentsProvider.AUTHORITY)
            .get()
        database = Room.inMemoryDatabaseBuilder(context, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        uri = provider.uriFor("export.opml")
    }

    @After
    fun teardown() {
        unmockkAll()
        database.close()
    }

    @Test
    fun exportWritesThroughResolverAndRoundTripsThroughImport() = runBlocking {
        OpmlManager.exportOpml(context, uri, feeds, categories)

        val written = provider.fileFor(uri)
        assertTrue("the picked document must hold the export", written.exists())
        val parsed = written.inputStream().use { OpmlManager.parseOpml(it) }
        assertEquals(feeds.map { it.url }.sorted(), parsed.feeds.map { it.url }.sorted())
        assertEquals(categories.map { it.name }.sorted(), parsed.categories.map { it.name }.sorted())

        val repository = NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)
        val result = OpmlManager.importOpml(context, uri, repository)
        assertEquals(2, result.imported)
        assertEquals(0, result.failed)
        assertTrue("export must never delete any document", provider.deletedUris.isEmpty())
    }

    @Test
    fun nullStreamIsAnErrorNotASilentNoOp() {
        provider.nullStream = true

        assertThrows(IOException::class.java) {
            runBlocking { OpmlManager.exportOpml(context, uri, feeds, categories) }
        }
    }

    @Test
    fun openFailurePropagatesToTheCaller() {
        provider.openFailure = FileNotFoundException("provider refused the document")

        assertThrows(FileNotFoundException::class.java) {
            runBlocking { OpmlManager.exportOpml(context, uri, feeds, categories) }
        }
        assertTrue(provider.deletedUris.isEmpty())
    }

    @Test
    fun writeFailurePropagatesAndDeletesNothing() {
        val resolver = mockk<ContentResolver>(relaxed = true)
        every { resolver.openOutputStream(uri, "wt") } returns object : OutputStream() {
            override fun write(b: Int) = throw IOException("simulated disk full")
        }
        val failingContext = object : ContextWrapper(context) {
            override fun getContentResolver(): ContentResolver = resolver
        }

        assertThrows(IOException::class.java) {
            runBlocking { OpmlManager.exportOpml(failingContext, uri, feeds, categories) }
        }
        verify(exactly = 0) { resolver.delete(any(), any(), any()) }
    }

    @Test
    fun closeFailurePropagatesToTheCaller() {
        val resolver = mockk<ContentResolver>(relaxed = true)
        every { resolver.openOutputStream(uri, "wt") } returns object : OutputStream() {
            override fun write(b: Int) = Unit
            override fun close() = throw IOException("simulated close failure")
        }
        val failingContext = object : ContextWrapper(context) {
            override fun getContentResolver(): ContentResolver = resolver
        }

        assertThrows(IOException::class.java) {
            runBlocking { OpmlManager.exportOpml(failingContext, uri, feeds, categories) }
        }
        verify(exactly = 0) { resolver.delete(any(), any(), any()) }
    }

    @Test
    fun failedExportLeavesUnknownDocumentsAlone() {
        val bystander = File(provider.root, "someone-elses.opml").apply { writeText("<opml/>") }
        provider.openFailure = IOException("simulated provider failure")

        assertThrows(IOException::class.java) {
            runBlocking { OpmlManager.exportOpml(context, uri, feeds, categories) }
        }

        assertTrue("a document this call never created must survive", bystander.exists())
        assertEquals("<opml/>", bystander.readText())
        assertTrue(provider.deletedUris.isEmpty())
    }

    @Test
    fun cancelledCallerGetsCancellationExceptionNotASwallowedFailure() {
        assertThrows(kotlinx.coroutines.CancellationException::class.java) {
            runBlocking {
                coroutineContext.cancel()
                OpmlManager.exportOpml(context, uri, feeds, categories)
            }
        }
    }
}