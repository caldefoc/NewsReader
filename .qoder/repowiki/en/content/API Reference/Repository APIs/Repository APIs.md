# Repository APIs

<cite>
**Referenced Files in This Document**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [FeedUnreadCount.kt](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt)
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
This document provides comprehensive API documentation for the `NewsRepository` class and its data access methods. It covers category operations, feed management, article handling, reader content operations, reactive Flow streams, transaction boundaries with `withTransaction`, and error handling strategies. The repository is designed around Room DAOs and Kotlin coroutines, exposing both synchronous suspend functions and reactive `Flow` streams so UI layers can observe database changes without polling.

## Project Structure
The repository sits above the DAO layer and models:

```mermaid
graph TB
Repo["NewsRepository"]
CatDao["CategoryDao"]
FeedDao["FeedDao"]
ArtDao["ArticleDao"]
RdrDao["ReaderContentDao"]
CatModel["Category"]
FeedModel["Feed"]
ArtModel["Article"]
RdrModel["ReaderContent"]
UnreadModel["FeedUnreadCount"]
Repo --> CatDao
Repo --> FeedDao
Repo --> ArtDao
Repo --> RdrDao
CatDao --> CatModel
FeedDao --> FeedModel
ArtDao --> ArtModel
RdrDao --> RdrModel
ArtDao --> UnreadModel
```

**Diagram sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-80](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L80)
- [Article.kt:9-62](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L62)
- [ReaderContent.kt:16-39](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L39)
- [FeedUnreadCount.kt:9-12](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt#L9-L12)

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)

## Core Components
- `NewsRepository`: Central data access facade that coordinates categories, feeds, articles, and reader content. It exposes reactive `Flow` queries and suspend mutation methods, and groups related writes into a single Room transaction through `withTransaction`.
- Category DAO: Reads, inserts, updates, deletes, and counts categories. Includes idempotent add-request handling.
- Feed DAO: Manages feed metadata, favorites, sync state, validators, and last update timestamps.
- Article DAO: Provides rich query flows for reading surfaces, unread/favorite filtering, search, ordering, bulk insert, upsert semantics, read/favorite/content mutations, and cache cleanup.
- Reader Content DAO: Stores extracted, sanitized reader HTML separately from feed-owned article fields.

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)

