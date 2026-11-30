# Read/Unread Status Management

<cite>
**Referenced Files in This Document**
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
- [ArticleAdapter.kt](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [item_article.xml](file://app/src/main/res/layout/item_article.xml)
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
This document explains how the application tracks and manages article read/unread status across the database, repository, view model, and user interface. It covers:

- How the `Article` entity stores read state.
- Which DAO methods update or query articles by read status.
- How the list screen integrates with filtering to show unread articles.
- How the detail screen marks articles as read when opened.
- Bulk operations for marking all or per-feed articles as read.
- Performance considerations for large collections.
- Integration between read status and the filtering/search system.

## Project Structure
The read/unread feature spans data models, persistence, repository abstraction, UI state, and two main screens:

```mermaid
graph TB
UI_Main["MainActivity<br/>List UI"] --> VM["ArticleListViewModel"]
UI_Main --> Adapter["ArticleAdapter"]
UI_Detail["ArticleDetailActivity<br/>Reader UI"] --> Repo["NewsRepository"]
VM --> Repo
Repo --> DAO["ArticleDao"]
DAO --> Model["Article Entity"]
```

**Diagram sources**
- [MainActivity.kt:367-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L433)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleDao.kt:11-14](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L14)
- [Article.kt:9-26](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L26)

**Section sources**
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [ArticleListViewModel.kt:16-137](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L137)
- [ArticleAdapter.kt:20-177](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L177)
- [MainActivity.kt:367-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L578)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)

## Core Components
The read/unread feature is built around these core pieces:

| Layer | Responsibility | Key Implementation |
|---|---|---|
| Data model | Stores article metadata plus read/favorite flags | `Article` entity with `isRead` and `isFavorite` |
| Persistence | Room queries and updates for read state | `ArticleDao` read-status queries and bulk updates |
| Repository | Exposes clean APIs for UI and background code | `NewsRepository` delegates to DAOs |
| UI state | Holds current source/filter/search and exposes a live list | `ArticleListViewModel` and `ArticleQuery` |
| List UI | Displays articles and triggers navigation | `ArticleAdapter` and `MainActivity` |
| Reader UI | Marks an article read on first load and supports manual toggles | `ArticleDetailActivity` |

**Section sources**
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ArticleDao.kt:28-90](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L28-L90)
- [NewsRepository.kt:106-154](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L106-L154)
- [ArticleListUiState.kt:5-59](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L59)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleAdapter.kt:20-93](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L93)
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)

## Architecture Overview
The read/unread flow uses reactive streams so that changing one row in the database automatically updates both the list and the reader screen without manual refresh logic.

```mermaid
sequenceDiagram
participant User as "User"
participant MainActivity as "MainActivity"
participant ArticleAdapter as "ArticleAdapter"
participant ViewModel as "ArticleListViewModel"
participant Repository as "NewsRepository"
participant Dao as "ArticleDao"
participant Detail as "ArticleDetailActivity"
User->>MainActivity : Open article from list
MainActivity->>Detail : Start detail activity
MainActivity->>Repository : updateReadStatus(articleId, true)
Repository->>Dao : updateReadStatus(id, isRead)
Note over Dao : Database row is updated
Detail->>Repository : observeArticleById(articleId)
Repository->>Dao : observeArticleById(id)
Dao-->>Detail : Flow<Article?>
Detail->>Detail : Mark read on first load if needed
ViewModel->>Repository : observeArticles(...)
Repository->>Dao : observeArticles(...)
Dao-->>ViewModel : Flow<List<Article>>
ViewModel-->>MainActivity : StateFlow<ArticleListUiState>
MainActivity->>ArticleAdapter : submitList(articles)
```

**Diagram sources**
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:76-93](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L76-L93)

## Detailed Component Analysis

### Article Entity and Read Status Fields
The `Article` entity represents a stored feed item. Its read-related fields are:

- `isRead`: Boolean flag indicating whether the user has read the article.
- `isFavorite`: Boolean flag used alongside read status for filtering and cleanup.

The entity also defines indexes for performance-critical columns, including `isRead`, `pubDate`, and a unique index on `guid` plus `feedId`. These indexes support efficient filtering, ordering, deduplication, and bulk read-state operations.

```mermaid
classDiagram
class Article {
+long id
+long feedId
+string title
+string link
+string description
+string content
+long pubDate
+string author
+string imageUrl
+boolean isRead
+boolean isFavorite
+string guid
+string enclosureUrl
+string enclosureType
+string externalUrl
+long mediaDurationMillis
}
```

**Diagram sources**
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

**Section sources**
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

