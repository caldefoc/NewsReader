# Data Models

<cite>
**Referenced Files in This Document**
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [FeedUnreadCount.kt](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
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
This document explains NewsReader’s core data models and their persistence layer. It covers the structure, Room annotations, field mappings, validation rules, relationships, foreign key constraints, serialization behavior, type conversions, data lifecycle management, immutability patterns, and best practices for maintaining data consistency across feed synchronization, reading, and offline downloads.

The primary entities are:
- `Category`: user-defined grouping for feeds.
- `Feed`: a subscribed RSS/JSON Feed source with sync metadata and optional category membership.
- `Article`: an item from a feed, including media metadata and reader state.
- `ReaderContent`: sanitized extracted HTML and metadata for the reading experience.
- `DownloadItem`: user-requested offline files (images or media).
- `FeedUnreadCount`: a read-only projection used to display unread counts per feed.

## Project Structure
The data layer is organized by domain:
- `data/model`: immutable Room entity and projection classes.
- `data/dao`: Room DAO interfaces exposing queries and transactions.
- `data/database`: Room database definition, migrations, and singleton access.

```mermaid
graph TB
subgraph "Data Layer"
DB["NewsReaderDatabase"]
CatDAO["CategoryDao"]
FeedDAO["FeedDao"]
ArtDAO["ArticleDao"]
RCDAO["ReaderContentDao"]
DLDAO["DownloadDao"]
end
subgraph "Models"
Category["Category"]
Feed["Feed"]
Article["Article"]
ReaderContent["ReaderContent"]
DownloadItem["DownloadItem"]
FeedUnreadCount["FeedUnreadCount"]
end
DB --> CatDAO
DB --> FeedDAO
DB --> ArtDAO
DB --> RCDAO
DB --> DLDAO
Category --> Feed
Feed --> Article
Article --> ReaderContent
Article --> DownloadItem
ArtDAO --> FeedUnreadCount
```

**Diagram sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-23](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L23)
- [Article.kt:9-26](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L26)
- [ReaderContent.kt:16-26](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L26)
- [DownloadItem.kt:42-57](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L57)
- [FeedUnreadCount.kt:9-12](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt#L9-L12)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)

## Core Components
This section summarizes each model’s purpose, fields, Room mapping, and integrity rules.

### Category
- Purpose: Group feeds into categories; supports ordering and idempotent addition via `addRequestId`.
- Room mapping:
  - Table: `categories`
  - Primary key: auto-generated `id`
  - Index: unique `addRequestId`
- Fields:
  - `name`: required category name.
  - `order`: sort order.
  - `addRequestId`: optional idempotency token for adding categories.
- Validation and integrity:
  - Unique `addRequestId` prevents duplicate additions.
  - No outgoing foreign keys; it is referenced by `Feed`.

**Section sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [CategoryDao.kt:21-32](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L21-L32)

### Feed
- Purpose: Represents a subscribed feed with user preferences and sync state.
- Room mapping:
  - Table: `feeds`
  - Primary key: auto-generated `id`
  - Foreign key: `categoryId` references `Category.id` with `SET NULL` on delete.
  - Indices: `categoryId`, unique `addRequestId`.
- Key fields:
  - User-facing: `name`, `displayName`, `url`, `description`, `isFavorite`, `retrieveFullText`, `downloadAllPictures`, `wifiOnly`.
  - Sync metadata: `lastUpdateTime`, `lastSyncAttemptTime`, `lastSyncError`, `etag`, `lastModified`.
  - Idempotency: `addRequestId`.
- Validation and integrity:
  - Deleting a category nulls `categoryId` rather than cascading deletes.
  - `lastSyncAttemptTime` has SQL default `0` so migrations can add it safely.
  - Narrow update methods protect user-owned fields (`name`, `displayName`) from being overwritten by sync.

**Section sources**
- [Feed.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L61)
- [FeedDao.kt:46-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L46-L96)

### Article
- Purpose: A feed item with metadata, media hints, and reader state.
- Room mapping:
  - Table: `articles`
  - Primary key: auto-generated `id`
  - Foreign key: `feedId` references `Feed.id` with `CASCADE` on delete.
  - Indices: `feedId`, `pubDate`, `isRead`, `isFavorite`, unique composite `(guid, feedId)`.
- Key fields:
  - Identity and link: `feedId`, `title`, `link`, `guid`.
  - Content: `description`, `content`, `author`, `imageUrl`.
  - Media: `enclosureUrl`, `enclosureType`, `externalUrl`, `mediaDurationMillis`.
  - State: `isRead`, `isFavorite`, `pubDate`.
- Validation and integrity:
  - Unique `(guid, feedId)` ensures one article per feed identity.
  - Cascade delete removes articles when their feed is deleted.
  - Sync updates only feed-provided fields; user state (`isRead`, `isFavorite`) is preserved.

**Section sources**
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ArticleDao.kt:104-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L104-L168)

