# Content Organization

<cite>
**Referenced Files in This Document**
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleAdapter.kt](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [activity_main.xml](file://app/src/main/res/layout/activity_main.xml)
- [ArticleQueryDaoTest.kt](file://app/src/test/java/com/newsreader/data/dao/ArticleQueryDaoTest.kt)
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
This document explains how the application organizes content through read/unread tracking, favorites, search, and filtering. It focuses on:
- Filter chips for All, Unread, and Favorites.
- Sorting by Newest or Oldest.
- Text search across titles, descriptions, authors, and extracted reader content.
- ViewModel state management with `SavedStateHandle`.
- RecyclerView adapter behavior for efficient list rendering.
- Room queries that perform filtering and sorting at the database level.
- Bulk operations such as marking all articles read.
- Performance guidance for large article collections.

The implementation intentionally keeps UI logic separate from data logic: the ViewModel composes a query, the repository forwards it to Room, and the adapter only renders what the stream emits.

## Project Structure
Content organization spans three layers:
- UI layer: `MainActivity` binds filter chips and sort controls to the ViewModel; `ArticleAdapter` renders articles.
- Presentation layer: `ArticleListViewModel` owns the current query and exposes a single UI state flow.
- Data layer: `NewsRepository` delegates to `ArticleDao`, which executes SQL-based filtering, search, and ordering.

```mermaid
graph TB
MainActivity["MainActivity<br/>Filter chips, sort popup, bulk actions"] --> ArticleListViewModel["ArticleListViewModel<br/>Query + SavedStateHandle"]
ArticleListViewModel --> NewsRepository["NewsRepository<br/>Flow passthrough"]
NewsRepository --> ArticleDao["ArticleDao<br/>Room queries"]
ArticleDao --> ArticlesTable["articles table<br/>isRead, isFavorite, pubDate, guid"]
MainActivity --> ArticleAdapter["ArticleAdapter<br/>RecyclerView + Glide"]
```

**Diagram sources**
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)

**Section sources**
- [MainActivity.kt:100-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L100-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)

## Core Components
- **Article model**: Stores per-article flags `isRead` and `isFavorite`, publication date, identifiers, and text fields used by search.
- **ArticleQuery**: Encapsulates source, filter, search text, and sort direction. The filter enum currently supports All, Unread, and Favorites.
- **ArticleListViewModel**: Owns the query, persists it through `SavedStateHandle`, and maps DAO results to loading/empty/content UI states.
- **NewsRepository**: Exposes flows for reading and writes for updating read/favorite status and bulk operations.
- **ArticleDao**: Implements the main `observeArticles` query combining source selection, unread/favorites filtering, substring search, and newest-first/oldest-first ordering.
- **ArticleAdapter**: Renders articles using `ListAdapter` with `DiffUtil`, handles favorite toggling callbacks, and formats dates and thumbnails.
- **MainActivity**: Binds chip selections and sort options to the ViewModel, observes query changes to keep chips synchronized, and performs bulk operations.

**Section sources**
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [Article.kt:27-40](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L40)
- [ArticleListUiState.kt:5-11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L11)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:117-150](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L150)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)

