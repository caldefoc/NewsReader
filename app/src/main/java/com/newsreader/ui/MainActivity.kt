package com.newsreader.ui

import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.chip.Chip
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.data.model.Feed
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.service.RssSyncService
import com.newsreader.ui.adapter.ArticleAdapter
import com.newsreader.ui.main.ArticleListUiState
import com.newsreader.ui.main.ArticleListViewModel
import com.newsreader.ui.main.ArticleQuery
import com.newsreader.service.SyncTrigger
import com.newsreader.util.NetworkStatus
import com.newsreader.work.SyncScheduler
import com.newsreader.work.UpdateOnStartGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var articleAdapter: ArticleAdapter
    private lateinit var articleListViewModel: ArticleListViewModel
    private lateinit var repository: com.newsreader.data.repository.NewsRepository

    private val feedMap = mutableMapOf<Long, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Apply dark mode BEFORE super.onCreate()
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val darkMode = prefs.getBoolean("dark_mode", false)
        android.util.Log.d("MainActivity", "onCreate - Dark mode from prefs: $darkMode")
        
        val nightMode = if (darkMode) {
            AppCompatDelegate.MODE_NIGHT_YES
        } else {
            AppCompatDelegate.MODE_NIGHT_NO
        }
        delegate.localNightMode = nightMode
        
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applyEdgeToEdge(R.id.root, R.id.appBarLayout)
        updateOfflineStatus()
        
        repository = (application as NewsReaderApplication).repository

        // "Update on start" is a user-visible switch, so it has to cause a fetch. It is claimed once per
        // process rather than once per onCreate, because rotation recreates this Activity, and the work
        // runs through WorkManager so it survives the screen being closed again straight afterwards.
        val settings = SettingsRepository(this)
        val syncScheduler = SyncScheduler(applicationContext, settings)
        syncScheduler.reconcileOnLaunch()
        if (savedInstanceState == null && settings.updateOnStart && UpdateOnStartGate.claim()) {
            syncScheduler.trigger(SyncTrigger.STARTUP)
        }
        articleListViewModel = ViewModelProvider(
            this,
            object : AbstractSavedStateViewModelFactory(this@MainActivity, null) {
                override fun <T : ViewModel> create(
                    key: String,
                    modelClass: Class<T>,
                    handle: SavedStateHandle
                ): T {
                    require(modelClass.isAssignableFrom(ArticleListViewModel::class.java))
                    @Suppress("UNCHECKED_CAST")
                    return ArticleListViewModel(repository, handle) as T
                }
            }
        )[ArticleListViewModel::class.java]
        if (savedInstanceState == null) applyNotificationSource(intent)

        setupToolbar()
        setupDrawer()
        setupRecyclerView()
        setupFeedCategorySpinner()
        setupFilters()
        setupFab()
        restoreSourceSubtitle()
        observeArticles()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (applyNotificationSource(intent)) {
            findViewById<Chip>(R.id.filterAll).isChecked = true
            restoreSourceSubtitle()
        }
    }

    private fun applyNotificationSource(intent: Intent): Boolean {
        val ids = intent.getLongArrayExtra(EXTRA_NOTIFICATION_FEED_IDS) ?: return false
        if (ids.isEmpty() || ids.any { it <= 0L }) return false
        val distinct = ids.distinct()
        articleListViewModel.setSource(
            if (distinct.size == 1) ArticleQuery.Source.Feed(distinct.single())
            else ArticleQuery.Source.Feeds(distinct)
        )
        articleListViewModel.setFilter(ArticleQuery.Filter.ALL)
        return true
    }

    private fun setupToolbar() {
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(false)
        supportActionBar?.subtitle = getString(R.string.all_feeds)
        // supportActionBar?.setHomeAsUpIndicator(R.drawable.ic_menu)
        
        // drawerLayout = findViewById(R.id.drawerLayout)
        // toolbar.setNavigationOnClickListener {
        //     drawerLayout.openDrawer(navigationView)
        // }
    }

    private fun setupDrawer() {
        // Temporarily disabled - NavigationView causing inflation crashes
        // TODO: Fix NavigationView theme issue
        /*
        navigationView = findViewById(R.id.navigationView)
        
        // Add header programmatically to avoid inflation issues
        val headerView = layoutInflater.inflate(R.layout.nav_header, navigationView, false)
        navigationView.addHeaderView(headerView)
        
        navigationView.setNavigationItemSelectedListener { menuItem ->
            handleNavigationItemSelected(menuItem.itemId)
            true
        }
        
        lifecycleScope.launch {
            repository.getAllFeeds().collectLatest { feeds ->
                feeds.forEach { feed ->
                    feedMap[feed.id] = feed.getEffectiveDisplayName()
                }
                updateNavigationMenu()
            }
        }
        */
    }

    private fun updateNavigationMenu() {
        // Disabled - NavigationView temporarily removed
        /*
        val menu = navigationView.menu
        menu.removeGroup(R.id.categoriesGroup)
        menu.removeGroup(R.id.feedsGroup)
        
        lifecycleScope.launch {
            val categories = repository.getAllCategoriesSync()
            val feeds = repository.getAllFeedsSync()
            
            if (categories.isNotEmpty()) {
                categories.forEach { category ->
                    menu.add(R.id.categoriesGroup, category.id.toInt(), Menu.NONE, category.name)
                        .setIcon(android.R.drawable.ic_menu_sort_by_size)
                }
            } else {
                feeds.forEach { feed ->
                    menu.add(R.id.feedsGroup, feed.id.toInt(), Menu.NONE, feed.name)
                        .setIcon(android.R.drawable.ic_menu_view)
                }
            }
        }
        */
    }

    private fun handleNavigationItemSelected(itemId: Int) {
        when (itemId) {
            R.id.navAllArticles -> {
                articleListViewModel.setSource(ArticleQuery.Source.All)
                articleListViewModel.setFilter(ArticleQuery.Filter.ALL)
                supportActionBar?.subtitle = getString(R.string.all_feeds)
                // drawerLayout.closeDrawers()
            }
            R.id.navUnread -> {
                articleListViewModel.setSource(ArticleQuery.Source.All)
                articleListViewModel.setFilter(ArticleQuery.Filter.UNREAD)
                supportActionBar?.subtitle = getString(R.string.all_feeds)
                // drawerLayout.closeDrawers()
            }
            R.id.navFavorites -> {
                articleListViewModel.setSource(ArticleQuery.Source.All)
                articleListViewModel.setFilter(ArticleQuery.Filter.FAVORITES)
                supportActionBar?.subtitle = getString(R.string.all_feeds)
                // drawerLayout.closeDrawers()
            }
            else -> {
                lifecycleScope.launch {
                    val category = repository.getCategoryById(itemId.toLong())
                    val feed = repository.getFeedById(itemId.toLong())

                    when {
                        category != null -> selectSource(
                            ArticleQuery.Source.Category(category.id),
                            category.name
                        )
                        feed != null -> selectSource(
                            ArticleQuery.Source.Feed(feed.id),
                            feed.getEffectiveDisplayName()
                        )
                    }

                    // drawerLayout.closeDrawers()
                }
            }
        }
    }

    private fun setupRecyclerView() {
        val recyclerView = findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.articlesRecyclerView)
        val swipeRefreshLayout = findViewById<SwipeRefreshLayout>(R.id.swipeRefreshLayout)

        articleAdapter = ArticleAdapter(
            onItemClick = { article ->
                openArticleDetail(article)
            },
            onFavoriteClick = { article ->
                lifecycleScope.launch {
                    val newFavoriteStatus = !article.isFavorite
                    repository.updateFavoriteStatus(article.id, newFavoriteStatus)
                    val message = if (newFavoriteStatus) "Added to favorites" else "Removed from favorites"
                    android.widget.Toast.makeText(this@MainActivity, message, android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            feedMap = feedMap
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = articleAdapter

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.getAllFeeds().collect { feeds ->
                    feedMap.clear()
                    feeds.forEach { feed ->
                        feedMap[feed.id] = feed.getEffectiveDisplayName()
                    }
                    articleAdapter.notifyDataSetChanged()
                    renderSyncStatus(feeds)
                }
            }
        }

        swipeRefreshLayout.setOnRefreshListener {
            lifecycleScope.launch {
                // Failures now come back as a SyncResult instead of an exception. Nothing here may be
                // allowed to reach the main thread uncaught, and the spinner has to stop either way.
                try {
                    val result = RssSyncService.syncAllFeeds(this@MainActivity, repository, SyncTrigger.MANUAL)
                    if (result.userVisibleError != null || result.wasDeferred) {
                        android.widget.Toast.makeText(
                            this@MainActivity,
                            result.userVisibleError
                                ?: "No connection available, syncing was skipped",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.e("MainActivity", "Refresh crashed", error)
                    android.widget.Toast.makeText(this@MainActivity, "Refresh failed", android.widget.Toast.LENGTH_SHORT).show()
                } finally {
                    swipeRefreshLayout.isRefreshing = false
                }
            }
        }
    }

    /**
     * One honest line about syncing. It prefers a failure over a timestamp because a stale "updated 3
     * hours ago" next to a feed that has been erroring since then is actively misleading.
     */
    private fun renderSyncStatus(feeds: List<Feed>) {
        val status = findViewById<TextView>(R.id.syncStatusText)
        status.text = syncStatusLine(feeds)
        status.visibility = if (status.text.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private fun setupFeedCategorySpinner() {
        val feedSelectorButton = findViewById<android.widget.ImageButton>(R.id.feedSelectorButton)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.getAllFeeds().collect { feeds ->
                    val categories = repository.getAllCategoriesSync()

                    feedSelectorButton.setOnClickListener { view ->
                        val popup = android.widget.PopupMenu(this@MainActivity, view)

                        popup.menu.add(0, -1, 0, getString(R.string.all_feeds))
                            .setOnMenuItemClickListener {
                                selectSource(ArticleQuery.Source.All, getString(R.string.all_feeds))
                                true
                            }

                        var menuPosition = 1
                        categories.forEachIndexed { catIndex, category ->
                            val categoryItem = popup.menu.add(1, catIndex, menuPosition++, "▼ ${category.name}")
                            categoryItem.setOnMenuItemClickListener {
                                selectSource(ArticleQuery.Source.Category(category.id), category.name)
                                true
                            }

                            val categoryFeeds = feeds.filter { it.categoryId == category.id }
                            categoryFeeds.forEach { feed ->
                                val feedItem = popup.menu.add(2, 1000 + feed.id.toInt(), menuPosition++, "    • ${feed.getEffectiveDisplayName()}")
                                feedItem.setOnMenuItemClickListener {
                                    selectSource(
                                        ArticleQuery.Source.Feed(feed.id),
                                        feed.getEffectiveDisplayName()
                                    )
                                    true
                                }
                            }
                        }

                        val uncategorizedFeeds = feeds.filter { it.categoryId == null }
                        if (uncategorizedFeeds.isNotEmpty()) {
                            popup.menu.add(3, -2, menuPosition++, "▼ ${getString(R.string.uncategorized)}")
                                .setOnMenuItemClickListener {
                                    selectSource(
                                        ArticleQuery.Source.Uncategorized,
                                        getString(R.string.uncategorized)
                                    )
                                    true
                                }
                            uncategorizedFeeds.forEach { feed ->
                                val feedItem = popup.menu.add(4, 2000 + feed.id.toInt(), menuPosition++, "    • ${feed.getEffectiveDisplayName()}")
                                feedItem.setOnMenuItemClickListener {
                                    selectSource(
                                        ArticleQuery.Source.Feed(feed.id),
                                        feed.getEffectiveDisplayName()
                                    )
                                    true
                                }
                            }
                        }

                        popup.show()
                    }
                }
            }
        }
    }

    private fun setupFilters() {
        val filterAll = findViewById<Chip>(R.id.filterAll)
        val filterUnread = findViewById<Chip>(R.id.filterUnread)
        val filterFavorites = findViewById<Chip>(R.id.filterFavorites)
        val filterNewest = findViewById<Chip>(R.id.filterNewest)
        val filterOldest = findViewById<Chip>(R.id.filterOldest)
        val restoredQuery = articleListViewModel.query.value

        when (restoredQuery.filter) {
            ArticleQuery.Filter.ALL -> filterAll.isChecked = true
            ArticleQuery.Filter.UNREAD -> filterUnread.isChecked = true
            ArticleQuery.Filter.FAVORITES -> filterFavorites.isChecked = true
        }
        if (restoredQuery.newestFirst) {
            filterNewest.isChecked = true
        } else {
            filterOldest.isChecked = true
        }

        filterAll.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) articleListViewModel.setFilter(ArticleQuery.Filter.ALL)
        }
        filterUnread.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) articleListViewModel.setFilter(ArticleQuery.Filter.UNREAD)
        }
        filterFavorites.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) articleListViewModel.setFilter(ArticleQuery.Filter.FAVORITES)
        }
        filterNewest.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) articleListViewModel.setNewestFirst(true)
        }
        filterOldest.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) articleListViewModel.setNewestFirst(false)
        }
    }

    private fun setupFab() {
        val addFeedListener = View.OnClickListener {
            val dialog = com.newsreader.ui.dialog.AddFeedDialog()
            dialog.show(supportFragmentManager, "AddFeedDialog")
        }
        findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fabAddFeed)
            .setOnClickListener(addFeedListener)
        findViewById<View>(R.id.emptyStateAction).setOnClickListener(addFeedListener)
    }

    private fun selectSource(source: ArticleQuery.Source, title: String) {
        articleListViewModel.setSource(source)
        supportActionBar?.subtitle = title
    }

    private fun restoreSourceSubtitle() {
        val source = articleListViewModel.query.value.source
        when (source) {
            ArticleQuery.Source.All -> supportActionBar?.subtitle = getString(R.string.all_feeds)
            ArticleQuery.Source.Uncategorized -> {
                supportActionBar?.subtitle = getString(R.string.uncategorized)
            }
            is ArticleQuery.Source.Feeds -> supportActionBar?.subtitle = "Updated feeds"
            is ArticleQuery.Source.Feed -> lifecycleScope.launch {
                val title = repository.getFeedById(source.id)?.getEffectiveDisplayName()
                    ?: getString(R.string.feeds)
                if (articleListViewModel.query.value.source == source) {
                    supportActionBar?.subtitle = title
                }
            }
            is ArticleQuery.Source.Category -> lifecycleScope.launch {
                val title = repository.getCategoryById(source.id)?.name
                    ?: getString(R.string.categories)
                if (articleListViewModel.query.value.source == source) {
                    supportActionBar?.subtitle = title
                }
            }
        }
    }

    private fun observeArticles() {
        val emptyText = findViewById<TextView>(R.id.emptyStateText)
        val emptyAction = findViewById<View>(R.id.emptyStateAction)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                articleListViewModel.uiState.collectLatest { state ->
                    when (state) {
                        ArticleListUiState.Loading -> {
                            emptyText.setText(R.string.loading)
                            emptyText.visibility = View.VISIBLE
                            emptyAction.visibility = View.GONE
                        }
                        ArticleListUiState.Empty -> {
                            articleAdapter.submitList(emptyList())
                            emptyText.visibility = View.VISIBLE
                            emptyAction.visibility = View.VISIBLE
                            emptyText.setText(
                                if (repository.getAllFeedsSync().isEmpty()) {
                                    R.string.no_feeds
                                } else {
                                    R.string.no_articles
                                }
                            )
                        }
                        is ArticleListUiState.Content -> {
                            articleAdapter.submitList(state.articles)
                            emptyText.visibility = View.GONE
                            emptyAction.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun openArticleDetail(article: Article) {
        val intent = Intent(this, ArticleDetailActivity::class.java)
        intent.putExtra("article_id", article.id)
        startActivity(intent)
        
        // Mark as read
        lifecycleScope.launch {
            repository.updateReadStatus(article.id, true)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.menu_refresh -> {
                refreshFeeds()
                true
            }
            R.id.menu_settings -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                true
            }
            R.id.menu_about -> {
                startActivity(Intent(this, AboutActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    /**
     * The overflow equivalent of the pull-to-refresh gesture. Both run the fetch inline under
     * [SyncTrigger.MANUAL] rather than enqueueing work: the user is looking at the screen, so the result
     * belongs to this coroutine, and neither path touches the periodic schedule — which is the property
     * the scheduler exists to guarantee.
     */
    private fun refreshFeeds() {
        lifecycleScope.launch {
            try {
                val result = RssSyncService.syncAllFeeds(this@MainActivity, repository, SyncTrigger.MANUAL)
                if (result.userVisibleError != null || result.wasDeferred) {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        result.userVisibleError ?: "No connection available, syncing was skipped",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.e("MainActivity", "Refresh crashed", error)
                android.widget.Toast.makeText(this@MainActivity, "Refresh failed", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    
    override fun onResume() {
        super.onResume()
        updateOfflineStatus()
        updateNavigationMenu()
    }

    /**
     * The list already reads only from the local database, so the honest thing to show offline is a
     * label saying so rather than an empty or error screen.
     */
    private fun updateOfflineStatus() {
        val offline = !NetworkStatus.isOnline(this)
        findViewById<TextView>(R.id.offlineStatusText)?.visibility =
            if (offline) View.VISIBLE else View.GONE
    }

    companion object {
        const val EXTRA_NOTIFICATION_FEED_IDS = "notification_feed_ids"

        /**
         * The text of the main screen's sync status line, or `null` when there is nothing honest to say.
         *
         * Split out of [renderSyncStatus] because of the empty database. A freshly installed app has no
         * feeds at all, and `List.maxOf` throws `NoSuchElementException` on an empty list — which is
         * exactly how the first real-device launch of Stage 3 died, before a single feed had been added.
         * The suite missed it because every test that touches the UI provides data; `maxOfOrNull` is the
         * fix and `MainActivitySyncStatusTest` is what keeps it fixed.
         */
        internal fun syncStatusLine(feeds: List<Feed>): CharSequence? {
            val failing = feeds.count { !it.lastSyncError.isNullOrBlank() }
            if (failing > 0) {
                val first = feeds.first { !it.lastSyncError.isNullOrBlank() }
                return if (failing == 1) {
                    "${first.getEffectiveDisplayName()}: ${first.lastSyncError}"
                } else {
                    "$failing feeds could not be synced. See Manage Feeds."
                }
            }
            val lastSuccess = feeds.maxOfOrNull { it.lastUpdateTime } ?: 0L
            if (lastSuccess <= 0L) return null
            return "Updated " + DateUtils.getRelativeTimeSpanString(
                lastSuccess,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            )
        }
    }
}
