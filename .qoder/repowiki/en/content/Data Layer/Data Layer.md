# Data Layer

<cite>
**Referenced Files in This Document**
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [10.json](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [FeedUnreadCount.kt](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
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
This document describes the data layer behind NewsReader’s offline-first RSS/JSON Feed reader. It focuses on the Room-based persistence model for articles, feeds, categories, and user-requested downloads; the database schema and migrations; DAO query patterns; validation rules; indexing strategy; and lifecycle considerations such as sync-safe upserts, conditional HTTP caching metadata, extracted reader content, and offline file storage.

The data layer is organized around:
- Entity models mapped to Room tables.
- DAO interfaces exposing reactive `Flow` queries and suspend functions.
- A single `NewsReaderDatabase` instance with explicit versioned migrations.
- Separate concerns for feed data, extracted reader content, and user-requested downloads.

## Project Structure
The data layer lives under `com.newsreader.data`:
- `model`: Room entities and lightweight projections.
- `database`: Room database builder, entity registration, type converters, and migrations.
- `dao`: Data access interfaces for each domain table.
- Supporting files include a generated schema export and a small projection class for unread counts.

```mermaid
graph TB
subgraph "Data Layer"
DB["NewsReaderDatabase"]
Models["Entity Models<br/>Category, Feed, Article,<br/>ReaderContent, DownloadItem"]
DAOs["DAOs<br/>CategoryDao, FeedDao,<br/>ArticleDao, ReaderContentDao,<br/>DownloadDao"]
Schema["Room Schema Export<br/>10.json"]
end
DB --> Models
DB --> DAOs
Models --> DAOs
DB --> Schema
```

**Diagram sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [10.json:1-10](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L1-L10)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [10.json:1-10](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L1-L10)

## Core Components
The core data components are:
- **Category**: User-defined grouping for feeds.
- **Feed**: Channel metadata, sync state, and HTTP cache validators.
- **Article**: Items belonging to a feed, including media metadata and read/favorite state.
- **ReaderContent**: Sanitized full-text HTML extracted for reading.
- **DownloadItem**: User-requested offline image or media files.

Key relationships:
- One Category can own many Feeds.
- One Feed owns many Articles.
- One Article has one ReaderContent row (one-to-one via primary key).
- One Article can have multiple DownloadItems.

```mermaid
erDiagram
CATEGORY {
integer id PK
text name
integer order
text addRequestId UK
}
FEED {
integer id PK
text name
text url
text displayName
integer categoryId FK
boolean isFavorite
boolean retrieveFullText
boolean downloadAllPictures
boolean wifiOnly
integer lastUpdateTime
text description
text addRequestId UK
integer lastSyncAttemptTime
text lastSyncError
text etag
text lastModified
}
ARTICLE {
integer id PK
integer feedId FK
text title
text link
text description
text content
integer pubDate
text author
text imageUrl
boolean isRead
boolean isFavorite
text guid
text enclosureUrl
text enclosureType
text externalUrl
integer mediaDurationMillis
}
READER_CONTENT {
integer articleId PK
text title
text byline
text html
integer fetchedAt
}
DOWNLOAD_ITEM {
integer id PK
integer articleId FK
text url
text kind
text mimeType
text localPath
text status
integer bytes
text error
integer createdAt
integer updatedAt
}
CATEGORY ||--o{ FEED : "owns"
FEED ||--o{ ARTICLE : "publishes"
ARTICLE ||--|| READER_CONTENT : "has extracted content"
ARTICLE ||--o{ DOWNLOAD_ITEM : "requested downloads"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [DownloadItem.kt:42-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L74)
- [10.json:8-543](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L8-L543)

**Section sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [DownloadItem.kt:42-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L74)

## Architecture Overview
The data layer follows a layered approach:
- Entities define the schema and constraints.
- DAOs encapsulate SQL and transactional logic.
- The database centralizes migration definitions and exposes DAO factories.
- Reactive flows power UI updates without manual refresh.

```mermaid
graph LR
UI["UI / ViewModels"] --> Repo["Repository Layer"]
Repo --> DAOs["DAOs"]
DAOs --> DB["Room Database"]
DB --> SQLite["SQLite Storage"]
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

## Detailed Component Analysis

### Category Model and DAO
- Purpose: Group feeds into ordered categories.
- Key fields: `id`, `name`, `order`, optional `addRequestId`.
- Indexing: Unique index on `addRequestId` for idempotent import/add operations.
- DAO methods: CRUD plus idempotent insertion using `addRequestId`.

Validation and behavior:
- `order` controls display ordering.
- `addRequestId` enables safe deduplication during OPML/import workflows.

**Section sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [CategoryDao.kt:8-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L8-L42)

### Feed Model and DAO
- Purpose: Represent an RSS/JSON feed channel and its sync state.
- Relationships: Belongs to a Category; owns many Articles.
- Important fields:
  - User-facing: `name`, `displayName`, `description`, `isFavorite`.
  - Sync control: `retrieveFullText`, `downloadAllPictures`, `wifiOnly`.
  - Sync state: `lastUpdateTime`, `lastSyncAttemptTime`, `lastSyncError`.
  - Conditional request support: `etag`, `lastModified`.
- Indexing:
  - `categoryId` for category-scoped listing.
  - Unique `addRequestId` for idempotent addition.

DAO highlights:
- Reactive listing by category or uncategorized feeds.
- Narrow update methods that avoid overwriting user-owned fields during sync.
- Dedicated methods for success (`updateSyncMetadata`) vs failure (`recordSyncFailure`).
- Validator persistence (`updateFeedValidators`) for HTTP `ETag` and `Last-Modified`.

Validation rules:
- `lastSyncAttemptTime` uses a SQL default so migrations can safely add it to existing rows.
- `lastSyncError` is null until a failure occurs; successful fetch clears it.

**Section sources**
- [Feed.kt:9-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L79)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)

### Article Model and DAO
- Purpose: Store individual items from feeds.
- Relationships: Foreign key to Feed with cascade delete.
- Important fields:
  - Identity: `guid` + `feedId` uniquely identify an item across syncs.
  - Content: `title`, `link`, `description`, `content`, `author`, `imageUrl`.
  - Media: `enclosureUrl`, `enclosureType`, `externalUrl`, `mediaDurationMillis`.
  - State: `isRead`, `isFavorite`, `pubDate`.
- Indexing:
  - `feedId` for feed-scoped lists.
  - `pubDate` for chronological sorting.
  - `isRead` and `isFavorite` for filtered views.
  - Unique composite index on `(guid, feedId)` for deduplication.

DAO highlights:
- Reactive queries for all articles, per-feed, per-category, favorites, and unread.
- Unified search query combining source filtering, read/favorite filters, and substring search across title, description, content, author, and extracted reader HTML.
- Safe upsert pattern:
  - Check existence by `guid` + `feedId`.
  - Insert only if new; otherwise repair metadata without touching user state.
- Read/favorite toggles and bulk mark-read operations.
- Cache cleanup query excludes undated sentinel values and respects favorite retention policy.

Validation rules:
- `mediaDurationMillis` defaults to zero to mean “not stated”.
- `externalUrl` is nullable and represents a non-original destination when present.

**Section sources**
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)