### ReaderContent
- Purpose: Stores sanitized extracted HTML and derived metadata for the reader UI.
- Room mapping:
  - Table: `reader_content`
  - Primary key: `articleId`
  - Foreign key: `articleId` references `Article.id` with `CASCADE` on delete.
- Key fields:
  - `title`, `byline`: plain text metadata.
  - `html`: sanitized HTML body.
  - `fetchedAt`: extraction timestamp.
- Validation and integrity:
  - Separate table isolates reader payload from feed-provided `Article.content`.
  - Cascade delete ensures reader content is removed when its article is removed.

**Section sources**
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)

### DownloadItem
- Purpose: Tracks user-requested offline files (images or media).
- Room mapping:
  - Table: `downloads`
  - Primary key: auto-generated `id`
  - Foreign key: `articleId` references `Article.id` with `CASCADE` on delete.
  - Indices: unique `(articleId, url)`, `articleId`, `status`.
- Key fields:
  - `url`, `kind`, `mimeType`, `localPath`, `bytes`, `error`, timestamps.
  - `status`: lifecycle state machine.
- Type conversion:
  - `DownloadKind` and `DownloadStatus` are persisted as strings using `DownloadConverters`.
- Validation and integrity:
  - Unique `(articleId, url)` prevents duplicate download requests.
  - Status transitions are guarded by atomic SQL conditions to avoid race conditions.
  - Only completed rows contribute to storage usage.

**Section sources**
- [DownloadItem.kt:9-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L74)
- [DownloadDao.kt:33-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L33-L84)

### FeedUnreadCount
- Purpose: Projection representing unread counts grouped by feed.
- Mapping:
  - Not an entity; constructed from query aliases matching column names.
- Usage:
  - Populated by `SELECT feedId, COUNT(*) AS unreadCount FROM articles WHERE isRead = 0 GROUP BY feedId`.