### DAO Methods for Read/Unread Operations
`ArticleDao` centralizes all database interactions related to articles. For read/unread management, it provides:

| Method | Purpose | Notes |
|---|---|---|
| `getUnreadArticles()` | Returns unread articles ordered by publication date and id | Used for simple unread lists |
| `observeUnreadCountsByFeed()` | Streams unread counts grouped by feed | Powers drawer badges |
| `observeUnreadCount()` | Streams total unread count | Useful for global indicators |
| `observeArticles(...)` | Main reading-surface query combining source, filter, search, and sort | Supports `UNREAD` filter via `a.isRead = 0` |
| `updateReadStatus(id, isRead)` | Updates a single article’s read flag | Used by list navigation and detail screen |
| `markAllRead()` | Marks every unread article as read | Returns changed-row count |
| `markFeedRead(feedId)` | Marks unread articles for one feed as read | Returns changed-row count |
| `deleteOldReadArticles(cutoffTime, keepFavorites)` | Removes old read articles during cleanup | Respects favorites based on settings |

The unified `observeArticles` query composes:

- Source selection: all, uncategorized, single feed, multiple feeds, category, favorite feeds.
- Filter type: all, unread, favorites.
- Search text across title, description, content, author, and extracted reader HTML.
- Sorting newest-first or oldest-first with deterministic tie-breaking by id.

```mermaid
flowchart TD
Start(["DAO Query Entry"]) --> SourceFilter{"Source Type"}
SourceFilter --> All["ALL"]
SourceFilter --> Uncategorized["UNCATEGORIZED"]
SourceFilter --> Feed["FEED"]
SourceFilter --> Feeds["FEEDS"]
SourceFilter --> Category["CATEGORY"]
SourceFilter --> FavoriteFeeds["FAVORITE_FEEDS"]
All --> ReadFilter{"Filter Type"}
Uncategorized --> ReadFilter
Feed --> ReadFilter
Feeds --> ReadFilter
Category --> ReadFilter
FavoriteFeeds --> ReadFilter
ReadFilter --> AllFilter["ALL"]
ReadFilter --> UnreadFilter["UNREAD<br/>isRead = 0"]
ReadFilter --> FavoritesFilter["FAVORITES<br/>isFavorite = 1"]
AllFilter --> SearchCheck{"Search Empty?"}
UnreadFilter --> SearchCheck
FavoritesFilter --> SearchCheck
SearchCheck --> Yes["No Text Filter"]
SearchCheck --> No["Text Match Title/Description/Content/Author/HTML"]
Yes --> Order["Order by pubDate and id"]
No --> Order
Order --> End(["Return Articles"])
```

**Diagram sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [ArticleDao.kt:28-90](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L28-L90)
- [ArticleDao.kt:176-202](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L176-L202)

### Repository Abstraction
`NewsRepository` exposes read/unread functionality through stable APIs:

- `observeUnreadCountsByFeed()`: Streams unread counts per feed.
- `observeUnreadCount()`: Streams total unread count.
- `observeArticles(...)`: Delegates the full reading-surface query to `ArticleDao`.
- `updateReadStatus(id, isRead)`: Updates a single article.
- `markAllRead()`: Marks all unread articles as read.
- `markFeedRead(feedId)`: Marks unread articles for a specific feed.
- `deleteOldReadArticles(cutoffTime, keepFavorites)`: Cleans up old read articles while respecting favorites.

The repository keeps write paths transactional where appropriate and isolates reader-only content from feed-owned article metadata.

**Section sources**
- [NewsRepository.kt:137-154](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L137-L154)

### UI State and Filtering Integration
`ArticleListViewModel` owns the current query, which includes:

- Source: all, uncategorized, feed, feeds, category, favorite feeds.
- Filter: all, unread, favorites.
- Search text.
- Sort order.

It maps the DAO stream into a simple UI state: loading, empty, or content with a list of articles. Importantly, the ViewModel does not perform secondary in-memory filtering; the DAO query already applies source, filter, search, and sort.

`ArticleQuery.Filter` includes `ALL`, `UNREAD`, and `FAVORITES`. The `UNREAD` filter corresponds directly to the DAO’s `isRead = 0` condition.

```mermaid
classDiagram
class ArticleQuery {
+Source source
+Filter filter
+string search
+boolean newestFirst
}
class Source {
<<interface>>
+string key
}
class Filter {
<<enum>>
ALL
UNREAD
FAVORITES
}
class ArticleListUiState {
<<sealed>>
}
class Loading
class Empty
class Content {
+Article[] articles
}
ArticleQuery --> Filter : "uses"
ArticleQuery --> Source : "uses"
ArticleListUiState <|-- Loading
ArticleListUiState <|-- Empty
ArticleListUiState <|-- Content
```

