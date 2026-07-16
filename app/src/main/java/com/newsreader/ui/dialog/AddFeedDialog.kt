package com.newsreader.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import kotlinx.coroutines.launch

class AddFeedDialog : DialogFragment() {
    
    private lateinit var repository: com.newsreader.data.repository.NewsRepository
    private var categories = listOf<Category>()
    
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        repository = (requireActivity().application as NewsReaderApplication).repository
        
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_add_feed, null)
        val nameEdit = view.findViewById<EditText>(R.id.feedName)
        val displayNameEdit = view.findViewById<EditText>(R.id.feedDisplayName)
        val urlEdit = view.findViewById<EditText>(R.id.feedUrl)
        val categorySpinner = view.findViewById<Spinner>(R.id.categorySpinner)
        val checkRetrieveFullText = view.findViewById<android.widget.CheckBox>(R.id.checkRetrieveFullText)
        val checkDownloadAllPictures = view.findViewById<android.widget.CheckBox>(R.id.checkDownloadAllPictures)
        val checkWifiOnly = view.findViewById<android.widget.CheckBox>(R.id.checkWifiOnly)
        
        // Load categories
        lifecycleScope.launch {
            categories = repository.getAllCategoriesSync()
            val categoryNames = mutableListOf("Uncategorised")
            categoryNames.addAll(categories.map { it.name })
            
            val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, categoryNames)
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            categorySpinner.adapter = adapter
        }
        
        return AlertDialog.Builder(requireContext())
            .setTitle("Add Feed")
            .setView(view)
            .setPositiveButton("Add") { _, _ ->
                val name = nameEdit.text.toString()
                val displayName = displayNameEdit.text.toString()
                val url = urlEdit.text.toString()
                if (name.isNotEmpty() && url.isNotEmpty()) {
                    val selectedCategoryId = if (categorySpinner.selectedItemPosition == 0) {
                        null // Uncategorised
                    } else {
                        categories[categorySpinner.selectedItemPosition - 1].id
                    }
                    
                    lifecycleScope.launch {
                        val feed = Feed(
                            name = name,
                            displayName = displayName,
                            url = url,
                            categoryId = selectedCategoryId,
                            retrieveFullText = checkRetrieveFullText.isChecked,
                            downloadAllPictures = checkDownloadAllPictures.isChecked,
                            wifiOnly = checkWifiOnly.isChecked
                        )
                        repository.insertFeed(feed)
                        Toast.makeText(requireContext(), "Feed added", Toast.LENGTH_SHORT).show()
                        
                        // Trigger immediate sync for the new feed
                        com.newsreader.service.RssSyncService.syncAllFeeds(
                            requireContext().applicationContext,
                            repository
                        )
                    }
                } else {
                    Toast.makeText(requireContext(), "Please fill all fields", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
    }
}
