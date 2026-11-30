# Data Layer Architecture

<cite>
**Referenced Files in This Document**   
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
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
This document explains the data layer architecture of NewsReader with a focus on how the repository pattern centralizes all data operations, how Room models and queries are organized, and how caching, transactions, and performance considerations are handled. The single source of truth for domain data is `NewsRepository`, which delegates to typed DAOs backed by `NewsReaderDatabase`.

## Project Structure
The data layer is organized into clear layers:
- Models define Room entities and related types.
- DAOs provide type-safe database access using Room annotations and SQL.
- `NewsReaderDatabase` configures the Room database, entity list, versioning, migrations, and DAO accessors.
- `NewsRepository` exposes a unified API that coordinates DAO calls, validation, and optional transactional grouping.

```mermaid
graph TB
subgraph "Data Layer"
Repo["NewsRepository"]
DB["NewsReaderDatabase"]
A_DAO["ArticleDao"]
F_DAO["FeedDao"]
C_DAO["CategoryDao"]
RC_DAO["ReaderContentDao"]
DL_DAO["DownloadDao"]
end
subgraph "Entities"
Category["Category"]
Feed["Feed"]
Article["Article"]
ReaderContent["ReaderContent"]
DownloadItem["DownloadItem"]
end
Repo --> A_DAO
Repo --> F_DAO
Repo --> C_DAO
Repo --> RC_DAO
Repo --> DL_DAO
DB --> A_DAO
DB --> F_DAO
DB --> C_DAO
DB --> RC_DAO
DB --> DL_DAO
Category < --> Feed
Feed < --> Article
Article < --> ReaderContent
Article < --> DownloadItem
```

**Diagram sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-23](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L23)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [ReaderContent.kt:16-25](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L25)
- [DownloadItem.kt:42-56](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L56)

**Section sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)

## Core Components
- **NewsRepository**: Central orchestrator for categories, feeds, articles, reader content, and downloads. It provides Flow-based reactive APIs, synchronous helpers, URL validation, and optional transaction wrapping.
- **Room Database**: `NewsReaderDatabase` declares entities, version 10, schema export, type converters, DAO accessors, and migration chain.
- **DAOs**:
  - `ArticleDao`: Articles, reading surface query, unread counts, read/favorite/content updates, cache cleanup.
  - `FeedDao`: Feeds, sync metadata, validators, favorites, add-request idempotency.
  - `CategoryDao`: Categories, ordering, add-request idempotency.
- **Models**: `Category`, `Feed`, `Article`, `ReaderContent`, `DownloadItem` with foreign keys, indices, and column defaults.

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)

## Architecture Overview
The data layer follows a layered design:
- Upper layers (UI, ViewModels, services) call `NewsRepository`.
- `NewsRepository` composes DAO calls, performs validation, and optionally groups writes in a Room transaction.
- DAOs execute Room-generated or hand-written SQL against entities defined in the model layer.
- `NewsReaderDatabase` manages lifecycle, migrations, and DAO instantiation.

```mermaid
sequenceDiagram
participant UI as "Upper Layers"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao / FeedDao / CategoryDao"
participant DB as "NewsReaderDatabase"
UI->>Repo : Call repository method
Repo->>DAO : Delegate typed operation
DAO->>DB : Execute Room query/update
DB-->>DAO : Return result
DAO-->>Repo : Typed result or Flow
Repo-->>UI : Unified API response
```

**Diagram sources**
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)
- [NewsReaderDatabase.kt:175-187](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L175-L187)

## Detailed Component Analysis

### Repository Pattern: NewsRepository
`NewsRepository` is the single source of truth for data operations across categories, feeds, articles, and reader content. It:
- Exposes reactive `Flow` APIs for UI observation.
- Provides synchronous helpers where needed.
- Validates feed URLs before persistence and enforces deduplication.
- Wraps multi-step writes in a Room transaction when a database handle is available.
- Separates reader-only content from feed-owned article fields.

Key responsibilities:
- Categories: CRUD and count.
- Feeds: CRUD, favorite toggle, sync metadata, validators, last update time.
- Articles: Query composition, read/favorite/content updates, bulk insert/upsert, cache cleanup, unread counts.
- Reader content: Optional storage for extracted HTML.

```mermaid
classDiagram
class NewsRepository {
+getAllCategories()
+insertCategory(category)
+updateCategory(category)
+deleteCategory(category)
+getCategoryCount()
+getAllFeeds()
+insertFeed(feed)
+updateFeed(feed)
+setFeedFavorite(feedId, isFavorite)
+validateFeedUrl(url, excludingFeedId)
+updateFeedSyncMetadata(...)
+recordFeedSyncFailure(...)
+updateFeedValidators(...)
+deleteFeed(feed)
+updateFeedLastUpdate(...)
+observeArticles(...)
+observeUnreadCountsByFeed()
+observeUnreadCount()
+markAllRead()
+markFeedRead(feedId)
+insertArticle(article)
+insertArticles(articles)
+upsertArticleFromFetch(article)
+updateArticle(article)
+updateReadStatus(id, isRead)
+updateFavoriteStatus(id, isFavorite)
+updateContent(id, content)
+deleteOldReadArticles(cutoffTime, keepFavorites)
+getReaderContent(articleId)
+saveReaderContent(content)
+deleteReaderContent(articleId)
+withTransaction(block)
}
```

