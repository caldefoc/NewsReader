# API Reference

<cite>
**Referenced Files in This Document**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [OpmlManager.kt](file://app/src/main/java/com/newsreader/service/OpmlManager.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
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
9. [Versioning, Compatibility, and Deprecation Policy](#versioning-compatibility-and-deprecation-policy)
10. [Conclusion](#conclusion)

## Introduction
This document is the public API reference for NewsReader’s core integration surface:

- **NewsRepository**: the data access facade over categories, feeds, articles, and reader-only content.
- **RssSyncService**: the feed synchronization service that fetches, parses, validates, and persists feed documents.
- **OpmlManager**: the OPML import/export manager used to back up, restore, and migrate feed subscriptions.

The goal is to help callers understand method signatures, parameters, return values, exceptions, usage examples, integration patterns, best practices, and versioning considerations.

## Project Structure
The APIs live in three main layers:

| Layer | Responsibility | Primary Files |
|---|---|---|
| Data repository | Categories, feeds, articles, reader content, transactions, URL validation | `NewsRepository.kt` |
| Sync service | Network checks, conditional fetching, parsing, persistence, failure reporting | `RssSyncService.kt`, `SyncResult.kt`, `SyncTrigger.kt` |
| OPML management | Import/export, parsing, schema mapping, truncation limits | `OpmlManager.kt` |
| Domain models | Feed, category, article entities consumed by the above APIs | `Feed.kt`, `Category.kt`, `Article.kt` |

```mermaid
graph TB
Repo["NewsRepository"]
Service["RssSyncService"]
Opml["OpmlManager"]
Models["Feed / Category / Article"]
Result["SyncResult / FeedSyncFailure / DeferredReason"]
Trigger["SyncTrigger"]
Service --> Repo
Opml --> Repo
Repo --> Models
Service --> Result
Service --> Trigger
```

**Diagram sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [Feed.kt:24-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L79)
- [Category.kt:11-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L11-L17)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)

## Core Components

### NewsRepository
`NewsRepository` is the primary data facade. It exposes reactive streams through Room DAOs, transactional write helpers, feed URL validation, and optional reader-only content storage.

#### Public Surface Summary

| Area | Methods | Purpose |
|---|---|---|
| Transactions | `withTransaction(block)` | Wraps a block in one database transaction when a Room database handle is available. |
| Categories | `getAllCategories`, `getAllCategoriesSync`, `getCategoryById`, `insertCategory`, `insertCategoryForAddRequest`, `updateCategory`, `deleteCategory`, `getCategoryCount` | Read, create, update, delete, and count categories. |
| Feeds | `getAllFeeds`, `getAllFeedsSync`, `getFeedsByCategory`, `getFeedsWithoutCategory`, `getFeedById`, `getFeedByUrl`, `getFeedByAddRequestId`, `insertFeed`, `insertFeedForAddRequest`, `updateFeed`, `setFeedFavorite`, `validateFeedUrl`, `updateFeedSyncMetadata`, `recordFeedSyncFailure`, `updateFeedValidators`, `deleteFeed`, `updateFeedLastUpdate` | Manage feed metadata, favorites, sync state, and deduplication. |
| Articles | `getAllArticles`, `getAllArticlesOldestFirst`, `getArticlesByFeed`, `getArticlesByCategory`, `getArticlesWithoutCategory`, `getFavoriteArticles`, `getUnreadArticles`, `getArticleById`, `observeArticleById`, `observeArticles`, `observeUnreadCountsByFeed`, `observeUnreadCount`, `markAllRead`, `markFeedRead`, `getArticleByGuid`, `insertArticle`, `insertArticles`, `upsertArticleFromFetch`, `updateArticle`, `updateReadStatus`, `updateFavoriteStatus`, `updateContent`, `deleteOldReadArticles`, `getUnreadCount` | Query, observe, insert, update, and clean up articles. |
| Reader content | `getReaderContent`, `saveReaderContent`, `deleteReaderContent` | Optional reader-only content storage. |

#### Key Method Details

##### Transaction Helper
- **Method**: `withTransaction(block)`
- **Parameters**:
  - `block`: suspend lambda executed inside a single transaction when a database handle is present.
- **Returns**: The result of `block`.
- **Exceptions**: None from this wrapper; underlying Room operations may throw database-related exceptions.
- **Behavior**: When constructed without a database (unit tests), it runs the block directly without transaction semantics.

##### Feed URL Validation
- **Method**: `validateFeedUrl(url, excludingFeedId)`
- **Parameters**:
  - `url`: raw feed URL string.
  - `excludingFeedId`: optional feed ID excluded from duplicate detection during updates.
- **Returns**: Normalized URL string.
- **Exceptions**:
  - `DuplicateFeedUrlException`: thrown when a normalized URL already exists.
- **Notes**:
  - Uses `FeedUrlPolicy.normalize` and deduplication keys.
  - Malformed legacy URLs are ignored during duplicate checks so unrelated saves do not fail.

##### Feed Insertion and Update
- **Methods**:
  - `insertFeed(feed)`
  - `insertFeedForAddRequest(feed)`
  - `updateFeed(feed)`
- **Behavior**:
  - All normalize and validate the feed URL before writing.
  - `insertFeedForAddRequest` preserves request identity across retries.
  - Writes are wrapped in `withTransaction`.

##### Article Observation
- **Method**: `observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)`
- **Purpose**: Single unified query stream combining source filtering, text search, and sort order evaluated by Room.
- **Recommendation**: Prefer this over loading all articles and filtering in memory.

##### Reader Content
- **Methods**: `getReaderContent`, `saveReaderContent`, `deleteReaderContent`
- **Behavior**: Null-safe; if no `ReaderContentDao` is supplied, these methods are inert.

#### Usage Examples

- **Insert a new feed with duplicate protection**:
  ```kotlin
  try {
      val id = repository.insertFeed(Feed(name = "Example", url = "https://example.com/feed"))
  } catch (e: DuplicateFeedUrlException) {
      // Show duplicate URL feedback
  }
  ```

- **Observe filtered articles**:
  ```kotlin
  repository.observeArticles(
      sourceType = "feed",
      sourceId = feedId,
      sourceIds = emptyList(),
      filterType = "unread",
      search = "keyword",
      newestFirst = true
  ).collect { articles -> /* update UI */ }
  ```

- **Wrap multiple writes atomically**:
  ```kotlin
  repository.withTransaction {
      repository.insertCategory(Category(name = "Tech"))
      repository.insertFeed(Feed(name = "Tech Feed", url = "https://tech.example.com/feed"))
  }
  ```

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [NewsRepository.kt:169-175](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L169-L175)

### RssSyncService
`RssSyncService` orchestrates background and manual feed synchronization. It checks network conditions, applies Wi-Fi restrictions, fetches feeds, handles conditional requests, persists articles, and reports per-feed outcomes.

#### Public Surface Summary

| Method | Parameters | Return Value | Exceptions |
|---|---|---|---|
| `syncAllFeeds(context, repository, trigger)` | Android `Context`, `NewsRepository`, `SyncTrigger` | `SyncResult` | None; failures are returned as values. |
| `syncFeed(feed, repository, context)` | `Feed`, `NewsRepository`, `Context` | `FeedSyncOutcome` | Only `CancellationException` escapes. |
| `recordSyncFailure(repository, failure)` | `NewsRepository`, `FeedSyncFailure` | `Unit` | Database or I/O errors from repository calls. |

#### Return Types

- **`SyncResult`**: batch-level outcome including inserted article IDs, per-feed failures, deferred reasons, trigger type, and synced feed details.
- **`FeedSyncOutcome`**: sealed interface with:
  - `Synced(insertedArticleIds, feedId, displayName, isInitialImport)`
  - `Failed(failure)`
- **`FeedSyncFailure`**: contains `feedId`, `feedName`, `message`, and `kind` (`TRANSIENT` or `PERMANENT`).
- **`DeferredReason`**: `NO_NETWORK` or `WIFI_ONLY_RESTRICTED`.
- **`SyncTrigger`**: `MANUAL`, `PERIODIC`, `SCHEDULED`, `STARTUP`, `FEED_ADDED`.

#### Processing Logic

```mermaid
flowchart TD
Start(["syncAllFeeds"]) --> CheckNetwork["Check network availability"]
CheckNetwork --> |No network| DeferNoNet["Return deferred NO_NETWORK"]
CheckNetwork --> |Yes| LoadFeeds["Load all feeds"]
LoadFeeds --> CheckWifiOnly["Check global Wi-Fi only setting"]
CheckWifiOnly --> |Restricted| DeferWifi["Return deferred WIFI_ONLY_RESTRICTED"]
CheckWifiOnly --> |Allowed| IterateFeeds["Iterate feeds"]
IterateFeeds --> SkipPerFeed{"Feed is Wi-Fi only but not on Wi-Fi?"}
SkipPerFeed --> |Yes| NextFeed["Skip feed"]
SkipPerFeed --> |No| SyncOne["syncFeed(feed)"]
SyncOne --> Outcome{"Synced or Failed?"}
Outcome --> |Synced| CollectSuccess["Collect inserted IDs and success"]
Outcome --> |Failed| RecordFailure["Record failure and collect error"]
CollectSuccess --> NextFeed
RecordFailure --> NextFeed
NextFeed --> Done(["Build and return SyncResult"])
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [SyncResult.kt:11-69](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L69)

#### Exception Handling

- **Batch level**: `syncAllFeeds` never throws; it returns `SyncResult` with deferred reasons and failures.
- **Single feed level**: `syncFeed` rethrows `CancellationException`; other errors become `FeedSyncOutcome.Failed`.
- **Error classification**:
  - `FeedFetchException`: mapped to transient or permanent based on `retryable`.
  - `MalformedURLException`: permanent.
  - `IOException`: transient.
  - Other `Exception`: permanent.

#### Usage Examples

- **Manual refresh**:
  ```kotlin
  val result = RssSyncService.syncAllFeeds(context, repository, SyncTrigger.MANUAL)
  if (result.wasDeferred) {
      // Explain why sync was skipped
  } else if (result.hasTransientFailures) {
      // Retry later or show temporary error
  } else if (result.permanentFailures.isNotEmpty()) {
      // Ask user to fix invalid feeds
  }
  ```

- **Sync one feed**:
  ```kotlin
  when (val outcome = RssSyncService.syncFeed(feed, repository, context)) {
      is FeedSyncOutcome.Synced -> {
          // Use insertedArticleIds and isInitialImport
      }
      is FeedSyncOutcome.Failed -> {
          // Log or display failure.message
      }
  }
  ```

**Section sources**
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)

### OpmlManager
`OpmlManager` provides OPML 2.0 import and export functionality. It parses XML into domain-like structures, applies them to the repository under a transaction, and formats human-readable summaries.

#### Public Surface Summary

| Method | Parameters | Return Value | Exceptions |
|---|---|---|---|
| `importOpml(context, uri, repository)` | Android `Context`, `Uri`, `NewsRepository` | `OpmlImportResult` | `IOException` if file cannot be opened. |
| `importOpml(parsed, repository)` | `OpmlImport`, `NewsRepository` | `OpmlImportResult` | Repository/database exceptions from persisted writes. |
| `parseOpml(inputStream)` | `InputStream` | `OpmlImport` | XML parsing or I/O exceptions. |
| `writeOpml(outputStream, feeds, categories)` | `OutputStream`, `List<Feed>`, `List<Category>` | `Unit` | Serialization or I/O exceptions. |
| `exportOpml(context, uri, feeds, categories)` | `Context`, `Uri`, `List<Feed>`, `List<Category>` | `Unit` | `IOException` if output cannot be opened. |
| `formatImportSummary(result)` | `OpmlImportResult` | `String` | None. |

#### Data Models

| Model | Fields | Meaning |
|---|---|---|
| `OpmlFeed` | `name`, `url`, `title`, `siteUrl`, `feedType`, `categoryPath` | One outline carrying an RSS/Atom feed plus its category ancestry. |
| `OpmlCategory` | `name`, `path` | One grouping level and its path. |
| `OpmlImport` | `feeds`, `categories`, `truncated` | Parsed document contents before database effects. |
| `OpmlImportResult` | `imported`, `skipped`, `failed`, `failures`, `truncated` | Final import accounting. |

#### Import Behavior

- Parses OPML using a namespace-aware XML pull parser.
- Creates missing categories when needed.
- Skips feeds whose normalized URL already exists.
- Fails entries with invalid URLs.
- Applies all changes in one repository transaction.
- Enforces `MAX_FEEDS = 2000` to prevent unbounded growth.

#### Export Behavior

- Generates OPML 2.0 with `<head>` containing title and creation date.
- Groups feeds by category.
- Escapes names safely via the serializer.
- Does not include site/homepage URLs because the schema does not store them.

#### Usage Examples

- **Import from a system picker URI**:
  ```kotlin
  try {
      val result = OpmlManager.importOpml(context, selectedUri, repository)
      val summary = OpmlManager.formatImportSummary(result)
      // Show imported/skipped/failed counts and truncation note
  } catch (e: IOException) {
      // File could not be opened
  }
  ```

- **Export current subscriptions**:
  ```kotlin
  try {
      OpmlManager.exportOpml(context, destinationUri, feeds, categories)
  } catch (e: IOException) {
      // Destination could not be written
  }
  ```

- **Parse without database side effects**:
  ```kotlin
  val parsed = OpmlManager.parseOpml(inputStream)
  // Validate or preview before calling importOpml
  ```

**Section sources**
- [OpmlManager.kt:22-53](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L22-L53)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)

## Architecture Overview

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant Parser as "RssParser"
participant DB as "Room Database"
Caller->>Service : "syncAllFeeds(context, repository, trigger)"
Service->>Service : "isNetworkAvailable()"
Service->>Repo : "getAllFeedsSync()"
Repo-->>Service : "List<Feed>"
loop For each feed
Service->>Service : "syncFeed(feed)"
Service->>Parser : "parseFeed(url, feedId)"
alt Not modified
Parser-->>Service : "notModified=true"
Service->>Repo : "updateFeedValidators(id, etag, lastModified)"
else New or changed
Parser-->>Service : "parsedFeed + articles"
Service->>Repo : "withTransaction { upsert articles, update metadata }"
end
end
Service-->>Caller : "SyncResult"
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [NewsRepository.kt:94-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L104)
- [NewsRepository.kt:144-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L144-L153)

## Detailed Component Analysis

### NewsRepository Class Diagram

```mermaid
classDiagram
class NewsRepository {
+withTransaction(block) T
+getAllCategories() Flow<List<Category>>
+getAllCategoriesSync() List<Category>
+getCategoryById(id) Category?
+insertCategory(category) Long
+insertCategoryForAddRequest(category) Long
+updateCategory(category) Unit
+deleteCategory(category) Unit
+getCategoryCount() Int
+getAllFeeds() Flow<List<Feed>>
+getAllFeedsSync() List<Feed>
+getFeedsByCategory(categoryId) Flow<List<Feed>>
+getFeedsWithoutCategory() Flow<List<Feed>>
+getFeedById(id) Feed?
+getFeedByUrl(url) Feed?
+getFeedByAddRequestId(addRequestId) Feed?
+insertFeed(feed) Long
+insertFeedForAddRequest(feed) Long
+updateFeed(feed) Unit
+setFeedFavorite(feedId, isFavorite) Unit
+validateFeedUrl(url, excludingFeedId) String
+updateFeedSyncMetadata(feedId, description, lastUpdateTime) Unit
+recordFeedSyncFailure(feedId, attemptTime, error) Unit
+updateFeedValidators(feedId, etag, lastModified) Unit
+deleteFeed(feed) Unit
+updateFeedLastUpdate(feedId, time) Unit
+getAllArticles() Flow<List<Article>>
+getAllArticlesOldestFirst() Flow<List<Article>>
+getArticlesByFeed(feedId) Flow<List<Article>>
+getArticlesByCategory(categoryId) Flow<List<Article>>
+getArticlesWithoutCategory() Flow<List<Article>>
+getFavoriteArticles() Flow<List<Article>>
+getUnreadArticles() Flow<List<Article>>
+getArticleById(id) Article?
+observeArticleById(id) Flow<Article?>
+observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst) Flow<List<Article>>
+observeUnreadCountsByFeed() Flow<List<FeedUnreadCount>>
+observeUnreadCount() Flow<Int>
+markAllRead() Int
+markFeedRead(feedId) Int
+getArticleByGuid(guid, feedId) Article?
+insertArticle(article) Long
+insertArticles(articles) Unit
+upsertArticleFromFetch(article) Long
+updateArticle(article) Unit
+updateReadStatus(id, isRead) Unit
+updateFavoriteStatus(id, isFavorite) Unit
+updateContent(id, content) Unit
+deleteOldReadArticles(cutoffTime, keepFavorites) Unit
+getUnreadCount() Int
+getReaderContent(articleId) ReaderContent?
+saveReaderContent(content) Unit
+deleteReaderContent(articleId) Unit
}
class DuplicateFeedUrlException {
+MESSAGE String
}
NewsRepository --> DuplicateFeedUrlException : "throws"
```

**Diagram sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [NewsRepository.kt:169-175](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L169-L175)

### RssSyncService Sequence Diagram

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant Parser as "RssParser"
Caller->>Service : "syncFeed(feed, repository, context)"
Service->>Parser : "parseFeed(feed.url, feed.id)"
alt Server returns not modified
Parser-->>Service : "lastFetch.notModified == true"
Service->>Repo : "updateFeedValidators(feed.id, etag, lastModified)"
Service-->>Caller : "FeedSyncOutcome.Synced"
else Document parsed
Service->>Repo : "withTransaction { upsert articles, update metadata }"
Repo-->>Service : "success"
Service-->>Caller : "FeedSyncOutcome.Synced"
end
Note over Service : "CancellationException escapes<br/>Other errors become FeedSyncOutcome.Failed"
```

**Diagram sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [NewsRepository.kt:94-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L104)
- [NewsRepository.kt:144-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L144-L153)

### OpmlManager Import Flow

```mermaid
flowchart TD
Start(["importOpml(context, uri, repository)"]) --> Open["Open InputStream from Uri"]
Open --> Parse["parseOpml(inputStream)"]
Parse --> Apply["applyImport(parsed, repository)"]
Apply --> LoadState["Load existing categories and feeds"]
LoadState --> CreateCategories["Create declared categories"]
CreateCategories --> ProcessFeeds["Process feeds"]
ProcessFeeds --> ValidateUrl{"Valid URL?"}
ValidateUrl --> |No| AddFailure["Add failure reason"]
ValidateUrl --> |Yes| IsDuplicate{"Already exists?"}
IsDuplicate --> |Yes| Skip["Increment skipped"]
IsDuplicate --> |No| Insert["Insert feed under category"]
Insert --> Count["Increment imported"]
AddFailure --> Count
Skip --> Count
Count --> Result["Return OpmlImportResult"]
```

**Diagram sources**
- [OpmlManager.kt:78-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L95)
- [OpmlManager.kt:97-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L97-L176)
- [OpmlManager.kt:185-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L185-L244)

## Dependency Analysis

```mermaid
graph LR
RssSyncService["RssSyncService"] --> NewsRepository["NewsRepository"]
RssSyncService --> SyncResult["SyncResult"]
RssSyncService --> SyncTrigger["SyncTrigger"]
OpmlManager["OpmlManager"] --> NewsRepository["NewsRepository"]
NewsRepository --> FeedModel["Feed"]
NewsRepository --> CategoryModel["Category"]
NewsRepository --> ArticleModel["Article"]
```

**Diagram sources**
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [Feed.kt:24-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L79)
- [Category.kt:11-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L11-L17)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)

