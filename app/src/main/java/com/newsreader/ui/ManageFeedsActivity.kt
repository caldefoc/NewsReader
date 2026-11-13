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
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Feed
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.RssSyncWorker
import com.newsreader.ui.dialog.AddFeedDialog
import com.newsreader.ui.dialog.EditFeedDialog
import kotlinx.coroutines.launch

class ManageFeedsActivity : AppCompatActivity() {

    private lateinit var repository: NewsRepository
    private lateinit var adapter: FeedListAdapter
    private var feeds = listOf<Feed>()
    private val observedFeedSyncs = mutableSetOf<Long>()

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

        registerDialogResultListeners()
        savedInstanceState?.getLongArray(STATE_OBSERVED_FEED_SYNCS)?.forEach(::observeFeedSync)
        observeFeeds()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLongArray(STATE_OBSERVED_FEED_SYNCS, observedFeedSyncs.toLongArray())
    }

    private fun registerDialogResultListeners() {
        supportFragmentManager.setFragmentResultListener(AddFeedDialog.REQUEST_KEY, this) { _, result ->
            val feedId = result.getLong(AddFeedDialog.EXTRA_FEED_ID, NO_ID)
            if (feedId == NO_ID) return@setFragmentResultListener
            Toast.makeText(this, "Feed saved. Fetching articles…", Toast.LENGTH_SHORT).show()
            observeFeedSync(feedId)
        }
        supportFragmentManager.setFragmentResultListener(EditFeedDialog.REQUEST_KEY, this) { _, result ->
            val feedId = result.getLong(EditFeedDialog.EXTRA_FEED_ID, NO_ID)
            if (feedId == NO_ID) return@setFragmentResultListener
            if (result.getBoolean(EditFeedDialog.EXTRA_DELETED)) {
                lifecycleScope.launch {
                    repository.getFeedById(feedId)?.let { repository.deleteFeed(it) }
                    Toast.makeText(this@ManageFeedsActivity, "Feed deleted", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "Feed updated", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun observeFeeds() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.getAllFeeds().collect { currentFeeds ->
                    feeds = currentFeeds
                    adapter.notifyDataSetChanged()
                    updateEmptyState()
                }
            }
        }
    }

    private fun observeFeedSync(feedId: Long) {
        if (!observedFeedSyncs.add(feedId)) return
        WorkManager.getInstance(this)
            .getWorkInfosForUniqueWorkLiveData(RssSyncWorker.workNameForFeed(feedId))
            .observe(this) { workInfos ->
                when (workInfos.firstOrNull()?.state) {
                    WorkInfo.State.SUCCEEDED -> Toast.makeText(
                        this,
                        "Feed saved and fetched successfully",
                        Toast.LENGTH_SHORT
                    ).show()
                    WorkInfo.State.FAILED,
                    WorkInfo.State.CANCELLED -> Toast.makeText(
                        this,
                        "Feed saved, but fetching failed",
                        Toast.LENGTH_LONG
                    ).show()
                    else -> Unit
                }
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

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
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
                EditFeedDialog.newInstance(feed.id)
                    .show(supportFragmentManager, "edit_feed")
            }
        }

        override fun getItemCount() = feeds.size
    }

    companion object {
        private const val NO_ID = -1L
        private const val STATE_OBSERVED_FEED_SYNCS = "observed_feed_syncs"
    }
}
