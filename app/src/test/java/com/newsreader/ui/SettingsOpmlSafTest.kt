package com.newsreader.ui

import android.app.Activity
import android.content.Intent
import android.os.Looper
import androidx.preference.Preference
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.FileDocumentsProvider
import com.newsreader.service.OpmlManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * OPML import/export must go through the Storage Access Framework pickers, and the work must start
 * only after the user picked a document. These tests drive the real preference clicks and deliver
 * picker results the way ComponentActivity does, so they pin the observable contract: picker intent,
 * cancel/no-data no-ops, resolver write/import after selection, and generic error text.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class, sdk = [29, 34])
class SettingsOpmlSafTest {

    private lateinit var application: NewsReaderApplication
    private lateinit var provider: FileDocumentsProvider
    private lateinit var database: NewsReaderDatabase
    private lateinit var repository: NewsRepository

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        provider = Robolectric.buildContentProvider(FileDocumentsProvider::class.java)
            .create(FileDocumentsProvider.AUTHORITY)
            .get()
        // The fragment reads repository; swap its lazy delegate for a fresh in-memory
        // repository per test so no test shares a file database or touches real user data.
        database = Room.inMemoryDatabaseBuilder(application, NewsReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NewsRepository(database.categoryDao(), database.feedDao(), database.articleDao(), database)
        val delegate = NewsReaderApplication::class.java.getDeclaredField("repository\$delegate")
        delegate.isAccessible = true
        delegate.set(application, lazyOf(repository))
        ShadowToast.reset()
    }

    @After
    fun tearDown() {
        database.close()
        ShadowToast.reset()
    }

    @Test
    fun exportClickOpensCreateDocumentPickerWithXmlMimeAndTimestampedOpmlName() {
        withSettings { activity, fragment ->
            fragment.findPreference<Preference>("export_opml")!!.performClick()

            val started = shadowOf(activity).peekNextStartedActivityForResult()
            assertNotNull("export must launch a SAF picker, not write behind the user's back", started)
            assertEquals(Intent.ACTION_CREATE_DOCUMENT, started!!.intent.action)
            assertEquals("application/xml", started.intent.type)
            val name = started.intent.getStringExtra(Intent.EXTRA_TITLE)
            assertNotNull("export must suggest a file name", name)
            assertTrue(
                "suggested name must be a timestamped .opml: $name",
                name!!.matches(Regex("newsreader_export_\\d{8}_\\d{6}\\.opml"))
            )
            assertTrue("no document may be opened before the user picks one", provider.openedUris.isEmpty())
            assertEquals("nothing may be reported before the user picks a document", 0, ShadowToast.shownToastCount())
        }
    }

    @Test
    fun importClickOpensOpenDocumentPickerToleratingProviderMimeVariance() {
        withSettings { activity, fragment ->
            fragment.findPreference<Preference>("import_opml")!!.performClick()

            val started = shadowOf(activity).peekNextStartedActivityForResult()
            assertNotNull("import must launch a SAF picker", started)
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, started!!.intent.action)
            assertEquals("*/*", started.intent.type)
            assertArrayEquals(arrayOf("*/*"), started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
            assertTrue(provider.openedUris.isEmpty())
        }
    }