**Section sources**
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)

## Performance Considerations

- **Prefer reactive queries**: Use `Flow`-based methods such as `getAllFeeds`, `getAllArticles`, and `observeArticles` to avoid unnecessary reloads.
- **Avoid in-memory filtering**: `observeArticles` evaluates filters and sorting in Room; do not load full lists and filter afterward.
- **Use transactions for grouped writes**: OPML imports and multi-step mutations should use `withTransaction` to ensure atomicity.
- **Respect Wi-Fi restrictions**: Both global and per-feed Wi-Fi-only settings can skip network work; check `SyncResult.deferredReason` instead of retrying immediately.
- **Handle cancellation correctly**: Do not treat coroutine cancellation as a feed failure; only propagate `CancellationException`.
- **Limit OPML size**: `OpmlManager.MAX_FEEDS = 2000` protects against unbounded imports; large files will set `truncated = true`.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common Issues and Resolutions

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Sync appears successful but no feeds updated | `SyncResult.wasDeferred` is true | Check `deferredReason`; either no network or Wi-Fi-only restriction. |
| Some feeds fail permanently | Invalid URL or non-readable feed document | Inspect `permanentFailures` and ask the user to correct the feed address. |
| Some feeds fail temporarily | Network timeout or transport error | Inspect `transientFailures` and schedule retry. |
| Import stops early | Document exceeds `MAX_FEEDS` | Check `OpmlImportResult.truncated` and inform the user. |
| Duplicate feed error on insert | Normalized URL already exists | Catch `DuplicateFeedUrlException` and show duplicate feedback. |
| Export fails after user selects destination | Output stream cannot be opened | Catch `IOException` and report file write failure. |

