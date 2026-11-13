package com.newsreader.ui.dialog

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import kotlinx.coroutines.launch

class AddCategoryDialog : DialogFragment() {

    private lateinit var nameEdit: EditText

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_category, null)
        nameEdit = view.findViewById(R.id.categoryName)

        return AlertDialog.Builder(requireContext())
            .setTitle("Add Category")
            .setView(view)
            .setPositiveButton("Add", null)
            .setNegativeButton("Cancel", null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
            ?.setOnClickListener { saveCategory() }
    }

    private fun saveCategory() {
        val name = nameEdit.text.toString()
        if (name.isEmpty()) {
            Toast.makeText(requireContext(), "Please enter a category name", Toast.LENGTH_SHORT).show()
            return
        }

        val repository = (requireActivity().application as NewsReaderApplication).repository
        val saveButton = (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
        saveButton?.isEnabled = false
        lifecycleScope.launch {
            val categoryId = repository.insertCategory(Category(name = name))
            if (!isAdded) return@launch
            parentFragmentManager.setFragmentResult(
                REQUEST_KEY,
                bundleOf(EXTRA_CATEGORY_ID to categoryId)
            )
            dismiss()
        }
    }

    companion object {
        const val REQUEST_KEY = "add_category_result"
        const val EXTRA_CATEGORY_ID = "category_id"
    }
}
