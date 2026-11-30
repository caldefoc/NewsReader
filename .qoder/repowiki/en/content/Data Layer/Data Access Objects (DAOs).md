# Data Access Objects (DAOs)

<cite>
**Referenced Files in This Document**   
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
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
This document explains the Data Access Object layer used by NewsReader to persist and query feed data, categories, extracted reader content, and user-requested downloads. It focuses on:

- CRUD operations exposed by each DAO interface.
- Complex queries for article listing, filtering, search, and unread counts.
- Transaction handling around upserts, sync metadata updates, and idempotent insert helpers.
- The relationship between `ArticleDao`, `FeedDao`, `CategoryDao`, `ReaderContentDao`, and `DownloadDao` and the underlying Room schema.
- Query optimization strategies, indexing usage, and performance considerations.
- Reactive data streams using Kotlin `Flow`.
- Error handling patterns, especially around concurrent sync and download state transitions.
- Batch operations and common query patterns with their SQL equivalents.

The DAOs are implemented with Room annotations and operate over five core entities: `Category`, `Feed`, `Article`, `ReaderContent`, and `DownloadItem`.

## Project Structure
The DAO layer lives under `com.newsreader.data.dao` and is backed by a single Room database class that declares entities, migrations, and DAO accessors.

```mermaid
graph TB
subgraph "Data Layer"
DB["NewsReaderDatabase"]
CatDao["CategoryDao"]
FeedDao["FeedDao"]
ArtDao["ArticleDao"]
RcdDao["ReaderContentDao"]
DldDao["DownloadDao"]
end
subgraph "Entities"
Category["Category"]
Feed["Feed"]
Article["Article"]
ReaderContent["ReaderContent"]
DownloadItem["DownloadItem"]
end
DB --> CatDao
DB --> FeedDao
DB --> ArtDao
DB --> RcdDao
DB --> DldDao
Category --> Feed
Feed --> Article
Article --> ReaderContent
Article --> DownloadItem
```

**Diagram sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-23](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L23)
- [Article.kt:9-26](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L26)
- [ReaderContent.kt:16-26](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L26)
- [DownloadItem.kt:42-57](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L57)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)

## Core Components
The DAO interfaces define the application’s persistence contract:

| DAO | Primary Responsibility | Key Patterns |
| --- | --- | --- |
| `ArticleDao` | Article listing, filtering, search, read/favorite toggles, sync-safe upsert, cache cleanup | Reactive `Flow` lists, complex multi-source query, transactional upsert, batch insert |
| `FeedDao` | Feed CRUD, category grouping, favorite toggle, sync metadata and failure tracking, HTTP validators | Narrow update queries, idempotent add-request helper |
| `CategoryDao` | Category CRUD and ordering, idempotent add-request helper | Simple reactive list and count |
| `ReaderContentDao` | Persist and retrieve sanitized reader HTML per article | Separate table from article body; replace-on-conflict upsert |
| `DownloadDao` | Manage offline file requests and lifecycle states | State-machine-style guarded updates, flow-based observation |

**Section sources**
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)
- [DownloadDao.kt:11-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L106)

## Architecture Overview
At runtime, UI components and background workers call DAO methods. Room translates annotated queries into SQLite statements and returns either suspend results or reactive `Flow` streams.

```mermaid
sequenceDiagram
participant UI as "UI / ViewModel"
participant Repo as "Repository"
participant ArtDao as "ArticleDao"
participant FeedDao as "FeedDao"
participant RcdDao as "ReaderContentDao"
participant DldDao as "DownloadDao"
UI->>Repo : Request article list with filters
Repo->>ArtDao : observeArticles(sourceType, filterType, search, sortNewestFirst)
ArtDao-->>Repo : Flow<List<Article>>
Repo-->>UI : Emits filtered articles
Note over Repo,ArtDao : Complex WHERE + JOIN + ORDER BY executed in SQLite
```

**Diagram sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Detailed Component Analysis

### ArticleDao
`ArticleDao` is the most complex DAO because it powers the reading surface, unread badges, favorites, sync-safe upserts, and cache cleanup.