**Section sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [OpmlManager.kt:78-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L95)
- [OpmlManager.kt:332-337](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L332-L337)
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)

## Versioning, Compatibility, and Deprecation Policy

### Backward Compatibility

- **RssSyncService batch behavior**: The service now returns structured results rather than swallowing failures. Callers must inspect `SyncResult.failures`, `deferredReason`, and `trigger` instead of treating any exception as the only failure signal.
- **Legacy parser compatibility**: `syncFeed` retains handling for `MalformedURLException` to support older parsers or callers that supply malformed addresses.
- **Optional dependencies**: `NewsRepository` supports optional `RoomDatabase` and `ReaderContentDao` so unit tests and non-reader code paths remain stable.
- **OPML format**: Export uses OPML 2.0 and intentionally omits fields not stored in the schema, such as site/homepage URLs.

### Deprecation Notes

- **Deprecated connectivity APIs**: Internal network checks use legacy `NetworkInfo` on pre-API 23 devices to avoid crashes on older Android versions. This is internal compatibility logic and not part of the public contract.
- **Field ordering and defaults**: Entity fields like `lastSyncAttemptTime`, `lastSyncError`, `etag`, and `lastModified` have explicit defaults and ordering comments because they participate in database migrations.

### Versioning Guidance

- Treat `NewsRepository` as the stable data facade; prefer its public methods over direct DAO usage.
- Treat `RssSyncService` as the stable synchronization entry point; consume `SyncResult` and `FeedSyncOutcome` rather than relying on exceptions for normal failure cases.
- Treat `OpmlManager` as the stable import/export boundary; rely on `OpmlImportResult` and `formatImportSummary` for user-facing messages.
- Avoid depending on internal visibility members such as `internal var parser` or internal network-check helpers.

**Section sources**
- [RssSyncService.kt:22-33](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L22-L33)
- [RssSyncService.kt:146-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L146-L156)
- [RssSyncService.kt:180-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L180-L209)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [Feed.kt:38-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L38-L60)
- [OpmlManager.kt:304-313](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L304-L313)

## Conclusion

NewsReader’s public integration surface centers on three responsibilities:

- **Data access** through `NewsRepository`, which provides transactional, validated, and observable access to categories, feeds, articles, and reader content.
- **Synchronization** through `RssSyncService`, which converts network and parsing outcomes into structured, actionable results.
- **Portability** through `OpmlManager`, which reads and writes OPML while protecting the database from unbounded growth.

When integrating these APIs, always handle structured results, respect deferred sync reasons, classify transient versus permanent failures, and use transactions for grouped writes. This approach keeps the app resilient, testable, and compatible across Android versions and feed sources.

[No sources needed since this section summarizes without analyzing specific files]