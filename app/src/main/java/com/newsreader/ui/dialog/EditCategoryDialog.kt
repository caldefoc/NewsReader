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
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class EditCategoryDialog : DialogFragment() {

    private val mutations: DialogMutationViewModel by activityViewModels()
    private var category: Category? = null
    private var pendingOperation: String? = null
    private lateinit var nameEdit: EditText

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_category, null)
        nameEdit = view.findViewById(R.id.categoryName)
        pendingOperation = savedInstanceState?.getString(STATE_PENDING_OPERATION)
        loadCurrentCategory(populateControls = savedInstanceState == null)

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
            isEnabled = category != null && pendingOperation == null
            setOnClickListener { saveCategory() }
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

    private fun loadCurrentCategory(populateControls: Boolean) {
        val categoryId = requireArguments().getLong(ARG_CATEGORY_ID)
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            val currentCategory = repository.getCategoryById(categoryId)
            if (currentCategory == null) {
                if (isAdded && dialog != null) dismiss()
                return@launch
            }
            category = currentCategory
            if (populateControls) {
                nameEdit.setText(currentCategory.name)
            }
            (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
                ?.isEnabled = pendingOperation == null
            resumePendingOperation()
        }
    }

    private fun resumePendingOperation() {
        when (pendingOperation) {
            DialogMutationViewModel.UPDATE_CATEGORY -> if (category != null) saveCategory()
            DialogMutationViewModel.DELETE_CATEGORY -> deleteCategory()
        }
    }

    private fun saveCategory() {
        val currentCategory = category ?: return
        val name = nameEdit.text.toString()
        if (name.isEmpty()) {
            Toast.makeText(requireContext(), "Please enter a category name", Toast.LENGTH_SHORT).show()
            return
        }

        pendingOperation = DialogMutationViewModel.UPDATE_CATEGORY
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        val operation = mutations.updateCategory(currentCategory.copy(name = name))
        lifecycleScope.launch {
            try {
                operation.await()
                completeMutation(DialogMutationViewModel.UPDATE_CATEGORY, currentCategory.id, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMutationError(DialogMutationViewModel.UPDATE_CATEGORY, error)
            }
        }
    }

    private fun showDeleteConfirmation() {
        if (category == null) return
        AlertDialog.Builder(requireContext())
            .setTitle("Delete Category")
            .setMessage("Are you sure you want to delete this category?")
            .setPositiveButton("Delete") { _, _ ->
                pendingOperation = DialogMutationViewModel.DELETE_CATEGORY
                deleteCategory()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun deleteCategory() {
        val categoryId = requireArguments().getLong(ARG_CATEGORY_ID)
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.isEnabled = false
        val operation = mutations.deleteCategory(categoryId)
        lifecycleScope.launch {
            try {
                operation.await()
                completeMutation(DialogMutationViewModel.DELETE_CATEGORY, categoryId, true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMutationError(DialogMutationViewModel.DELETE_CATEGORY, error)
            }
        }
    }

    private fun completeMutation(key: String, categoryId: Long, deleted: Boolean) {
        if (!isAdded || dialog == null) return
        mutations.clearOperation(key)
        pendingOperation = null
        parentFragmentManager.setFragmentResult(
            REQUEST_KEY,
            bundleOf(EXTRA_CATEGORY_ID to categoryId, EXTRA_DELETED to deleted)
        )
        dismiss()
    }

    private fun showMutationError(key: String, error: Exception) {
        if (!isAdded || dialog == null) return
        mutations.clearOperation(key)
        pendingOperation = null
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.isEnabled = true
        Toast.makeText(requireContext(), "Unable to save category: ${error.message}", Toast.LENGTH_LONG).show()
    }

    companion object {
        const val REQUEST_KEY = "edit_category_result"
        const val EXTRA_CATEGORY_ID = "category_id"
        const val EXTRA_DELETED = "deleted"
        private const val ARG_CATEGORY_ID = "arg_category_id"
        private const val STATE_PENDING_OPERATION = "pending_operation"

        fun newInstance(categoryId: Long) = EditCategoryDialog().apply {
            arguments = bundleOf(ARG_CATEGORY_ID to categoryId)
        }
    }
}
