package com.newsreader.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import com.newsreader.R
import com.newsreader.data.model.Category

class EditCategoryDialog(
    private val category: Category,
    private val listener: OnCategoryUpdatedListener
) : DialogFragment() {
    
    interface OnCategoryUpdatedListener {
        fun onCategoryUpdated(category: Category)
        fun onCategoryDeleted(category: Category) {}
    }
    
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_add_category, null)
        val nameEdit = view.findViewById<EditText>(R.id.categoryName)
        
        nameEdit.setText(category.name)
        
        return AlertDialog.Builder(requireContext())
            .setTitle("Edit Category")
            .setView(view)
            .setPositiveButton("Save") { _, _ ->
                val name = nameEdit.text.toString()
                if (name.isNotEmpty()) {
                    listener.onCategoryUpdated(category.copy(name = name))
                }
            }
            .setNegativeButton("Delete") { _, _ ->
                AlertDialog.Builder(requireContext())
                    .setTitle("Delete Category")
                    .setMessage("Are you sure you want to delete this category?")
                    .setPositiveButton("Delete") { _, _ ->
                        listener.onCategoryDeleted(category)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNeutralButton("Cancel", null)
            .create()
    }
}