**Diagram sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)

### Room Database Setup: NewsReaderDatabase
`NewsReaderDatabase` defines:
- Entities: `Category`, `Feed`, `Article`, `ReaderContent`, `DownloadItem`.
- Version: 10 with exported schema.
- Type converters for download enums.
- DAO accessors for all DAOs.
- Migration chain from v3 through v10.

Migration highlights:
- v3→v4: Add `addRequestId` to feeds with unique index.
- v4→v5: Add `addRequestId` to categories with unique index.
- v5→v6: Add sync status columns (`lastSyncAttemptTime`, `lastSyncError`) with defaults.
- v6→v7: Add normalized enclosure/attachment and media duration columns to articles.
- v7→v8: Add HTTP cache validators (`etag`, `lastModified`) to feeds.
- v8→v9: Create `reader_content` table with cascade delete.
- v9→v10: Create `downloads` table with indexes and cascade delete.

```mermaid
flowchart TD
Start(["App starts"]) --> BuildDB["Build Room database<br/>with migrations"]
BuildDB --> Migrations{"Migrations required?"}
Migrations --> |Yes| Apply["Apply MIGRATION_3_4 → ... → MIGRATION_9_10"]
Migrations --> |No| Ready["Database ready"]
Apply --> Ready
Ready --> AccessDAOs["Expose DAOs via getters"]
```

**Diagram sources**
- [NewsReaderDatabase.kt:35-187](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L35-L187)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsReaderDatabase.kt:35-187](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L35-L187)

### DAO Layer Abstraction

#### ArticleDao
Responsibilities:
- Reactive listing and filtering of articles.
- Unified reading-surface query supporting multiple source types, filters, search, and ordering.
- Unread counts per feed and total unread count.
- Read/favorite/content updates.
- Bulk insert and upsert logic preserving user state.
- Cache cleanup for old read articles.

Optimization notes:
- Single composite query for the reading surface avoids in-memory filtering.
- Indices on `feedId`, `pubDate`, `isRead`, `isFavorite`, and unique `(guid, feedId)` support efficient lookups and ordering.
- `upsertArticleFromFetch` uses IGNORE semantics to avoid overwriting concurrent wins and repairs metadata atomically.

```mermaid
flowchart TD
Entry(["upsertArticleFromFetch"]) --> CheckExisting["Check existing by guid+feedId"]
CheckExisting --> Exists{"Already exists?"}
Exists --> |Yes| Repair["Update fetched metadata only"]
Exists --> |No| InsertNew["Insert new article (IGNORE on conflict)"]
InsertNew --> Repair
Repair --> ReturnId["Return row id or non-positive value"]
```

**Diagram sources**
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)

**Section sources**
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)

#### FeedDao
Responsibilities:
- CRUD for feeds with ordering by name.
- Favorite toggle without touching validated URL or sync fields.
- Sync metadata updates that separate success timestamps from failure reasons.
- HTTP validator persistence for conditional requests.
- Idempotent insertion by `addRequestId`.

Optimization notes:
- Narrow UPDATE statements prevent accidental overwrite of user-owned fields.
- Separate columns for last successful update vs last attempt time enable accurate UI messaging.

**Section sources**
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)

#### CategoryDao
Responsibilities:
- CRUD for categories ordered by `order`.
- Idempotent insertion by `addRequestId`.

**Section sources**
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)

### Entity Relationships and Schema
Relationships:
- `Feed` belongs to `Category` with `SET NULL` on category deletion.
- `Article` belongs to `Feed` with `CASCADE` on feed deletion.
- `ReaderContent` belongs to `Article` with `CASCADE` on article deletion.
- `DownloadItem` belongs to `Article` with `CASCADE` on article deletion.

