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

class EditCategoryDialog : DialogFragment() {

    private var category: Category? = null
    private lateinit var nameEdit: EditText

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_category, null)
        nameEdit = view.findViewById(R.id.categoryName)
        loadCurrentCategory()

        return AlertDialog.Builder(requireContext())
            .setTitle("Edit Category")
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
            isEnabled = category != null
            setOnClickListener { saveCategory() }
        }
        alertDialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
            showDeleteConfirmation()
        }
    }

    private fun loadCurrentCategory() {
        val categoryId = requireArguments().getLong(ARG_CATEGORY_ID)
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            val currentCategory = repository.getCategoryById(categoryId)
            if (currentCategory == null) {
                if (isAdded) dismiss()
                return@launch
            }
            category = currentCategory
            nameEdit.setText(currentCategory.name)
            (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
        }
    }

    private fun saveCategory() {
        val currentCategory = category ?: return
        val name = nameEdit.text.toString()
        if (name.isEmpty()) {
            Toast.makeText(requireContext(), "Please enter a category name", Toast.LENGTH_SHORT).show()
            return
        }

        val repository = (requireActivity().application as NewsReaderApplication).repository
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        lifecycleScope.launch {
            repository.updateCategory(currentCategory.copy(name = name))
            if (!isAdded) return@launch
            parentFragmentManager.setFragmentResult(
                REQUEST_KEY,
                bundleOf(EXTRA_CATEGORY_ID to currentCategory.id, EXTRA_DELETED to false)
            )
            dismiss()
        }
    }

    private fun showDeleteConfirmation() {
        val categoryId = category?.id ?: return
        AlertDialog.Builder(requireContext())
            .setTitle("Delete Category")
            .setMessage("Are you sure you want to delete this category?")
            .setPositiveButton("Delete") { _, _ ->
                parentFragmentManager.setFragmentResult(
                    REQUEST_KEY,
                    bundleOf(EXTRA_CATEGORY_ID to categoryId, EXTRA_DELETED to true)
                )
                dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        const val REQUEST_KEY = "edit_category_result"
        const val EXTRA_CATEGORY_ID = "category_id"
        const val EXTRA_DELETED = "deleted"
        private const val ARG_CATEGORY_ID = "arg_category_id"

        fun newInstance(categoryId: Long) = EditCategoryDialog().apply {
            arguments = bundleOf(ARG_CATEGORY_ID to categoryId)
        }
    }
}
