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
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AddFeedDialog : DialogFragment() {

    private var categories = listOf<Category>()
    private var pendingFeedUrl: String? = null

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
        pendingFeedUrl = savedInstanceState?.getString(STATE_PENDING_FEED_URL)

        loadCategories()
        pendingFeedUrl?.let(::awaitRestoredSave)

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
            isEnabled = pendingFeedUrl == null
            setOnClickListener { saveFeed() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingFeedUrl?.let { outState.putString(STATE_PENDING_FEED_URL, it) }
    }

    private fun loadCategories() {
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            categories = repository.getAllCategoriesSync()
            val categoryNames = mutableListOf("Uncategorised")
            categoryNames.addAll(categories.map { it.name })
            val adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_item,
                categoryNames
            )
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            categorySpinner.adapter = adapter
        }
    }

    private fun saveFeed() {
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
        val saveButton = (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
        saveButton?.isEnabled = false
        pendingFeedUrl = url
        val saveJob = application.saveFeedAndScheduleSync(feed)

        lifecycleScope.launch {
            try {
                val feedId = saveJob.await()
                completeSave(feedId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!isAdded) return@launch
                pendingFeedUrl = null
                saveButton?.isEnabled = true
                Toast.makeText(
                    requireContext(),
                    "Unable to save feed: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun awaitRestoredSave(feedUrl: String) {
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            val feeds = repository.getAllFeeds().first { currentFeeds ->
                currentFeeds.any { it.url == feedUrl }
            }
            val feedId = feeds.first { it.url == feedUrl }.id
            completeSave(feedId)
        }
    }

    private fun completeSave(feedId: Long) {
        if (!isAdded) return
        pendingFeedUrl = null
        parentFragmentManager.setFragmentResult(
            REQUEST_KEY,
            bundleOf(EXTRA_FEED_ID to feedId)
        )
        dismiss()
    }

    companion object {
        const val REQUEST_KEY = "add_feed_result"
        const val EXTRA_FEED_ID = "feed_id"
        private const val STATE_PENDING_FEED_URL = "pending_feed_url"
    }
}