### ReaderContent Model and DAO
- Purpose: Persist sanitized full-text HTML extracted for reading, separate from feed-provided summary/content.
- Relationship: One-to-one with Article via `articleId` primary key; cascade delete ensures cleanup.
- Fields: `title`, `byline`, `html`, `fetchedAt`.

DAO highlights:
- Upsert by article ID.
- Delete by article ID for independent cleanup.

Design rationale:
- Keeps extracted content stable across feed refreshes.
- Prevents accidental corruption of reader payload by routine sync updates.

**Section sources**
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)

### DownloadItem Model and DAO
- Purpose: Track user-requested offline files (images or media).
- Relationship: Foreign key to Article with cascade delete.
- Enums:
  - `DownloadKind`: IMAGE or MEDIA.
  - `DownloadStatus`: PENDING, DOWNLOADING, COMPLETE, FAILED.
- Type conversion:
  - Custom converter persists enums as strings for readable migrations.
- Indexing:
  - Unique `(articleId, url)` prevents duplicate requests.
  - `articleId` and `status` indexes optimize queue and reporting queries.

DAO highlights:
- Queue management: next pending item, observe by article.
- Atomic state transitions guarded by current status:
  - PENDING → DOWNLOADING
  - DOWNLOADING → COMPLETE or FAILED
  - DOWNLOADING → PENDING for retries
  - FAILED → PENDING on requeue
- Recovery:
  - Requeue failed items on explicit user action.
  - Requeue DOWNLOADING items after process death.
- Storage accounting:
  - Only COMPLETE rows contribute to byte totals.

Validation rules:
- `bytes` is meaningful only for completed downloads.
- Status literals are written directly in SQL to keep transitions atomic and consistent with stored enum names.

**Section sources**
- [DownloadItem.kt:9-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L74)
- [DownloadDao.kt:11-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L106)

