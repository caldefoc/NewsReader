package com.newsreader.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Category
import com.newsreader.data.repository.NewsRepository
import com.newsreader.ui.dialog.AddCategoryDialog
import com.newsreader.ui.dialog.EditCategoryDialog
import kotlinx.coroutines.launch

class ManageCategoriesActivity : AppCompatActivity(),
    AddCategoryDialog.OnCategoryAddedListener,
    EditCategoryDialog.OnCategoryUpdatedListener {

    private lateinit var repository: NewsRepository
    private lateinit var adapter: CategoryListAdapter
    private var categories = listOf<Category>()

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val darkMode = prefs.getBoolean("dark_mode", false)
        delegate.localNightMode = if (darkMode) AppCompatDelegate.MODE_NIGHT_YES
        else AppCompatDelegate.MODE_NIGHT_NO

        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_manage_list)

        repository = (application as NewsReaderApplication).repository

        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Manage Categories"

        val recyclerView = findViewById<RecyclerView>(R.id.listRecyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = CategoryListAdapter()
        recyclerView.adapter = adapter

        findViewById<FloatingActionButton>(R.id.fabAdd).setOnClickListener {
            AddCategoryDialog(this@ManageCategoriesActivity)
                .show(supportFragmentManager, "add_category")
        }

        loadCategories()
    }

    private fun loadCategories() {
        lifecycleScope.launch {
            categories = repository.getAllCategoriesSync()
            adapter.notifyDataSetChanged()
            updateEmptyState()
        }
    }

    private fun updateEmptyState() {
        val emptyText = findViewById<TextView>(R.id.emptyText)
        if (categories.isEmpty()) {
            emptyText.visibility = View.VISIBLE
            emptyText.text = "No categories yet.\nTap + to add one."
        } else {
            emptyText.visibility = View.GONE
        }
    }

    override fun onCategoryAdded(category: Category) {
        lifecycleScope.launch {
            repository.insertCategory(category)
            loadCategories()
            Toast.makeText(this@ManageCategoriesActivity, "Category added", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCategoryUpdated(category: Category) {
        lifecycleScope.launch {
            repository.updateCategory(category)
            loadCategories()
            Toast.makeText(this@ManageCategoriesActivity, "Category updated", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCategoryDeleted(category: Category) {
        lifecycleScope.launch {
            repository.deleteCategory(category)
            loadCategories()
            Toast.makeText(this@ManageCategoriesActivity, "Category deleted", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onResume() {
        super.onResume()
        loadCategories()
    }

    inner class CategoryListAdapter : RecyclerView.Adapter<CategoryListAdapter.CategoryViewHolder>() {

        inner class CategoryViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.itemTitle)
            val subtitle: TextView = view.findViewById(R.id.itemSubtitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CategoryViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_manage_list, parent, false)
            return CategoryViewHolder(view)
        }

        override fun onBindViewHolder(holder: CategoryViewHolder, position: Int) {
            val category = categories[position]
            holder.title.text = category.name
            holder.subtitle.visibility = View.GONE
            holder.itemView.setOnClickListener {
                EditCategoryDialog(category, this@ManageCategoriesActivity)
                    .show(supportFragmentManager, "edit_category")
            }
        }

        override fun getItemCount() = categories.size
    }
}