## Architecture Overview
The content organization pipeline uses reactive flows so that changing a filter, search term, or sort order automatically recomputes the result set in Room rather than filtering already-loaded items in memory.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "MainActivity"
participant ViewModel as "ArticleListViewModel"
participant Repository as "NewsRepository"
participant Dao as "ArticleDao"
participant Database as "SQLite"
participant Adapter as "ArticleAdapter"
User->>Activity : Tap filter chip or sort button
Activity->>ViewModel : setFilter() / setNewestFirst()
ViewModel->>Repository : observeArticles(sourceType, filterType, search, newestFirst)
Repository->>Dao : Forward parameters
Dao->>Database : Execute combined WHERE + ORDER BY
Database-->>Dao : Flow<List<Article>>
Dao-->>Repository : Flow<List<Article>>
Repository-->>ViewModel : Flow<List<Article>>
ViewModel->>ViewModel : Map to ArticleListUiState
ViewModel-->>Activity : StateFlow<ArticleListUiState>
Activity->>Adapter : Submit new article list
Adapter-->>User : Updated RecyclerView
```

**Diagram sources**
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)

## Detailed Component Analysis

### Read/Unread Status Tracking
- Each article has an `isRead` flag indexed in the database.
- The main query filters by `filterType = UNREAD` when the Unread chip is selected.
- Bulk operations mark all unread articles as read or mark a specific feed’s unread articles as read.
- Unread counts are exposed per feed and as a total count for drawer badges and summary views.

```mermaid
flowchart TD
Start(["User marks article read"]) --> Toggle["Update isRead via repository"]
Toggle --> DBWrite["ArticleDao.updateReadStatus(id, true)"]
DBWrite --> Stream["observeArticles re-evaluates filter"]
Stream --> UI["UI reflects updated list"]
```

**Diagram sources**
- [ArticleDao.kt:176-185](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L176-L185)
- [NewsRepository.kt:141-142](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L141-L142)
- [ArticleDao.kt:45-61](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L61)

**Section sources**
- [Article.kt:38-39](file://app/src/main/java/com/newsreader/data/model/Article.kt#L38-L39)
- [ArticleDao.kt:28-29](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L28-L29)
- [ArticleDao.kt:176-185](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L176-L185)
- [NewsRepository.kt:141-142](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L141-L142)
- [MainActivity.kt:349-365](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L349-L365)

### Favorites System
- Each article has an `isFavorite` flag.
- The Favorites chip filters by `filterType = FAVORITES`.
- Tapping the star icon in the list toggles the favorite status through the repository.
- Favorite feeds are a separate concept: they filter articles by feeds marked as favorites, not by article favorites.

```mermaid
classDiagram
class Article {
+Long id
+Boolean isRead
+Boolean isFavorite
+String title
+String description
+String author
+Long pubDate
}
class ArticleAdapter {
+onItemClick(article)
+onFavoriteClick(article)
}
class MainActivity {
+setupFilters()
+confirmMarkAllRead()
}
class ArticleListViewModel {
+query : StateFlow
+uiState : StateFlow
+setFilter(filter)
+setSearch(search)
+setNewestFirst(flag)
}
class NewsRepository {
+updateFavoriteStatus(id, isFavorite)
+markAllRead()
}
class ArticleDao {
+updateFavoriteStatus(id, isFavorite)
+markAllRead()
+observeArticles(...)
}
ArticleAdapter --> MainActivity : "favorite callback"
MainActivity --> NewsRepository : "toggle favorite"
NewsRepository --> ArticleDao : "persist favorite"
ArticleListViewModel --> NewsRepository : "observe filtered articles"
ArticleDao --> Article : "reads/writes"
```

**Diagram sources**
- [Article.kt:27-40](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L40)
- [ArticleAdapter.kt:86-92](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L86-L92)
- [MainActivity.kt:371-388](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L371-L388)
- [ArticleListViewModel.kt:63-73](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L63-L73)
- [NewsRepository.kt:150-150](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L150-L150)
- [ArticleDao.kt:187-188](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L187-L188)

**Section sources**
- [Article.kt:39-39](file://app/src/main/java/com/newsreader/data/model/Article.kt#L39-L39)
- [ArticleDao.kt:25-26](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L25-L26)
- [ArticleDao.kt:187-188](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L187-L188)
- [NewsRepository.kt:150-150](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L150-L150)
- [MainActivity.kt:371-388](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L371-L388)
- [ArticleAdapter.kt:72-88](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L72-L88)

### Search Functionality
- Search text is trimmed and bounded to avoid pathological input.
- The DAO query searches title, description, author, and extracted reader HTML using case-insensitive substring matching.
- The ViewModel passes the search string directly into the repository and DAO without additional in-memory filtering.

```mermaid
flowchart TD
Input["User types search text"] --> ViewModel["ArticleListViewModel.setSearch()"]
ViewModel --> Repository["NewsRepository.observeArticles()"]
Repository --> DAO["ArticleDao.observeArticles()"]
DAO --> Query["SQL instr(lower(...), lower(:search))"]
Query --> Result["Filtered article stream"]
Result --> UI["RecyclerView updates"]
```

**Diagram sources**
- [ArticleListViewModel.kt:67-69](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L67-L69)
- [ArticleListViewModel.kt:130-134](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L130-L134)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:62-69](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L62-L69)

**Section sources**
- [ArticleListViewModel.kt:67-69](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L67-L69)
- [ArticleListViewModel.kt:130-134](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L130-L134)
- [ArticleDao.kt:62-69](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L62-L69)
- [ArticleQueryDaoTest.kt:280-296](file://app/src/test/java/com/newsreader/data/dao/ArticleQueryDaoTest.kt#L280-L296)

### Filtering Capabilities Using Filter Chips
- The layout defines filter chips for All, Unread, and Favorites.
- Chip selections call `setFilter` on the ViewModel.
- The ViewModel persists the selected filter and rebuilds the query.
- The activity mirrors the ViewModel’s current filter back to the chip group to prevent UI drift.

```mermaid
sequenceDiagram
participant User as "User"
participant Chip as "ChipGroup"
participant Activity as "MainActivity"
participant ViewModel as "ArticleListViewModel"
participant Repository as "NewsRepository"
participant Dao as "ArticleDao"
User->>Chip : Select Unread
Chip->>Activity : onCheckedChangeListener
Activity->>ViewModel : setFilter(UNREAD)
ViewModel->>Repository : observeArticles(filterType="UNREAD")
Repository->>Dao : execute query
Dao-->>Repository : Flow<List<Article>>
Repository-->>ViewModel : Flow<List<Article>>
ViewModel-->>Activity : uiState.Content
Activity->>Chip : check(UNREAD) to mirror state
```

**Diagram sources**
- [activity_main.xml:73-106](file://app/src/main/res/layout/activity_main.xml#L73-L106)
- [MainActivity.kt:445-479](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L479)
- [ArticleListViewModel.kt:63-65](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L63-L65)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [ArticleDao.kt:57-61](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L57-L61)

**Section sources**
- [activity_main.xml:73-106](file://app/src/main/res/layout/activity_main.xml#L73-L106)
- [MainActivity.kt:445-479](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L479)
- [ArticleListUiState.kt:5-11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L11)
- [ArticleListViewModel.kt:63-65](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L63-L65)
- [ArticleDao.kt:57-61](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L57-L61)

### Sorting: Newest and Oldest
- Sorting is controlled by a boolean `newestFirst`.
- A toolbar button opens a popup menu offering Newest and Oldest.
- The DAO uses conditional ordering based on this flag.
- The activity updates the sort button icon and content description to reflect the current order.

```mermaid
flowchart TD
Click["Tap sort button"] --> Popup["Show Newest/Oldest popup"]
Popup --> ViewModel["setNewestFirst(true/false)"]
ViewModel --> Repository["observeArticles(newestFirst)"]
Repository --> DAO["ORDER BY CASE WHEN newestFirst THEN pubDate DESC ELSE pubDate ASC"]
DAO --> List["Updated article list"]
```

**Diagram sources**
- [MainActivity.kt:492-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L492-L509)
- [ArticleListViewModel.kt:71-73](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L71-L73)
- [ArticleDao.kt:70-75](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L70-L75)

**Section sources**
- [MainActivity.kt:492-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L492-L509)
- [ArticleListViewModel.kt:71-73](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L71-L73)
- [ArticleDao.kt:70-75](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L70-L75)

### ViewModel State Management
- The ViewModel holds a `MutableStateFlow<ArticleQuery>` and exposes it as immutable.
- `uiState` is derived from the query using `flatMapLatest`, ensuring only one active query stream is observed.
- `stateIn` initializes the UI state as Loading while subscriptions start.
- `SavedStateHandle` persists source type, source IDs, filter, search text, and sort direction across configuration changes and process recreation.

```mermaid
classDiagram
class ArticleListViewModel {
-_query : MutableStateFlow
+query : StateFlow
+uiState : StateFlow
+setSource(source)
+setFilter(filter)
+setSearch(search)
+setNewestFirst(flag)
-updateQuery(newQuery)
-restoreQuery()
}
class ArticleQuery {
+source : Source
+filter : Filter
+search : String
+newestFirst : Boolean
}
class ArticleListUiState {
<<sealed>>
}
ArticleListViewModel --> ArticleQuery : "owns"
ArticleListViewModel --> ArticleListUiState : "emits"
```

**Diagram sources**
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListViewModel.kt:96-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L120)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

**Section sources**
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleListViewModel.kt:75-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L94)
- [ArticleListViewModel.kt:96-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L120)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

### RecyclerView Adapter Implementation
- Uses `ListAdapter` with a custom `DiffUtil.ItemCallback` comparing by article ID and equality.
- Handles click-to-open and favorite toggle callbacks.
- Formats relative dates and strips HTML from descriptions for display.
- Loads thumbnails through Glide, falling back to placeholders and respecting offline mode.

```mermaid
classDiagram
class ArticleAdapter {
-onItemClick : (Article)->Unit
-onFavoriteClick : (Article)->Unit
-feedMap : Map<Long,String>
+onCreateViewHolder(parent, viewType)
+onBindViewHolder(holder, position)
}
class ArticleViewHolder {
+bind(article)
+setFeedName(name)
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
- [ArticleAdapter.kt:168-176](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L168-L176)

**Section sources**
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [ArticleAdapter.kt:36-93](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L36-L93)
- [ArticleAdapter.kt:95-115](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L95-L115)
- [ArticleAdapter.kt:168-176](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L168-L176)

### Database Queries for Efficient Content Retrieval
- The primary query joins articles with feeds and reader content to support source filtering, unread/favorites filtering, search, and ordering in one pass.
- Indices exist on `feedId`, `pubDate`, `isRead`, `isFavorite`, and a unique `(guid, feedId)` pair.
- Bulk reads and writes use dedicated DAO methods returning changed row counts where appropriate.

```mermaid
erDiagram
ARTICLES {
long id PK
long feedId FK
string title
string link
string description
string content
long pubDate
string author
string imageUrl
boolean isRead
boolean isFavorite
string guid
string enclosureUrl
string enclosureType
string externalUrl
long mediaDurationMillis
}
FEEDS {
long id PK
long categoryId FK
boolean isFavorite
}
READER_CONTENT {
long articleId PK
string html
}
FEEDS ||--o{ ARTICLES : "has many"
ARTICLES ||--|| READER_CONTENT : "has one"
```

**Diagram sources**
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleDao.kt:176-185](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L176-L185)
- [ArticleDao.kt:198-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L198-L199)

