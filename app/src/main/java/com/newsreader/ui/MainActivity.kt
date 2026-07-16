package com.newsreader.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.chip.Chip
import com.google.android.material.navigation.NavigationView
import com.newsreader.NewsReaderApplication
import com.newsreader.R
import com.newsreader.data.model.Article
import com.newsreader.data.model.Category
import com.newsreader.data.model.Feed
import com.newsreader.service.RssSyncService
import com.newsreader.ui.adapter.ArticleAdapter
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    // private lateinit var drawerLayout: DrawerLayout
    // private lateinit var navigationView: NavigationView
    private lateinit var articleAdapter: ArticleAdapter
    private lateinit var repository: com.newsreader.data.repository.NewsRepository
    
    private var currentFilter: FilterType = FilterType.ALL
    private var selectedCategoryId: Long? = null
    private var selectedFeedId: Long? = null
    private var sortOrder: SortOrder = SortOrder.NEWEST
    
    private val feedMap = mutableMapOf<Long, String>()
    
    private fun getFeedMap(): Map<Long, String> = feedMap.toMap()
    
    enum class FilterType {
        ALL, FAVORITES, UNREAD, CATEGORY, FEED
    }
    
    enum class SortOrder {
        NEWEST, OLDEST
    }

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
        
        repository = (application as NewsReaderApplication).repository
        
        setupToolbar()
        setupDrawer()
        setupRecyclerView()
        setupFeedCategorySpinner()
        setupFilters()
        setupFab()
        loadInitialData()
    }

    private fun setupToolbar() {
        val toolbar = findViewById<androidx.appcompat.widget.Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(false)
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
                currentFilter = FilterType.ALL
                selectedCategoryId = null
                selectedFeedId = null
                // drawerLayout.closeDrawers()
                loadArticles()
            }
            R.id.navUnread -> {
                currentFilter = FilterType.UNREAD
                selectedCategoryId = null
                selectedFeedId = null
                // drawerLayout.closeDrawers()
                loadArticles()
            }
            R.id.navFavorites -> {
                currentFilter = FilterType.FAVORITES
                selectedCategoryId = null
                selectedFeedId = null
                // drawerLayout.closeDrawers()
                loadArticles()
            }
            else -> {
                lifecycleScope.launch {
                    val category = repository.getCategoryById(itemId.toLong())
                    val feed = repository.getFeedById(itemId.toLong())
                    
                    if (category != null) {
                        currentFilter = FilterType.CATEGORY
                        selectedCategoryId = category.id
                        selectedFeedId = null
                    } else if (feed != null) {
                        currentFilter = FilterType.FEED
                        selectedCategoryId = null
                        selectedFeedId = feed.id
                    }
                    
                    // drawerLayout.closeDrawers()
                    loadArticles()
                }
            }
        }
    }

    private fun setupRecyclerView() {
        val recyclerView = findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.articlesRecyclerView)
        val swipeRefreshLayout = findViewById<SwipeRefreshLayout>(R.id.swipeRefreshLayout)
        
        // Update feed map when feeds change
        lifecycleScope.launch {
            repository.getAllFeeds().collect { feeds ->
                feedMap.clear()
                feeds.forEach { feed ->
                    feedMap[feed.id] = feed.getEffectiveDisplayName()
                }
                
                // Recreate adapter with updated feedMap
                if (!::articleAdapter.isInitialized) {
                    articleAdapter = ArticleAdapter(
                        onItemClick = { article ->
                            openArticleDetail(article)
                        },
                        onFavoriteClick = { article ->
                            lifecycleScope.launch {
                                val newFavoriteStatus = !article.isFavorite
                                repository.updateFavoriteStatus(article.id, newFavoriteStatus)
                                // Show feedback
                                val message = if (newFavoriteStatus) "Added to favorites" else "Removed from favorites"
                                android.widget.Toast.makeText(this@MainActivity, message, android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                        feedMap = feedMap
                    )
                    recyclerView.layoutManager = LinearLayoutManager(this@MainActivity)
                    recyclerView.adapter = articleAdapter
                } else {
                    // Just notify adapter of data change
                    articleAdapter.notifyDataSetChanged()
                }
            }
        }
        
        // Setup pull-to-refresh
        swipeRefreshLayout.setOnRefreshListener {
            lifecycleScope.launch {
                RssSyncService.syncAllFeeds(this@MainActivity, repository)
                swipeRefreshLayout.isRefreshing = false
            }
        }
    }

    private fun setupFeedCategorySpinner() {
        val feedSelectorButton = findViewById<android.widget.ImageButton>(R.id.feedSelectorButton)
        
        lifecycleScope.launch {
            // Collect categories and feeds
            repository.getAllFeeds().collect { feeds ->
                val categories = repository.getAllCategoriesSync()
                
                // Update button click listener
                feedSelectorButton.setOnClickListener { view ->
                    val popup = android.widget.PopupMenu(this@MainActivity, view)
                    
                    // Build menu with better hierarchy
                    popup.menu.add(0, -1, 0, "═══ All Feeds ═══")
                    
                    // Add categories with their feeds as sub-items
                    var menuPosition = 1
                    categories.forEachIndexed { catIndex, category ->
                        // Add category header
                        val categoryItem = popup.menu.add(1, catIndex, menuPosition++, "▼ ${category.name}")
                        categoryItem.setOnMenuItemClickListener {
                            currentFilter = FilterType.CATEGORY
                            selectedCategoryId = category.id
                            selectedFeedId = null
                            loadArticles()
                            true
                        }
                        
                        // Add feeds in this category
                        val categoryFeeds = feeds.filter { it.categoryId == category.id }
                        categoryFeeds.forEach { feed ->
                            val feedItem = popup.menu.add(2, 1000 + feed.id.toInt(), menuPosition++, "    • ${feed.getEffectiveDisplayName()}")
                            feedItem.setOnMenuItemClickListener {
                                currentFilter = FilterType.FEED
                                selectedCategoryId = null
                                selectedFeedId = feed.id
                                loadArticles()
                                true
                            }
                        }
                    }
                    
                    // Add uncategorized feeds
                    val uncategorizedFeeds = feeds.filter { it.categoryId == null }
                    if (uncategorizedFeeds.isNotEmpty()) {
                        popup.menu.add(3, -2, menuPosition++, "▼ Uncategorised")
                        uncategorizedFeeds.forEach { feed ->
                            val feedItem = popup.menu.add(4, 2000 + feed.id.toInt(), menuPosition++, "    • ${feed.getEffectiveDisplayName()}")
                            feedItem.setOnMenuItemClickListener {
                                currentFilter = FilterType.FEED
                                selectedCategoryId = null
                                selectedFeedId = feed.id
                                loadArticles()
                                true
                            }
                        }
                    }
                    
                    popup.show()
                }
            }
        }
    }

    private fun setupFilters() {
        findViewById<Chip>(R.id.filterAll).setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                currentFilter = FilterType.ALL
                sortOrder = SortOrder.NEWEST
                loadArticles()
            }
        }
        
        findViewById<Chip>(R.id.filterNewest).setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                currentFilter = FilterType.ALL
                sortOrder = SortOrder.NEWEST
                loadArticles()
            }
        }
        
        findViewById<Chip>(R.id.filterOldest).setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                currentFilter = FilterType.ALL
                sortOrder = SortOrder.OLDEST
                loadArticles()
            }
        }
        
        findViewById<Chip>(R.id.filterFavorites).setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                currentFilter = FilterType.FAVORITES
                loadArticles()
            }
        }
    }

    private fun setupFab() {
        findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fabAddFeed)
            .setOnClickListener {
                // Open Add Feed Dialog directly
                val dialog = com.newsreader.ui.dialog.AddFeedDialog()
                dialog.show(supportFragmentManager, "AddFeedDialog")
            }
    }

    private fun loadInitialData() {
        loadArticles()
    }

    private fun loadArticles() {
        if (!::articleAdapter.isInitialized) return
        
        lifecycleScope.launch {
            val articleFlow = when (currentFilter) {
                FilterType.ALL -> {
                    if (sortOrder == SortOrder.NEWEST) repository.getAllArticles()
                    else repository.getAllArticlesOldestFirst()
                }
                FilterType.FAVORITES -> repository.getFavoriteArticles()
                FilterType.UNREAD -> repository.getUnreadArticles()
                FilterType.CATEGORY -> {
                    selectedCategoryId?.let { repository.getArticlesByCategory(it) }
                        ?: repository.getAllArticles()
                }
                FilterType.FEED -> {
                    selectedFeedId?.let { repository.getArticlesByFeed(it) }
                        ?: repository.getAllArticles()
                }
            }
            
            articleFlow.collectLatest { articles ->
                if (::articleAdapter.isInitialized) {
                    articleAdapter.submitList(articles)
                }
                val emptyText = findViewById<TextView>(R.id.emptyStateText)
                if (articles.isEmpty()) {
                    emptyText.visibility = View.VISIBLE
                    val feedCount = repository.getAllFeedsSync().size
                    if (feedCount == 0) {
                        emptyText.text = getString(R.string.no_feeds)
                    } else {
                        emptyText.text = getString(R.string.no_articles)
                    }
                } else {
                    emptyText.visibility = View.GONE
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

    private fun refreshFeeds() {
        lifecycleScope.launch {
            RssSyncService.syncAllFeeds(this@MainActivity, repository)
        }
    }
    
    override fun onResume() {
        super.onResume()
        if (::articleAdapter.isInitialized) {
            loadArticles()
        }
        updateNavigationMenu()
    }
}