```mermaid
erDiagram
CATEGORY {
long id PK
string name
int order
string addRequestId UK
}
FEED {
long id PK
string name
string url
string displayName
long categoryId FK
boolean isFavorite
boolean retrieveFullText
boolean downloadAllPictures
boolean wifiOnly
long lastUpdateTime
string description
string addRequestId UK
long lastSyncAttemptTime
string lastSyncError
string etag
string lastModified
}
ARTICLE {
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
string guid UK
string enclosureUrl
string enclosureType
string externalUrl
long mediaDurationMillis
}
READER_CONTENT {
long articleId PK
string title
string byline
string html
long fetchedAt
}
DOWNLOAD_ITEM {
long id PK
long articleId FK
string url
string kind
string mimeType
string localPath
string status
long bytes
string error
long createdAt
long updatedAt
}
CATEGORY ||--o{ FEED : "has many"
FEED ||--o{ ARTICLE : "publishes"
ARTICLE ||--o{ READER_CONTENT : "owns"
ARTICLE ||--o{ DOWNLOAD_ITEM : "requested"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-23](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L23)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [ReaderContent.kt:16-25](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L25)
- [DownloadItem.kt:42-56](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L56)

**Section sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-23](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L23)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [ReaderContent.kt:16-25](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L25)
- [DownloadItem.kt:42-56](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L56)

### Repository Abstraction Over Multiple Data Sources
While this codebase primarily uses Room, the repository pattern here demonstrates how a single API can abstract multiple concerns:
- Local persistence via DAOs.
- Validation and normalization of feed URLs before persistence.
- Optional reader content storage separated from feed-owned data.
- Transaction grouping for consistent multi-step writes.

In a broader context, repositories commonly combine Room, network clients, and preferences. In NewsRepository:
- URL policy normalization and deduplication act as a pre-persistence gate.
- Reader content methods are optional and guarded by nullable DAO injection, enabling tests to omit them while production supplies them.
- Transaction helper wraps grouped writes when a database handle is present.

**Section sources**
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)

## Dependency Analysis
Coupling and cohesion:
- `NewsRepository` depends on DAOs and an optional database handle; it has high cohesion around data orchestration.
- DAOs depend only on Room and model entities; they are cohesive and focused on SQL operations.
- Entities declare relationships and indices, keeping schema concerns close to their definitions.

External dependencies:
- Room annotations and generated code.
- Kotlin coroutines Flow for reactive streams.
- SQLite via Room for persistence.

Potential circular dependencies:
- None observed; repository depends downward on DAOs and models.

```mermaid
graph LR
Repo["NewsRepository"] --> A_DAO["ArticleDao"]
Repo --> F_DAO["FeedDao"]
Repo --> C_DAO["CategoryDao"]
Repo --> RC_DAO["ReaderContentDao"]
Repo --> DL_DAO["DownloadDao"]
A_DAO --> Article["Article"]
F_DAO --> Feed["Feed"]
C_DAO --> Category["Category"]
RC_DAO --> ReaderContent["ReaderContent"]
DL_DAO --> DownloadItem["DownloadItem"]
```

**Diagram sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleDao.kt:11-12](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L12)
- [FeedDao.kt:7-8](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L8)
- [CategoryDao.kt:7-8](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L8)

**Section sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)

## Performance Considerations
- Reactive streams: DAOs return `Flow<List<T>>` so UI observes changes efficiently without polling.
- Composite query optimization: The reading-surface query in `ArticleDao.observeArticles` performs filtering, searching, and sorting in SQL, avoiding in-memory work.
- Index usage:
  - `articles.feedId`, `articles.pubDate`, `articles.isRead`, `articles.isFavorite`, and unique `(guid, feedId)` improve lookup and ordering performance.
  - `feeds.categoryId` and unique `addRequestId` optimize category joins and idempotent inserts.
  - `reader_content.articleId` primary key ensures fast reads/writes per article.
  - `downloads.articleId`, unique `(articleId, url)`, and `status` indexes support efficient queries and uniqueness constraints.
- Transaction management:
  - `NewsRepository.withTransaction` groups writes when a database handle is provided.
  - DAO-level `@Transaction` ensures atomicity for complex operations like upserting fetched articles.
- Caching strategies:
  - HTTP cache validators (`etag`, `lastModified`) stored per feed enable conditional requests to reduce bandwidth and latency.
  - Reader content is cached separately from feed-provided article body to avoid corruption during sync refreshes.
- Concurrency safety:
  - `INSERT OR IGNORE` semantics in article insertion prevent overwriting concurrent wins.
  - Metadata repair path ensures known articles still get updated even if the insert lost the race.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- Duplicate feed URLs:
  - `NewsRepository.validateFeedUrl` throws a specific exception when a normalized URL already exists. Ensure URL normalization and deduplication keys are applied consistently.
- Sync metadata confusion:
  - Use `updateSyncMetadata` for successful fetches and `recordFeedSyncFailure` for failures. Do not mix these; they answer different questions about last success vs last attempt.
- Reader content not updating:
  - Reader content is stored separately; ensure `saveReaderContent` is called after extraction and that the correct `articleId` is used.
- Cache cleanup removing favorites unexpectedly:
  - `deleteOldReadArticles` respects `keepFavorites`; verify the setting and cutoff time to avoid unintended deletions.

**Section sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedDao.kt:59-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L59-L96)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

## Conclusion
NewsReader’s data layer centers on `NewsRepository` as the unified API, delegating to typed DAOs backed by a well-versioned Room database. The design emphasizes:
- Clear separation of concerns between repository, DAO, and model layers.
- Robust migration strategy covering schema evolution and new features.
- Optimized queries and indices for responsive UI.
- Safe concurrency handling and transaction grouping.
- Strategic caching via HTTP validators and separated reader content.

This architecture provides a scalable foundation for adding additional data sources (network, preferences) behind the same repository interface while maintaining consistency and performance.

[No sources needed since this section summarizes without analyzing specific files]