## Dependency Analysis
The content organization feature follows a clear dependency chain:
- UI depends on ViewModel for query state and UI state.
- ViewModel depends on Repository for reactive data access.
- Repository depends on DAO for Room-backed queries and writes.
- DAO depends on indexed columns and joins for performance.

```mermaid
graph LR
MainActivity["MainActivity"] --> ArticleListViewModel["ArticleListViewModel"]
ArticleListViewModel --> NewsRepository["NewsRepository"]
NewsRepository --> ArticleDao["ArticleDao"]
ArticleDao --> ArticleModel["Article"]
MainActivity --> ArticleAdapter["ArticleAdapter"]
```

**Diagram sources**
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:117-150](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L150)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)

**Section sources**
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:117-150](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L150)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)

## Performance Considerations
- Prefer database-side filtering and sorting: the main query combines source, filter, search, and ordering in Room, avoiding in-memory recomputation.
- Keep search strings short: the ViewModel bounds search length to reduce substring scanning cost.
- Use indices: the schema indexes `isRead`, `isFavorite`, `pubDate`, and `feedId`; these improve filtering and ordering.
- Avoid redundant UI state: the ViewModel maps DAO results directly to UI state, preventing two representations of the same data.
- For large collections:
  - Rely on pagination if needed; the current streams return lists, so consider adding page size and offset parameters when scaling beyond thousands of rows.
  - Limit expensive search scopes: the current search includes title, description, author, and reader HTML; ensure extracted HTML is not excessively large.
  - Batch writes: bulk operations like `markAllRead` and `deleteOldReadArticles` are implemented as single SQL statements.
  - Monitor image loading: the adapter uses Glide with cache-only requests offline and placeholders to avoid network overhead.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
