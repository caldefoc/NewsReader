# Article Management API

<cite>
**Referenced Files in This Document**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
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
This document provides detailed API documentation for article management operations exposed by the `NewsRepository`. It focuses on reading, inserting, updating, and querying articles, including Flow-based reactive streams, advanced filtering and sorting, batch operations, read/unread status tracking, favorite system behavior, unread count calculations, and performance considerations for large datasets.

The repository delegates most persistence logic to Room DAOs while providing a stable application-facing interface. The primary data model is the `Article` entity, which includes fields for identification, feed association, content, publication metadata, media attachments, and user state such as read and favorite flags.

## Project Structure
Article-related functionality spans three main layers:

- **Model layer**: Defines the `Article` entity and its database constraints.
- **DAO layer**: Declares Room queries, insert/update/delete operations, and reactive streams.
- **Repository layer**: Exposes clean APIs to UI components and background workers, delegating to DAOs and optionally grouping writes in transactions.

```mermaid
graph TB
ViewModel["ArticleListViewModel"]
Repository["NewsRepository"]
Dao["ArticleDao"]
Model["Article"]
Database["Room Database"]
ViewModel --> Repository
Repository --> Dao
Dao --> Database
Repository --> Model
Dao --> Model
```

**Diagram sources**
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

## Core Components
The article management API centers around these responsibilities:

- **Reading and observing articles**: Reactive lists via `Flow<List<Article>>`, including all articles, per-feed articles, category-scoped articles, favorites, unread items, and a unified query stream.
- **Lifecycle mutations**: Insert single or multiple articles, update existing articles, mark read status, toggle favorites, and update extracted reader content.
- **Counts and cleanup**: Unread counts, global and per-feed read marking, and deletion of old read articles with optional favorite protection.
- **Advanced querying**: A single composite query supports source selection (all, uncategorized, feed, feeds list, category, favorite feeds), filter type (all, unread, favorites), full-text search across title/description/content/author/reader HTML, and newest-first or oldest-first ordering.

**Section sources**
- [NewsRepository.kt:106-154](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L106-L154)
- [ArticleDao.kt:13-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L13-L83)
- [ArticleDao.kt:104-202](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L104-L202)

## Architecture Overview
The article API follows a layered architecture:

- The UI layer uses `ArticleListViewModel` to build a query model and subscribe to repository flows.
- `NewsRepository` exposes stable methods that map UI parameters into DAO calls.
- `ArticleDao` performs SQL operations through Room, returning either `Flow` streams or suspend functions for one-shot operations.
- `Article` is the persisted domain object with indexes supporting efficient filtering and sorting.

```mermaid
sequenceDiagram
participant UI as "UI Layer"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao"
participant DB as "Room Database"
UI->>VM : Update query (source, filter, search, order)
VM->>Repo : observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)
Repo->>DAO : observeArticles(...)
DAO->>DB : Execute combined WHERE + ORDER BY query
DB-->>DAO : Articles stream
DAO-->>Repo : Flow<List<Article>>
Repo-->>VM : Flow<List<Article>>
VM-->>UI : StateFlow<ArticleListUiState>
```

**Diagram sources**
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Detailed Component Analysis

### Article Data Model
The `Article` entity represents a stored news item. Key characteristics include:

- Primary key auto-generated identifier.
- Foreign key relationship to `Feed`, with cascade delete.
- Important indexes on `feedId`, `pubDate`, `isRead`, `isFavorite`, and a unique index on `guid` plus `feedId`.
- Fields for title, link, description, content, publication date, author, image URL, read/favorite flags, GUID, enclosure metadata, external URL, and media duration.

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

### Reading and Observing Articles

#### getAllArticles()
- **Purpose**: Returns a reactive stream of all articles, ordered by publication date descending and then by ID descending.
- **Return type**: `Flow<List<Article>>`
- **Behavior**: Room continuously emits updated lists when underlying tables change.

**Section sources**
- [NewsRepository.kt:107](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L107)
- [ArticleDao.kt:13-14](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L13-L14)

#### getArticlesByCategory(categoryId: Long)
- **Purpose**: Returns articles belonging to feeds under a specific category.
- **Parameters**:
  - `categoryId`: Category identifier.
- **Return type**: `Flow<List<Article>>`
- **Behavior**: Joins through feeds to select articles whose feed belongs to the given category.

**Section sources**
- [NewsRepository.kt:110](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L110)
- [ArticleDao.kt:19-20](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L19-L20)

#### getFavoriteArticles()
- **Purpose**: Returns articles marked as favorites.
- **Return type**: `Flow<List<Article>>`
- **Behavior**: Filters by `isFavorite = true`.

**Section sources**
- [NewsRepository.kt:112](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L112)
- [ArticleDao.kt:25-26](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L25-L26)