### Unread Count Projection
- `FeedUnreadCount` is a lightweight projection used by drawer badges.
- Not an entity; constructed from a grouped query over articles.

**Section sources**
- [FeedUnreadCount.kt:1-12](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt#L1-L12)
- [ArticleDao.kt:85-87](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L85-L87)

## Architecture Overview

### Database Schema and Migrations
The database is declared at version 10 with exported schema JSON. Migrations cover:
- Adding idempotency keys (`addRequestId`) to feeds and categories.
- Adding sync status columns to feeds with proper defaults.
- Normalizing enclosure/media metadata into articles.
- Storing HTTP cache validators (`etag`, `lastModified`) on feeds.
- Creating a dedicated `reader_content` table.
- Creating the `downloads` table with indexes.

```mermaid
flowchart TD
Start(["App Startup"]) --> Builder["Room.databaseBuilder"]
Builder --> AddMig["Add Migrations Array"]
AddMig --> VersionCheck{"Current DB Version"}
VersionCheck --> |v3→v4| Mig34["Add feeds.addRequestId"]
VersionCheck --> |v4→v5| Mig45["Add categories.addRequestId"]
VersionCheck --> |v5→v6| Mig56["Add feeds.lastSyncAttemptTime,<br/>lastSyncError"]
VersionCheck --> |v6→v7| Mig67["Add article enclosure/media fields"]
VersionCheck --> |v7→v8| Mig78["Add feeds.etag,<br/>lastModified"]
VersionCheck --> |v8→v9| Mig89["Create reader_content table"]
VersionCheck --> |v9→v10| Mig910["Create downloads table<br/>and indexes"]
Mig34 --> Ready(["Database Ready"])
Mig45 --> Ready
Mig56 --> Ready
Mig67 --> Ready
Mig78 --> Ready
Mig89 --> Ready
Mig910 --> Ready
```

**Diagram sources**
- [NewsReaderDatabase.kt:35-170](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L35-L170)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsReaderDatabase.kt:35-170](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L35-L170)
- [10.json:1-10](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L1-L10)

### Data Access Patterns
- Reactive streams: Most list queries return `Flow<List<T>>` for live UI updates.
- Suspend functions: Used for write operations and one-off reads.
- Transactional upserts: Combine lookup, insert-if-new, and metadata-only update to preserve user state.
- Narrow updates: DAOs expose targeted UPDATE statements to avoid overwriting unrelated fields.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant ArticleDao as "ArticleDao"
participant DB as "Articles Table"
Caller->>ArticleDao : upsertArticleFromFetch(article)
ArticleDao->>DB : getArticleByGuid(guid, feedId)
DB-->>ArticleDao : existing?
alt Already exists
ArticleDao->>DB : updateFetchedMetadata(...)
DB-->>ArticleDao : updated
else New article
ArticleDao->>DB : insertIfNew(article)
DB-->>ArticleDao : insertedId or -1
end
ArticleDao-->>Caller : insertedId or non-positive
```

**Diagram sources**
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)

**Section sources**
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)

## Dependency Analysis

### Entity Relationships and Constraints
- Category → Feed: One-to-many; deleting a category sets feed’s `categoryId` to null.
- Feed → Article: One-to-many; deleting a feed cascades to articles.
- Article → ReaderContent: One-to-one via primary key; cascade delete removes extracted content.
- Article → DownloadItem: One-to-many; cascade delete removes requested downloads.

```mermaid
classDiagram
class Category {
+long id
+string name
+int order
+string addRequestId
}
class Feed {
+long id
+string name
+string url
+string displayName
+long categoryId
+boolean isFavorite
+boolean retrieveFullText
+boolean downloadAllPictures
+boolean wifiOnly
+long lastUpdateTime
+string description
+string addRequestId
+long lastSyncAttemptTime
+string lastSyncError
+string etag
+string lastModified
}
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
class ReaderContent {
+long articleId
+string title
+string byline
+string html
+long fetchedAt
}
class DownloadItem {
+long id
+long articleId
+string url
+string kind
+string mimeType
+string localPath
+string status
+long bytes
+string error
+long createdAt
+long updatedAt
}
Category "1" --> "many" Feed : "category"
Feed "1" --> "many" Article : "feed"
Article "1" --> "1" ReaderContent : "extracted content"
Article "1" --> "many" DownloadItem : "downloads"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [DownloadItem.kt:42-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L74)

**Section sources**
- [10.json:8-543](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L8-L543)

