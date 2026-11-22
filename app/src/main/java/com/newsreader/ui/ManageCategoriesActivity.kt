package com.newsreader.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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

class ManageCategoriesActivity : AppCompatActivity() {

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
        applyEdgeToEdge(R.id.root, R.id.appBarLayout)

        repository = (application as NewsReaderApplication).repository

        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.manage_categories_title)

        val recyclerView = findViewById<RecyclerView>(R.id.listRecyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = CategoryListAdapter()
        recyclerView.adapter = adapter

        findViewById<FloatingActionButton>(R.id.fabAdd).apply {
            contentDescription = getString(R.string.add_category)
            setOnClickListener {
                AddCategoryDialog().show(supportFragmentManager, "add_category")
            }
        }

        registerDialogResultListeners()
        observeCategories()
    }

    private fun registerDialogResultListeners() {
        supportFragmentManager.setFragmentResultListener(AddCategoryDialog.REQUEST_KEY, this) { _, result ->
            val categoryId = result.getLong(AddCategoryDialog.EXTRA_CATEGORY_ID, NO_ID)
            if (categoryId != NO_ID) {
                Toast.makeText(this, R.string.category_added, Toast.LENGTH_SHORT).show()
            }
        }
        supportFragmentManager.setFragmentResultListener(EditCategoryDialog.REQUEST_KEY, this) { _, result ->
            val categoryId = result.getLong(EditCategoryDialog.EXTRA_CATEGORY_ID, NO_ID)
            if (categoryId == NO_ID) return@setFragmentResultListener
            if (result.getBoolean(EditCategoryDialog.EXTRA_DELETED)) {
                Toast.makeText(this, R.string.category_deleted, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.category_updated, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun observeCategories() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.getAllCategories().collect { currentCategories ->
                    categories = currentCategories
                    adapter.notifyDataSetChanged()
                    updateEmptyState()
                }
            }
        }
    }

    private fun updateEmptyState() {
        val emptyText = findViewById<TextView>(R.id.emptyText)
        if (categories.isEmpty()) {
            emptyText.visibility = View.VISIBLE
            emptyText.setText(R.string.categories_empty)
        } else {
            emptyText.visibility = View.GONE
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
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
            holder.itemView.contentDescription = holder.itemView.context.getString(
                R.string.category_row_description,
                category.name
            )
            holder.itemView.setOnClickListener {
                EditCategoryDialog.newInstance(category.id)
                    .show(supportFragmentManager, "edit_category")
            }
        }

        override fun getItemCount() = categories.size
    }

    companion object {
        private const val NO_ID = -1L
    }
}