#### CRUD Operations
- **Create**: 
  - `insertArticle`: Replace-insert an article.
  - `insertArticles`: Batch insert multiple articles.
  - `insertIfNew`: Ignore duplicates during sync to avoid resetting user state.
- **Read**:
  - `getAllArticles`, `getArticlesByFeed`, `getArticlesByCategory`, `getArticlesWithoutCategory`, `getFavoriteArticles`, `getUnreadArticles`, `observeArticleById`, `getAllArticlesOldestFirst`.
  - `observeUnreadCountsByFeed` and `observeUnreadCount` power badge counters.
- **Update**:
  - `updateArticle`: Full entity update.
  - `updateFetchedMetadata`: Refreshes only feed-provided fields without touching user-owned read/favorite state.
  - `updateReadStatus`, `updateFavoriteStatus`, `updateContent`.
  - `markAllRead`, `markFeedRead`: Bulk read marking.
- **Delete**:
  - `deleteArticle`.
  - `deleteOldReadArticles`: Cache cleanup based on read status, favorites policy, and publication date cutoff.

#### Complex Query: Unified Article Listing
The `observeArticles` method composes source selection, filter type, substring search across title/description/content/author/reader HTML, and deterministic ordering.

```mermaid
flowchart TD
Start(["observeArticles called"]) --> SourceFilter["Apply source filter:<br/>ALL / UNCATEGORIZED / FEED / FEEDS / CATEGORY / FAVORITE_FEEDS"]
SourceFilter --> ReadFilter["Apply read filter:<br/>ALL / UNREAD / FAVORITES"]
ReadFilter --> SearchFilter["Apply text search:<br/>title, description, content, author, reader html"]
SearchFilter --> Ordering["Order by pubDate and id,<br/>direction depends on newest-first flag"]
Ordering --> Emit["Emit Flow<List<Article>>"]
```

**Diagram sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

#### Transaction Handling: Sync-Safe Upsert
`upsertArticleFromFetch` ensures:
- New GUIDs are inserted.
- Existing GUIDs are updated only with fetched metadata, preserving user state.
- Concurrent inserts lose gracefully via `IGNORE`, while still repairing metadata.

```mermaid
sequenceDiagram
participant Caller as "Sync Worker"
participant ArtDao as "ArticleDao"
participant DB as "SQLite"
Caller->>ArtDao : upsertArticleFromFetch(article)
ArtDao->>DB : getArticleByGuid(guid, feedId)
DB-->>ArtDao : existing row?
alt Already exists or duplicate ignored
ArtDao->>DB : updateFetchedMetadata(...)
DB-->>ArtDao : rows changed
ArtDao-->>Caller : non-positive id ("already present")
else New article
ArtDao->>DB : insertIfNew(article)
DB-->>ArtDao : row id or -1
ArtDao-->>Caller : positive id ("newly inserted")
end
```

**Diagram sources**
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)

#### Common Query Patterns and SQL Equivalents
| Pattern | DAO Method | SQL Equivalent |
| --- | --- | --- |
| List all articles newest first | `getAllArticles()` | `SELECT * FROM articles ORDER BY pubDate DESC, id DESC` |
| Articles by feed | `getArticlesByFeed(feedId)` | `SELECT * FROM articles WHERE feedId = ? ORDER BY pubDate DESC, id DESC` |
| Unread articles | `getUnreadArticles()` | `SELECT * FROM articles WHERE isRead = 0 ORDER BY pubDate DESC, id DESC` |
| Favorite articles | `getFavoriteArticles()` | `SELECT * FROM articles WHERE isFavorite = 1 ORDER BY pubDate DESC, id DESC` |
| Unread count by feed | `observeUnreadCountsByFeed()` | `SELECT feedId, COUNT(*) AS unreadCount FROM articles WHERE isRead = 0 GROUP BY feedId` |
| Mark all read | `markAllRead()` | `UPDATE articles SET isRead = 1 WHERE isRead = 0` |
| Delete old read articles | `deleteOldReadArticles(cutoffTime, keepFavorites)` | `DELETE FROM articles WHERE isRead = 1 AND (isFavorite = 0 OR ? = 0) AND pubDate > 0 AND pubDate < ?` |

