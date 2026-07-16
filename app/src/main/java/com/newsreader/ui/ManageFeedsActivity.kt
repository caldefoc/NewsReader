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
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.ui.dialog.AddFeedDialog
import com.newsreader.ui.dialog.EditFeedDialog
import kotlinx.coroutines.launch

class ManageFeedsActivity : AppCompatActivity(),
    EditFeedDialog.OnFeedUpdatedListener {

    private lateinit var repository: NewsRepository
    private lateinit var adapter: FeedListAdapter
    private var feeds = listOf<Feed>()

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
        supportActionBar?.title = "Manage Feeds"

        val recyclerView = findViewById<RecyclerView>(R.id.listRecyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = FeedListAdapter()
        recyclerView.adapter = adapter

        findViewById<FloatingActionButton>(R.id.fabAdd).setOnClickListener {
            AddFeedDialog().show(supportFragmentManager, "add_feed")
        }

        loadFeeds()
    }

    private fun loadFeeds() {
        lifecycleScope.launch {
            feeds = repository.getAllFeedsSync()
            adapter.notifyDataSetChanged()
            updateEmptyState()
        }
    }

    private fun updateEmptyState() {
        val emptyText = findViewById<TextView>(R.id.emptyText)
        if (feeds.isEmpty()) {
            emptyText.visibility = View.VISIBLE
            emptyText.text = "No feeds yet.\nTap + to add one."
        } else {
            emptyText.visibility = View.GONE
        }
    }

    override fun onFeedUpdated(feed: Feed) {
        lifecycleScope.launch {
            repository.updateFeed(feed)
            loadFeeds()
            Toast.makeText(this@ManageFeedsActivity, "Feed updated", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onFeedDeleted(feed: Feed) {
        lifecycleScope.launch {
            repository.deleteFeed(feed)
            loadFeeds()
            Toast.makeText(this@ManageFeedsActivity, "Feed deleted", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onResume() {
        super.onResume()
        loadFeeds()
    }

    inner class FeedListAdapter : RecyclerView.Adapter<FeedListAdapter.FeedViewHolder>() {

        inner class FeedViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.itemTitle)
            val subtitle: TextView = view.findViewById(R.id.itemSubtitle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FeedViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_manage_list, parent, false)
            return FeedViewHolder(view)
        }

        override fun onBindViewHolder(holder: FeedViewHolder, position: Int) {
            val feed = feeds[position]
            holder.title.text = feed.getEffectiveDisplayName()
            holder.subtitle.text = feed.url
            holder.subtitle.visibility = View.VISIBLE
            holder.itemView.setOnClickListener {
                EditFeedDialog(feed, this@ManageFeedsActivity)
                    .show(supportFragmentManager, "edit_feed")
            }
        }

        override fun getItemCount() = feeds.size
    }
}