**Diagram sources**
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

**Section sources**
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

### RecyclerView and List UI Behavior
The list screen uses `ArticleAdapter` bound to a `ListAdapter` with `DiffUtil`. Each row displays:

- Title
- Stripped description
- Source name
- Relative date
- Thumbnail image
- Favorite button

The adapter currently does not draw a dedicated “unread” badge. Instead, unread status is primarily reflected through:

- The `UNREAD` filter chip.
- Drawer unread badges.
- Navigation behavior: tapping an article opens the detail screen and marks it read.

The layout file defines the card structure, thumbnail, favorite button, description, source, and date. There is no explicit read/unread indicator view in the current layout.

```mermaid
flowchart TD
Item["Article Row"] --> Bind["Bind Article Data"]
Bind --> Title["Show Title"]
Bind --> Description["Strip HTML and Show Description"]
Bind --> Source["Show Feed Name"]
Bind --> Date["Show Relative Date"]
Bind --> Thumbnail["Load Thumbnail"]
Bind --> Favorite["Show Favorite Icon"]
Bind --> Click["Open Detail Activity"]
```

**Diagram sources**
- [ArticleAdapter.kt:44-93](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L44-L93)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)

**Section sources**
- [ArticleAdapter.kt:20-177](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L177)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)

### Detail Screen Read-State Logic
When the user opens an article:

1. `MainActivity` starts `ArticleDetailActivity`.
2. Immediately after starting the detail screen, `MainActivity` calls `repository.updateReadStatus(article.id, true)`.
3. `ArticleDetailActivity` observes the same article row through `repository.observeArticleById(articleId)`.
4. On first load, if the article was unread, it marks it read again to ensure consistency.
5. Manual menu actions allow explicitly marking an article as read or unread.

Because the detail screen observes the same Room row, changes made in the list or detail screen propagate back to the list automatically.

```mermaid
sequenceDiagram
participant MainActivity as "MainActivity"
participant Detail as "ArticleDetailActivity"
participant Repository as "NewsRepository"
participant Dao as "ArticleDao"
MainActivity->>Detail : Start detail activity
MainActivity->>Repository : updateReadStatus(articleId, true)
Repository->>Dao : updateReadStatus(id, isRead)
Detail->>Repository : observeArticleById(articleId)
Repository->>Dao : observeArticleById(id)
Dao-->>Detail : Article?
Detail->>Detail : If first load and unread, mark read
Detail->>Repository : updateReadStatus(articleId, true)
```

**Diagram sources**
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)
- [ArticleDetailActivity.kt:457-467](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L457-L467)

**Section sources**
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)
- [ArticleDetailActivity.kt:457-467](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L457-L467)

### Bulk Operations for Marking Multiple Articles as Read
The app supports two bulk operations:

| Operation | Trigger | Behavior |
|---|---|---|
| Mark all read | Main menu action | Confirms with dialog, then calls `repository.markAllRead()` |
| Mark feed read | Per-feed drawer popup | Confirms with dialog, then calls `repository.markFeedRead(feedId)` |

Both operations return the number of affected rows and display a toast message using pluralized strings.

```mermaid
flowchart TD
Start(["Bulk Read Action"]) --> Confirm["Show Confirmation Dialog"]
Confirm --> Cancel{"User Cancels?"}
Cancel --> |Yes| End(["Cancel"])
Cancel --> |No| Choose{"Operation Type"}
Choose --> All["Mark All Read"]
Choose --> Feed["Mark Feed Read"]
All --> CallAll["repository.markAllRead()"]
Feed --> CallFeed["repository.markFeedRead(feedId)"]
CallAll --> ToastAll["Show 'all read' toast with count"]
CallFeed --> ToastFeed["Show 'feed read' toast with count"]
ToastAll --> End
ToastFeed --> End
```

**Diagram sources**
- [MainActivity.kt:326-365](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L326-L365)
- [NewsRepository.kt:141-142](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L141-L142)
- [ArticleDao.kt:179-185](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L179-L185)

**Section sources**
- [MainActivity.kt:297-365](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L297-L365)
- [NewsRepository.kt:141-142](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L141-L142)
- [ArticleDao.kt:179-185](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L179-L185)

### Visual Indicators and User Feedback
Current visual feedback for read/unread status includes:

- **Drawer badges**: Unread counts per feed and aggregate unread counts.
- **Filter chips**: Highlighted chip shows whether the list is filtered to all, unread, or favorites.
- **Navigation behavior**: Tapping an article marks it read, removing it from unread views.
- **Toasts**: Bulk operations report how many articles were marked read.