**Section sources**
- [ArticleDao.kt:13-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L13-L203)

### FeedDao
`FeedDao` manages feed metadata, categorization, favorites, and sync status.

#### CRUD Operations
- **Create**:
  - `insertFeed`: Replace-insert.
  - `insertNewFeed`: Abort on duplicate.
  - `insertFeedForAddRequest`: Idempotent helper using `addRequestId`.
- **Read**:
  - `getAllFeeds`, `getFeedsByCategory`, `getFeedsWithoutCategory`, `getFeedById`, `getFeedByUrl`, `getFeedByAddRequestId`.
- **Update**:
  - `updateFeed`: Full entity update.
  - `updateFeedFavorite`: Narrow favorite toggle.
  - `updateSyncMetadata`: Successful fetch refresh without overwriting user-owned name fields.
  - `recordSyncFailure`: Records attempt time and error without moving last successful update time.
  - `updateFeedValidators`: Persists HTTP ETag and Last-Modified.
  - `updateLastUpdateTime`: Marks response received even if no readable channel.
- **Delete**:
  - `deleteFeed`.

#### Common Query Patterns and SQL Equivalents
| Pattern | DAO Method | SQL Equivalent |
| --- | --- | --- |
| List feeds ordered by name | `getAllFeeds()` | `SELECT * FROM feeds ORDER BY name ASC` |
| Feeds by category | `getFeedsByCategory(categoryId)` | `SELECT * FROM feeds WHERE categoryId = ? ORDER BY name ASC` |
| Update sync metadata | `updateSyncMetadata(feedId, description, lastUpdateTime)` | `UPDATE feeds SET description = ?, lastUpdateTime = ?, lastSyncAttemptTime = ?, lastSyncError = NULL WHERE id = ?` |
| Record sync failure | `recordSyncFailure(feedId, attemptTime, error)` | `UPDATE feeds SET lastSyncAttemptTime = ?, lastSyncError = ? WHERE id = ?` |
| Update HTTP validators | `updateFeedValidators(feedId, etag, lastModified)` | `UPDATE feeds SET etag = ?, lastModified = ? WHERE id = ?` |

**Section sources**
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)

### CategoryDao
`CategoryDao` provides simple CRUD and ordering for categories.

#### CRUD Operations
- **Create**:
  - `insertCategory`: Replace-insert.
  - `insertNewCategory`: Abort on duplicate.
  - `insertCategoryForAddRequest`: Idempotent helper using `addRequestId`.
- **Read**:
  - `getAllCategories`, `getCategoryById`, `getCategoryByAddRequestId`.
- **Update**:
  - `updateCategory`.
- **Delete**:
  - `deleteCategory`.
- **Count**:
  - `getCategoryCount`.

#### Common Query Patterns and SQL Equivalents
| Pattern | DAO Method | SQL Equivalent |
| --- | --- | --- |
| List categories by order | `getAllCategories()` | `SELECT * FROM categories ORDER BY "order" ASC` |
| Get by ID | `getCategoryById(id)` | `SELECT * FROM categories WHERE id = ?` |
| Count categories | `getCategoryCount()` | `SELECT COUNT(*) FROM categories` |

**Section sources**
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)

### ReaderContentDao
`ReaderContentDao` persists sanitized reader HTML separately from the article’s feed-provided content.

#### CRUD Operations
- **Read**:
  - `getByArticleId(articleId)`.
- **Write**:
  - `upsert(content)`: Replace-insert by primary key `articleId`.
- **Delete**:
  - `deleteByArticleId(articleId)`.

#### Relationship to Schema
- `reader_content.articleId` is a primary key and foreign key to `articles.id`.
- Deleting an article cascades to its reader content.
- This separation prevents routine feed sync from overwriting extracted reader HTML.

**Section sources**
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)

### DownloadDao
`DownloadDao` manages user-requested offline files and enforces a strict state machine.