- Filter chips do not match the displayed list:
  - Verify that the activity mirrors the ViewModel’s query filter back to the chip group.
  - Ensure no other code path resets the filter unexpectedly.
- Favorites toggle does not persist:
  - Confirm that the adapter’s favorite click calls the repository update method.
  - Check that the DAO `updateFavoriteStatus` is invoked and that the query filters by `isFavorite`.
- Mark all read does nothing:
  - Confirm the confirmation dialog triggers `repository.markAllRead()` and that the returned count is shown.
  - Validate that unread counts drop after the operation.
- Search returns unexpected results:
  - Remember that search is substring-based and case-insensitive over multiple fields.
  - Ensure the search string is trimmed and within the configured maximum length.

**Section sources**
- [MainActivity.kt:461-479](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L461-L479)
- [MainActivity.kt:371-388](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L371-L388)
- [MainActivity.kt:349-365](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L349-L365)
- [ArticleDao.kt:187-188](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L187-L188)
- [ArticleDao.kt:176-181](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L176-L181)
- [ArticleListViewModel.kt:130-134](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L130-L134)
- [ArticleQueryDaoTest.kt:335-344](file://app/src/test/java/com/newsreader/data/dao/ArticleQueryDaoTest.kt#L335-L344)

## Conclusion
Content organization in this project is built around a clean separation of concerns:
- The ViewModel owns query state and persistence.
- The repository delegates to Room.
- The DAO performs filtering, search, and ordering efficiently.
- The adapter renders data without owning business logic.
- Filter chips and sort controls provide intuitive user interactions backed by reactive streams.

For extending the system:
- Add new filters by extending the filter enum and DAO query.
- Implement custom filters by composing additional conditions in the DAO query.
- Introduce pagination by adding page-aware query methods.
- Expand bulk operations by adding batch DAO methods and safe UI confirmations.

[No sources needed since this section summarizes without analyzing specific files]