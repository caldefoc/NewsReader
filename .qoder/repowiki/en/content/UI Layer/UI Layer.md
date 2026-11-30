# UI Layer

<cite>
**Referenced Files in This Document**   
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [SettingsActivity.kt](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt)
- [SettingsFragment.kt](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt)
- [ArticleAdapter.kt](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt)
- [AddFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt)
- [activity_main.xml](file://app/src/main/res/layout/activity_main.xml)
- [dialog_add_feed.xml](file://app/src/main/res/layout/dialog_add_feed.xml)
- [item_article.xml](file://app/src/main/res/layout/item_article.xml)
- [drawer_item.xml](file://app/src/main/res/layout/drawer_item.xml)
- [themes.xml](file://app/src/main/res/values/themes.xml)
- [strings.xml](file://app/src/main/res/values/strings.xml)
- [preferences.xml](file://app/src/main/res/xml/preferences.xml)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components](#core-components)
4. [Architecture Overview](#architecture-overview)
5. [Detailed Component Analysis](#detailed-component-analysis)
6. [Dependency Analysis](#dependency-analysis)
7. [Performance Considerations](#performance-considerations)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)

## Introduction
This document describes the user interface layer for NewsReader, focusing on:
- MainActivity navigation drawer implementation
- Settings screen configuration and theme switching
- Dialog management patterns for feed operations
- RecyclerView adapter behavior for large article lists
- Material Design usage, responsive layout considerations, accessibility, and performance optimization

The UI is built around an Activity-driven entry point, a data-driven navigation drawer, a preference-based settings screen, DialogFragment-based dialogs, and a ListAdapter-backed RecyclerView.

## Project Structure
The UI layer lives under `com.newsreader.ui` and its subpackages:
- Activities: main entry, settings, about, detail, and management screens
- Fragments: settings fragment backed by XML preferences
- Adapters: RecyclerView adapters for list rendering
- Dialogs: DialogFragment implementations for adding/editing feeds and categories
- Layouts: XML resources for activities, dialogs, list items, and drawer rows
- Resources: themes, strings, dimensions, colors, and preference definitions

```mermaid
graph TB
MainActivity["MainActivity<br/>Main screen, drawer, toolbar, filters"]
SettingsActivity["SettingsActivity<br/>Theme setup, toolbar, fragment host"]
SettingsFragment["SettingsFragment<br/>PreferenceFragmentCompat, lifecycle hooks"]
ArticleAdapter["ArticleAdapter<br/>List<Item>, DiffUtil, Glide"]
AddFeedDialog["AddFeedDialog<br/>DialogFragment, WorkManager"]
activity_main["activity_main.xml<br/>DrawerLayout, Toolbar, RecyclerView"]
dialog_add_feed["dialog_add_feed.xml<br/>Form fields, spinner, checkboxes"]
item_article["item_article.xml<br/>MaterialCardView row"]
drawer_item["drawer_item.xml<br/>Row with label, badge, menu"]
themes["themes.xml<br/>Material 3 DayNight theme"]
preferences["preferences.xml<br/>PreferenceScreen definition"]
strings["strings.xml<br/>UI text and plurals"]
MainActivity --> activity_main
MainActivity --> ArticleAdapter
MainActivity --> AddFeedDialog
SettingsActivity --> SettingsFragment
SettingsFragment --> preferences
ArticleAdapter --> item_article
MainActivity --> drawer_item
AddFeedDialog --> dialog_add_feed
MainActivity --> themes
SettingsActivity --> themes
SettingsFragment --> themes
MainActivity --> strings
SettingsFragment --> strings
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [SettingsActivity.kt:10-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L10-L35)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)
- [activity_main.xml:1-249](file://app/src/main/res/layout/activity_main.xml#L1-L249)
- [dialog_add_feed.xml:1-108](file://app/src/main/res/layout/dialog_add_feed.xml#L1-L108)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)
- [drawer_item.xml:1-47](file://app/src/main/res/layout/drawer_item.xml#L1-L47)
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- [strings.xml:1-260](file://app/src/main/res/values/strings.xml#L1-L260)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [SettingsActivity.kt:10-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L10-L35)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)
- [activity_main.xml:1-249](file://app/src/main/res/layout/activity_main.xml#L1-L249)
- [dialog_add_feed.xml:1-108](file://app/src/main/res/layout/dialog_add_feed.xml#L1-L108)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)
- [drawer_item.xml:1-47](file://app/src/main/res/layout/drawer_item.xml#L1-L47)
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- [strings.xml:1-260](file://app/src/main/res/values/strings.xml#L1-L260)

## Core Components
- MainActivity: Hosts the toolbar, navigation drawer, filter chips, search, pull-to-refresh, empty state, sync status, and article list. It coordinates ViewModel state, repository flows, and user actions.
- SettingsActivity: Applies dark mode before creating content, sets up the toolbar, and hosts SettingsFragment.
- SettingsFragment: Implements all settings behaviors including notifications, scheduling, OPML import/export, cache cleanup, image cache size, and theme switching.
- ArticleAdapter: Renders articles using Material cards, Glide thumbnails, DiffUtil updates, and accessibility descriptions.
- AddFeedDialog: Validates input, enqueues background work via WorkManager, observes job state, handles errors, and returns results to the parent fragment.

Key responsibilities:
- Navigation drawer is data-driven from repository flows rather than static XML menus.
- Settings uses PreferenceFragmentCompat with custom summary providers and immediate theme application.
- Adapter uses efficient diffing and offline-safe image loading.
- Dialog manages long-running work and survives recreation.

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [SettingsActivity.kt:10-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L10-L35)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)

## Architecture Overview
The UI follows a layered approach:
- View layer: Activities, fragments, layouts, and widgets
- State coordination: ViewModel and repository flows observed in lifecycle-aware scopes
- Background work: WorkManager jobs for feed synchronization and downloads
- Data binding: LiveData/Flow updates drive UI changes without manual refresh loops

```mermaid
sequenceDiagram
participant User as "User"
participant MainActivity as "MainActivity"
participant Drawer as "Data-driven Drawer"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant Adapter as "ArticleAdapter"
participant Work as "WorkManager"
User->>MainActivity : Open app
MainActivity->>Repo : Observe feeds/categories/unread
Repo-->>MainActivity : Flow updates
MainActivity->>Drawer : Rebuild drawer rows
MainActivity->>VM : Set source/filter/search
VM-->>MainActivity : UI state flow
MainActivity->>Adapter : submitList(items)
User->>MainActivity : Pull to refresh
MainActivity->>Work : SyncAllFeeds(MANUAL)
Work-->>MainActivity : SyncResult
MainActivity->>Adapter : Update list/status
```

**Diagram sources**
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:367-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L433)
- [MainActivity.kt:526-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L552)

## Detailed Component Analysis

### MainActivity Navigation Drawer
The navigation drawer is intentionally data-driven:
- Rows are rebuilt from repository flows for feeds, categories, and unread counts.
- Unread badges reflect the same data source as the article list, preventing inconsistencies.
- The drawer panel consumes window insets explicitly to avoid overlap with system bars on newer APIs.
- Accessibility is handled by setting contentDescription per row, combining label and unread count into one spoken sentence.

```mermaid
flowchart TD
Start(["setupDrawer"]) --> Observe["Observe feeds, categories, unread counts"]
Observe --> Rebuild["rebuildDrawer(feeds, categories, counts)"]
Rebuild --> Sections["Add sections: All, Unread, Favorites, Favorite Feeds"]
Rebuild --> Categories["Add category section if present"]
Rebuild --> Uncategorized["Add uncategorized section if needed"]
Rebuild --> Feeds["Add feeds section"]
Sections --> Row["addDrawerRow(label, unreadCount, onClick)"]
Categories --> Row
Uncategorized --> Row
Feeds --> Row
Row --> Menu{"Feed row?"}
Menu --> |Yes| Actions["showFeedActions(anchor, feed)"]
Menu --> |No| End(["Done"])
Actions --> ConfirmMarkRead["confirmMarkFeedRead(feed)"]
Actions --> ToggleFavorite["repository.setFeedFavorite(...)"]
```

**Diagram sources**
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:196-249](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L196-L249)
- [MainActivity.kt:251-347](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L251-L347)

Implementation highlights:
- Drawer toggle integrates with Toolbar and DrawerLayout.
- Drawer panel padding adjusts for system insets.
- Drawer rows inflate `drawer_item.xml`, set label, optional unread badge, and optional menu button.
- Feed actions use PopupMenu for mark-read confirmation and favorite toggle.

Accessibility notes:
- Drawer rows set contentDescription combining label and unread count.
- Menu buttons have descriptive contentDescription.
- Offline banner and sync status use `accessibilityLiveRegion="polite"` to announce changes.

Responsive considerations:
- Drawer width is defined via dimension resource.
- NestedScrollView wraps drawer content for scrolling.
- Window inset handling ensures top padding avoids status bar overlap.

**Section sources**
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:196-249](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L196-L249)
- [MainActivity.kt:251-347](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L251-L347)
- [activity_main.xml:206-249](file://app/src/main/res/layout/activity_main.xml#L206-L249)
- [drawer_item.xml:1-47](file://app/src/main/res/layout/drawer_item.xml#L1-L47)
- [strings.xml:23-38](file://app/src/main/res/values/strings.xml#L23-L38)

### Settings Screen Configuration
SettingsActivity applies dark mode before calling super.onCreate to ensure correct theme initialization. It then hosts SettingsFragment.

SettingsFragment implements:
- Notification permission request and state reflection
- Scheduled update time picker
- OPML import/export through system pickers
- Cache cleanup and download removal
- Image cache size validation and restart notice
- Theme switching with immediate recreation
- Summary providers for ListPreference values

```mermaid
classDiagram
class SettingsActivity {
+onCreate()
+setupToolbar()
+setupPreferences()
}
class SettingsFragment {
+onCreatePreferences()
+onResume()
+onSharedPreferenceChanged()
-setupPreferences()
-refreshNotificationState()
-showTimePicker()
-importOpml()
-exportOpml()
-cleanCache()
-performRemoveDownloads()
}
SettingsActivity --> SettingsFragment : "hosts"
```

**Diagram sources**
- [SettingsActivity.kt:10-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L10-L47)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsFragment.kt:84-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L84-L247)

Theme switching:
- Dark mode switch toggles AppCompatDelegate night mode and recreates the activity stack immediately.
- Themes are defined in Material 3 DayNight theme; colors are role-based and support both light and dark modes.

Preference structure:
- Display: dark mode
- Updates: interval, update on start, auto update, scheduled time, wifi only
- Notifications: enable, Android notification settings
- Cache: keep read days, auto cleanup, keep favorites, downloads usage, remove downloads, image cache size, clean cache now
- Feeds/Categories: manage entries
- Import/Export: OPML

**Section sources**
- [SettingsActivity.kt:10-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L10-L47)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsFragment.kt:84-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L84-L247)
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- [strings.xml:195-248](file://app/src/main/res/values/strings.xml#L195-L248)

### Dialog Management Patterns
AddFeedDialog demonstrates robust dialog lifecycle and background work integration:
- Inflates form layout with TextInputLayout fields, Spinner for categories, and checkboxes.
- Normalizes URL via FeedUrlPolicy and validates required fields.
- Enqueues WorkManager job for saving and fetching the feed.
- Observes WorkInfo to handle success, failure, cancellation, or pruned work.
- Recovers state across recreation by persisting pending work ID and selected category.
- Returns result via Fragment Result API and dismisses itself.

```mermaid
sequenceDiagram
participant User as "User"
participant Dialog as "AddFeedDialog"
participant Repo as "NewsRepository"
participant WM as "WorkManager"
participant Parent as "Parent Fragment"
User->>Dialog : Enter feed details
Dialog->>Dialog : Validate inputs
Dialog->>WM : enqueueNewFeed(workId)
WM-->>Dialog : WorkInfo updates
alt Success
Dialog->>Parent : FragmentResult(feed_id, work_id)
Dialog->>Dialog : Dismiss
else Failure
Dialog->>Dialog : showSaveError(message)
end
```

**Diagram sources**
- [AddFeedDialog.kt:56-96](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L56-L96)
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [AddFeedDialog.kt:241-325](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L241-L325)

Validation and error handling:
- Invalid URL shows inline error on EditText.
- Missing required fields show Toast.
- Duplicate feed URLs are handled gracefully, potentially recovering existing feed.
- WorkManager failures display appropriate messages.

Lifecycle resilience:
- onSaveInstanceState persists pending work ID, enqueue completion flag, and selected category.
- resumePendingSave re-enqueues or observes based on state.
- cancelPendingSave cancels WorkManager job and resets state.

**Section sources**
- [AddFeedDialog.kt:56-96](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L56-L96)
- [AddFeedDialog.kt:103-117](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L103-L117)
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [AddFeedDialog.kt:241-325](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L241-L325)
- [dialog_add_feed.xml:1-108](file://app/src/main/res/layout/dialog_add_feed.xml#L1-L108)
- [strings.xml:153-167](file://app/src/main/res/values/strings.xml#L153-L167)

### RecyclerView Adapters
ArticleAdapter renders articles efficiently:
- Uses ListAdapter with DiffUtil.ItemCallback for minimal updates.
- Binds title, description (HTML stripped), source name, date, thumbnail, and favorite state.
- Sets contentDescription for accessibility, combining key information into one sentence.
- Uses Glide with placeholder/error drawable and offline-only retrieval when network is unavailable.
- Formats dates relative to current time with localized patterns.

```mermaid
classDiagram
class ArticleAdapter {
+onCreateViewHolder(parent, viewType)
+onBindViewHolder(holder, position)
+submitList(items)
}
class ArticleViewHolder {
+bind(article)
-bindThumbnail(url)
-stripHtml(html)
-formatDate(timestamp)
}
class ArticleDiffCallback {
+areItemsTheSame(oldItem, newItem)
+areContentsTheSame(oldItem, newItem)
}
ArticleAdapter --> ArticleViewHolder : "creates"
ArticleAdapter --> ArticleDiffCallback : "uses"
```

**Diagram sources**
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [ArticleAdapter.kt:36-93](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L36-L93)
- [ArticleAdapter.kt:95-165](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L95-L165)
- [ArticleAdapter.kt:168-176](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L168-L176)

Accessibility and interaction:
- Card root is focusable; individual labels are marked not important for accessibility to avoid redundant announcements.
- Favorite button has explicit contentDescription for add/remove favorite.
- Entire card click navigates to article detail; favorite button click toggles favorite state.

Offline behavior:
- When offline, Glide requests are restricted to cache-only to avoid network attempts and show placeholders.

**Section sources**
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [ArticleAdapter.kt:36-93](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L36-L93)
- [ArticleAdapter.kt:95-165](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L95-L165)
- [ArticleAdapter.kt:168-176](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L168-L176)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)
- [strings.xml:72-108](file://app/src/main/res/values/strings.xml#L72-L108)

### Material Design Implementation
- Theme: Material 3 DayNight theme with role-based color attributes.
- Components:
  - AppBarLayout and Toolbar for consistent header styling
  - MaterialCardView for article rows
  - ChipGroup and Chips for filters
  - FloatingActionButton for primary action
  - TextInputLayout for form inputs in dialogs
  - PreferenceTheme overlay for settings appearance

Responsive layout considerations:
- Edge-to-edge support applied to root and AppBarLayout.
- Drawer panel consumes window insets to avoid overlap with system bars.
- SwipeRefreshLayout wraps RecyclerView for pull-to-refresh.
- Empty state and sync status are positioned above the list.

```mermaid
graph TB
Theme["Theme.NewsReader<br/>Material 3 DayNight"]
AppBar["AppBarLayout + Toolbar"]
Cards["MaterialCardView rows"]
Chips["ChipGroup + Chips"]
FAB["FloatingActionButton"]
Inputs["TextInputLayout fields"]
PrefTheme["PreferenceTheme overlay"]
Theme --> AppBar
Theme --> Cards
Theme --> Chips
Theme --> FAB
Theme --> Inputs
Theme --> PrefTheme
```

**Diagram sources**
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [activity_main.xml:15-32](file://app/src/main/res/layout/activity_main.xml#L15-L32)
- [item_article.xml:1-11](file://app/src/main/res/layout/item_article.xml#L1-L11)
- [activity_main.xml:62-126](file://app/src/main/res/layout/activity_main.xml#L62-L126)
- [activity_main.xml:194-203](file://app/src/main/res/layout/activity_main.xml#L194-L203)
- [dialog_add_feed.xml:15-60](file://app/src/main/res/layout/dialog_add_feed.xml#L15-L60)
- [themes.xml:31-43](file://app/src/main/res/values/themes.xml#L31-L43)

**Section sources**
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [activity_main.xml:1-249](file://app/src/main/res/layout/activity_main.xml#L1-L249)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)
- [dialog_add_feed.xml:1-108](file://app/src/main/res/layout/dialog_add_feed.xml#L1-L108)

### User Interaction Patterns
- Search: Toolbar SearchView updates ViewModel query; results update list via state flow.
- Filters: ChipGroup selection mirrors ViewModel filter; chip state is synchronized from ViewModel.
- Sort: PopupMenu toggles newest/oldest order; sort icon reflects current state.
- Refresh: Pull-to-refresh and menu refresh trigger synchronous sync with user-visible feedback.
- Navigation: Drawer selections update source and filter; close drawer after selection.
- Detail: Clicking article opens detail activity and marks article as read asynchronously.

```mermaid
flowchart TD
Start(["User Action"]) --> Filter["Filter Chip Change"]
Start --> Sort["Sort Popup Selection"]
Start --> Search["Search Query Change"]
Start --> Refresh["Pull-to-Refresh / Menu Refresh"]
Start --> Nav["Drawer Selection"]
Start --> ItemClick["Article Click"]
Filter --> VM["ViewModel.setFilter(...)"]
Sort --> VM2["ViewModel.setNewestFirst(...)"]
Search --> VM3["ViewModel.setSearch(...)"]
Refresh --> Sync["RssSyncService.syncAllFeeds(MANUAL)"]
Nav --> VM4["ViewModel.setSource(...) + setFilter(...)"]
ItemClick --> Detail["Open ArticleDetailActivity + mark read"]
VM --> UI["Update ChipState + List"]
VM2 --> UI
VM3 --> UI
Sync --> UI
VM4 --> UI
```

**Diagram sources**
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [MainActivity.kt:520-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L520-L552)
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [MainActivity.kt:604-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L604-L653)

**Section sources**
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [MainActivity.kt:520-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L520-L552)
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [MainActivity.kt:604-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L604-L653)

## Dependency Analysis
UI components depend on:
- Repository flows for feeds, categories, unread counts, and article queries
- WorkManager for background synchronization and feed addition
- Glide for image loading and caching
- Preferences for settings persistence
- System services for notifications, file access, and edge-to-edge insets

```mermaid
graph TB
MainActivity["MainActivity"]
SettingsActivity["SettingsActivity"]
SettingsFragment["SettingsFragment"]
ArticleAdapter["ArticleAdapter"]
AddFeedDialog["AddFeedDialog"]
Repo["NewsRepository"]
WM["WorkManager"]
Glide["Glide"]
Prefs["SharedPreferences"]
MainActivity --> Repo
MainActivity --> WM
MainActivity --> ArticleAdapter
SettingsActivity --> Prefs
SettingsFragment --> Prefs
SettingsFragment --> Repo
SettingsFragment --> WM
ArticleAdapter --> Glide
AddFeedDialog --> Repo
AddFeedDialog --> WM
```

**Diagram sources**
- [MainActivity.kt:77-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L77-L110)
- [SettingsActivity.kt:12-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L12-L35)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [ArticleAdapter.kt:13-18](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L13-L18)
- [AddFeedDialog.kt:22-34](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L22-L34)

**Section sources**
- [MainActivity.kt:77-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L77-L110)
- [SettingsActivity.kt:12-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L12-L35)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [ArticleAdapter.kt:13-18](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L13-L18)
- [AddFeedDialog.kt:22-34](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L22-L34)

## Performance Considerations
- Efficient list updates: ArticleAdapter uses DiffUtil.ItemCallback to minimize view updates.
- Offline image loading: Glide requests restrict to cache-only when offline to avoid network overhead and maintain visual consistency.
- Background work: Sync and feed addition use WorkManager to avoid blocking the UI thread.
- Lifecycle-aware observation: Flows are collected with repeatOnLifecycle to prevent leaks and unnecessary work.
- Settings reconciliation: Preference changes trigger immediate schedule reconciliation to keep background tasks aligned with user preferences.

Optimization recommendations:
- Keep DiffUtil callbacks focused on stable IDs and meaningful content equality.
- Avoid heavy computations in bind methods; precompute derived values where possible.
- Use onlyRetrieveFromCache for images when offline to reduce failed network attempts.
- Ensure WorkManager jobs are cancellable and state-resilient to survive process death.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- Drawer overlaps system bars: Ensure drawer panel consumes window insets and applies padding accordingly.
- Theme not applying on launch: Apply dark mode before super.onCreate in SettingsActivity.
- Dialog fields clipped in landscape: Wrap dialog content in ScrollView and adjust soft input mode.
- List not updating after refresh: Verify pull-to-refresh listener stops spinner in finally block and handles exceptions.
- Settings not taking effect immediately: Register SharedPreferences change listeners and reconcile schedules.

**Section sources**
- [MainActivity.kt:160-178](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L160-L178)
- [SettingsActivity.kt:14-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L35)
- [AddFeedDialog.kt:86-96](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L86-L96)
- [MainActivity.kt:405-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L433)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)

## Conclusion
NewsReader’s UI layer emphasizes data-driven views, resilient background work, and accessible interactions. MainActivity orchestrates navigation and list state, SettingsActivity and SettingsFragment provide comprehensive configuration with immediate theme application, AddFeedDialog manages complex workflows safely, and ArticleAdapter delivers performant list rendering. Material Design components and responsive layouts ensure a consistent user experience across devices and orientations.

[No sources needed since this section summarizes without analyzing specific files]