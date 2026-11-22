package com.newsreader.ui.dialog

import android.app.Dialog
import android.content.DialogInterface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.EditText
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.launch
import java.util.UUID

class EditCategoryDialog : DialogFragment() {

    private val mutations: DialogMutationViewModel by activityViewModels()
    private var category: Category? = null
    private var pendingOperation: String? = null
    private var pendingOperationId: UUID? = null
    private var consumingOperationId: UUID? = null
    private var missingEntity = false
    private lateinit var nameEdit: EditText

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_category, null)
        nameEdit = view.findViewById(R.id.categoryName)
        pendingOperation = savedInstanceState?.getString(STATE_PENDING_OPERATION)
        pendingOperationId = savedInstanceState?.getString(STATE_PENDING_OPERATION_ID)
            ?.let(UUID::fromString)
        loadCurrentCategory(populateControls = savedInstanceState == null)

        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.edit_category_title)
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
            isEnabled = category != null && pendingOperationId == null
            setOnClickListener { saveCategory() }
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
    }

    override fun onCancel(dialog: DialogInterface) {
        cancelPendingOperation()
        super.onCancel(dialog)
    }

    private fun loadCurrentCategory(populateControls: Boolean) {
        val categoryId = requireArguments().getLong(ARG_CATEGORY_ID)
        val repository = (requireActivity().application as NewsReaderApplication).repository
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val currentCategory = repository.getCategoryById(categoryId)
                if (currentCategory == null) {
                    missingEntity = true
                    dismissMissingEntity()
                    return@repeatOnLifecycle
                }
                missingEntity = false
                category = currentCategory
                if (populateControls) {
                    nameEdit.setText(currentCategory.name)
                }
                (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)
                    ?.isEnabled = pendingOperationId == null
                resumePendingOperation()
            }
        }
    }

    private fun resumePendingOperation() {
        val operationId = pendingOperationId ?: return
        when (pendingOperation) {
            DialogMutationViewModel.UPDATE_CATEGORY -> if (category != null) saveCategory()
            DialogMutationViewModel.DELETE_CATEGORY -> deleteCategory(operationId)
        }
    }

    private fun saveCategory() {
        val currentCategory = category ?: return
        val name = nameEdit.text.toString()
        if (name.isEmpty()) {
            Toast.makeText(requireContext(), R.string.category_name_required, Toast.LENGTH_SHORT).show()
            return
        }

        val operationId = pendingOperationId ?: UUID.randomUUID().also {
            pendingOperationId = it
            pendingOperation = DialogMutationViewModel.UPDATE_CATEGORY
        }
        if (pendingOperation != DialogMutationViewModel.UPDATE_CATEGORY) return
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        consumeOperation(
            operationId,
            mutations.updateCategory(operationId, currentCategory.copy(name = name)),
            deleted = false
        )
    }

    private fun showDeleteConfirmation() {
        if (category == null) return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.delete_category_title)
            .setMessage(R.string.delete_category_message)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                val operationId = UUID.randomUUID()
                pendingOperationId = operationId
                pendingOperation = DialogMutationViewModel.DELETE_CATEGORY
                deleteCategory(operationId)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun deleteCategory(operationId: UUID) {
        if (pendingOperation != DialogMutationViewModel.DELETE_CATEGORY) return
        val categoryId = requireArguments().getLong(ARG_CATEGORY_ID)
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_NEUTRAL)?.isEnabled = false
        consumeOperation(
            operationId,
            mutations.deleteCategory(operationId, categoryId),
            deleted = true
        )
    }

    private fun consumeOperation(operationId: UUID, operation: Deferred<Unit>, deleted: Boolean) {
        if (consumingOperationId == operationId) return
        consumingOperationId = operationId
        val categoryId = requireArguments().getLong(ARG_CATEGORY_ID)
        lifecycleScope.launchWhenStarted {
            try {
                operation.await()
                completeMutation(operationId, categoryId, deleted)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showMutationError(operationId, error)
            }
        }
    }

    private fun completeMutation(operationId: UUID, categoryId: Long, deleted: Boolean) {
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
            bundleOf(EXTRA_CATEGORY_ID to categoryId, EXTRA_DELETED to deleted)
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
        Toast.makeText(
            requireContext(),
            getString(R.string.category_save_failed, error.message.orEmpty()),
            Toast.LENGTH_LONG
        ).show()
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
        const val REQUEST_KEY = "edit_category_result"
        const val EXTRA_CATEGORY_ID = "category_id"
        const val EXTRA_DELETED = "deleted"
        private const val ARG_CATEGORY_ID = "arg_category_id"
        private const val STATE_PENDING_OPERATION = "pending_operation"
        private const val STATE_PENDING_OPERATION_ID = "pending_operation_id"

        fun newInstance(categoryId: Long) = EditCategoryDialog().apply {
            arguments = bundleOf(ARG_CATEGORY_ID to categoryId)
        }
    }
}
