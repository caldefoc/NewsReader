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
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class EditFeedDialog : DialogFragment() {

    private val mutations: DialogMutationViewModel by activityViewModels()
    private var feed: Feed? = null
    private var categories: List<Category> = emptyList()
    private var controlsReady = false
    private var pendingOperation: String? = null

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
        pendingOperation = savedInstanceState?.getString(STATE_PENDING_OPERATION)

        loadCurrentFeed(populateControls = savedInstanceState == null)

        return AlertDialog.Builder(requireContext())
            .setTitle("Edit Feed")
            .setView(view)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Delete", null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        val alertDialog = dialog as? AlertDialog ?: return
        alertDialog.getButton(DialogInterface.BUTTON_POSITIVE).apply {
            isEnabled = feed != null && pendingOperation == null
            setOnClickListener { saveFeed() }
        }
        alertDialog.getButton(DialogInterface.BUTTON_NEUTRAL).apply {
            isEnabled = pendingOperation == null
            setOnClickListener { showDeleteConfirmation() }
        }
        resumePendingOperation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingOperation?.let { outState.putString(STATE_PENDING_OPERATION, it) }
    }

    private fun loadCurrentFeed(populateControls: Boolean) {
        val feedId = requireArguments().getLong(ARG_FEED_ID)
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            val currentFeed = repository.getFeedById(feedId)
            if (currentFeed == null) {
                if (isAdded && dialog != null) dismiss()
                return@launch
            }
            feed = currentFeed
            categories = repository.getAllCategoriesSync()
            val restoredCategoryPosition = categorySpinner.selectedItemPosition

            if (populateControls) {
                nameEdit.setText(currentFeed.name)
                displayNameEdit.setText(currentFeed.displayName)
                urlEdit.setText(currentFeed.url)
                checkRetrieveFullText.isChecked = currentFeed.retrieveFullText
                checkDownloadAllPictures.isChecked = currentFeed.downloadAllPictures
                checkWifiOnly.isChecked = currentFeed.wifiOnly
            }

            val categoryNames = mutableListOf("Uncategorised")
            categoryNames.addAll(categories.map { it.name })
            val adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_item,
                categoryNames
            )
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            categorySpinner.adapter = adapter

            if (populateControls) {
                val categoryIndex = categories.indexOfFirst { it.id == currentFeed.categoryId }
                if (categoryIndex >= 0) {
                    categorySpinner.setSelection(categoryIndex + 1)
                }
            } else if (restoredCategoryPosition >= 0) {
                categorySpinner.setSelection(restoredCategoryPosition.coerceAtMost(categoryNames.lastIndex))
            }
            controlsReady = true
            (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
                ?.isEnabled = pendingOperation == null
            resumePendingOperation()
        }
    }

    private fun resumePendingOperation() {
        when (pendingOperation) {
            DialogMutationViewModel.UPDATE_FEED -> if (feed != null && controlsReady) saveFeed()
            DialogMutationViewModel.DELETE_FEED -> deleteFeed()
        }
    }

    private fun saveFeed() {
        val currentFeed = feed ?: return
        val name = nameEdit.text.toString()
        val url = urlEdit.text.toString()
        if (name.isEmpty() || url.isEmpty()) {
            Toast.makeText(requireContext(), "Please fill all fields", Toast.LENGTH_SHORT).show()
            return
        }

        val selectedCategoryId = categorySpinner.selectedItemPosition
            .takeIf { it > 0 }
            ?.let { position -> categories.getOrNull(position - 1)?.id }
        val updatedFeed = currentFeed.copy(
            name = name,
            displayName = displayNameEdit.text.toString(),
            url = url,
            categoryId = selectedCategoryId,
            retrieveFullText = checkRetrieveFullText.isChecked,
            downloadAllPictures = checkDownloadAllPictures.isChecked,
            wifiOnly = checkWifiOnly.isChecked
        )
        pendingOperation = DialogMutationViewModel.UPDATE_FEED
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        val operation = mutations.updateFeed(updatedFeed)
        lifecycleScope.launch {
            try {
                operation.await()
                completeMutation(DialogMutationViewModel.UPDATE_FEED, updatedFeed.id, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMutationError(DialogMutationViewModel.UPDATE_FEED, error)
            }
        }
    }

    private fun showDeleteConfirmation() {
        if (feed == null) return
        AlertDialog.Builder(requireContext())
            .setTitle("Delete Feed")
            .setMessage("Are you sure you want to delete this feed?")
            .setPositiveButton("Delete") { _, _ ->
                pendingOperation = DialogMutationViewModel.DELETE_FEED
                deleteFeed()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteFeed() {
        val feedId = requireArguments().getLong(ARG_FEED_ID)
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.isEnabled = false
        val operation = mutations.deleteFeed(feedId)
        lifecycleScope.launch {
            try {
                operation.await()
                completeMutation(DialogMutationViewModel.DELETE_FEED, feedId, true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMutationError(DialogMutationViewModel.DELETE_FEED, error)
            }
        }
    }

    private fun completeMutation(key: String, feedId: Long, deleted: Boolean) {
        if (!isAdded || dialog == null) return
        mutations.clearOperation(key)
        pendingOperation = null
        parentFragmentManager.setFragmentResult(
            REQUEST_KEY,
            bundleOf(EXTRA_FEED_ID to feedId, EXTRA_DELETED to deleted)
        )
        dismiss()
    }

    private fun showMutationError(key: String, error: Exception) {
        if (!isAdded || dialog == null) return
        mutations.clearOperation(key)
        pendingOperation = null
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.isEnabled = true
        Toast.makeText(requireContext(), "Unable to save feed: ${error.message}", Toast.LENGTH_LONG).show()
    }

    companion object {
        const val REQUEST_KEY = "edit_feed_result"
        const val EXTRA_FEED_ID = "feed_id"
        const val EXTRA_DELETED = "deleted"
        private const val ARG_FEED_ID = "arg_feed_id"
        private const val STATE_PENDING_OPERATION = "pending_operation"

        fun newInstance(feedId: Long) = EditFeedDialog().apply {
            arguments = bundleOf(ARG_FEED_ID to feedId)
        }
    }
}