There is no per-row unread badge in the current list layout. If a visual unread indicator is added later, it should bind to `article.isRead` and remain consistent with the DAO filter and repository updates.

**Section sources**
- [MainActivity.kt:180-248](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L180-L248)
- [MainActivity.kt:445-480](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L480)
- [MainActivity.kt:326-365](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L326-L365)

## Dependency Analysis
The read/unread feature follows a layered dependency pattern:

```mermaid
graph LR
UI_Main["MainActivity"] --> VM["ArticleListViewModel"]
UI_Main --> Adapter["ArticleAdapter"]
UI_Detail["ArticleDetailActivity"] --> Repo["NewsRepository"]
VM --> Repo
Repo --> DAO["ArticleDao"]
DAO --> DB["Room / SQLite"]
```

Key relationships:

- `MainActivity` drives list rendering and bulk read operations.
- `ArticleListViewModel` holds query state and forwards it to the repository.
- `NewsRepository` abstracts DAO calls and can group writes in transactions.
- `ArticleDao` implements SQL queries and Room-generated operations.
- `Article` is the persisted domain model.

Potential coupling concerns:

- The ViewModel depends on repository methods that accept string tokens (`sourceType`, `filterType`). These tokens must match the DAO query expectations.
- The UI relies on DAO flows for reactive updates; any change to query parameters affects observed results immediately.
- Bulk operations depend on correct confirmation dialogs and toast messages to provide user feedback.

**Diagram sources**
- [MainActivity.kt:367-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L578)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleDao.kt:11-14](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L14)

**Section sources**
- [MainActivity.kt:367-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L578)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleDao.kt:11-14](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L14)

## Performance Considerations
For large article collections, the implementation already includes several performance-oriented design choices:

- **Database indexes**: The `Article` entity indexes `isRead`, `pubDate`, and `guid` plus `feedId`, improving filtering, sorting, and deduplication.
- **Reactive queries**: `Flow` streams from Room avoid unnecessary recomputation and let the UI react only to real changes.
- **Single source of truth**: The reading surface query executes in Room rather than in-memory filtering, preventing drift between displayed data and database state.
- **Bounded search length**: The ViewModel limits search input to reduce expensive substring scans.
- **Deterministic ordering**: Queries use `pubDate` and `id` to ensure stable ordering even when timestamps collide.
- **Bulk updates**: `markAllRead` and `markFeedRead` operate at the database level instead of updating rows one by one from the UI thread.
- **Cleanup of old read articles**: `deleteOldReadArticles` removes old read items while optionally preserving favorites.

Recommendations for further optimization:

- Avoid triggering network requests solely because `isRead` changes; read-state updates are local.
- When adding per-row unread indicators, bind them to existing flows rather than reloading entire lists.
- Keep bulk operations asynchronous and provide clear user feedback through toasts or progress indicators.
- Monitor query complexity if additional filters or joins are introduced to `observeArticles`.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Article remains unread after opening | Detail screen did not mark read, or list navigated without calling update | Verify `MainActivity.openArticleDetail` and `ArticleDetailActivity` first-load logic call `updateReadStatus` |
| Unread badge does not update | Drawer or UI is not observing unread counts | Ensure `observeUnreadCountsByFeed` is collected and drawer rebuilds |
| Filter chip shows wrong state | UI chip state and ViewModel query are out of sync | Use the ViewModel’s query flow to mirror chip selection |
| Bulk operation reports zero changes | No unread articles matched the scope | Check current filter and selected feed before confirming |
| List flickers or reloads unexpectedly | Large dataset or inefficient diffing | Rely on `ListAdapter` with `DiffUtil`; avoid manual `notifyDataSetChanged` |
| Search feels slow | Very long search string or complex query | Enforce maximum search length and avoid unnecessary joins |

**Section sources**
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)
- [ArticleListViewModel.kt:45-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L45-L57)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Conclusion
The read/unread status management system is centered on a clear separation of concerns:

- The `Article` entity persists read state.
- `ArticleDao` provides precise queries and bulk updates.
- `NewsRepository` exposes stable APIs for UI and background code.
- `ArticleListViewModel` owns query state and integrates filtering with the reading surface.
- `MainActivity` handles list navigation, bulk operations, and user feedback.
- `ArticleDetailActivity` ensures articles are marked read when opened and supports manual toggles.

The current implementation favors correctness and reactivity over heavy UI decoration: unread status is primarily expressed through filtering, drawer badges, and navigation behavior. Bulk operations are efficient and user-visible, and the architecture scales well to larger article collections through indexed queries and reactive streams.

[No sources needed since this section summarizes without analyzing specific files]