### DAO Coupling and Cohesion
- Each DAO is cohesive around its table and related queries.
- Cross-table logic is centralized in complex queries (e.g., unified article search) rather than scattered in callers.
- Transactions are used where multi-step consistency matters (e.g., article upsert).

**Section sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)

## Performance Considerations

### Indexing Strategy
- Articles:
  - `feedId` for feed-scoped lists.
  - `pubDate` for chronological sorting.
  - `isRead` and `isFavorite` for filtered views.
  - Unique `(guid, feedId)` for fast deduplication and upserts.
- Feeds:
  - `categoryId` for category-scoped listing.
  - Unique `addRequestId` for idempotent imports.
- Downloads:
  - Unique `(articleId, url)` to prevent duplicate requests.
  - `articleId` and `status` for queue and reporting queries.

These indices reduce full-table scans for common operations like listing by feed/category, filtering by read/favorite, and managing download queues.

**Section sources**
- [Article.kt:19-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L19-L25)
- [Feed.kt:19-22](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L19-L22)
- [DownloadItem.kt:52-56](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L52-L56)
- [10.json:305-351](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L305-L351)
- [10.json:163-181](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L163-L181)
- [10.json:500-528](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L500-L528)

### Query Optimization Techniques
- Reactive flows push incremental updates to UI without manual refresh.
- Single comprehensive search query composes source selection, filters, and search terms in SQL, avoiding in-memory filtering.
- Narrow UPDATE statements limit touched columns, reducing contention and preserving user state.
- Conditional HTTP caching metadata (`etag`, `lastModified`) reduces network bandwidth and speeds sync.

**Section sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [FeedDao.kt:59-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L59-L96)

### Data Lifecycle Management
- Sync-safe article upsert preserves read/favorite state while repairing metadata.
- Extracted reader content is isolated from feed-provided content to avoid corruption during refresh.
- Download lifecycle uses strict state transitions and recovery queries to handle retries and process death.

```mermaid
stateDiagram-v2
[*] --> PENDING
PENDING --> DOWNLOADING : "markDownloading"
DOWNLOADING --> COMPLETE : "markComplete"
DOWNLOADING --> FAILED : "markFailed"
DOWNLOADING --> PENDING : "markRetry"
FAILED --> PENDING : "requeueFailed"
PENDING --> [*] : "delete"
COMPLETE --> [*] : "delete"
FAILED --> [*] : "delete"
```

**Diagram sources**
- [DownloadDao.kt:36-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L84)

**Section sources**
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)
- [DownloadDao.kt:36-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L84)

### Caching Strategies
- HTTP-level caching:
  - Feed-level `etag` and `lastModified` enable conditional requests.
- Application-level caching:
  - Extracted reader content cached separately from feed content.
  - Downloaded files tracked with completion size for storage accounting.

**Section sources**
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)
- [ReaderContent.kt:7-14](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L14)
- [DownloadItem.kt:35-41](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L41)

### Offline Storage Patterns
- Downloads are persisted independently of article read/favorite state.
- Byte totals reflect only completed downloads, ensuring accurate storage reporting.
- Cascade deletes ensure orphaned downloads are removed when their article is deleted.

**Section sources**
- [DownloadItem.kt:35-41](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L41)
- [DownloadDao.kt:86-90](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L86-L90)

## Troubleshooting Guide

### Common Issues and Resolutions
- Duplicate article inserts:
  - Ensure use of `upsertArticleFromFetch` or `insertIfNew` combined with GUID+feedId checks.
- Incorrect read/favorite state after sync:
  - Avoid broad `UPDATE` statements; use narrow metadata updates that exclude user state.
- Missing downloaded files:
  - Verify state transitions and recovery queries (`requeueDownloading`, `requeueFailed`).
- Slow list queries:
  - Confirm appropriate indexes exist for `feedId`, `pubDate`, `isRead`, `isFavorite`, and unique GUID+feedId.

**Section sources**
- [ArticleDao.kt:142-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L142-L168)
- [ArticleDao.kt:118-129](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L118-L129)
- [DownloadDao.kt:60-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L60-L84)
- [Article.kt:19-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L19-L25)

## Conclusion
NewsReader’s data layer is designed for reliability, performance, and clarity:
- Strong entity relationships enforce referential integrity.
- Carefully chosen indexes accelerate frequent queries.
- DAOs encapsulate complex logic, including safe upserts and narrow updates.
- Migrations maintain schema evolution with explicit defaults and constraints.
- Separate concerns for feed data, extracted reader content, and offline downloads simplify lifecycle management and improve resilience.