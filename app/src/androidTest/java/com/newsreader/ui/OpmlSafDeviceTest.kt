package com.newsreader.ui

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.preference.Preference
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.newsreader.R
import com.newsreader.data.database.NewsReaderDatabase
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.OpmlManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device-side SAF acceptance: the resolver export/import must work against a real cross-process
 * ContentProvider, and the Settings entries must open the system document pickers. The picker is
 * cancelled with Back here; completing a document choice through DocumentsUI is exercised separately
 * by the adb-driven golden path, because automating another app's UI from Espresso is not reliable.
 */
@RunWith(AndroidJUnit4::class)
class OpmlSafDeviceTest {

    private val appContext: Context = ApplicationProvider.getApplicationContext()
    private val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun resolverExportImportRoundTripThroughRealProvider() {
        val uri = Uri.parse("content://com.newsreader.safdevicetest/roundtrip.opml")
        val feeds = listOf(
            Feed(id = 1, name = "Ars Technica", url = "https://ars.example.com/rss", categoryId = 1),
            Feed(id = 2, name = "Plain", url = "https://plain.example.com/feed")
        )
        val categories = listOf(Category(id = 1, name = "Tech"), Category(id = 2, name = "Empty"))

        runBlocking { OpmlManager.exportOpml(appContext, uri, feeds, categories) }

        val parsed = appContext.contentResolver.openInputStream(uri)!!.use { OpmlManager.parseOpml(it) }
        assertEquals(feeds.map { it.url }.sorted(), parsed.feeds.map { it.url }.sorted())
        assertEquals(categories.map { it.name }.sorted(), parsed.categories.map { it.name }.sorted())

        val database = Room.inMemoryDatabaseBuilder(appContext, NewsReaderDatabase::class.java).build()
        try {
            val repository = NewsRepository(
                database.categoryDao(), database.feedDao(), database.articleDao(), database
            )
            val result = runBlocking { OpmlManager.importOpml(appContext, uri, repository) }
            assertEquals(2, result.imported)
            assertEquals(0, result.failed)
            assertEquals(
                listOf("Empty", "Tech"),
                runBlocking { repository.getAllCategoriesSync() }.map { it.name }.sorted()
            )
        } finally {
            database.close()
        }
    }

    @Test
    fun exportEntryOpensSystemCreateDocumentPickerAndCancelReturnsToSettings() {
        val captured = java.util.concurrent.CopyOnWriteArrayList<Intent>()
        val monitor = pickerMonitor(Intent.ACTION_CREATE_DOCUMENT, captured)
        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager
                        .findFragmentById(R.id.settingsContainer) as SettingsFragment
                    fragment.findPreference<Preference>("export_opml")!!.performClick()
                }
                val intent = awaitPicker(captured)
                assertEquals("application/xml", intent.type)
                val name = intent.getStringExtra(Intent.EXTRA_TITLE)
                assertTrue(
                    "suggested name must be a timestamped .opml: $name",
                    name != null && name.matches(Regex("newsreader_export_\\d{8}_\\d{6}\\.opml"))
                )
                // Espresso.pressBack needs a resumed app root and Instrumentation.sendKeyDownUpSync
                // cannot inject into another app; UiAutomation injects with shell-level rights.
                awaitPickerForeground(scenario)
                pressBackViaUiAutomation()
                awaitResumed(scenario)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun importEntryOpensSystemOpenDocumentPickerAndCancelReturnsToSettings() {
        val captured = java.util.concurrent.CopyOnWriteArrayList<Intent>()
        val monitor = pickerMonitor(Intent.ACTION_OPEN_DOCUMENT, captured)
        instrumentation.addMonitor(monitor)
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    val fragment = activity.supportFragmentManager
                        .findFragmentById(R.id.settingsContainer) as SettingsFragment
                    fragment.findPreference<Preference>("import_opml")!!.performClick()
                }
                val intent = awaitPicker(captured)
                assertEquals("*/*", intent.type)
                val mimeTypes = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)
                assertNotNull(mimeTypes)
                assertTrue(mimeTypes!!.contains("*/*"))
                awaitPickerForeground(scenario)
                pressBackViaUiAutomation()
                awaitResumed(scenario)
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    // The monitor captures the intent inside execStartActivity, before DocumentsUI is displayed.
    // Back injected during that transition is dropped (observed on the API 29 emulator, where the
    // picker took up to 6s to display), so wait until the picker window actually holds input focus.
    private fun awaitPickerForeground(scenario: ActivityScenario<SettingsActivity>) {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val pickerFocused = root?.packageName?.contains("documentsui") == true
            if (pickerFocused && scenario.state != androidx.lifecycle.Lifecycle.State.RESUMED) return
            root?.recycle()
            Thread.sleep(100)
        }
        fail("the document picker must hold input focus before Back is injected")
    }

    private fun pressBackViaUiAutomation() {
        val uiAutomation = instrumentation.uiAutomation
        // The two-arg KeyEvent leaves downTime/eventTime at 0, which the phone's input pipeline
        // rejects outright (injectInputEvent returns false); real timestamps are required.
        val downTime = android.os.SystemClock.uptimeMillis()
        assertTrue(
            "Back key down must be injected",
            uiAutomation.injectInputEvent(
                KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0), true)
        )
        assertTrue(
            "Back key up must be injected",
            uiAutomation.injectInputEvent(
                KeyEvent(downTime, android.os.SystemClock.uptimeMillis(),
                    KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0), true)
        )
    }

    private fun awaitResumed(scenario: ActivityScenario<SettingsActivity>) {
        val deadline = System.currentTimeMillis() + 10_000
        while (scenario.state != androidx.lifecycle.Lifecycle.State.RESUMED &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(50)
        }
        assertEquals(
            "cancelling the picker must return to a resumed Settings",
            androidx.lifecycle.Lifecycle.State.RESUMED,
            scenario.state
        )
    }

    // Only the no-arg ActivityMonitor constructor sets ignoreMatchingSpecificIntents=true, which is
    // the sole path where Instrumentation.execStartActivity invokes onStartActivity; filter-based
    // monitors match via match() and never reach the override. Returning null lets the picker launch.
    private fun pickerMonitor(action: String, captured: MutableList<Intent>) =
        object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action == action) captured.add(intent)
                return null
            }
        }

    private fun awaitPicker(captured: List<Intent>): Intent {
        val deadline = System.currentTimeMillis() + 20_000
        while (captured.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        assertTrue("the system document picker must open", captured.isNotEmpty())
        return captured.first()
    }
}