#### getUnreadArticles()
- **Purpose**: Returns unread articles.
- **Return type**: `Flow<List<Article>>`
- **Behavior**: Filters by `isRead = false`.

**Section sources**
- [NewsRepository.kt:113](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L113)
- [ArticleDao.kt:28-29](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L28-L29)

#### observeArticles()
- **Purpose**: Unified query stream powering the reading surface. Supports source selection, filtering, text search, and ordering entirely in SQL.
- **Parameters**:
  - `sourceType`: Source selector token such as all, uncategorized, feed, feeds list, category, or favorite feeds.
  - `sourceId`: Identifier used by feed/category/favorite-feeds source types.
  - `sourceIds`: List of feed IDs used by multi-feed source selection; never empty at the DAO level.
  - `filterType`: Filter selector such as all, unread, or favorites.
  - `search`: Text query matched against title, description, content, author, and reader HTML.
  - `newestFirst`: Boolean controlling sort direction.
- **Return type**: `Flow<List<Article>>`
- **Behavior**:
  - Applies source conditions using LEFT JOINs to feeds and reader content.
  - Applies filter conditions for unread and favorites.
  - Performs case-insensitive substring matching across multiple text fields.
  - Orders results by publication date and ID according to the requested direction.

```mermaid
flowchart TD
Start(["observeArticles Entry"]) --> SourceCheck["Apply sourceType condition<br/>ALL / UNCATEGORIZED / FEED / FEEDS / CATEGORY / FAVORITE_FEEDS"]
SourceCheck --> FilterCheck["Apply filterType condition<br/>ALL / UNREAD / FAVORITES"]
FilterCheck --> SearchCheck{"Search provided?"}
SearchCheck --> |No| OrderCheck["Apply ordering based on newestFirst"]
SearchCheck --> |Yes| TextMatch["Match search against title, description, content, author, reader HTML"]
TextMatch --> OrderCheck
OrderCheck --> Emit["Emit Flow<List<Article>>"]
```

**Diagram sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)

**Section sources**
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)

### Lifecycle Mutations

#### insertArticle(article: Article)
- **Purpose**: Inserts a single article. Uses replace conflict strategy, so duplicate rows are overwritten.
- **Parameters**:
  - `article`: Article entity to insert.
- **Return type**: `Long` row ID.
- **Use case**: Initial article creation or explicit replacement.

**Section sources**
- [NewsRepository.kt:144](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L144)
- [ArticleDao.kt:104-105](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L104-L105)

#### insertArticles(articles: List<Article>)
- **Purpose**: Batch inserts multiple articles.
- **Parameters**:
  - `articles`: List of articles to insert.
- **Return type**: `Unit`
- **Use case**: Bulk sync ingestion where individual return values are not required.

**Section sources**
- [NewsRepository.kt:145](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L145)
- [ArticleDao.kt:107-108](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L107-L108)

#### upsertArticleFromFetch(article: Article)
- **Purpose**: Safely refreshes fetched article metadata without resetting user-owned read/favorite state.
- **Parameters**:
  - `article`: Article with fresh feed metadata.
- **Return type**: `Long`; positive value indicates a genuine insertion, non-positive indicates already present or concurrent insert race.
- **Behavior**:
  - Checks whether an article with the same GUID and feed exists.
  - If absent, inserts using ignore conflict strategy.
  - If present or if a concurrent insert wins, updates only fetched metadata fields.

```mermaid
flowchart TD
Start(["upsertArticleFromFetch"]) --> CheckExisting["Lookup by guid + feedId"]
CheckExisting --> Exists{"Already exists?"}
Exists --> |Yes| UpdateMetadata["Update fetched metadata only"]
Exists --> |No| InsertIfNew["Insert with IGNORE conflict strategy"]
InsertIfNew --> InsertResult{"Insert succeeded?"}
InsertResult --> |Yes| ReturnInserted["Return inserted row ID"]
InsertResult --> |No| UpdateMetadata
UpdateMetadata --> ReturnNonPositive["Return non-positive value"]
```

**Diagram sources**
- [ArticleDao.kt:110-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L110-L168)

**Section sources**
- [NewsRepository.kt:146-147](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L146-L147)
- [ArticleDao.kt:110-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L110-L168)

#### updateArticle(article: Article)
- **Purpose**: Updates an existing article using Room’s default update behavior.
- **Parameters**:
  - `article`: Article with updated fields.
- **Return type**: `Unit`
- **Note**: Use this when you intentionally want to overwrite the entire mapped entity. For sync-safe metadata-only updates, prefer `upsertArticleFromFetch`.

**Section sources**
- [NewsRepository.kt:148](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L148)
- [ArticleDao.kt:170-171](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L170-L171)

