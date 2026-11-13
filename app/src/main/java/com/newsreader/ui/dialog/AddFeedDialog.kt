package com.newsreader.ui.dialog

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.service.RssSyncWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class AddFeedDialog : DialogFragment() {

    private var categories = listOf<Category>()
    private var pendingWorkId: UUID? = null
    private var observedWorkId: UUID? = null
    private var recoveringWorkId: UUID? = null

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
            ?.let { UUID.fromString(it) }

        loadCategories()

        return AlertDialog.Builder(requireContext())
            .setTitle("Add Feed")
            .setView(view)
            .setPositiveButton("Add", null)
            .setNegativeButton("Cancel", null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.apply {
            isEnabled = pendingWorkId == null
            setOnClickListener { saveFeed() }
        }
        pendingWorkId?.let(::observePendingSave)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingWorkId?.let { outState.putString(STATE_PENDING_WORK_ID, it.toString()) }
    }

    private fun loadCategories() {
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            categories = repository.getAllCategoriesSync()
            val restoredCategoryPosition = categorySpinner.selectedItemPosition
            val categoryNames = mutableListOf("Uncategorised")
            categoryNames.addAll(categories.map { it.name })
            val adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_item,
                categoryNames
            )
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            categorySpinner.adapter = adapter
            if (restoredCategoryPosition >= 0) {
                categorySpinner.setSelection(restoredCategoryPosition.coerceAtMost(categoryNames.lastIndex))
            }
        }
    }

    private fun saveFeed() {
        pendingWorkId?.let {
            observePendingSave(it)
            return
        }
        val name = nameEdit.text.toString()
        val url = urlEdit.text.toString()
        if (name.isEmpty() || url.isEmpty()) {
            Toast.makeText(requireContext(), "Please fill all fields", Toast.LENGTH_SHORT).show()
            return
        }

        val selectedCategoryId = categorySpinner.selectedItemPosition
            .takeIf { it > 0 }
            ?.let { position -> categories.getOrNull(position - 1)?.id }
        val feed = Feed(
            name = name,
            displayName = displayNameEdit.text.toString(),
            url = url,
            categoryId = selectedCategoryId,
            retrieveFullText = checkRetrieveFullText.isChecked,
            downloadAllPictures = checkDownloadAllPictures.isChecked,
            wifiOnly = checkWifiOnly.isChecked
        )
        val application = requireActivity().application as NewsReaderApplication
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        val workId = RssSyncWorker.enqueueNewFeed(application, feed)
        pendingWorkId = workId
        observePendingSave(workId)
    }

    private fun observePendingSave(workId: UUID) {
        if (observedWorkId == workId) return
        WorkManager.getInstance(requireContext()).getWorkInfoByIdLiveData(workId)
            .removeObservers(this)
        observedWorkId = workId
        WorkManager.getInstance(requireContext()).getWorkInfoByIdLiveData(workId)
            .observe(this) { workInfo ->
                if (workInfo == null) {
                    recoverPrunedSave(workId)
                } else {
                    handleWorkInfo(workId, workInfo)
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
            showSaveError("Feed was not saved")
        }
    }

    private fun recoverPrunedSave(workId: UUID) {
        if (recoveringWorkId == workId) return
        recoveringWorkId = workId
        val repository = (requireActivity().application as NewsReaderApplication).repository
        val workManager = WorkManager.getInstance(requireContext().applicationContext)
        lifecycleScope.launch {
            try {
                repository.getFeedByAddRequestId(workId.toString())?.id?.let {
                    completeSave(workId, it)
                    return@launch
                }
                delay(ENQUEUE_GRACE_PERIOD_MS)
                val workInfo = withContext(Dispatchers.IO) {
                    workManager.getWorkInfoById(workId).get()
                }
                if (workInfo != null) {
                    recoveringWorkId = null
                    handleWorkInfo(workId, workInfo)
                    return@launch
                }
                val feedId = repository.getFeedByAddRequestId(workId.toString())?.id
                if (feedId != null) {
                    completeSave(workId, feedId)
                } else {
                    showSaveError("Feed save is no longer available")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showSaveError("Unable to restore feed save: ${error.message}")
            }
        }
    }

    private fun completeSave(workId: UUID, feedId: Long) {
        if (!isAdded || dialog == null) return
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

    private fun showSaveError(message: String) {
        if (!isAdded || dialog == null) return
        pendingWorkId = null
        observedWorkId = null
        recoveringWorkId = null
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
    }

    companion object {
        const val REQUEST_KEY = "add_feed_result"
        const val EXTRA_FEED_ID = "feed_id"
        const val EXTRA_WORK_ID = "work_id"
        private const val STATE_PENDING_WORK_ID = "pending_work_id"
        private const val ENQUEUE_GRACE_PERIOD_MS = 1_000L
        private const val NO_ID = -1L
    }
}
