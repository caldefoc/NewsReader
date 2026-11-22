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
import com.newsreader.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import java.util.UUID

class AddCategoryDialog : DialogFragment() {

    private val mutations: DialogMutationViewModel by activityViewModels()
    private lateinit var nameEdit: EditText
    private var pendingOperationId: UUID? = null
    private var consumingOperationId: UUID? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_add_category, null)
        nameEdit = view.findViewById(R.id.categoryName)
        pendingOperationId = savedInstanceState?.getString(STATE_PENDING_OPERATION_ID)
            ?.let(UUID::fromString)

        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.add_category_title)
            .setView(view)
            .setPositiveButton(R.string.action_add, null)
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                cancelPendingOperation()
                dismiss()
            }
            .create()
    }

    override fun onStart() {
        super.onStart()
        // Resize the dialog window around the IME: with targetSdk 36 the platform no longer does
        // this implicitly, and the name/URL fields sit at the top of a wrapped-height dialog.
        dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.apply {
            isEnabled = pendingOperationId == null
            setOnClickListener { saveCategory() }
        }
        pendingOperationId?.let(::resumeCategorySave)
    }

    override fun onResume() {
        super.onResume()
        pendingOperationId?.let(::resumeCategorySave)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingOperationId?.let { outState.putString(STATE_PENDING_OPERATION_ID, it.toString()) }
    }

    override fun onCancel(dialog: DialogInterface) {
        cancelPendingOperation()
        super.onCancel(dialog)
    }

    private fun saveCategory() {
        pendingOperationId?.let {
            resumeCategorySave(it)
            return
        }
        val name = nameEdit.text.toString()
        if (name.isEmpty()) {
            Toast.makeText(requireContext(), R.string.category_name_required, Toast.LENGTH_SHORT).show()
            return
        }

        val operationId = UUID.randomUUID()
        pendingOperationId = operationId
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = false
        resumeCategorySave(operationId)
    }

    private fun resumeCategorySave(operationId: UUID) {
        val name = nameEdit.text.toString()
        if (name.isEmpty()) return
        consumeOperation(operationId, mutations.addCategory(operationId, name))
    }

    private fun consumeOperation(operationId: UUID, operation: Deferred<Long>) {
        if (consumingOperationId == operationId) return
        consumingOperationId = operationId
        lifecycleScope.launchWhenStarted {
            try {
                val categoryId = operation.await()
                completeSave(operationId, categoryId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                showSaveError(operationId, error)
            }
        }
    }

    private fun completeSave(operationId: UUID, categoryId: Long) {
        if (!canConsumeResult(operationId)) {
            if (pendingOperationId == operationId) consumingOperationId = null
            return
        }
        mutations.clearOperation(operationId)
        pendingOperationId = null
        consumingOperationId = null
        parentFragmentManager.setFragmentResult(
            REQUEST_KEY,
            bundleOf(EXTRA_CATEGORY_ID to categoryId)
        )
        dismiss()
    }

    private fun showSaveError(operationId: UUID, error: Exception) {
        if (!canConsumeResult(operationId)) {
            if (pendingOperationId == operationId) consumingOperationId = null
            return
        }
        mutations.clearOperation(operationId)
        pendingOperationId = null
        consumingOperationId = null
        (dialog as? AlertDialog)?.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = true
        Toast.makeText(
            requireContext(),
            getString(R.string.category_save_failed, error.message.orEmpty()),
            Toast.LENGTH_LONG
        ).show()
    }

    private fun canConsumeResult(operationId: UUID): Boolean =
        pendingOperationId == operationId && isAdded && dialog != null &&
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            !parentFragmentManager.isStateSaved

    private fun cancelPendingOperation() {
        pendingOperationId?.let(mutations::cancelOperation)
        pendingOperationId = null
        consumingOperationId = null
    }

    companion object {
        const val REQUEST_KEY = "add_category_result"
        const val EXTRA_CATEGORY_ID = "category_id"
        private const val STATE_PENDING_OPERATION_ID = "pending_operation_id"
    }
}