    @Test
    fun exportAfterSelectionWritesThePickedDocumentThroughTheResolver() {
        val feed = Feed(name = "Ars", url = "https://ars.example.com/rss")
        runBlocking { repository.insertFeed(feed) }
        val uri = provider.uriFor("picked.opml")

        withSettings { activity, fragment ->
            fragment.findPreference<Preference>("export_opml")!!.performClick()
            val started = shadowOf(activity).peekNextStartedActivityForResult()!!
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(uri))

            awaitExported(uri, listOf(feed.url))
            val parsed = provider.fileFor(uri).inputStream().use { OpmlManager.parseOpml(it) }
            assertEquals(listOf(feed.url), parsed.feeds.map { it.url })
            // The summary is posted to the main looper after the document is written, so a finished
            // export does not yet prove the user was told about it.
            idleUntil("the export must report itself") { ShadowToast.shownToastCount() > 0 }
            val toast = ShadowToast.getTextOfLatestToast()
            assertTrue("export success must be reported: $toast", toast.contains("exported", ignoreCase = true))
            assertFalse("export must not claim a Downloads path: $toast", toast.contains("Downloads"))
            assertTrue(provider.deletedUris.isEmpty())
        }
    }

    @Test
    fun importAfterSelectionImportsThePickedDocumentAndShowsTheSummary() {
        val uri = provider.uriFor("subscriptions.opml")
        provider.fileFor(uri).writeText(
            """
            <opml version="2.0"><head><title>Subs</title></head><body>
              <outline type="rss" text="Ars" xmlUrl="https://ars.example.com/rss"/>
            </body></opml>
            """.trimIndent()
        )

        withSettings { activity, fragment ->
            fragment.findPreference<Preference>("import_opml")!!.performClick()
            val started = shadowOf(activity).peekNextStartedActivityForResult()!!
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, Intent().setData(uri))

            idleUntil("import must store the picked document's feeds") {
                runBlocking { repository.getAllFeedsSync() }.any { it.url == "https://ars.example.com/rss" }
            }
            idleUntil("the existing import summary must be shown") { ShadowToast.shownToastCount() > 0 }
            val toast = ShadowToast.getTextOfLatestToast()
            assertTrue("the existing import summary must be shown: $toast", toast.startsWith("Imported 1, skipped 0, failed 0"))
        }
    }

    @Test
    fun cancelledPickerIsANoOpWithoutErrorToast() {
        withSettings { activity, fragment ->
            fragment.findPreference<Preference>("export_opml")!!.performClick()
            val exportPicker = shadowOf(activity).peekNextStartedActivityForResult()!!
            shadowOf(activity).receiveResult(exportPicker.intent, Activity.RESULT_CANCELED, null)

            fragment.findPreference<Preference>("import_opml")!!.performClick()
            val importPicker = shadowOf(activity).peekNextStartedActivityForResult()!!
            shadowOf(activity).receiveResult(importPicker.intent, Activity.RESULT_CANCELED, null)

            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("cancelling must not report an error", 0, ShadowToast.shownToastCount())
            assertTrue("cancelling must not touch any document", provider.openedUris.isEmpty())
            assertTrue(runBlocking { repository.getAllFeedsSync() }.isEmpty())
        }
    }

    @Test
    fun okResultWithoutDataIsANoOp() {
        withSettings { activity, fragment ->
            fragment.findPreference<Preference>("export_opml")!!.performClick()
            val started = shadowOf(activity).peekNextStartedActivityForResult()!!
            shadowOf(activity).receiveResult(started.intent, Activity.RESULT_OK, null)

            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, ShadowToast.shownToastCount())
            assertTrue(provider.openedUris.isEmpty())
        }
    }

    @Test
    fun providerFailuresSurfaceGenericMessagesWithoutUriOrThrowableText() {
        val secret = "token=supersecret content://com.newsreader.testdocuments/picked.opml"
        provider.openFailure = SecurityException(secret)
        val uri = provider.uriFor("picked.opml")

        withSettings { activity, fragment ->
            fragment.findPreference<Preference>("export_opml")!!.performClick()
            val exportPicker = shadowOf(activity).peekNextStartedActivityForResult()!!
            shadowOf(activity).receiveResult(exportPicker.intent, Activity.RESULT_OK, Intent().setData(uri))
            // The provider rejection surfaces from the IO-dispatched write, and the first resolver
            // round trip of the suite is slower than the steady-state one, so this pair waits longer
            // than the helper's default.
            idleUntil("a failed export must still be reported", PROVIDER_FAILURE_TIMEOUT_MS) {
                ShadowToast.shownToastCount() > 0
            }
            assertGenericFailure(ShadowToast.getTextOfLatestToast(), "export", secret)

            ShadowToast.reset()
            fragment.findPreference<Preference>("import_opml")!!.performClick()
            val importPicker = shadowOf(activity).peekNextStartedActivityForResult()!!
            shadowOf(activity).receiveResult(importPicker.intent, Activity.RESULT_OK, Intent().setData(uri))
            idleUntil("a failed import must still be reported", PROVIDER_FAILURE_TIMEOUT_MS) {
                ShadowToast.shownToastCount() > 0
            }
            assertGenericFailure(ShadowToast.getTextOfLatestToast(), "import", secret)
        }
    }

    @Test
    fun pendingExportPickerResultStillLandsAfterActivityRecreation() {
        val uri = provider.uriFor("recreated.opml")
        runBlocking { repository.insertFeed(Feed(name = "Ars", url = "https://ars.example.com/rss")) }

        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup().visible()
        try {
            val originalActivity = controller.get()
            val originalFragment = originalActivity.supportFragmentManager
                .findFragmentById(R.id.settingsContainer) as SettingsFragment
            originalFragment.findPreference<Preference>("export_opml")!!.performClick()
            val started = shadowOf(originalActivity).peekNextStartedActivityForResult()
            assertNotNull(started)
            val requestCode = started!!.requestCode

            controller.recreate()
            shadowOf(Looper.getMainLooper()).idle()
            val recreatedActivity = controller.get()
            val fragments = recreatedActivity.supportFragmentManager.fragments.filterIsInstance<SettingsFragment>()
            assertEquals("recreation must leave exactly one SettingsFragment", 1, fragments.size)

            // The picker result arrives for the request code registered before recreation: stable
            // unconditional registration is what lets it still reach the export callback.
            shadowOf(recreatedActivity).callOnActivityResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
            awaitExported(uri, listOf("https://ars.example.com/rss"))
            val parsed = provider.fileFor(uri).inputStream().use { OpmlManager.parseOpml(it) }
            assertEquals(listOf("https://ars.example.com/rss"), parsed.feeds.map { it.url })
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun assertGenericFailure(toast: String, operation: String, secret: String) {
        assertTrue("a failed $operation must be reported: $toast", toast.contains("Failed to $operation OPML"))
        assertFalse("the toast must not leak provider detail: $toast", toast.contains("supersecret"))
        assertFalse("the toast must not leak the document uri: $toast", toast.contains("content://"))
        assertFalse("the toast must not leak throwable text: $toast", toast.contains("SecurityException"))
        assertFalse("the toast must not echo the exception message: $toast", toast.contains(secret))
    }

    // "wt" creates the file at open time, so existence alone races the IO write; only a fully
    // parsed document proves the export stream was written and closed.
    private fun awaitExported(uri: android.net.Uri, expectedUrls: List<String>) {
        idleUntil("export must finish writing the picked document") {
            runCatching {
                provider.fileFor(uri).inputStream().use { OpmlManager.parseOpml(it) }.feeds.map { it.url } == expectedUrls
            }.getOrDefault(false)
        }
    }

    private fun idleUntil(message: String, timeoutMs: Long = 5000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(message, condition())
    }

    private fun withSettings(block: (SettingsActivity, SettingsFragment) -> Unit) {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        try {
            controller.pause().resume()
            val activity = controller.get()
            val fragment = activity.supportFragmentManager.findFragmentById(R.id.settingsContainer) as SettingsFragment
            block(activity, fragment)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private companion object {
        const val PROVIDER_FAILURE_TIMEOUT_MS = 20_000L
    }
}