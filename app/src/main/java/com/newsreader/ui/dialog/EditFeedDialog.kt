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
import kotlinx.coroutines.launch

class EditFeedDialog : DialogFragment() {

    private var feed: Feed? = null
    private var categories: List<Category> = emptyList()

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

        loadCurrentFeed()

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
            isEnabled = feed != null
            setOnClickListener { saveFeed() }
        }
        alertDialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            showDeleteConfirmation()
        }
    }

    private fun loadCurrentFeed() {
        val feedId = requireArguments().getLong(ARG_FEED_ID)
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            val currentFeed = repository.getFeedById(feedId)
            if (currentFeed == null) {
                if (isAdded) dismiss()
                return@launch
            }
            feed = currentFeed
            categories = repository.getAllCategoriesSync()

            nameEdit.setText(currentFeed.name)
            displayNameEdit.setText(currentFeed.displayName)
            urlEdit.setText(currentFeed.url)
            checkRetrieveFullText.isChecked = currentFeed.retrieveFullText
            checkDownloadAllPictures.isChecked = currentFeed.downloadAllPictures
            checkWifiOnly.isChecked = currentFeed.wifiOnly

            val categoryNames = mutableListOf("Uncategorised")
            categoryNames.addAll(categories.map { it.name })
            val adapter = ArrayAdapter(
                requireContext(),
                android.R.layout.simple_spinner_item,
                categoryNames
            )
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            categorySpinner.adapter = adapter

            val categoryIndex = categories.indexOfFirst { it.id == currentFeed.categoryId }
            if (categoryIndex >= 0) {
                categorySpinner.setSelection(categoryIndex + 1)
            }
            (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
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
        val repository = (requireActivity().application as NewsReaderApplication).repository
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        lifecycleScope.launch {
            repository.updateFeed(updatedFeed)
            if (!isAdded) return@launch
            parentFragmentManager.setFragmentResult(
                REQUEST_KEY,
                bundleOf(EXTRA_FEED_ID to updatedFeed.id, EXTRA_DELETED to false)
            )
            dismiss()
        }
    }

    private fun showDeleteConfirmation() {
        val feedId = feed?.id ?: return
        AlertDialog.Builder(requireContext())
            .setTitle("Delete Feed")
            .setMessage("Are you sure you want to delete this feed?")
            .setPositiveButton("Delete") { _, _ ->
                parentFragmentManager.setFragmentResult(
                    REQUEST_KEY,
                    bundleOf(EXTRA_FEED_ID to feedId, EXTRA_DELETED to true)
                )
                dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        const val REQUEST_KEY = "edit_feed_result"
        const val EXTRA_FEED_ID = "feed_id"
        const val EXTRA_DELETED = "deleted"
        private const val ARG_FEED_ID = "arg_feed_id"

        fun newInstance(feedId: Long) = EditFeedDialog().apply {
            arguments = bundleOf(ARG_FEED_ID to feedId)
        }
    }
}
