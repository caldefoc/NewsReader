package com.newsreader.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.Spinner
import android.widget.ArrayAdapter
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import kotlinx.coroutines.launch

class EditFeedDialog(
    private val feed: Feed,
    private val listener: OnFeedUpdatedListener
) : DialogFragment() {
    
    private lateinit var categories: List<Category>
    
    interface OnFeedUpdatedListener {
        fun onFeedUpdated(feed: Feed)
        fun onFeedDeleted(feed: Feed) {}
    }
    
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_add_feed, null)
        val nameEdit = view.findViewById<EditText>(R.id.feedName)
        val displayNameEdit = view.findViewById<EditText>(R.id.feedDisplayName)
        val urlEdit = view.findViewById<EditText>(R.id.feedUrl)
        val categorySpinner = view.findViewById<Spinner>(R.id.categorySpinner)
        val checkRetrieveFullText = view.findViewById<android.widget.CheckBox>(R.id.checkRetrieveFullText)
        val checkDownloadAllPictures = view.findViewById<android.widget.CheckBox>(R.id.checkDownloadAllPictures)
        val checkWifiOnly = view.findViewById<android.widget.CheckBox>(R.id.checkWifiOnly)
        
        nameEdit.setText(feed.name)
        displayNameEdit.setText(feed.displayName)
        urlEdit.setText(feed.url)
        checkRetrieveFullText.isChecked = feed.retrieveFullText
        checkDownloadAllPictures.isChecked = feed.downloadAllPictures
        checkWifiOnly.isChecked = feed.wifiOnly
        
        // Load categories and set up spinner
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
            
            // Select current category
            if (feed.categoryId != null) {
                val categoryIndex = categories.indexOfFirst { it.id == feed.categoryId }
                if (categoryIndex >= 0) {
                    categorySpinner.setSelection(categoryIndex + 1) // +1 because of "Uncategorised"
                }
            }
        }
        
        return AlertDialog.Builder(requireContext())
            .setTitle("Edit Feed")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                val name = nameEdit.text.toString()
                val displayName = displayNameEdit.text.toString()
                val url = urlEdit.text.toString()
                if (name.isNotEmpty() && url.isNotEmpty()) {
                    val selectedCategoryId = if (categorySpinner.selectedItemPosition == 0) {
                        null // Uncategorised
                    } else {
                        categories[categorySpinner.selectedItemPosition - 1].id
                    }
                    listener.onFeedUpdated(feed.copy(
                        name = name,
                        displayName = displayName,
                        url = url,
                        categoryId = selectedCategoryId,
                        retrieveFullText = checkRetrieveFullText.isChecked,
                        downloadAllPictures = checkDownloadAllPictures.isChecked,
                        wifiOnly = checkWifiOnly.isChecked
                    ))
                }
            }
            .setNegativeButton("Delete") { _, _ ->
                AlertDialog.Builder(requireContext())
                    .setTitle("Delete Feed")
                    .setMessage("Are you sure you want to delete this feed?")
                    .setPositiveButton("Delete") { _, _ ->
                        listener.onFeedDeleted(feed)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNeutralButton("Cancel", null)
            .create()
    }
}
