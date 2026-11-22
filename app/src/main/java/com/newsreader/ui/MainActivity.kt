package com.newsreader.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.data.model.FeedUnreadCount
import com.newsreader.data.prefs.SettingsRepository
import com.newsreader.data.repository.NewsRepository
import com.newsreader.service.RssSyncService
import com.newsreader.service.SyncTrigger
import com.newsreader.ui.adapter.ArticleAdapter
import com.newsreader.ui.dialog.AddFeedDialog
import com.newsreader.ui.main.ArticleListUiState
import com.newsreader.ui.main.ArticleListViewModel
import com.newsreader.ui.main.ArticleQuery
import com.newsreader.util.NetworkStatus
import com.newsreader.work.SyncScheduler
import com.newsreader.work.UpdateOnStartGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var articleAdapter: ArticleAdapter
    private lateinit var articleListViewModel: ArticleListViewModel
    private lateinit var repository: NewsRepository
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var drawerToggle: ActionBarDrawerToggle
    private lateinit var drawerItems: LinearLayout
    private var searchView: SearchView? = null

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
        setupFilters()
        setupFab()
        restoreSourceSubtitle()
        observeArticles()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (applyNotificationSource(intent)) {
            searchView?.setQuery("", false)
            articleListViewModel.setSearch("")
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
        articleListViewModel.setSearch("")
        return true
    }

    private fun setupToolbar() {
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.subtitle = getString(R.string.all_feeds)
    }

    /**
     * A data-driven drawer. The feed and category rows are rebuilt from the same Room flows the article
     * list uses, so an unread badge can never disagree with the list under it. NavigationView is
     * deliberately avoided: the menu content is data, and every row stays a plain accessible View.
     */
    private fun setupDrawer() {
        drawerLayout = findViewById(R.id.drawerLayout)
        drawerItems = findViewById(R.id.drawerItems)
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        drawerToggle = ActionBarDrawerToggle(
            this,
            drawerLayout,
            toolbar,
            R.string.navigation_open,
            R.string.navigation_close
        )
        drawerLayout.addDrawerListener(drawerToggle)
        drawerToggle.syncState()

        // The drawer panel is a sibling of the inset-handled root, so it has to consume the system
        // bars itself or its top row would sit underneath the status bar on API 35.
        val panel = findViewById<View>(R.id.drawerPanel)
        val baseLeft = panel.paddingLeft
        val baseTop = panel.paddingTop
        val baseRight = panel.paddingRight
        val baseBottom = panel.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(panel) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                left = baseLeft + bars.left,
                top = baseTop + bars.top,
                right = baseRight + bars.right,
                bottom = baseBottom + bars.bottom
            )
            insets
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    repository.getAllFeeds(),
                    repository.getAllCategories(),
                    repository.observeUnreadCountsByFeed()
                ) { feeds, categories, counts -> Triple(feeds, categories, counts) }
                    .collectLatest { (feeds, categories, counts) ->
                        feedMap.clear()
                        feeds.forEach { feedMap[it.id] = feed.getEffectiveDisplayName() }
                        rebuildDrawer(feeds, categories, counts)
                    }
            }
        }
    }

    private fun rebuildDrawer(
        feeds: List<Feed>,
        categories: List<Category>,
        counts: List<FeedUnreadCount>
    ) {
        val unread = counts.associate { it.feedId to it.unreadCount }
        drawerItems.removeAllViews()

        addDrawerRow(getString(R.string.all_articles), 0) {
            selectSource(ArticleQuery.Source.All, ArticleQuery.Filter.ALL, getString(R.string.all_feeds))
        }
        addDrawerRow(getString(R.string.unread), unread.values.sum()) {
            selectSource(ArticleQuery.Source.All, ArticleQuery.Filter.UNREAD, getString(R.string.all_feeds))
        }
        addDrawerRow(getString(R.string.favorites), 0) {
            selectSource(
                ArticleQuery.Source.All,
                ArticleQuery.Filter.FAVORITES,
                getString(R.string.all_feeds)
            )
        }
        addDrawerRow(
            getString(R.string.favorite_feeds),
            feeds.filter { it.isFavorite }.sumOf { unread[it.id] ?: 0 }
        ) {
            selectSource(
                ArticleQuery.Source.FavoriteFeeds,
                ArticleQuery.Filter.ALL,
                getString(R.string.favorite_feeds)
            )
        }

        if (categories.isNotEmpty()) {
            addDrawerSection(getString(R.string.categories))
            categories.forEach { category ->
                val categoryUnread = feeds
                    .filter { it.categoryId == category.id }
                    .sumOf { unread[it.id] ?: 0 }
                addDrawerRow(category.name, categoryUnread) {
                    selectSource(
                        ArticleQuery.Source.Category(category.id),
                        ArticleQuery.Filter.ALL,
                        category.name
                    )
                }
            }
        }

        val uncategorizedFeeds = feeds.filter { it.categoryId == null }
        if (uncategorizedFeeds.isNotEmpty()) {
            addDrawerSection(getString(R.string.uncategorized))
            addDrawerRow(
                getString(R.string.uncategorized),
                uncategorizedFeeds.sumOf { unread[it.id] ?: 0 }
            ) {
                selectSource(
                    ArticleQuery.Source.Uncategorized,
                    ArticleQuery.Filter.ALL,
                    getString(R.string.uncategorized)
                )
            }
            uncategorizedFeeds.forEach { feed -> addFeedRow(feed, unread[feed.id] ?: 0) }
        }

        if (feeds.isNotEmpty()) {
            addDrawerSection(getString(R.string.feeds))
            feeds.forEach { feed -> addFeedRow(feed, unread[feed.id] ?: 0) }
        }
    }

    private fun addFeedRow(feed: Feed, unreadCount: Int) {
        val name = feed.getEffectiveDisplayName()
        addDrawerRow(name, unreadCount, feed = feed) {
            selectSource(ArticleQuery.Source.Feed(feed.id), ArticleQuery.Filter.ALL, name)
        }
    }

    private fun addDrawerSection(title: String) {
        val header = layoutInflater.inflate(R.layout.drawer_section, drawerItems, false) as TextView
        header.text = title
        drawerItems.addView(header)
    }

    private fun addDrawerRow(
        label: String,
        unreadCount: Int,
        feed: Feed? = null,
        onClick: () -> Unit
    ) {
        val row = layoutInflater.inflate(R.layout.drawer_item, drawerItems, false)
        row.findViewById<TextView>(R.id.drawerItemLabel).text = label
        val count = row.findViewById<TextView>(R.id.drawerItemCount)
        if (unreadCount > 0) {
            count.visibility = View.VISIBLE
            count.text = unreadCount.toString()
            // The label and count are decorative for accessibility; one spoken sentence describes both.
            row.contentDescription = getString(
                R.string.drawer_row_description,
                label,
                resources.getQuantityString(R.plurals.unread_count, unreadCount, unreadCount)
            )
        } else {
            count.visibility = View.GONE
            row.contentDescription = label
        }
        row.setOnClickListener { onClick() }

        if (feed != null) {
            val menuButton = row.findViewById<ImageButton>(R.id.drawerItemMenu)
            menuButton.visibility = View.VISIBLE
            menuButton.contentDescription = getString(R.string.feed_actions, label)
            menuButton.setOnClickListener { showFeedActions(it, feed) }
        }
        drawerItems.addView(row)
    }

    private fun showFeedActions(anchor: View, feed: Feed) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(Menu.NONE, ACTION_MARK_FEED_READ, 0, getString(R.string.feed_mark_all_read))
        popup.menu.add(
            Menu.NONE,
            ACTION_TOGGLE_FAVORITE,
            1,
            getString(
                if (feed.isFavorite) R.string.feed_remove_favorite else R.string.feed_add_favorite
            )
        )
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                ACTION_MARK_FEED_READ -> {
                    confirmMarkFeedRead(feed)
                    true
                }
                ACTION_TOGGLE_FAVORITE -> {
                    lifecycleScope.launch {
                        repository.setFeedFavorite(feed.id, !feed.isFavorite)
                    }
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun confirmMarkFeedRead(feed: Feed) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.mark_feed_read_title, feed.getEffectiveDisplayName()))
            .setMessage(R.string.mark_feed_read_message)
            .setPositiveButton(R.string.mark_read_action) { _, _ ->
                lifecycleScope.launch {
                    val count = repository.markFeedRead(feed.id)
                    Toast.makeText(
                        this@MainActivity,
                        resources.getQuantityString(
                            R.plurals.mark_feed_read_done,
                            count,
                            count,
                            feed.getEffectiveDisplayName()
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmMarkAllRead() {
        AlertDialog.Builder(this)
            .setTitle(R.string.mark_all_read_title)
            .setMessage(R.string.mark_all_read_message)
            .setPositiveButton(R.string.mark_read_action) { _, _ ->
                lifecycleScope.launch {
                    val count = repository.markAllRead()
                    Toast.makeText(
                        this@MainActivity,
                        resources.getQuantityString(R.plurals.mark_all_read_done, count, count),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun setupRecyclerView() {
        val recyclerView = findViewById<RecyclerView>(R.id.articlesRecyclerView)
        val swipeRefreshLayout = findViewById<SwipeRefreshLayout>(R.id.swipeRefreshLayout)

        articleAdapter = ArticleAdapter(
            onItemClick = { article ->
                openArticleDetail(article)
            },
            onFavoriteClick = { article ->
                lifecycleScope.launch {
                    val newFavoriteStatus = !article.isFavorite
                    repository.updateFavoriteStatus(article.id, newFavoriteStatus)
                    val message = if (newFavoriteStatus) {
                        R.string.article_added_favorites
                    } else {
                        R.string.article_removed_favorites
                    }
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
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
                        Toast.makeText(
                            this@MainActivity,
                            result.userVisibleError
                                ?: getString(R.string.sync_no_connection),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    android.util.Log.e("MainActivity", "Refresh crashed", error)
                    Toast.makeText(
                        this@MainActivity,
                        R.string.refresh_failed,
                        Toast.LENGTH_SHORT
                    ).show()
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
        status.text = syncStatusLine(feeds, this)
        status.visibility = if (status.text.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private fun setupFilters() {
        val filterAll = findViewById<Chip>(R.id.filterAll)
        val filterUnread = findViewById<Chip>(R.id.filterUnread)
        val filterFavorites = findViewById<Chip>(R.id.filterFavorites)
        val filterNewest = findViewById<Chip>(R.id.filterNewest)
        val filterOldest = findViewById<Chip>(R.id.filterOldest)
        val articleFilterGroup = findViewById<ChipGroup>(R.id.articleFilterChipGroup)
        val sortGroup = findViewById<ChipGroup>(R.id.sortChipGroup)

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

        // The query is the single owner; the chips are a view of it. Without this mirror, a drawer
        // selection or a notification intent could change the filter while the chips kept claiming
        // something else. ChipGroup.check keeps exactly one chip selected, so selectionRequired never
        // re-checks a chip this loop is trying to move away from.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                articleListViewModel.query.collect { query ->
                    val filterId = when (query.filter) {
                        ArticleQuery.Filter.ALL -> R.id.filterAll
                        ArticleQuery.Filter.UNREAD -> R.id.filterUnread
                        ArticleQuery.Filter.FAVORITES -> R.id.filterFavorites
                    }
                    if (articleFilterGroup.checkedChipId != filterId) {
                        articleFilterGroup.check(filterId)
                    }
                    val sortId = if (query.newestFirst) R.id.filterNewest else R.id.filterOldest
                    if (sortGroup.checkedChipId != sortId) {
                        sortGroup.check(sortId)
                    }
                }
            }
        }
    }

    private fun setupFab() {
        val addFeedListener = View.OnClickListener {
            AddFeedDialog().show(supportFragmentManager, "AddFeedDialog")
        }
        findViewById<FloatingActionButton>(R.id.fabAddFeed).setOnClickListener(addFeedListener)
        findViewById<View>(R.id.emptyStateAction).setOnClickListener(addFeedListener)
    }

    private fun selectSource(source: ArticleQuery.Source, filter: ArticleQuery.Filter, title: String) {
        articleListViewModel.setSource(source)
        articleListViewModel.setFilter(filter)
        supportActionBar?.subtitle = title
        drawerLayout.closeDrawers()
    }

    private fun restoreSourceSubtitle() {
        val source = articleListViewModel.query.value.source
        when (source) {
            ArticleQuery.Source.All -> supportActionBar?.subtitle = getString(R.string.all_feeds)
            ArticleQuery.Source.Uncategorized -> {
                supportActionBar?.subtitle = getString(R.string.uncategorized)
            }
            ArticleQuery.Source.FavoriteFeeds -> {
                supportActionBar?.subtitle = getString(R.string.favorite_feeds)
            }
            is ArticleQuery.Source.Feeds -> supportActionBar?.subtitle = getString(R.string.updated_feeds)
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
                            emptyAction.visibility = View.GONE
                            renderEmptyState(emptyText, emptyAction)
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

    private fun renderEmptyState(emptyText: TextView, emptyAction: View) {
        val query = articleListViewModel.query.value
        val textRes = when {
            query.search.isNotBlank() -> R.string.no_search_results
            query.source is ArticleQuery.Source.FavoriteFeeds -> R.string.no_favorite_feeds
            query.filter == ArticleQuery.Filter.FAVORITES -> R.string.no_favorite_articles
            repository.getAllFeedsSync().isEmpty() -> R.string.no_feeds
            else -> R.string.no_articles
        }
        emptyText.visibility = View.VISIBLE
        emptyText.setText(textRes)
        // "Add Feed" is only the honest next step when there is nothing to read because nothing is subscribed.
        emptyAction.visibility = if (textRes == R.string.no_feeds) View.VISIBLE else View.GONE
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
        val searchItem = menu.findItem(R.id.menu_search)
        val search = searchItem?.actionView as? SearchView
        searchView = search
        search?.queryHint = getString(R.string.search_hint)
        search?.contentDescription = getString(R.string.menu_search)
        // Restore the query before attaching the listener so restoration is not echoed back as an edit.
        search?.setQuery(articleListViewModel.query.value.search, false)
        search?.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String?): Boolean {
                articleListViewModel.setSearch(query.orEmpty())
                search.clearFocus()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                articleListViewModel.setSearch(newText.orEmpty())
                return true
            }
        })
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (::drawerToggle.isInitialized && drawerToggle.onOptionsItemSelected(item)) {
            return true
        }
        return when (item.itemId) {
            R.id.menu_refresh -> {
                refreshFeeds()
                true
            }
            R.id.menu_mark_all_read -> {
                confirmMarkAllRead()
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
                    Toast.makeText(
                        this@MainActivity,
                        result.userVisibleError ?: getString(R.string.sync_no_connection),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.e("MainActivity", "Refresh crashed", error)
                Toast.makeText(this@MainActivity, R.string.refresh_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateOfflineStatus()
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
        private const val ACTION_MARK_FEED_READ = 1
        private const val ACTION_TOGGLE_FAVORITE = 2

        /**
         * The text of the main screen's sync status line, or `null` when there is nothing honest to say.
         *
         * Split out of [renderSyncStatus] because of the empty database. A freshly installed app has no
         * feeds at all, and `List.maxOf` throws `NoSuchElementException` on an empty list — which is
         * exactly how the first real-device launch of Stage 3 died, before a single feed had been added.
         * The suite missed it because every test that touches the UI provides data; `maxOfOrNull` is the
         * fix and `MainActivitySyncStatusTest` is what keeps it fixed.
         */
        internal fun syncStatusLine(feeds: List<Feed>, context: Context): CharSequence? {
            val failing = feeds.count { !it.lastSyncError.isNullOrBlank() }
            if (failing > 0) {
                val first = feeds.first { !it.lastSyncError.isNullOrBlank() }
                return if (failing == 1) {
                    context.getString(
                        R.string.sync_failed_feed,
                        first.getEffectiveDisplayName(),
                        first.lastSyncError.orEmpty()
                    )
                } else {
                    context.resources.getQuantityString(
                        R.plurals.sync_failed_feeds,
                        failing,
                        failing
                    )
                }
            }
            val lastSuccess = feeds.maxOfOrNull { it.lastUpdateTime } ?: 0L
            if (lastSuccess <= 0L) return null
            return context.getString(
                R.string.sync_updated,
                DateUtils.getRelativeTimeSpanString(
                    lastSuccess,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS
                )
            )
        }
    }
}