#### markReadStatus(id: Long, isRead: Boolean)
- **Purpose**: Toggles the read flag for a specific article.
- **Parameters**:
  - `id`: Article identifier.
  - `isRead`: Desired read state.
- **Return type**: `Unit`

**Section sources**
- [NewsRepository.kt:149](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L149)
- [ArticleDao.kt:176-177](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L176-L177)

#### updateFavoriteStatus(id: Long, isFavorite: Boolean)
- **Purpose**: Toggles the favorite flag for a specific article.
- **Parameters**:
  - `id`: Article identifier.
  - `isFavorite`: Desired favorite state.
- **Return type**: `Unit`

**Section sources**
- [NewsRepository.kt:150](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L150)
- [ArticleDao.kt:187-188](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L187-L188)

#### updateContent(id: Long, content: String)
- **Purpose**: Updates the extracted reader HTML content for an article.
- **Parameters**:
  - `id`: Article identifier.
  - `content`: Sanitized reader HTML.
- **Return type**: `Unit`

**Section sources**
- [NewsRepository.kt:151](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L151)
- [ArticleDao.kt:190-191](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L190-L191)

### Advanced Query Methods

#### observeArticles()
See the dedicated section above for parameters, behavior, and flow diagram.

#### getArticlesByCategory(categoryId: Long)
See the dedicated section above.

#### getFavoriteArticles()
See the dedicated section above.

#### getUnreadArticles()
See the dedicated section above.

### Batch Operations

#### insertArticles(articles: List<Article>)
- **Purpose**: Batch insert multiple articles.
- **Parameters**:
  - `articles`: List of articles.
- **Return type**: `Unit`
- **Performance note**: Suitable for bulk sync; however, very large batches may still benefit from transactional grouping at higher layers.

**Section sources**
- [NewsRepository.kt:145](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L145)
- [ArticleDao.kt:107-108](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L107-L108)

### Read/Unread Status Tracking

#### markAllRead()
- **Purpose**: Marks every unread article as read.
- **Return type**: `Int` number of affected rows.
- **Use case**: Global “mark all read” action.

**Section sources**
- [NewsRepository.kt:141](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L141)
- [ArticleDao.kt:179-181](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L179-L181)

#### markFeedRead(feedId: Long)
- **Purpose**: Marks all unread articles for a specific feed as read.
- **Parameters**:
  - `feedId`: Feed identifier.
- **Return type**: `Int` number of affected rows.

**Section sources**
- [NewsRepository.kt:142](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L142)
- [ArticleDao.kt:183-185](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L183-L185)

### Favorite System Implementation
Favorites are stored directly on the `Article` entity and supported by:

- Filtering via `getFavoriteArticles()`.
- Toggling via `updateFavoriteStatus()`.
- Composite filtering inside `observeArticles()` using the `FAVORITES` filter type.
- Index on `isFavorite` for efficient filtering.

**Section sources**
- [ArticleDao.kt:25-26](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L25-L26)
- [ArticleDao.kt:57-61](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L57-L61)
- [ArticleDao.kt:187-188](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L187-L188)
- [Article.kt:22-23](file://app/src/main/java/com/newsreader/data/model/Article.kt#L22-L23)

### Unread Count Calculations

#### observeUnreadCount()
- **Purpose**: Reactive stream of total unread article count.
- **Return type**: `Flow<Int>`

**Section sources**
- [NewsRepository.kt:140](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L140)
- [ArticleDao.kt:89-90](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L89-L90)

#### observeUnreadCountsByFeed()
- **Purpose**: Reactive stream of unread counts grouped by feed, used for drawer badges.
- **Return type**: `Flow<List<FeedUnreadCount>>`

**Section sources**
- [NewsRepository.kt:137-138](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L137-L138)
- [ArticleDao.kt:85-87](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L85-L87)

#### getUnreadCount()
- **Purpose**: One-shot unread count.
- **Return type**: `Int`

**Section sources**
- [NewsRepository.kt:154](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L154)
- [ArticleDao.kt:201-202](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L201-L202)

### Cleanup and Cache Management

#### deleteOldReadArticles(cutoffTime: Long, keepFavorites: Boolean)
- **Purpose**: Deletes read articles older than a cutoff timestamp, optionally protecting favorited articles.
- **Parameters**:
  - `cutoffTime`: Timestamp threshold; articles with `pubDate > 0` and less than this value are eligible.
  - `keepFavorites`: When true, favorited articles are preserved even if older than cutoff.
- **Return type**: `Unit`

**Section sources**
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

### Usage Examples

#### Example: Subscribe to filtered and searched articles
- Build a query model with source, filter, search text, and sort direction.
- Call `repository.observeArticles(...)` from the ViewModel.
- Map the resulting `Flow<List<Article>>` into UI state.

```mermaid
sequenceDiagram
participant UI as "UI"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
UI->>VM : Set source, filter, search, newestFirst
VM->>Repo : observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)
Repo-->>VM : Flow<List<Article>>
VM-->>UI : ArticleListUiState.Content(list)
```

**Diagram sources**
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)