#### State Machine
```mermaid
stateDiagram-v2
[*] --> PENDING
PENDING --> DOWNLOADING : "markDownloading"
DOWNLOADING --> COMPLETE : "markComplete"
DOWNLOADING --> FAILED : "markFailed"
DOWNLOADING --> PENDING : "markRetry"
PENDING --> FAILED : "markAdmissionFailed"
FAILED --> PENDING : "requeueFailed"
```

**Diagram sources**
- [DownloadDao.kt:36-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L84)

#### CRUD and Lifecycle Operations
- **Read**:
  - `getByArticle(articleId)`, `observeByArticle(articleId)`, `getByUrl(articleId, url)`, `nextPending(articleId)`, `getAll()`, `countWithStatus(status)`.
- **Lifecycle Transitions**:
  - `markDownloading`: Moves pending item to downloading and clears previous error.
  - `markComplete`: Sets local path, bytes, and complete status.
  - `markAdmissionFailed`: Marks admission failures.
  - `markFailed`: Marks download failures.
  - `markRetry`: Reopens transient failures back to pending.
  - `requeueFailed`: User re-opens permanent failures.
  - `requeueDownloading`: Recovers from process death by reopening stuck downloading rows.
- **Aggregate Queries**:
  - `completedBytes()`, `observeCompletedBytes()`.
- **Delete**:
  - `deleteByArticle(articleId)`, `deleteAll()`, `deleteById(id)`.

#### Common Query Patterns and SQL Equivalents
| Pattern | DAO Method | SQL Equivalent |
| --- | --- | --- |
| Next pending download | `nextPending(articleId)` | `SELECT * FROM downloads WHERE articleId = ? AND status = 'PENDING' ORDER BY id LIMIT 1` |
| Mark downloading | `markDownloading(id, now)` | `UPDATE downloads SET status = 'DOWNLOADING', error = NULL, updatedAt = ? WHERE id = ? AND status = 'PENDING'` |
| Mark complete | `markComplete(id, localPath, bytes, now)` | `UPDATE downloads SET status = 'COMPLETE', localPath = ?, bytes = ?, error = NULL, updatedAt = ? WHERE id = ? AND status = 'DOWNLOADING'` |
| Mark failed | `markFailed(id, error, now)` | `UPDATE downloads SET status = 'FAILED', error = ?, updatedAt = ? WHERE id = ? AND status = 'DOWNLOADING'` |
| Requeue failed | `requeueFailed(articleId, now)` | `UPDATE downloads SET status = 'PENDING', error = NULL, updatedAt = ? WHERE articleId = ? AND status = 'FAILED'` |
| Completed bytes total | `completedBytes()` | `SELECT COALESCE(SUM(bytes), 0) FROM downloads WHERE status = 'COMPLETE'` |

**Section sources**
- [DownloadDao.kt:11-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L106)
- [DownloadItem.kt:18-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L18-L74)

## Dependency Analysis
The DAOs depend on the following entity relationships:

- `Category` → `Feed`: A feed belongs to a category; deleting a category sets the feed’s `categoryId` to null.
- `Feed` → `Article`: An article belongs to a feed; deleting a feed cascades to articles.
- `Article` → `ReaderContent`: Extracted reader content is owned by an article; deleting an article cascades to reader content.
- `Article` → `DownloadItem`: Offline download requests are owned by an article; deleting an article cascades to downloads.

