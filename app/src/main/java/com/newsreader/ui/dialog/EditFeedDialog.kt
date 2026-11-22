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
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.remote.FeedFetchException
import com.newsreader.data.remote.FeedUrlPolicy
import com.newsreader.data.repository.DuplicateFeedUrlException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import java.util.UUID

class EditFeedDialog : DialogFragment() {

    private val mutations: DialogMutationViewModel by activityViewModels()
    private var feed: Feed? = null
    private var categories: List<Category> = emptyList()
    private var hasRestoredCategory = false
    private var savedCategoryCategoryId: Long? = null
    private var controlsReady = false
    private var pendingOperation: String? = null
    private var pendingOperationId: UUID? = null
    private var consumingOperationId: UUID? = null
    private var missingEntity = false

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
        pendingOperationId = savedInstanceState?.getString(STATE_PENDING_OPERATION_ID)
            ?.let(UUID::fromString)
        hasRestoredCategory = savedInstanceState?.containsKey(STATE_CATEGORY_ID) == true
        savedCategoryCategoryId = savedInstanceState?.takeIf { hasRestoredCategory }
            ?.getLong(STATE_CATEGORY_ID, NO_CATEGORY)
            ?.takeIf { it != NO_CATEGORY }

        loadCurrentFeed(populateControls = savedInstanceState == null)

        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.edit_feed_title)
            .setView(view)
            .setPositiveButton(R.string.action_save, null)
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                cancelPendingOperation()
                dismiss()
            }
            .setNeutralButton(R.string.action_delete, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        // Resize the dialog window around the IME: with targetSdk 36 the platform no longer does
        // this implicitly, and the name/URL fields sit at the top of a wrapped-height dialog.
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val alertDialog = dialog as? AlertDialog ?: return
        alertDialog.getButton(DialogInterface.BUTTON_POSITIVE).apply {
            isEnabled = feed != null && pendingOperationId == null
            setOnClickListener { saveFeed() }
        }
        alertDialog.getButton(DialogInterface.BUTTON_NEUTRAL).apply {
            isEnabled = pendingOperationId == null
            setOnClickListener { showDeleteConfirmation() }
        }
        dismissMissingEntity()
        resumePendingOperation()
    }

    override fun onResume() {
        super.onResume()
        dismissMissingEntity()
        resumePendingOperation()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingOperation?.let { outState.putString(STATE_PENDING_OPERATION, it) }
        pendingOperationId?.let { outState.putString(STATE_PENDING_OPERATION_ID, it.toString()) }
        if (::categorySpinner.isInitialized) {
            val position = categorySpinner.selectedItemPosition
            val categoryId = if (position > 0) categories.getOrNull(position - 1)?.id else null
            outState.putLong(STATE_CATEGORY_ID, categoryId ?: NO_CATEGORY)
        }
    }

    override fun onCancel(dialog: DialogInterface) {
        cancelPendingOperation()
        super.onCancel(dialog)
    }

    private fun loadCurrentFeed(populateControls: Boolean) {
        val feedId = requireArguments().getLong(ARG_FEED_ID)
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val currentFeed = repository.getFeedById(feedId)
                if (currentFeed == null) {
                    missingEntity = true
                    dismissMissingEntity()
                    return@repeatOnLifecycle
                }
                missingEntity = false
                feed = currentFeed
                categories = repository.getAllCategoriesSync()

                if (populateControls) {
                    nameEdit.setText(currentFeed.name)
                    displayNameEdit.setText(currentFeed.displayName)
                    urlEdit.setText(currentFeed.url)
                    checkRetrieveFullText.isChecked = currentFeed.retrieveFullText
                    checkDownloadAllPictures.isChecked = currentFeed.downloadAllPictures
                    checkWifiOnly.isChecked = currentFeed.wifiOnly
                }

                val categoryNames = mutableListOf(getString(R.string.uncategorised_option))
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
                } else if (hasRestoredCategory) {
                    // The selection must be re-applied after the adapter exists: sampling
                    // selectedItemPosition beforehand always yields -1 and silently drops the
                    // user's unsaved pick back to "Uncategorised".
                    val restoredIndex = savedCategoryCategoryId
                        ?.let { id -> categories.indexOfFirst { it.id == id } }
                        ?: -1
                    categorySpinner.setSelection(if (restoredIndex >= 0) restoredIndex + 1 else 0)
                }
                controlsReady = true
                (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
                    ?.isEnabled = pendingOperationId == null
                resumePendingOperation()
            }
        }
    }

    private fun resumePendingOperation() {
        val operationId = pendingOperationId ?: return
        when (pendingOperation) {
            DialogMutationViewModel.UPDATE_FEED -> if (feed != null && controlsReady) saveFeed()
            DialogMutationViewModel.DELETE_FEED -> deleteFeed(operationId)
        }
    }

    private fun saveFeed() {
        val currentFeed = feed ?: return
        val name = nameEdit.text.toString()
        val url = try {
            FeedUrlPolicy.normalize(urlEdit.text.toString())
        } catch (error: FeedFetchException) {
            urlEdit.error = error.message
            return
        }
        urlEdit.error = null
        if (name.isBlank()) {
            Toast.makeText(requireContext(), R.string.feed_fields_required, Toast.LENGTH_SHORT).show()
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
        val operationId = pendingOperationId ?: UUID.randomUUID().also {
            pendingOperationId = it
            pendingOperation = DialogMutationViewModel.UPDATE_FEED
        }
        if (pendingOperation != DialogMutationViewModel.UPDATE_FEED) return
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        consumeOperation(
            operationId,
            mutations.updateFeed(operationId, updatedFeed),
            deleted = false
        )
    }

    private fun showDeleteConfirmation() {
        if (feed == null) return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.delete_feed_title)
            .setMessage(R.string.delete_feed_message)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                val operationId = UUID.randomUUID()
                pendingOperationId = operationId
                pendingOperation = DialogMutationViewModel.DELETE_FEED
                deleteFeed(operationId)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun deleteFeed(operationId: UUID) {
        if (pendingOperation != DialogMutationViewModel.DELETE_FEED) return
        val feedId = requireArguments().getLong(ARG_FEED_ID)
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.isEnabled = false
        consumeOperation(
            operationId,
            mutations.deleteFeed(operationId, feedId),
            deleted = true
        )
    }

    private fun consumeOperation(operationId: UUID, operation: Deferred<Unit>, deleted: Boolean) {
        if (consumingOperationId == operationId) return
        consumingOperationId = operationId
        val feedId = requireArguments().getLong(ARG_FEED_ID)
        lifecycleScope.launchWhenStarted {
            try {
                operation.await()
                completeMutation(operationId, feedId, deleted)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMutationError(operationId, error)
            }
        }
    }

    private fun completeMutation(operationId: UUID, feedId: Long, deleted: Boolean) {
        if (!canConsumeResult(operationId)) {
            if (pendingOperationId == operationId) consumingOperationId = null
            return
        }
        mutations.clearOperation(operationId)
        pendingOperation = null
        pendingOperationId = null
        consumingOperationId = null
        parentFragmentManager.setFragmentResult(
            REQUEST_KEY,
            bundleOf(EXTRA_FEED_ID to feedId, EXTRA_DELETED to deleted)
        )
        dismiss()
    }

    private fun showMutationError(operationId: UUID, error: Exception) {
        if (!canConsumeResult(operationId)) {
            if (pendingOperationId == operationId) consumingOperationId = null
            return
        }
        mutations.clearOperation(operationId)
        pendingOperation = null
        pendingOperationId = null
        consumingOperationId = null
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.isEnabled = true
        if (error is DuplicateFeedUrlException || error is FeedFetchException) {
            urlEdit.error = error.message
        } else {
            Toast.makeText(
                requireContext(),
                getString(R.string.feed_save_failed, error.message.orEmpty()),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun dismissMissingEntity() {
        if (!missingEntity || !canDismiss()) return
        missingEntity = false
        dismiss()
    }

    private fun canConsumeResult(operationId: UUID): Boolean =
        pendingOperationId == operationId && canDismiss()

    private fun canDismiss(): Boolean =
        isAdded && dialog != null && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            !parentFragmentManager.isStateSaved

    private fun cancelPendingOperation() {
        pendingOperationId?.let(mutations::cancelOperation)
        pendingOperation = null
        pendingOperationId = null
        consumingOperationId = null
    }

    companion object {
        const val REQUEST_KEY = "edit_feed_result"
        const val EXTRA_FEED_ID = "feed_id"
        const val EXTRA_DELETED = "deleted"
        private const val ARG_FEED_ID = "arg_feed_id"
        private const val STATE_PENDING_OPERATION = "pending_operation"
        private const val STATE_PENDING_OPERATION_ID = "pending_operation_id"
        private const val STATE_CATEGORY_ID = "selected_category_id"
        private const val NO_CATEGORY = -1L

        fun newInstance(feedId: Long) = EditFeedDialog().apply {
            arguments = bundleOf(ARG_FEED_ID to feedId)
        }
    }
}
