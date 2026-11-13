package com.newsreader.ui.dialog

import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class CategoryRecoveryTest {

    private lateinit var application: NewsReaderApplication

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun processRestorationRetriesCommittedCategoryWithoutDuplicatingIt() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        withContext(Dispatchers.IO) { application.database.clearAllTables() }
        val requestId = UUID.randomUUID()

        val insertedId = DialogMutationViewModel(application)
            .addCategory(requestId, "Recovered category")
            .await()
        val restoredId = DialogMutationViewModel(application)
            .addCategory(requestId, "Recovered category")
            .await()

        assertEquals(insertedId, restoredId)
        val categories = application.repository.getAllCategoriesSync()
        assertEquals(1, categories.size)
        assertEquals(requestId.toString(), categories.single().addRequestId)
        assertEquals("Recovered category", categories.single().name)

        DialogMutationViewModel(application)
            .addCategory(UUID.randomUUID(), "Recovered category")
            .await()
        assertEquals(2, application.repository.getAllCategoriesSync().size)
    }
}