**Section sources**
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [ArticleListUiState.kt:5-11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L11)

#### Example: Mark an article read and update its favorite status
- Call `updateReadStatus(id, true)` when the user opens an article.
- Call `updateFavoriteStatus(id, true/false)` when toggling favorites.
- Observe changes through existing flows such as `getAllArticles()`, `getUnreadArticles()`, or `getFavoriteArticles()`.

**Section sources**
- [NewsRepository.kt:149-150](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L149-L150)
- [ArticleDao.kt:176-188](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L176-L188)

#### Example: Sync new articles safely
- Use `upsertArticleFromFetch(article)` during background sync.
- Rely on the method’s behavior to avoid overwriting user read/favorite state.
- Treat non-positive return values as “already present”.

**Section sources**
- [NewsRepository.kt:146-147](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L146-L147)
- [ArticleDao.kt:110-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L110-L168)

## Dependency Analysis
The article management API has clear dependency boundaries:

- `ArticleListViewModel` depends on `NewsRepository` for reactive article streams.
- `NewsRepository` depends on `ArticleDao`, `CategoryDao`, `FeedDao`, and optionally `ReaderContentDao`.
- `ArticleDao` depends on Room and the `Article` entity.
- `Article` defines schema-level constraints and indexes that influence query performance.

```mermaid
graph LR
ViewModel["ArticleListViewModel"] --> Repository["NewsRepository"]
Repository --> Dao["ArticleDao"]
Repository --> OtherDao["CategoryDao / FeedDao / ReaderContentDao"]
Dao --> Entity["Article"]
```

**Diagram sources**
- [ArticleListViewModel.kt:16-18](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L18)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleDao.kt:11-12](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L12)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)

**Section sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleDao.kt:11-12](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L12)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)

## Performance Considerations
- **Reactive streams**: All list operations return `Flow`, allowing the UI to react to database changes without polling.
- **Index usage**: The `Article` entity includes indexes on `feedId`, `pubDate`, `isRead`, `isFavorite`, and a unique index on `guid` plus `feedId`. These support common filters, sorts, and deduplication.
- **Single composite query**: `observeArticles()` performs source selection, filtering, search, and ordering in SQL, avoiding expensive in-memory filtering.
- **Deterministic ordering**: Queries use both publication date and ID to ensure stable ordering when timestamps are equal.
- **Batch operations**: `insertArticles()` reduces overhead for bulk sync, but extremely large batches should be managed carefully at higher layers.
- **Transaction grouping**: The repository provides `withTransaction()` for grouping related writes, though article write methods themselves delegate directly to DAOs.
- **Large dataset optimization tips**:
  - Prefer DAO-level filtering and sorting rather than loading full lists and filtering in memory.
  - Use targeted queries like `getArticlesByFeed`, `getArticlesByCategory`, `getUnreadArticles`, or `getFavoriteArticles` when possible.
  - Limit search scope by trimming and constraining input length at the ViewModel layer.
  - Use `deleteOldReadArticles` to manage storage growth for old read content.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
- **Unexpected duplicates after sync**:
  - Use `upsertArticleFromFetch` instead of plain insert when syncing feed documents.
  - Verify that GUID and feed ID are consistent.
- **Read or favorite state reset after sync**:
  - Avoid calling `updateArticle` with full entities during sync; prefer metadata-only updates through `upsertArticleFromFetch`.
- **Search not finding expected articles**:
  - Confirm that search text is trimmed and not excessively long.
  - Remember that search matches title, description, content, author, and reader HTML.
- **Counts not updating**:
  - Ensure observers are subscribed to `observeUnreadCount()` or `observeUnreadCountsByFeed()`.
  - Verify that read/favorite updates are committed and observed through the same database instance.
- **Performance issues with large lists**:
  - Avoid loading all articles into memory and filtering manually.
  - Use `observeArticles()` with appropriate source and filter parameters.
  - Consider pagination at the UI layer if the dataset grows significantly.

**Section sources**
- [ArticleDao.kt:110-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L110-L168)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [NewsRepository.kt:137-154](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L137-L154)

## Conclusion
The article management API in `NewsRepository` provides a clean, reactive interface for reading, writing, and querying articles. It leverages Room’s `Flow` streams, indexed entity design, and a powerful composite query to support complex filtering, sorting, and search scenarios. For safe synchronization, `upsertArticleFromFetch` protects user state while repairing fetched metadata. For performance, rely on DAO-level filtering, deterministic ordering, and batch operations, and apply cleanup strategies to manage large datasets over time.

[No sources needed since this section summarizes without analyzing specific files]