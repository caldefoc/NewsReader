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
import com.newsreader.ui.dialog.AddFeedDialog
import com.newsreader.ui.dialog.EditFeedDialog
import kotlinx.coroutines.launch
import java.util.UUID

class ManageFeedsActivity : AppCompatActivity() {

    private lateinit var repository: NewsRepository
    private lateinit var adapter: FeedListAdapter
    private var feeds = listOf<Feed>()
    private val observedFeedSyncs = mutableSetOf<String>()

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
        supportActionBar?.title = getString(R.string.manage_feeds_title)

        val recyclerView = findViewById<RecyclerView>(R.id.listRecyclerView)
        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = FeedListAdapter()
        recyclerView.adapter = adapter

        findViewById<FloatingActionButton>(R.id.fabAdd).apply {
            contentDescription = getString(R.string.add_feed)
            setOnClickListener {
                AddFeedDialog().show(supportFragmentManager, "add_feed")
            }
        }

        registerDialogResultListeners()
        savedInstanceState?.getStringArray(STATE_OBSERVED_FEED_SYNCS)
            ?.map(UUID::fromString)
            ?.forEach(::observeFeedSync)
        observeFeeds()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArray(STATE_OBSERVED_FEED_SYNCS, observedFeedSyncs.toTypedArray())
    }

    private fun registerDialogResultListeners() {
        supportFragmentManager.setFragmentResultListener(AddFeedDialog.REQUEST_KEY, this) { _, result ->
            val feedId = result.getLong(AddFeedDialog.EXTRA_FEED_ID, NO_ID)
            val workId = result.getString(AddFeedDialog.EXTRA_WORK_ID)?.let(UUID::fromString)
            if (feedId == NO_ID || workId == null) return@setFragmentResultListener
            Toast.makeText(this, R.string.feed_saved_fetching, Toast.LENGTH_SHORT).show()
            observeFeedSync(workId)
        }
        supportFragmentManager.setFragmentResultListener(EditFeedDialog.REQUEST_KEY, this) { _, result ->
            val feedId = result.getLong(EditFeedDialog.EXTRA_FEED_ID, NO_ID)
            if (feedId == NO_ID) return@setFragmentResultListener
            if (result.getBoolean(EditFeedDialog.EXTRA_DELETED)) {
                Toast.makeText(this, R.string.feed_deleted, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, R.string.feed_updated, Toast.LENGTH_SHORT).show()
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

    private fun observeFeedSync(workId: UUID) {
        if (!observedFeedSyncs.add(workId.toString())) return
        WorkManager.getInstance(this)
            .getWorkInfoByIdLiveData(workId)
            .observe(this) { workInfo ->
                when (workInfo?.state) {
                    WorkInfo.State.SUCCEEDED -> Toast.makeText(
                        this,
                        R.string.feed_fetched_success,
                        Toast.LENGTH_SHORT
                    ).show()
                    WorkInfo.State.FAILED,
                    WorkInfo.State.CANCELLED -> Toast.makeText(
                        this,
                        R.string.feed_fetched_failed,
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
            emptyText.setText(R.string.feeds_empty)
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
            val status: TextView = view.findViewById(R.id.itemStatus)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FeedViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_manage_list, parent, false)
            return FeedViewHolder(view)
        }

        override fun onBindViewHolder(holder: FeedViewHolder, position: Int) {
            val feed = feeds[position]
            val context = holder.itemView.context
            holder.title.text = feed.getEffectiveDisplayName()
            holder.subtitle.text = feed.url
            holder.subtitle.visibility = View.VISIBLE
            // Saving a feed and fetching it are different achievements, so each row states which of the
            // two last happened. A feed whose URL is unreachable still shows as saved, never as broken.
            val error = feed.lastSyncError
            val statusText = when {
                !error.isNullOrBlank() -> context.getString(R.string.feed_save_ok_fetch_failed, error)
                feed.lastUpdateTime > 0L -> context.getString(
                    R.string.feed_fetched_relative,
                    android.text.format.DateUtils.getRelativeTimeSpanString(
                        feed.lastUpdateTime,
                        System.currentTimeMillis(),
                        android.text.format.DateUtils.MINUTE_IN_MILLIS
                    )
                )
                else -> context.getString(R.string.feed_never_fetched)
            }
            holder.status.text = statusText
            holder.status.visibility = View.VISIBLE
            holder.itemView.contentDescription = context.getString(
                R.string.feed_row_description,
                holder.title.text,
                feed.url,
                statusText
            )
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