## Architecture Overview
The repository composes DAO calls and enforces transactional boundaries where multiple writes must be atomic. Reactive consumers subscribe to `Flow` streams; writers call suspend functions. Optional reader-only storage is decoupled so tests can omit it without breaking non-reader code paths.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Repo as "NewsRepository"
participant FeedDao as "FeedDao"
participant DB as "RoomDatabase"
Caller->>Repo : "insertFeed(feed)"
Repo->>Repo : "validateFeedUrl(url)"
Repo->>DB : "withTransaction { ... }"
DB-->>Repo : "transaction context"
Repo->>FeedDao : "insertFeed(normalizedFeed)"
FeedDao-->>Repo : "rowId"
Repo-->>Caller : "rowId"
```

**Diagram sources**
- [NewsRepository.kt:58-60](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L60)
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedDao.kt:30-31](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L30-L31)

## Detailed Component Analysis

### Transaction Management
- `withTransaction(block)`: Runs the block inside a Room transaction when a `RoomDatabase` handle is available; otherwise executes the block directly for test compatibility.
- All feed insertion/update methods wrap their DAO calls in `withTransaction` to ensure URL normalization and persistence are atomic.

```mermaid
flowchart TD
Start(["Start withTransaction"]) --> HasDb{"RoomDatabase available?"}
HasDb --> |Yes| RunTx["Run block inside Room.withTransaction"]
HasDb --> |No| RunDirect["Run block directly"]
RunTx --> ReturnResult["Return result"]
RunDirect --> ReturnResult
```

**Diagram sources**
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)

**Section sources**
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)

### Category Operations
- `getAllCategories()`: Returns a `Flow<List<Category>>` ordered by display order.
- `getAllCategoriesSync()`: Synchronous snapshot of all categories.
- `getCategoryById(id)`: Retrieves a category by primary key.
- `insertCategory(category)`: Inserts or replaces a category.
- `insertCategoryForAddRequest(category)`: Idempotent insert keyed by `addRequestId`; returns existing row if present.
- `updateCategory(category)`: Updates an existing category.
- `deleteCategory(category)`: Deletes a category.
- `getCategoryCount()`: Returns total category count.

Parameter and return types:
- `id`: Long primary key.
- `category`: Category entity.
- Returns: Flow, Long, Category?, Int as appropriate per method.

Reactive usage example (conceptual):
- Observe `getAllCategories()` in a ViewModel and collect into UI state.
- Use `getAllCategoriesSync()` only when a one-time snapshot is required.

Error handling:
- DAO-level conflicts are handled by Room conflict strategies (`REPLACE`, `ABORT`).
- Callers should handle nulls for optional lookups.

**Section sources**
- [NewsRepository.kt:39-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L39-L47)
- [CategoryDao.kt:9-41](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L9-L41)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)

### Feed Management
- `getAllFeeds()`: `Flow<List<Feed>>` ordered by name.
- `getAllFeedsSync()`: Synchronous snapshot.
- `getFeedsByCategory(categoryId)`: Feeds belonging to a category.
- `getFeedsWithoutCategory()`: Feeds not assigned to any category.
- `getFeedById(id)`: Lookup by primary key.
- `getFeedByUrl(url)`: Lookup by normalized URL.
- `getFeedByAddRequestId(addRequestId)`: Lookup by request identity.
- `insertFeed(feed)`: Normalizes and validates URL, then inserts within a transaction.
- `insertFeedForAddRequest(feed)`: Idempotent insert keyed by `addRequestId`.
- `updateFeed(feed)`: Validates URL excluding current row, then updates within a transaction.
- `setFeedFavorite(feedId, isFavorite)`: Narrow favorite toggle.
- `validateFeedUrl(url, excludingFeedId)`: Normalizes URL and checks duplicates; throws `DuplicateFeedUrlException` on conflict.
- `updateFeedSyncMetadata(feedId, description, lastUpdateTime)`: Updates sync metadata without overwriting user-owned names.
- `recordFeedSyncFailure(feedId, attemptTime, error)`: Records failure without changing last successful update time.
- `updateFeedValidators(feedId, etag, lastModified)`: Persists HTTP cache validators.
- `deleteFeed(feed)`: Deletes a feed.
- `updateFeedLastUpdate(feedId, time)`: Advances last update timestamp.

Key behaviors:
- URL validation normalizes and deduplicates across stored feeds.
- Duplicate URLs throw `DuplicateFeedUrlException`.
- Sync-related writes preserve user edits and separate success vs failure timestamps.

Reactive usage example (conceptual):
- Collect `getAllFeeds()` to populate navigation lists.
- Observe `getFeedsByCategory(categoryId)` for category-scoped lists.

Error handling:
- `DuplicateFeedUrlException` indicates a duplicate normalized URL.
- Malformed legacy URLs are tolerated during validation to avoid blocking unrelated saves.

**Section sources**
- [NewsRepository.kt:50-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L50-L104)
- [FeedDao.kt:9-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L9-L108)
- [Feed.kt:9-80](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L80)

### Article Handling
- `getAllArticles()`: `Flow<List<Article>>` newest first.
- `getAllArticlesOldestFirst()`: Oldest-first flow for pagination or history views.
- `getArticlesByFeed(feedId)`: Articles for a specific feed.
- `getArticlesByCategory(categoryId)`: Articles under a category.
- `getArticlesWithoutCategory()`: Uncategorized articles.
- `getFavoriteArticles()`: Favorite articles.
- `getUnreadArticles()`: Unread articles.
- `getArticleById(id)`: Single article lookup.
- `observeArticleById(id)`: Reactive single-article stream.
- `observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)`: Unified reading surface query combining source selection, filters, search, and ordering entirely in SQL.
- `observeUnreadCountsByFeed()`: Per-feed unread badge counts.
- `observeUnreadCount()`: Global unread count.
- `markAllRead()`: Marks all unread articles read; returns changed row count.
- `markFeedRead(feedId)`: Marks all unread articles for a feed read; returns changed row count.
- `getArticleByGuid(guid, feedId)`: Lookup by unique guid+feed pair.
- `insertArticle(article)`: Insert or replace an article.
- `insertArticles(articles)`: Bulk insert or replace.
- `upsertArticleFromFetch(article)`: Idempotent upsert that repairs fetched metadata without resetting user state.
- `updateArticle(article)`: General update.
- `updateReadStatus(id, isRead)`: Toggle read status.
- `updateFavoriteStatus(id, isFavorite)`: Toggle favorite status.
- `updateContent(id, content)`: Update article content.
- `deleteOldReadArticles(cutoffTime, keepFavorites)`: Cache cleanup respecting favorites setting.
- `getUnreadCount()`: Synchronous unread count.

Unified reading surface parameters:
- `sourceType`: One of ALL, UNCATEGORIZED, FEED, FEEDS, CATEGORY, FAVORITE_FEEDS.
- `sourceId`: Used for FEED/CATEGORY filters.
- `sourceIds`: Used for FEEDS filter; never empty due to caller substitution.
- `filterType`: ALL, UNREAD, FAVORITES.
- `search`: Case-insensitive substring match across title, description, content, author, and reader HTML.
- `newestFirst`: Boolean controlling sort direction.

Reactive usage example (conceptual):
- Subscribe to `observeArticles(...)` to drive a list screen.
- Combine with `observeUnreadCountsByFeed()` for drawer badges.

Error handling:
- Upsert semantics ensure concurrent sync races do not overwrite user state.
- Search and filters are evaluated by Room to avoid in-memory post-filtering.

**Section sources**
- [NewsRepository.kt:107-154](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L107-L154)
- [ArticleDao.kt:13-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L13-L203)
- [Article.kt:9-62](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L62)
- [FeedUnreadCount.kt:9-12](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt#L9-L12)

### Reader Content Operations
- `getReaderContent(articleId)`: Fetches extracted reader content for an article.
- `saveReaderContent(content)`: Upserts reader content.
- `deleteReaderContent(articleId)`: Removes reader content by article.

Design rationale:
- Reader content is stored separately from feed-owned article fields so routine syncs cannot corrupt extracted text.
- Reader DAO is optional; when absent, these methods become no-ops to support DAO-focused tests.

Reactive usage example (conceptual):
- Load reader content after selecting an article.
- Save extracted content asynchronously after readability processing.

**Section sources**
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)
- [ReaderContent.kt:16-39](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L39)

### Exception Handling
- `DuplicateFeedUrlException`: Thrown by `validateFeedUrl` when a normalized URL already exists. Safe across worker output and retained dialog mutations; does not include credentialed URLs.
- DAO-level exceptions propagate from Room (e.g., constraint violations). Callers should catch and translate them into user-facing errors where appropriate.

Best practices:
- Validate URLs before writes to fail fast.
- Wrap batched writes in `withTransaction` to maintain consistency.
- Handle nullable results from optional readers and lookups.

**Section sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [NewsRepository.kt:169-174](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L169-L174)

## Dependency Analysis
The repository depends on four DAOs and three model classes plus a projection type.

```mermaid
classDiagram
class NewsRepository {
+getAllCategories()
+insertCategory(category)
+updateCategory(category)
+deleteCategory(category)
+getAllFeeds()
+insertFeed(feed)
+updateFeed(feed)
+deleteFeed(feed)
+getAllArticles()
+insertArticle(article)
+updateArticle(article)
+markReadStatus(id, isRead)
+getReaderContent(articleId)
+saveReaderContent(content)
+deleteReaderContent(articleId)
+withTransaction(block)
}
class CategoryDao
class FeedDao
class ArticleDao
class ReaderContentDao
NewsRepository --> CategoryDao : "uses"
NewsRepository --> FeedDao : "uses"
NewsRepository --> ArticleDao : "uses"
NewsRepository --> ReaderContentDao : "optional uses"
```

**Diagram sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)

## Performance Considerations
- Prefer `Flow` streams for UI-bound reads to avoid manual refresh logic and reduce memory churn.
- Use `observeArticles(...)` for complex filtering/search instead of loading full tables and filtering in memory.
- Batch inserts via `insertArticles` for large sync payloads.
- Use `upsertArticleFromFetch` to repair fetched metadata without resetting user state and to avoid redundant inserts.
- Avoid unnecessary synchronous snapshots (`*Sync`) unless required; they bypass reactive updates.
- Leverage indexes defined on entities (e.g., `guid`+`feedId`, `pubDate`, `isRead`, `isFavorite`, `categoryId`) for efficient queries.
- For large datasets, paginate using oldest/newest flows and limit page sizes at the UI layer.
- Keep transactions small; group only tightly related writes in `withTransaction`.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- Duplicate feed URL:
  - Cause: Normalized URL already exists.
  - Resolution: Catch `DuplicateFeedUrlException` and prompt the user to change the URL.
- Missing reader content:
  - Cause: Reader DAO not provided or content not yet extracted.
  - Resolution: Ensure reader content is saved after extraction; check optional DAO availability.
- Stale unread counts:
  - Cause: Not observing unread count flows.
  - Resolution: Collect `observeUnreadCount()` and `observeUnreadCountsByFeed()` in the UI.
- Inconsistent sync state:
  - Cause: Mixing success and failure timestamps incorrectly.
  - Resolution: Use `updateFeedSyncMetadata` for successes and `recordFeedSyncFailure` for failures.

**Section sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [FeedDao.kt:46-107](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L46-L107)

## Conclusion
`NewsRepository` provides a clean, reactive, and transaction-safe interface to the app’s data layer. It centralizes category, feed, article, and reader content operations while delegating SQL execution to Room DAOs. By favoring `Flow` streams, careful transaction boundaries, and explicit error handling, it supports scalable, responsive UIs and robust background synchronization.

[No sources needed since this section summarizes without analyzing specific files]