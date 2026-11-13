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
import com.newsreader.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class AddCategoryDialog : DialogFragment() {

    private val mutations: DialogMutationViewModel by activityViewModels()
    private lateinit var nameEdit: EditText
    private var pendingOperation: String? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_category, null)
        nameEdit = view.findViewById(R.id.categoryName)
        pendingOperation = savedInstanceState?.getString(STATE_PENDING_OPERATION)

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
        if (pendingOperation == DialogMutationViewModel.ADD_CATEGORY) {
            saveCategory()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingOperation?.let { outState.putString(STATE_PENDING_OPERATION, it) }
    }

    private fun saveCategory() {
        val name = nameEdit.text.toString()
        if (name.isEmpty()) {
            Toast.makeText(requireContext(), "Please enter a category name", Toast.LENGTH_SHORT).show()
            return
        }

        val saveButton = (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
        saveButton?.isEnabled = false
        pendingOperation = DialogMutationViewModel.ADD_CATEGORY
        val operation = mutations.addCategory(name)
        lifecycleScope.launch {
            try {
                val categoryId = operation.await()
                if (!isAdded || dialog == null) return@launch
                mutations.clearOperation(DialogMutationViewModel.ADD_CATEGORY)
                pendingOperation = null
                parentFragmentManager.setFragmentResult(
                    REQUEST_KEY,
                    bundleOf(EXTRA_CATEGORY_ID to categoryId)
                )
                dismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (!isAdded || dialog == null) return@launch
                mutations.clearOperation(DialogMutationViewModel.ADD_CATEGORY)
                pendingOperation = null
                saveButton?.isEnabled = true
                Toast.makeText(
                    requireContext(),
                    "Unable to save category: ${error.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    companion object {
        const val REQUEST_KEY = "add_category_result"
        const val EXTRA_CATEGORY_ID = "category_id"
        private const val STATE_PENDING_OPERATION = "pending_operation"
    }
}
