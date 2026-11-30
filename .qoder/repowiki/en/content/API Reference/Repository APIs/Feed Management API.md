# Feed Management API

<cite>
**Referenced Files in This Document**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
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
This document provides comprehensive API documentation for feed management operations exposed by `NewsRepository`. It covers all feed-related methods, URL validation through `FeedUrlPolicy`, duplicate detection, transaction boundaries, sync metadata tracking, validator updates, and the relationship between feeds and articles. The goal is to make the feed lifecycle clear for callers such as UI dialogs, background sync workers, and OPML import/export logic.

## Project Structure
Feed management spans four main layers:

- Repository layer (`NewsRepository`): orchestrates business rules, validation, transactions, and DAO calls.
- DAO layer (`FeedDao`): defines Room queries and persistence operations for feeds.
- Remote policy layer (`FeedUrlPolicy`): normalizes URLs, validates them, computes deduplication keys, and enforces fetch restrictions.
- Data models (`Feed`, `Article`): define database entities and their relationships.

```mermaid
graph TB
Repo["NewsRepository"]
Dao["FeedDao"]
Policy["FeedUrlPolicy"]
ModelFeed["Feed"]
ModelArticle["Article"]
Repo --> Dao
Repo --> Policy
Repo --> ModelFeed
ModelFeed --> ModelArticle
```

**Diagram sources**
- [NewsRepository.kt:18-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L104)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

**Section sources**
- [NewsRepository.kt:18-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L104)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

## Core Components
- `NewsRepository`: Central API for feed CRUD, validation, synchronization metadata, and favorite toggling.
- `FeedDao`: Room DAO with flow-based and suspend-based queries, insert/update/delete, and specialized sync operations.
- `FeedUrlPolicy`: Shared URL normalization, parsing, safe host extraction, and deduplication key computation.
- `Feed`: Feed entity with user-owned fields, sync metadata, HTTP validators, and add-request identity.
- `Article`: Article entity linked to a feed via foreign key; represents items fetched from a feed.

Key responsibilities:
- Validate and normalize feed URLs before persistence.
- Prevent duplicate feeds using normalized URL keys.
- Group writes into transactions when a database handle is available.
- Track successful and failed sync attempts separately.
- Persist ETag and Last-Modified for conditional requests.
- Toggle favorites without touching other feed fields.

**Section sources**
- [NewsRepository.kt:18-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L104)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

