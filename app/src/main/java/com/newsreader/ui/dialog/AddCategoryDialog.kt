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

class AddCategoryDialog(
    private val listener: OnCategoryAddedListener
) : DialogFragment() {
    
    interface OnCategoryAddedListener {
        fun onCategoryAdded(category: Category)
    }
    
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_add_category, null)
        val nameEdit = view.findViewById<EditText>(R.id.categoryName)
        
        return AlertDialog.Builder(requireContext())
            .setTitle("Add Category")
            .setView(view)
            .setPositiveButton("Add") { _, _ ->
                val name = nameEdit.text.toString()
                if (name.isNotEmpty()) {
                    listener.onCategoryAdded(Category(name = name))
                }
            }
            .setNegativeButton("Cancel", null)
            .create()
    }
}
