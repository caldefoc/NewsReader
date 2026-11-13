package com.newsreader.ui.dialog

import android.content.DialogInterface
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.repository.NewsRepository
import com.newsreader.ui.ManageCategoriesActivity
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DialogLifecycleTest {

    private lateinit var application: NewsReaderApplication

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        mockkConstructor(NewsRepository::class)
        every { anyConstructed<NewsRepository>().getAllCategories() } returns flowOf(emptyList())
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun addCategoryCompletionWaitsForRestartBeforeDismissing() {
        val insertGate = CompletableDeferred<Long>()
        coEvery {
            anyConstructed<NewsRepository>().insertCategoryForAddRequest(any())
        } coAnswers { insertGate.await() }

        ActivityScenario.launch(ManageCategoriesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddCategoryDialog().show(activity.supportFragmentManager, ADD_CATEGORY_TAG)
                activity.supportFragmentManager.executePendingTransactions()
            }
            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_CATEGORY_TAG) as AddCategoryDialog
                dialog.requireDialog().findViewById<android.widget.EditText>(R.id.categoryName)
                    .setText("Stopped completion")
                (dialog.requireDialog() as AlertDialog)
                    .getButton(DialogInterface.BUTTON_POSITIVE)
                    .performClick()
            }

            scenario.moveToState(Lifecycle.State.CREATED)
            insertGate.complete(51L)
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                assertNotNull(activity.supportFragmentManager.findFragmentByTag(ADD_CATEGORY_TAG))
            }

            scenario.moveToState(Lifecycle.State.RESUMED)
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                activity.supportFragmentManager.executePendingTransactions()
                assertNull(activity.supportFragmentManager.findFragmentByTag(ADD_CATEGORY_TAG))
            }
        }
    }

    private companion object {
        const val ADD_CATEGORY_TAG = "add_category"
    }
}