## Architecture Overview
The feed management workflow combines repository orchestration, DAO persistence, and URL policy enforcement.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Repo as "NewsRepository"
participant Policy as "FeedUrlPolicy"
participant Dao as "FeedDao"
participant DB as "Room Database"
Caller->>Repo : insertFeed(feed)
Repo->>Repo : validateFeedUrl(url)
Repo->>Policy : normalize(url)
Policy-->>Repo : normalizedUrl
Repo->>Policy : deduplicationKey(normalizedUrl)
Policy-->>Repo : dedupKey
Repo->>Dao : getAllFeedsSync()
Dao->>DB : SELECT feeds
DB-->>Dao : List<Feed>
Dao-->>Repo : List<Feed>
Repo->>Repo : check duplicates
alt Duplicate found
Repo-->>Caller : throw DuplicateFeedUrlException
else No duplicate
Repo->>Dao : insertFeed(copy(url=normalized))
Dao->>DB : INSERT feeds
DB-->>Dao : rowId
Dao-->>Repo : rowId
Repo-->>Caller : rowId
end
```

**Diagram sources**
- [NewsRepository.kt:58-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L92)
- [FeedUrlPolicy.kt:8-16](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L8-L16)
- [FeedDao.kt:9-31](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L9-L31)

## Detailed Component Analysis

### Feed Retrieval Methods

#### getAllFeeds()
- Purpose: Observe all feeds ordered by name.
- Signature: `getAllFeeds(): Flow<List<Feed>>`
- Parameters: None.
- Return type: Reactive stream of all feeds.
- Notes: Suitable for UI lists that should update automatically.

Usage example:
- Subscribe to observe feeds in a list screen.
- Combine with category filters at the UI or query layer if needed.

**Section sources**
- [NewsRepository.kt:50](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L50)
- [FeedDao.kt:9-10](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L9-L10)

#### getAllFeedsSync()
- Purpose: Synchronously retrieve all feeds.
- Signature: `getAllFeedsSync(): List<Feed>`
- Parameters: None.
- Return type: List of feeds.
- Notes: Use sparingly; prefer flows for reactive UIs.

**Section sources**
- [NewsRepository.kt:51](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L51)
- [FeedDao.kt:12-13](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L12-L13)

#### getFeedsByCategory(categoryId)
- Purpose: Observe feeds belonging to a specific category.
- Signature: `getFeedsByCategory(categoryId: Long): Flow<List<Feed>>`
- Parameters:
  - `categoryId`: Category identifier.
- Return type: Reactive stream of feeds in the category.

**Section sources**
- [NewsRepository.kt:52](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L52)
- [FeedDao.kt:15-16](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L15-L16)

#### getFeedsWithoutCategory()
- Purpose: Observe feeds not assigned to any category.
- Signature: `getFeedsWithoutCategory(): Flow<List<Feed>>`
- Parameters: None.
- Return type: Reactive stream of uncategory feeds.

**Section sources**
- [NewsRepository.kt:53](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L53)
- [FeedDao.kt:18-19](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L18-L19)

#### getFeedById(id)
- Purpose: Retrieve a single feed by primary key.
- Signature: `getFeedById(id: Long): Feed?`
- Parameters:
  - `id`: Feed identifier.
- Return type: Feed or null.

**Section sources**
- [NewsRepository.kt:54](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L54)
- [FeedDao.kt:21-22](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L21-L22)

#### getFeedByUrl(url)
- Purpose: Retrieve a single feed by exact stored URL.
- Signature: `getFeedByUrl(url: String): Feed?`
- Parameters:
  - `url`: Exact URL string stored in the database.
- Return type: Feed or null.
- Notes: For duplicate checks, use repository-level validation which normalizes and compares deduplication keys.

**Section sources**
- [NewsRepository.kt:55](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L55)
- [FeedDao.kt:24-25](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L24-L25)

#### getFeedByAddRequestId(addRequestId)
- Purpose: Find an existing feed created from an add request by its unique request ID.
- Signature: `getFeedByAddRequestId(addRequestId: String): Feed?`
- Parameters:
  - `addRequestId`: Unique request identity used during add workflows.
- Return type: Feed or null.

**Section sources**
- [NewsRepository.kt:56-57](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L56-L57)
- [FeedDao.kt:27-28](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L27-L28)

### Feed Creation Methods

#### insertFeed(feed)
- Purpose: Insert a new feed after validating and normalizing its URL.
- Signature: `insertFeed(feed: Feed): Long`
- Parameters:
  - `feed`: Feed object containing name, url, and optional fields.
- Return type: Row ID of inserted feed.
- Behavior:
  - Validates URL via `validateFeedUrl`.
  - Normalizes URL before insertion.
  - Runs inside a transaction when a database handle is present.
  - Throws `DuplicateFeedUrlException` if a normalized URL already exists (excluding the current feed when updating).

Usage example:
- Add a new feed from the “Add Feed” dialog.
- Handle duplicate exceptions to inform the user.

**Section sources**
- [NewsRepository.kt:58-60](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L60)
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedDao.kt:30-31](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L30-L31)

#### insertFeedForAddRequest(feed)
- Purpose: Create or recover a feed associated with an add request identity.
- Signature: `insertFeedForAddRequest(feed: Feed): Long`
- Parameters:
  - `feed`: Feed object including a non-null `addRequestId`.
- Return type: Existing or newly inserted feed row ID.
- Behavior:
  - Uses request identity first: if a row with the same `addRequestId` exists, returns its ID.
  - Otherwise inserts a new feed after URL validation and normalization.
  - Ensures retries can find the original row even if the user edits the URL later.

Usage example:
- During multi-step add flows where the user may edit the URL before final submission.

**Section sources**
- [NewsRepository.kt:62-68](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L62-L68)
- [FeedDao.kt:36-41](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L36-L41)

### Feed Update Methods

#### updateFeed(feed)
- Purpose: Update an existing feed while ensuring URL uniqueness and normalization.
- Signature: `updateFeed(feed: Feed)`
- Parameters:
  - `feed`: Feed object with updated values, including the feed’s own ID.
- Behavior:
  - Validates URL excluding the current feed’s ID to allow self-updates.
  - Normalizes URL before update.
  - Runs inside a transaction when a database handle is present.

Usage example:
- Edit feed properties from the “Edit Feed” dialog.

**Section sources**
- [NewsRepository.kt:70-72](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L70-L72)
- [FeedDao.kt:43-44](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L43-L44)

#### setFeedFavorite(feedId, isFavorite)
- Purpose: Toggle the local favorite flag for a feed.
- Signature: `setFeedFavorite(feedId: Long, isFavorite: Boolean)`
- Parameters:
  - `feedId`: Feed identifier.
  - `isFavorite`: Desired favorite state.
- Behavior:
  - Updates only the favorite flag; does not touch validated URL or sync fields.
  - Local-only preference; not exported in OPML.

Usage example:
- Drawer or feed list toggle action.

**Section sources**
- [NewsRepository.kt:74-76](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L74-L76)
- [FeedDao.kt:46-48](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L46-L48)

### Feed Deletion Method

#### deleteFeed(feed)
- Purpose: Delete a feed.
- Signature: `deleteFeed(feed: Feed)`
- Parameters:
  - `feed`: Feed entity to delete.
- Behavior:
  - Delegates to DAO delete operation.
  - Articles are cascade-deleted due to foreign key constraints.

Usage example:
- Remove a feed from the manage feeds screen.

**Section sources**
- [NewsRepository.kt:103](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L103)
- [FeedDao.kt:98-99](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L98-L99)
- [Article.kt:11-17](file://app/src/main/java/com/newsreader/data/model/Article.kt#L11-L17)

### URL Validation and Duplicate Detection

#### validateFeedUrl(url, excludingFeedId)
- Purpose: Normalize and validate a feed URL, then check for duplicates.
- Signature: `validateFeedUrl(url: String, excludingFeedId: Long? = null): String`
- Parameters:
  - `url`: User-provided URL string.
  - `excludingFeedId`: Optional feed ID to exclude from duplicate checks (used during updates).
- Return type: Normalized URL string.
- Behavior:
  - Normalizes URL via `FeedUrlPolicy.normalize`.
  - Computes deduplication key via `FeedUrlPolicy.deduplicationKey`.
  - Compares against all stored feeds; malformed legacy rows are ignored safely.
  - Throws `DuplicateFeedUrlException` on duplicate.

URL validation rules:
- Requires explicit scheme and authority.
- Rejects whitespace, control characters, and backslashes.
- Produces a canonical HttpUrl representation.

Deduplication rules:
- Drops one terminal slash but preserves slashes inside the query.
- Ignores fragments.

```mermaid
flowchart TD
Start(["validateFeedUrl"]) --> Normalize["Normalize URL"]
Normalize --> DedupKey["Compute Deduplication Key"]
DedupKey --> LoadFeeds["Load All Feeds"]
LoadFeeds --> Compare{"Any Stored Feed Matches Key<br/>and Is Not Excluded?"}
Compare --> |Yes| ThrowDup["Throw DuplicateFeedUrlException"]
Compare --> |No| ReturnNorm["Return Normalized URL"]
```

**Diagram sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedUrlPolicy.kt:8-16](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L8-L16)

**Section sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedUrlPolicy.kt:8-28](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L8-L28)

### Transaction Management

#### withTransaction(block)
- Purpose: Execute a block within a single Room transaction when a database handle is provided.
- Signature: `withTransaction(block: suspend () -> T): T`
- Parameters:
  - `block`: Suspending function performing multiple DAO operations.
- Return type: Result of the block.
- Behavior:
  - When constructed with a database handle, groups writes atomically.
  - In unit tests without a database handle, executes the block directly.

Used by:
- `insertFeed`
- `insertFeedForAddRequest`
- `updateFeed`

```mermaid
flowchart TD
Entry(["withTransaction"]) --> HasDb{"Database Handle Present?"}
HasDb --> |Yes| RoomTx["Run Room.withTransaction(block)"]
HasDb --> |No| Direct["Execute block directly"]
RoomTx --> Exit(["Return result"])
Direct --> Exit
```

**Diagram sources**
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)

**Section sources**
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)
- [NewsRepository.kt:58-72](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L72)

### Sync Metadata Operations

#### updateFeedSyncMetadata(feedId, description, lastUpdateTime)
- Purpose: Refresh routine sync metadata after a successful fetch.
- Signature: `updateFeedSyncMetadata(feedId: Long, description: String, lastUpdateTime: Long)`
- Parameters:
  - `feedId`: Feed identifier.
  - `description`: Feed description from the latest successful fetch.
  - `lastUpdateTime`: Timestamp marking successful update time.
- Behavior:
  - Updates description, last update time, last sync attempt time, and clears previous sync error.
  - Does not overwrite user-owned name or display name.

#### recordFeedSyncFailure(feedId, attemptTime, error)
- Purpose: Record a sync failure without moving the successful update timestamp.
- Signature: `recordFeedSyncFailure(feedId: Long, attemptTime: Long, error: String)`
- Parameters:
  - `feedId`: Feed identifier.
  - `attemptTime`: Time of the failed attempt.
  - `error`: Concise reason for failure.
- Behavior:
  - Updates last sync attempt time and sets last sync error.
  - Leaves last update time unchanged so a previously successful feed remains fresh until another success.

#### updateFeedValidators(feedId, etag, lastModified)
- Purpose: Persist HTTP cache validators observed by the last fetch.
- Signature: `updateFeedValidators(feedId: Long, etag: String?, lastModified: String?)`
- Parameters:
  - `feedId`: Feed identifier.
  - `etag`: Optional ETag header value.
  - `lastModified`: Optional Last-Modified header value.
- Behavior:
  - Stores both validators; null values clear previously stored ones.
  - Used for conditional requests to reduce bandwidth.

#### updateFeedLastUpdate(feedId, time)
- Purpose: Advance last update time when the server responded but no readable channel was found.
- Signature: `updateFeedLastUpdate(feedId: Long, time: Long)`
- Parameters:
  - `feedId`: Feed identifier.
  - `time`: Timestamp of response.
- Behavior:
  - Moves last update time without clearing sync error.

```mermaid
sequenceDiagram
participant Sync as "Sync Worker"
participant Repo as "NewsRepository"
participant Dao as "FeedDao"
Sync->>Repo : updateFeedSyncMetadata(feedId, description, lastUpdateTime)
Repo->>Dao : updateSyncMetadata(...)
Dao-->>Repo : done
Sync->>Repo : updateFeedValidators(feedId, etag, lastModified)
Repo->>Dao : updateFeedValidators(...)
Dao-->>Repo : done
Sync->>Repo : recordFeedSyncFailure(feedId, attemptTime, error)
Repo->>Dao : recordSyncFailure(...)
Dao-->>Repo : done
```

**Diagram sources**
- [NewsRepository.kt:94-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L104)
- [FeedDao.kt:50-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L50-L96)

**Section sources**
- [NewsRepository.kt:94-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L104)
- [FeedDao.kt:50-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L50-L96)

### Relationship Between Feeds and Articles

- A feed owns many articles via a foreign key constraint.
- Deleting a feed cascades to its articles.
- Articles include identifiers such as GUID and link, plus optional media and external destination information.

```mermaid
erDiagram
FEED {
long id PK
string name
string url
string displayName
long categoryId
boolean isFavorite
boolean retrieveFullText
boolean downloadAllPictures
boolean wifiOnly
long lastUpdateTime
string description
string addRequestId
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
string guid
string enclosureUrl
string enclosureType
string externalUrl
long mediaDurationMillis
}
FEED ||--o{ ARTICLE : "owns"
```

**Diagram sources**
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

**Section sources**
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

## Dependency Analysis

```mermaid
classDiagram
class NewsRepository {
+getAllFeeds()
+getAllFeedsSync()
+getFeedsByCategory(categoryId)
+getFeedsWithoutCategory()
+getFeedById(id)
+getFeedByUrl(url)
+getFeedByAddRequestId(addRequestId)
+insertFeed(feed)
+insertFeedForAddRequest(feed)
+updateFeed(feed)
+setFeedFavorite(feedId, isFavorite)
+validateFeedUrl(url, excludingFeedId)
+updateFeedSyncMetadata(feedId, description, lastUpdateTime)
+recordFeedSyncFailure(feedId, attemptTime, error)
+updateFeedValidators(feedId, etag, lastModified)
+deleteFeed(feed)
+updateFeedLastUpdate(feedId, time)
}
class FeedDao {
+getAllFeeds()
+getAllFeedsSync()
+getFeedsByCategory(categoryId)
+getFeedsWithoutCategory()
+getFeedById(id)
+getFeedByUrl(url)
+getFeedByAddRequestId(addRequestId)
+insertFeed(feed)
+insertNewFeed(feed)
+insertFeedForAddRequest(feed)
+updateFeed(feed)
+updateFeedFavorite(feedId, isFavorite)
+updateSyncMetadata(feedId, description, lastUpdateTime)
+recordSyncFailure(feedId, attemptTime, error)
+updateFeedValidators(feedId, etag, lastModified)
+deleteFeed(feed)
+updateLastUpdateTime(feedId, time)
}
class FeedUrlPolicy {
+normalize(input)
+deduplicationKey(input)
+parse(input)
+safeHost(input)
+checkFetchAllowed(url, allowCleartextForTests, previous)
+redirect(from, location)
}
class Feed
class Article
NewsRepository --> FeedDao : "uses"
NewsRepository --> FeedUrlPolicy : "validates URLs"
FeedDao --> Feed : "persists"
Article --> Feed : "foreign key"
```

**Diagram sources**
- [NewsRepository.kt:18-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L104)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

**Section sources**
- [NewsRepository.kt:18-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L104)
- [FeedDao.kt:7-108](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L7-L108)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

## Performance Considerations
- Prefer flow-based retrieval (`getAllFeeds`, `getFeedsByCategory`, etc.) for reactive UI updates to avoid unnecessary reloads.
- Use synchronous methods (`getAllFeedsSync`) only when required by APIs that cannot consume flows.
- Batch writes within `withTransaction` to minimize database overhead and ensure atomicity.
- Leverage ETag and Last-Modified validators to reduce network traffic during sync.
- Avoid loading all feeds in memory for simple existence checks; rely on DAO queries where possible.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Common issues and resolutions:

- Malformed URL input:
  - Symptom: Exception during URL parsing or normalization.
  - Cause: Missing scheme, invalid characters, or unsupported formatting.
  - Resolution: Ensure the URL includes an explicit scheme and authority; remove whitespace, control characters, and backslashes.

- Duplicate feed URL:
  - Symptom: `DuplicateFeedUrlException` thrown during insert or update.
  - Cause: Normalized URL matches an existing feed’s deduplication key.
  - Resolution: Change the URL or merge with the existing feed; during updates, ensure the excluded feed ID is passed correctly.

- Legacy malformed URLs in storage:
  - Symptom: Duplicate checks ignore some stored rows.
  - Cause: Old rows may have malformed URLs that cannot be parsed.
  - Resolution: Repair or replace the feed; the repository safely ignores parse failures during duplicate checks.

- Sync status confusion:
  - Symptom: UI shows stale failure messages or incorrect last update times.
  - Cause: Mixing up last update time and last sync attempt time.
  - Resolution: Use `updateFeedSyncMetadata` for successful fetches and `recordFeedSyncFailure` for failures; do not overwrite last update time on failure.

- Validator drift:
  - Symptom: Conditional requests fail or re-download unnecessarily.
  - Cause: ETag or Last-Modified not persisted or cleared incorrectly.
  - Resolution: Call `updateFeedValidators` after each successful fetch; pass null to clear obsolete validators.

**Section sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedUrlPolicy.kt:18-28](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L28)
- [FeedDao.kt:50-96](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L50-L96)

## Conclusion
The feed management API in `NewsRepository` provides a robust, validated, and transactional interface for managing feeds. It enforces strict URL normalization and duplicate detection, separates successful and failed sync states, and persists HTTP validators for efficient conditional requests. Together with `FeedDao` and `FeedUrlPolicy`, it ensures data integrity, predictable behavior across UI and background sync, and clear separation between user-owned fields and system-managed metadata.

[No sources needed since this section summarizes without analyzing specific files]