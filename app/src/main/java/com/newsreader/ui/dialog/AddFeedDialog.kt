package com.newsreader.ui.dialog

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.remote.FeedFetchException
import com.newsreader.data.remote.FeedUrlPolicy
import com.newsreader.data.repository.DuplicateFeedUrlException
import com.newsreader.service.RssSyncWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class AddFeedDialog : DialogFragment() {

    private var categories = listOf<Category>()
    private var categoriesReady = false
    private var pendingWorkId: UUID? = null
    private var enqueueCompleted = false
    private var enqueuingWorkId: UUID? = null
    private var observedWorkId: UUID? = null
    private var recoveringWorkId: UUID? = null
    private var hasRestoredCategory = false
    private var savedCategoryCategoryId: Long? = null

    private lateinit var nameEdit: EditText
    private lateinit var displayNameEdit: EditText
    private lateinit var urlEdit: EditText
    private lateinit var categorySpinner: Spinner
    private lateinit var checkRetrieveFullText: CheckBox
    private lateinit var checkDownloadAllPictures: CheckBox
    private lateinit var checkWifiOnly: CheckBox

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_feed, null)
        nameEdit = view.findViewById(R.id.feedName)
        displayNameEdit = view.findViewById(R.id.feedDisplayName)
        urlEdit = view.findViewById(R.id.feedUrl)
        categorySpinner = view.findViewById(R.id.categorySpinner)
        checkRetrieveFullText = view.findViewById(R.id.checkRetrieveFullText)
        checkDownloadAllPictures = view.findViewById(R.id.checkDownloadAllPictures)
        checkWifiOnly = view.findViewById(R.id.checkWifiOnly)
        pendingWorkId = savedInstanceState?.getString(STATE_PENDING_WORK_ID)
            ?.let(UUID::fromString)
        enqueueCompleted = pendingWorkId != null &&
            savedInstanceState?.getBoolean(STATE_ENQUEUE_COMPLETED) == true
        hasRestoredCategory = savedInstanceState?.containsKey(STATE_CATEGORY_ID) == true
        savedCategoryCategoryId = savedInstanceState?.takeIf { hasRestoredCategory }
            ?.getLong(STATE_CATEGORY_ID, NO_CATEGORY)

        loadCategories()

        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.add_feed)
            .setView(view)
            .setPositiveButton(R.string.action_add, null)
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                cancelPendingSave()
                dismiss()
            }
            .create()
    }

    override fun onStart() {
        super.onStart()
        // Resize the dialog window around the IME: with targetSdk 36 the platform no longer does
        // this implicitly, and the name/URL fields sit at the top of a wrapped-height dialog.
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.apply {
            isEnabled = pendingWorkId == null
            setOnClickListener { saveFeed() }
        }
        resumePendingSave()
    }

    override fun onResume() {
        super.onResume()
        resumePendingSave()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingWorkId?.let { outState.putString(STATE_PENDING_WORK_ID, it.toString()) }
        outState.putBoolean(STATE_ENQUEUE_COMPLETED, enqueueCompleted)
        if (::categorySpinner.isInitialized) {
            val position = categorySpinner.selectedItemPosition
            val categoryId = if (position > 0) categories.getOrNull(position - 1)?.id else null
            outState.putLong(STATE_CATEGORY_ID, categoryId ?: NO_CATEGORY)
        }
    }

    override fun onCancel(dialog: DialogInterface) {
        cancelPendingSave()
        super.onCancel(dialog)
    }

    private fun loadCategories() {
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                categories = repository.getAllCategoriesSync()
                val liveCategoryPosition = categorySpinner.selectedItemPosition
                val categoryNames = mutableListOf(getString(R.string.uncategorised_option))
                categoryNames.addAll(categories.map { it.name })
                val adapter = ArrayAdapter(
                    requireContext(),
                    android.R.layout.simple_spinner_item,
                    categoryNames
                )
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                categorySpinner.adapter = adapter
                if (liveCategoryPosition > 0) {
                    categorySpinner.setSelection(liveCategoryPosition.coerceAtMost(categoryNames.lastIndex))
                } else if (hasRestoredCategory) {
                    // The pick has to be re-applied after the adapter exists. Sampling
                    // selectedItemPosition beforehand always yields -1, which silently dropped an
                    // unsaved selection back to "Uncategorised" on every recreation.
                    val restoredIndex = savedCategoryCategoryId
                        ?.let { id -> categories.indexOfFirst { it.id == id } }
                        ?: -1
                    categorySpinner.setSelection(if (restoredIndex >= 0) restoredIndex + 1 else 0)
                }
                categoriesReady = true
                resumePendingSave()
            }
        }
    }

    private fun saveFeed() {
        pendingWorkId?.let {
            resumePendingSave()
            return
        }
        val feed = feedFromControls(showValidationError = true) ?: return
        val workId = UUID.randomUUID()
        pendingWorkId = workId
        enqueueCompleted = false
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        enqueuePendingSave(workId, feed)
    }

    private fun resumePendingSave() {
        val workId = pendingWorkId ?: return
        if (enqueueCompleted) {
            observePendingSave(workId)
        } else if (categoriesReady) {
            feedFromControls(showValidationError = false)?.let { feed ->
                enqueuePendingSave(workId, feed)
            }
        }
    }

    private fun feedFromControls(showValidationError: Boolean): Feed? {
        val name = nameEdit.text.toString()
        val url = try {
            FeedUrlPolicy.normalize(urlEdit.text.toString())
        } catch (error: FeedFetchException) {
            if (showValidationError) urlEdit.error = error.message
            return null
        }
        urlEdit.error = null
        if (name.isBlank()) {
            if (showValidationError) {
                Toast.makeText(requireContext(), R.string.feed_fields_required, Toast.LENGTH_SHORT).show()
            }
            return null
        }
        val selectedCategoryId = categorySpinner.selectedItemPosition
            .takeIf { it > 0 }
            ?.let { position -> categories.getOrNull(position - 1)?.id }
        return Feed(
            name = name,
            displayName = displayNameEdit.text.toString(),
            url = url,
            categoryId = selectedCategoryId,
            retrieveFullText = checkRetrieveFullText.isChecked,
            downloadAllPictures = checkDownloadAllPictures.isChecked,
            wifiOnly = checkWifiOnly.isChecked
        )
    }

    private fun enqueuePendingSave(workId: UUID, feed: Feed) {
        if (enqueuingWorkId == workId || enqueueCompleted) return
        enqueuingWorkId = workId
        val application = requireActivity().application as NewsReaderApplication
        lifecycleScope.launchWhenStarted {
            try {
                application.repository.getFeedByAddRequestId(workId.toString())?.let {
                    completeSave(workId, it.id)
                    return@launchWhenStarted
                }
                val normalized = application.repository.validateFeedUrl(feed.url)
                if (pendingWorkId != workId) return@launchWhenStarted
                RssSyncWorker.enqueueNewFeed(application, feed.copy(url = normalized), workId).await()
                if (pendingWorkId != workId) return@launchWhenStarted
                enqueueCompleted = true
                enqueuingWorkId = null
                observePendingSave(workId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                enqueuingWorkId = null
                if (error is DuplicateFeedUrlException) {
                    application.repository.getFeedByAddRequestId(workId.toString())?.let {
                        completeSave(workId, it.id)
                        return@launchWhenStarted
                    }
                }
                val message = if (error is DuplicateFeedUrlException || error is FeedFetchException) {
                    error.message ?: getString(R.string.feed_not_saved)
                } else {
                    getString(R.string.feed_enqueue_failed, error.message.orEmpty())
                }
                showSaveError(workId, message)
            }
        }
    }

    private fun observePendingSave(workId: UUID) {
        if (!enqueueCompleted || observedWorkId == workId || pendingWorkId != workId) return
        val workInfo = WorkManager.getInstance(requireContext()).getWorkInfoByIdLiveData(workId)
        workInfo.removeObservers(this)
        observedWorkId = workId
        workInfo.observe(this) { info ->
            if (info == null) {
                recoverPrunedSave(workId)
            } else {
                handleWorkInfo(workId, info)
            }
        }
    }

    private fun handleWorkInfo(workId: UUID, workInfo: WorkInfo) {
        if (pendingWorkId != workId) return
        val feedId = workInfo.progress.getLong(RssSyncWorker.EXTRA_FEED_ID, NO_ID)
            .takeIf { it != NO_ID }
            ?: workInfo.outputData.getLong(RssSyncWorker.EXTRA_FEED_ID, NO_ID)
        if (feedId != NO_ID) {
            completeSave(workId, feedId)
        } else if (workInfo.state == WorkInfo.State.FAILED ||
            workInfo.state == WorkInfo.State.CANCELLED ||
            workInfo.state == WorkInfo.State.SUCCEEDED
        ) {
            showSaveError(workId, workInfo.outputData.getString(RssSyncWorker.EXTRA_ERROR_MESSAGE)
                ?: getString(R.string.feed_not_saved))
        }
    }

    private fun recoverPrunedSave(workId: UUID) {
        if (!enqueueCompleted || recoveringWorkId == workId || pendingWorkId != workId) return
        recoveringWorkId = workId
        val repository = (requireActivity().application as NewsReaderApplication).repository
        val workManager = WorkManager.getInstance(requireContext().applicationContext)
        lifecycleScope.launchWhenStarted {
            try {
                repository.getFeedByAddRequestId(workId.toString())?.id?.let {
                    completeSave(workId, it)
                    return@launchWhenStarted
                }
                val workInfo = withContext(Dispatchers.IO) {
                    workManager.getWorkInfoById(workId).get()
                }
                if (workInfo != null) {
                    recoveringWorkId = null
                    handleWorkInfo(workId, workInfo)
                    return@launchWhenStarted
                }
                val feedId = repository.getFeedByAddRequestId(workId.toString())?.id
                if (feedId != null) {
                    completeSave(workId, feedId)
                } else {
                    showSaveError(workId, getString(R.string.feed_save_unavailable))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showSaveError(
                    workId,
                    getString(R.string.feed_restore_failed, error.message.orEmpty())
                )
            }
        }
    }

    private fun completeSave(workId: UUID, feedId: Long) {
        if (!canConsumeResult(workId)) {
            if (pendingWorkId == workId) {
                observedWorkId = null
                recoveringWorkId = null
            }
            return
        }
        pendingWorkId = null
        observedWorkId = null
        recoveringWorkId = null
        WorkManager.getInstance(requireContext()).getWorkInfoByIdLiveData(workId)
            .removeObservers(this)
        parentFragmentManager.setFragmentResult(
            REQUEST_KEY,
            bundleOf(EXTRA_FEED_ID to feedId, EXTRA_WORK_ID to workId.toString())
        )
        dismiss()
    }

    private fun showSaveError(workId: UUID, message: String) {
        if (!canConsumeResult(workId)) {
            if (pendingWorkId == workId) {
                observedWorkId = null
                recoveringWorkId = null
            }
            return
        }
        pendingWorkId = null
        enqueueCompleted = false
        enqueuingWorkId = null
        observedWorkId = null
        recoveringWorkId = null
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
        if (message == DuplicateFeedUrlException.MESSAGE ||
            message == FeedFetchException(FeedFetchException.Reason.INVALID_URL).message) {
            urlEdit.error = message
        } else {
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
        }
    }

    private fun canConsumeResult(workId: UUID): Boolean =
        pendingWorkId == workId && isAdded && dialog != null &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            !parentFragmentManager.isStateSaved

    private fun cancelPendingSave() {
        pendingWorkId?.let { workId ->
            WorkManager.getInstance(requireContext().applicationContext).cancelWorkById(workId)
        }
        pendingWorkId = null
        enqueueCompleted = false
        enqueuingWorkId = null
        observedWorkId = null
        recoveringWorkId = null
    }

    companion object {
        const val REQUEST_KEY = "add_feed_result"
        const val EXTRA_FEED_ID = "feed_id"
        const val EXTRA_WORK_ID = "work_id"
        private const val STATE_PENDING_WORK_ID = "pending_work_id"
        private const val STATE_ENQUEUE_COMPLETED = "enqueue_completed"
        private const val STATE_CATEGORY_ID = "selected_category_id"
        private const val NO_ID = -1L
        private const val NO_CATEGORY = -1L
    }
}