```mermaid
erDiagram
CATEGORY {
integer id PK
string name
integer order
string addRequestId UK
}
FEED {
integer id PK
string name
string url
string displayName
integer categoryId FK
boolean isFavorite
boolean retrieveFullText
boolean downloadAllPictures
boolean wifiOnly
integer lastUpdateTime
string description
string addRequestId UK
integer lastSyncAttemptTime
string lastSyncError
string etag
string lastModified
}
ARTICLE {
integer id PK
integer feedId FK
string title
string link
string description
string content
integer pubDate
string author
string imageUrl
boolean isRead
boolean isFavorite
string guid
string enclosureUrl
string enclosureType
string externalUrl
integer mediaDurationMillis
}
READER_CONTENT {
integer articleId PK FK
string title
string byline
string html
integer fetchedAt
}
DOWNLOAD_ITEM {
integer id PK
integer articleId FK
string url
string kind
string mimeType
string localPath
string status
integer bytes
string error
integer createdAt
integer updatedAt
}
CATEGORY ||--o{ FEED : "has many"
FEED ||--o{ ARTICLE : "has many"
ARTICLE ||--o| READER_CONTENT : "has one"
ARTICLE ||--o{ DOWNLOAD_ITEM : "has many"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L60)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [DownloadItem.kt:42-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L74)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [Article.kt:9-26](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L26)
- [Feed.kt:9-23](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L23)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [ReaderContent.kt:16-26](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L26)
- [DownloadItem.kt:42-57](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L57)

## Performance Considerations

### Indexing Strategy
Indexes are declared at the entity level and through migrations:

| Table | Index | Purpose |
| --- | --- | --- |
| `articles` | `feedId` | Fast lookup of articles by feed |
| `articles` | `pubDate` | Sorting and range queries for publication dates |
| `articles` | `isRead` | Filtering unread/read articles |
| `articles` | `isFavorite` | Filtering favorite articles |
| `articles` | `guid, feedId` unique | Duplicate detection during sync |
| `feeds` | `categoryId` | Grouping feeds by category |
| `feeds` | `addRequestId` unique | Idempotent add-request resolution |
| `categories` | `addRequestId` unique | Idempotent add-request resolution |
| `downloads` | `articleId, url` unique | Prevent duplicate download requests per article URL |
| `downloads` | `articleId` | Efficient per-article queries |
| `downloads` | `status` | Status-based queries such as next pending |

**Section sources**
- [Article.kt:19-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L19-L25)
- [Feed.kt:19-22](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L19-L22)
- [Category.kt:7-10](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L10)
- [DownloadItem.kt:52-56](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L52-L56)
- [NewsReaderDatabase.kt:149-158](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L149-L158)

### Query Optimization Strategies
- **Use narrow update queries**: For example, `updateFetchedMetadata` and `updateSyncMetadata` update only necessary columns to reduce write amplification and avoid overwriting user-owned state.
- **Avoid memory-side filtering**: The unified `observeArticles` query performs source selection, filtering, and search in SQLite so the UI receives already-filtered results.
- **Prefer indexed columns in WHERE clauses**: Queries filter on `feedId`, `isRead`, `isFavorite`, `status`, and composite keys where indexes exist.
- **Use deterministic ordering**: Article lists order by `pubDate` and `id` to ensure stable pagination and consistent Flow emissions.
- **Use aggregate functions for totals**: `COUNT(*)` and `COALESCE(SUM(bytes), 0)` compute aggregates directly in SQLite.

### Reactive Streams with Kotlin Flow
Reactive streams are used for UI-friendly, automatically updating lists and counters:

| DAO | Flow Usage |
| --- | --- |
| `ArticleDao` | `getAllArticles`, `getArticlesByFeed`, `getArticlesByCategory`, `getArticlesWithoutCategory`, `getFavoriteArticles`, `getUnreadArticles`, `observeArticleById`, `getAllArticlesOldestFirst`, `observeUnreadCountsByFeed`, `observeUnreadCount`, `observeArticles` |
| `FeedDao` | `getAllFeeds`, `getFeedsByCategory`, `getFeedsWithoutCategory` |
| `CategoryDao` | `getAllCategories` |
| `DownloadDao` | `observeByArticle`, `observeCompletedBytes` |

**Section sources**
- [ArticleDao.kt:13-90](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L13-L90)
- [FeedDao.kt:9-19](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L9-L19)
- [CategoryDao.kt:9-10](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L9-L10)
- [DownloadDao.kt:24-25](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L24-L25)
- [DownloadDao.kt:89-90](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L89-L90)

### Batch Operations
- **Batch article insertion**: `insertArticles(articles: List<Article>)` reduces transaction overhead when syncing multiple articles.
- **Bulk read marking**: `markAllRead()` and `markFeedRead(feedId)` update many rows in a single statement.
- **Cache cleanup**: `deleteOldReadArticles(cutoffTime, keepFavorites)` removes old read articles according to policy.

**Section sources**
- [ArticleDao.kt:107-108](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L107-L108)
- [ArticleDao.kt:179-185](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L179-L185)
- [ArticleDao.kt:198-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L198-L199)

### Error Handling Patterns
- **Concurrent sync safety**: `insertIfNew` uses `IGNORE` so a duplicate does not reset user state; `upsertArticleFromFetch` repairs metadata regardless of whether the insert succeeded.
- **Download state guards**: Each transition query includes `AND status = '...'` to prevent late callbacks from overwriting newer decisions.
- **Graceful fallbacks in converters**: `DownloadConverters` falls back to safe defaults when enum names cannot be parsed.
- **Sync failure vs success timestamps**: `recordSyncFailure` updates attempt time and error without moving `lastUpdateTime`; `updateSyncMetadata` clears prior errors and moves success timestamp.

**Section sources**
- [ArticleDao.kt:110-113](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L110-L113)
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)
- [DownloadDao.kt:11-18](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L18)
- [DownloadDao.kt:36-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L84)
- [DownloadItem.kt:18-33](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L18-L33)
- [FeedDao.kt:50-88](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L50-L88)

## Troubleshooting Guide

### Articles Not Appearing in Lists
- Check whether the query filters are excluding them: verify `sourceType`, `filterType`, and `search` parameters passed to `observeArticles`.
- Confirm that `pubDate` and `id` ordering is correct and that the feed association is valid.
- Ensure indexes on `feedId`, `isRead`, and `isFavorite` are present.

**Section sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [Article.kt:19-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L19-L25)

### Duplicate Articles During Sync
- Verify that `guid` and `feedId` are set correctly.
- Confirm that `insertIfNew` is used for sync inserts and that `upsertArticleFromFetch` handles both new and existing GUIDs.
- Check that the unique index on `guid, feedId` exists.

**Section sources**
- [ArticleDao.kt:98-113](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L98-L113)
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)
- [Article.kt:24](file://app/src/main/java/com/newsreader/data/model/Article.kt#L24)

### Reader Content Not Updating
- Ensure `ReaderContentDao.upsert` is called after extraction.
- Confirm that deleting an article also deletes its reader content via cascade.
- Avoid mixing extracted HTML into `Article.content`, which is feed-provided and rewritten on sync.

**Section sources**
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)
- [ReaderContent.kt:7-15](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L15)

### Downloads Stuck in DOWNLOADING After Process Death
- Use `requeueDownloading(articleId, now)` to recover stuck items.
- Verify that `nextPending` skips DOWNLOADING rows, so recovery is required.
- Check that the `status` index exists for efficient status queries.

**Section sources**
- [DownloadDao.kt:74-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L74-L84)
- [DownloadDao.kt:30-31](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L30-L31)
- [DownloadItem.kt:52-56](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L52-L56)

### Feed Sync Metadata Not Refreshing
- Confirm that `updateSyncMetadata` is called only on successful fetches.
- Ensure `recordSyncFailure` is used for failures so `lastUpdateTime` remains accurate.
- Validate that `etag` and `lastModified` are updated via `updateFeedValidators` when supported by the server.

**Section sources**
- [FeedDao.kt:50-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L50-L96)

## Conclusion
NewsReader’s DAO layer provides a clear separation between feed data, user state, extracted reader content, and offline download requests. The design emphasizes:

- Safe, idempotent sync operations that preserve user state.
- Reactive `Flow` streams for responsive UI updates.
- Carefully scoped update queries to minimize write amplification.
- Explicit indexes for performance-critical lookups and sorting.
- Robust error handling for concurrency and worker lifecycle edge cases.

When extending the system, prefer narrow updates, leverage existing indexes, keep user-owned state separate from feed-provided data, and model state transitions explicitly as done in `DownloadDao`.