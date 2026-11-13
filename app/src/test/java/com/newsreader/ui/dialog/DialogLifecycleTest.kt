package com.newsreader.ui.dialog

import android.content.DialogInterface
import android.os.Bundle
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.ui.ManageCategoriesActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = NewsReaderApplication::class)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class DialogLifecycleTest {

    @Test
    fun addCategoryCompletionWaitsForRestartBeforeDismissing() {
        val operationId = UUID.randomUUID()
        val insertGate = CompletableDeferred<Long>()

        ActivityScenario.launch(ManageCategoriesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddCategoryDialog().show(activity.supportFragmentManager, ADD_CATEGORY_TAG)
                activity.supportFragmentManager.executePendingTransactions()
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_CATEGORY_TAG) as AddCategoryDialog
                preparePendingCategory(activity, dialog, operationId, insertGate)
                dialog.requireDialog().findViewById<android.widget.EditText>(R.id.categoryName)
                    .setText("Stopped completion")
                (dialog.requireDialog() as AlertDialog)
                    .getButton(DialogInterface.BUTTON_POSITIVE)
                    .performClick()
            }
            shadowOf(Looper.getMainLooper()).idle()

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

    @Test
    fun addCategoryCompletionWhileStateSavedWaitsForSafeResumption() {
        val operationId = UUID.randomUUID()
        val insertGate = CompletableDeferred<Long>()
        var categoryResult: Bundle? = null

        ActivityScenario.launch(ManageCategoriesActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                AddCategoryDialog().show(activity.supportFragmentManager, ADD_CATEGORY_TAG)
                activity.supportFragmentManager.executePendingTransactions()
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_CATEGORY_TAG) as AddCategoryDialog
                preparePendingCategory(activity, dialog, operationId, insertGate)
                activity.supportFragmentManager.setFragmentResultListener(
                    AddCategoryDialog.REQUEST_KEY,
                    dialog
                ) { _, result -> categoryResult = result }
                dialog.requireDialog().findViewById<android.widget.EditText>(R.id.categoryName)
                    .setText("State-saved completion")
                (dialog.requireDialog() as AlertDialog)
                    .getButton(DialogInterface.BUTTON_POSITIVE)
                    .performClick()
            }
            shadowOf(Looper.getMainLooper()).idle()

            scenario.onActivity { activity ->
                setStateSaved(activity.supportFragmentManager, true)
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_CATEGORY_TAG) as AddCategoryDialog
                assertNotNull(dialog.dialog)
                assertTrue(dialog.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                assertTrue(activity.supportFragmentManager.isStateSaved)
            }
            insertGate.complete(52L)
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_CATEGORY_TAG) as AddCategoryDialog
                assertNotNull(dialog.dialog)
                assertTrue(dialog.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                assertTrue(activity.supportFragmentManager.isStateSaved)
                assertNull(categoryResult)
            }

            scenario.onActivity { activity ->
                val dialog = activity.supportFragmentManager
                    .findFragmentByTag(ADD_CATEGORY_TAG) as AddCategoryDialog
                setStateSaved(activity.supportFragmentManager, false)
                dialog.onResume()
            }
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { activity ->
                activity.supportFragmentManager.executePendingTransactions()
                assertNull(activity.supportFragmentManager.findFragmentByTag(ADD_CATEGORY_TAG))
                assertEquals(52L, categoryResult?.getLong(AddCategoryDialog.EXTRA_CATEGORY_ID))
            }
        }
    }

    private fun preparePendingCategory(
        activity: ManageCategoriesActivity,
        dialog: AddCategoryDialog,
        operationId: UUID,
        result: CompletableDeferred<Long>
    ) {
        AddCategoryDialog::class.java.getDeclaredField("pendingOperationId").apply {
            isAccessible = true
            set(dialog, operationId)
        }
        val mutations = ViewModelProvider(activity)[DialogMutationViewModel::class.java]
        val operationsField = DialogMutationViewModel::class.java.getDeclaredField("operations").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        val operations = operationsField.get(mutations) as MutableMap<UUID, Deferred<*>>
        operations[operationId] = result
    }

    private fun setStateSaved(fragmentManager: FragmentManager, stateSaved: Boolean) {
        FragmentManager::class.java.getDeclaredField("mStateSaved").apply {
            isAccessible = true
            setBoolean(fragmentManager, stateSaved)
        }
    }

    private companion object {
        const val ADD_CATEGORY_TAG = "add_category"
    }
}