**Section sources**
- [FeedUnreadCount.kt:3-12](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt#L3-L12)
- [ArticleDao.kt:85-87](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L85-L87)

## Architecture Overview
The data architecture follows a layered pattern:
- Entities define immutable data structures and Room schema.
- DAOs encapsulate all SQL, transactions, and reactive streams.
- The database centralizes migrations and provides typed DAO accessors.

```mermaid
classDiagram
class Category {
+Long id
+String name
+Int order
+String? addRequestId
}
class Feed {
+Long id
+String name
+String url
+String displayName
+Long? categoryId
+Boolean isFavorite
+Boolean retrieveFullText
+Boolean downloadAllPictures
+Boolean wifiOnly
+Long lastUpdateTime
+String description
+String? addRequestId
+Long lastSyncAttemptTime
+String? lastSyncError
+String? etag
+String? lastModified
}
class Article {
+Long id
+Long feedId
+String title
+String link
+String description
+String content
+Long pubDate
+String author
+String imageUrl
+Boolean isRead
+Boolean isFavorite
+String guid
+String enclosureUrl
+String enclosureType
+String? externalUrl
+Long mediaDurationMillis
}
class ReaderContent {
+Long articleId
+String title
+String byline
+String html
+Long fetchedAt
}
class DownloadItem {
+Long id
+Long articleId
+String url
+DownloadKind kind
+String mimeType
+String? localPath
+DownloadStatus status
+Long bytes
+String? error
+Long createdAt
+Long updatedAt
}
class FeedUnreadCount {
+Long feedId
+Int unreadCount
}
Category <|-- Feed : "optional parent"
Feed <|-- Article : "one-to-many"
Article <|-- ReaderContent : "one-to-one"
Article <|-- DownloadItem : "one-to-many"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L61)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [DownloadItem.kt:42-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L74)
- [FeedUnreadCount.kt:9-12](file://app/src/main/java/com/newsreader/data/model/FeedUnreadCount.kt#L9-L12)

## Detailed Component Analysis

### Article Lifecycle and Upsert Semantics
Articles are created during feed synchronization and updated through a carefully designed upsert that preserves user state.

```mermaid
sequenceDiagram
participant Sync as "Sync Process"
participant ArtDAO as "ArticleDao"
participant DB as "SQLite"
Sync->>ArtDAO : upsertArticleFromFetch(article)
ArtDAO->>DB : getArticleByGuid(guid, feedId)
DB-->>ArtDAO : existing row or null
alt Row exists
ArtDAO->>DB : updateFetchedMetadata(...)
DB-->>ArtDAO : affected rows
else New row
ArtDAO->>DB : insertIfNew(article)
DB-->>ArtDAO : inserted id or -1
alt Insert ignored due to concurrent duplicate
ArtDAO->>DB : updateFetchedMetadata(...)
DB-->>ArtDAO : affected rows
end
end
ArtDAO-->>Sync : inserted id or non-positive value
```

Key behaviors:
- Existing articles receive metadata updates without changing `isRead` or `isFavorite`.
- Concurrent inserts use `IGNORE`; if a duplicate wins the race, metadata repair still runs.
- Return value distinguishes newly inserted rows from already-present ones.

**Diagram sources**
- [ArticleDao.kt:104-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L104-L168)

**Section sources**
- [ArticleDao.kt:104-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L104-L168)

### Feed Sync Metadata Updates
Feeds track both successful updates and failures separately to provide accurate UI signals.

```mermaid
flowchart TD
Start(["Sync Attempt"]) --> Success{"Fetch Successful?"}
Success --> |Yes| UpdateSuccess["updateSyncMetadata()<br/>- description<br/>- lastUpdateTime<br/>- lastSyncAttemptTime<br/>- clear lastSyncError"]
Success --> |No| RecordFailure["recordSyncFailure()<br/>- lastSyncAttemptTime<br/>- lastSyncError"]
UpdateSuccess --> End(["Done"])
RecordFailure --> End
```

Important rules:
- `lastUpdateTime` moves only on success.
- `lastSyncAttemptTime` records every attempt.
- `lastSyncError` is cleared on success and set on failure.
- User-visible fields like `name` and `displayName` are never overwritten by sync.

**Diagram sources**
- [FeedDao.kt:59-88](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L59-L88)

**Section sources**
- [FeedDao.kt:46-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L46-L96)

### Download Status Machine
Downloads follow a strict state machine enforced by atomic SQL guards.

```mermaid
stateDiagram-v2
[*] --> PENDING
PENDING --> DOWNLOADING : "markDownloading()"
PENDING --> FAILED : "markAdmissionFailed()"
DOWNLOADING --> COMPLETE : "markComplete()"
DOWNLOADING --> FAILED : "markFailed()"
DOWNLOADING --> PENDING : "markRetry()"
FAILED --> PENDING : "requeueFailed()"
PENDING --> PENDING : "requeueDownloading() recovery"
```

Rules:
- Transitions include `AND status = ...` guards to prevent late callbacks from overwriting newer decisions.
- Completed size contributes to storage totals; incomplete or failed rows do not.
- Recovery handles process death by requeuing stuck `DOWNLOADING` items.

**Diagram sources**
- [DownloadDao.kt:36-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L84)

**Section sources**
- [DownloadDao.kt:11-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L106)

### Search and Filtering Composition
The unified search query composes source selection, filters, search terms, and ordering in a single statement.

```mermaid
flowchart TD
Input["observeArticles(sourceType, sourceId, sourceIds, filterType, search, sortNewestFirst)"] --> SourceFilter["Apply source filter:<br/>ALL / UNCATEGORIZED / FEED / FEEDS / CATEGORY / FAVORITE_FEEDS"]
SourceFilter --> ReadFilter["Apply read/favorite filter:<br/>ALL / UNREAD / FAVORITES"]
ReadFilter --> TextSearch["Substring search across:<br/>title, description, content, author, reader html"]
TextSearch --> Ordering["Order by pubDate and id,<br/>direction depends on sortNewestFirst"]
Ordering --> Result["Flow<List<Article>>"]
```

Design notes:
- Boolean parameters are passed as integers because SQLite lacks booleans.
- Case-insensitive ASCII substring search uses `instr(lower(...), lower(...))`.
- Reader HTML is included in search to match rendered content.

**Diagram sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

### Immutability Patterns and Best Practices
- All entities are Kotlin `data class` properties with defaults, making them effectively immutable after construction.
- Copying should be used to create modified instances while preserving unchanged fields.
- DAOs expose narrow update operations to prevent accidental overwrites:
  - `updateFetchedMetadata` excludes user state.
  - `updateSyncMetadata` excludes user-owned names.
  - `updateFeedFavorite` toggles only favorite state.
- Idempotency tokens (`addRequestId`) prevent duplicate inserts during retries.

**Section sources**
- [ArticleDao.kt:115-129](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L115-L129)
- [FeedDao.kt:46-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L46-L96)
- [CategoryDao.kt:27-32](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L27-L32)

## Dependency Analysis
Relationships and constraints:
- `Category` → `Feed`: optional many-to-one via `categoryId`; deletion sets to null.
- `Feed` → `Article`: one-to-many via `feedId`; deletion cascades.
- `Article` → `ReaderContent`: one-to-one via `articleId`; deletion cascades.
- `Article` → `DownloadItem`: one-to-many via `articleId`; deletion cascades.
- `FeedUnreadCount` is a read-only projection, not stored.

```mermaid
erDiagram
CATEGORIES {
integer id PK
string name
integer order
string addRequestId UK
}
FEEDS {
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
ARTICLES {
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
integer articleId PK
string title
string byline
string html
integer fetchedAt
}
DOWNLOADS {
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
CATEGORIES ||--o{ FEEDS : "optional parent"
FEEDS ||--o{ ARTICLES : "one-to-many"
ARTICLES ||--|| READER_CONTENT : "one-to-one"
ARTICLES ||--o{ DOWNLOADS : "one-to-many"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L61)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [DownloadItem.kt:42-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L42-L74)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)

## Performance Considerations
- Indices:
  - `articles.feedId`, `pubDate`, `isRead`, `isFavorite`, and unique `(guid, feedId)` optimize common queries and enforce uniqueness.
  - `feeds.categoryId` and unique `addRequestId` support filtering and idempotency.
  - `downloads.articleId`, `downloads.status`, and unique `(articleId, url)` optimize lookup, status-based queries, and deduplication.
- Reactive streams:
  - DAOs return `Flow` for live UI updates without polling.
- Query composition:
  - Unified search avoids in-memory filtering and keeps list screens consistent with database state.
- Storage accounting:
  - Only `COMPLETE` downloads count toward storage totals, preventing misleading space usage.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- Duplicate feed/category additions:
  - Ensure `addRequestId` is present and unique; use DAO helpers that check before insert.
- Stale sync errors:
  - On success, `updateSyncMetadata` clears `lastSyncError`; on failure, `recordSyncFailure` updates attempt time and error.
- Lost download progress after process death:
  - Use `requeueDownloading` to recover stuck `DOWNLOADING` rows.
- Incorrect storage usage:
  - Verify only `COMPLETE` rows contribute to byte totals; incomplete or failed rows must have zero bytes.
- Reader content corruption risk:
  - Never mix extracted HTML into `Article.content`; use `ReaderContent` and keep them separate.

**Section sources**
- [FeedDao.kt:59-88](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L59-L88)
- [DownloadDao.kt:74-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L74-L84)
- [ReaderContent.kt:7-15](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L15)

## Conclusion
NewsReader’s data models emphasize immutability, separation of concerns, and explicit integrity rules:
- Feed-provided data and user state are clearly separated.
- Extracted reader content is isolated from feed content.
- Downloads are tracked independently with robust state transitions.
- DAOs enforce safe updates and preserve user intent.
- Migrations and schema definitions ensure long-term compatibility.

These patterns collectively maintain data consistency across background sync, reading workflows, and offline downloads.

[No sources needed since this section summarizes without analyzing specific files]