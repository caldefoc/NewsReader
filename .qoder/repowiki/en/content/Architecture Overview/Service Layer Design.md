# Service Layer Design

<cite>
**Referenced Files in This Document**
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [FeedParsing.kt](file://app/src/main/java/com/newsreader/service/FeedParsing.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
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
This document explains the service layer design of NewsReader with a focus on background processing, feed parsing, and system integrations that are independent of the UI. The core responsibilities are:

- **Background synchronization**: turning user actions and scheduled triggers into reliable sync runs through WorkManager.
- **Feed parsing**: handling RSS 2.0, Atom, RDF, and JSON Feed documents safely and deterministically.
- **System integration**: coordinating network access, database persistence, notifications, and scheduling without leaking Android lifecycle concerns into business logic.
- **Error handling and retry semantics**: distinguishing transient failures from permanent ones so WorkManager can retry or stop appropriately.
- **Threading, cancellation, and progress reporting**: using coroutines, `Dispatchers.IO`, cancellation propagation, and WorkManager progress for long-running operations.

The service layer is intentionally decoupled from the UI: activities and view models request work or call services, while services own the orchestration, error classification, and data persistence boundaries.

## Project Structure
The relevant service-layer code lives under `com.newsreader.service` and integrates with the repository, remote transport, WorkManager scheduling, and notification subsystems.

```mermaid
graph TB
subgraph "Service Layer"
RssSyncService["RssSyncService"]
RssParser["RssParser"]
JsonFeedParser["JsonFeedParser"]
SyncResult["SyncResult / FeedSyncOutcome / FeedSyncFailure"]
SyncTrigger["SyncTrigger"]
NotificationService["NotificationService"]
RssSyncWorker["RssSyncWorker"]
FeedParsing["FeedParsing<br/>ParseResult / FeedLimits / FeedValues"]
end
subgraph "Data Layer"
NewsRepository["NewsRepository"]
FeedFetcher["FeedFetcher"]
end
subgraph "System Integration"
SyncScheduler["SyncScheduler"]
WorkManager["WorkManager"]
Network["ConnectivityManager"]
Notifications["Android Notifications"]
end
SyncScheduler --> WorkManager
WorkManager --> RssSyncWorker
RssSyncWorker --> RssSyncService
RssSyncService --> RssParser
RssParser --> JsonFeedParser
RssParser --> FeedFetcher
RssSyncService --> NewsRepository
RssSyncWorker --> NotificationService
RssSyncService --> Network
NotificationService --> Notifications
```

**Diagram sources**
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:25-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L71)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L32)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [FeedFetcher.kt:26-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L57)
- [SyncScheduler.kt:35-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L65)
- [NotificationService.kt:22-49](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L49)

**Section sources**
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:25-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L71)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L32)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [FeedFetcher.kt:26-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L57)
- [SyncScheduler.kt:35-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L65)
- [NotificationService.kt:22-49](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L49)

## Core Components
The service layer centers around three primary components:

| Component | Responsibility | Key Behaviors |
|---|---|---|
| `RssSyncService` | Orchestrates background synchronization | Checks network and Wi-Fi policy, iterates feeds, parses each feed, persists articles, records failures, and returns structured results. |
| `RssParser` | Fetches and parses feed documents | Chooses between XML and JSON dialects, handles conditional requests, normalizes values, and exposes both feed parsing and full-content fetching. |
| `JsonFeedParser` | Parses JSON Feed documents | Decodes envelope and items independently so one malformed item does not discard the whole feed; maps attachments, YouTube metadata, authors, and dates. |

Supporting types include:

| Type | Purpose |
|---|---|
| `SyncResult` | Summarizes a complete sync run: inserted articles, per-feed outcomes, deferred reasons, trigger, and user-visible errors. |
| `FeedSyncOutcome` | Per-feed result: either successfully synced or failed with a typed failure. |
| `FeedSyncFailure` | Carries feed identity, message, and whether the problem is transient or permanent. |
| `SyncTrigger` | Records why a sync ran: manual, periodic, scheduled, startup, or feed added. |
| `ParseResult` | Normalized parser output used by both XML and JSON readers. |
| `FetchValidators` / `FetchMetadata` | Conditional request state and observed fetch status. |
| `FeedLimits` / `FeedValues` | Shared bounds and normalization helpers for titles, URLs, durations, and YouTube links. |

**Section sources**
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:25-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L71)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [FeedParsing.kt:16-59](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L59)

## Architecture Overview
The service layer sits between the UI and the data/system layers. It does not render UI, but it owns the lifecycle of background work, network access, parsing, persistence, and notifications.

```mermaid
sequenceDiagram
participant UI as "UI Layer"
participant Scheduler as "SyncScheduler"
participant WorkManager as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Remote as "FeedFetcher"
participant Repo as "NewsRepository"
participant Notif as "NotificationService"
UI->>Scheduler : "trigger(MANUAL)"
Scheduler->>WorkManager : "enqueue unique one-time work"
WorkManager->>Worker : "doWork()"
Worker->>Service : "syncAllFeeds(context, repository, trigger)"
Service->>Repo : "getAllFeedsSync()"
loop For each eligible feed
Service->>Parser : "parseFeed(url, feedId)"
Parser->>Remote : "fetchFeed(url, etag, lastModified)"
Remote-->>Parser : "FeedResponse"
Parser-->>Service : "(Feed?, List<Article>)"
Service->>Repo : "upsertArticleFromFetch(...)"
Service->>Repo : "updateFeedSyncMetadata(...)"
Service->>Repo : "updateFeedValidators(...)"
end
Service-->>Worker : "SyncResult"
Worker->>Notif : "showSyncNotification(result)"
Worker-->>WorkManager : "success / retry / failure"
```

**Diagram sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:54-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L57)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)
- [NotificationService.kt:48-93](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L93)

## Detailed Component Analysis

### Background Synchronization Lifecycle
The lifecycle begins with a trigger, usually from the UI or scheduler, and ends with a WorkManager verdict.

1. **Trigger creation**: `SyncScheduler.trigger` enqueues a unique one-time request carrying `SyncTrigger`.
2. **Execution**: `RssSyncWorker.doWork` runs on `Dispatchers.IO`, reads the trigger, and decides between syncing one feed or all feeds.
3. **Orchestration**: `RssSyncService.syncAllFeeds` checks connectivity, applies global and per-feed Wi-Fi-only rules, iterates feeds, and aggregates results.
4. **Per-feed sync**: `RssSyncService.syncFeed` uses `RssParser` to fetch and parse, then persists via `NewsRepository`.
5. **Notifications**: `NotificationService.showSyncNotification` summarizes new articles for background runs.
6. **Verdict**: `RssSyncWorker.verdictFor` converts `SyncResult` into `Result.success`, `Result.retry`, or `Result.failure`.

```mermaid
flowchart TD
Start(["Sync Trigger"]) --> Enqueue["SyncScheduler.enqueue()"]
Enqueue --> Run["RssSyncWorker.doWork()"]
Run --> Mode{"One feed or all feeds?"}
Mode --> |One feed| One["syncOneFeed()"]
Mode --> |All feeds| All["syncAllFeeds()"]
One --> Outcome["FeedSyncOutcome"]
All --> Aggregate["SyncResult"]
Outcome --> Notify["NotificationService.showSyncNotification()"]
Aggregate --> Notify
Notify --> Verdict["RssSyncWorker.verdictFor()"]
Verdict --> Success["Result.success()"]
Verdict --> Retry["Result.retry()"]
Verdict --> Failure["Result.failure()"]
```

**Diagram sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-93](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L93)

**Section sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-93](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L93)

### RssSyncService: Background Orchestration
`RssSyncService` is the central orchestrator for synchronization. Its key behaviors are:

- **Network gating**: defers immediately if no internet is available.
- **Wi-Fi policy**: respects both global settings and per-feed flags.
- **Batch iteration**: processes every feed sequentially, collecting inserted IDs, successful outcomes, and failures.
- **Conditional requests**: seeds `RssParser.currentValidators` with stored ETag and Last-Modified values.
- **Transaction safety**: groups article upserts and feed metadata updates inside `NewsRepository.withTransaction`.
- **Failure recording**: writes persistent failure records separately from the main outcome so callers retain clean result objects.

```mermaid
classDiagram
class RssSyncService {
+parser : RssParser
+syncAllFeeds(context, repository, trigger) SyncResult
+syncFeed(feed, repository, context) FeedSyncOutcome
+recordSyncFailure(repository, failure) void
-isNetworkAvailable(context) Boolean
-isWifiConnected(context) Boolean
}
class RssParser {
+currentValidators : FetchValidators?
+lastFetch : FetchMetadata?
+parseFeed(url, feedId) Pair<Feed?, List<Article>>
+parseDocument(bytes, charset, nowMillis, feedUrl, feedId, declaredJson) ParseResult
}
class NewsRepository {
+getAllFeedsSync() List<Feed>
+getFeedById(id) Feed?
+upsertArticleFromFetch(article) Long
+updateFeedSyncMetadata(feedId, description, lastUpdateTime) void
+updateFeedValidators(feedId, etag, lastModified) void
+recordFeedSyncFailure(feedId, attemptTime, error) void
+withTransaction(block) T
}
class SyncResult {
+insertedArticleIds : List<Long>
+failures : List<FeedSyncFailure>
+feedsAttempted : Int
+deferredReason : DeferredReason?
+trigger : SyncTrigger
+syncedFeeds : List<FeedSyncOutcome.Synced>
}
class FeedSyncOutcome {
<<sealed interface>>
}
class FeedSyncFailure {
+feedId : Long
+feedName : String
+message : String
+kind : Kind
}
RssSyncService --> RssParser : "uses"
RssSyncService --> NewsRepository : "persists"
RssSyncService --> SyncResult : "returns"
SyncResult --> FeedSyncFailure : "contains"
FeedSyncOutcome <|-- FeedSyncOutcome.Synced
FeedSyncOutcome <|-- FeedSyncOutcome.Failed
```

**Diagram sources**
- [RssSyncService.kt:19-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L178)
- [RssParser.kt:25-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L92)
- [NewsRepository.kt:18-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L102)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

**Section sources**
- [RssSyncService.kt:19-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L178)

### RssParser: RSS, Atom, and JSON Feed Handling
`RssParser` is transport-independent at its core: it separates HTTP fetching from document parsing.

Key responsibilities:

- **Dialect selection**: chooses JSON Feed when the content type indicates JSON or when the body starts with `{`; otherwise falls back to XML parsing.
- **Conditional requests**: sends ETag and Last-Modified headers and treats `304 Not Modified` as a successful but empty update.
- **XML parsing**: uses `XmlPullParser` to handle RSS 2.0, Atom, and RDF elements such as title, description, link, pubDate, author, guid, content, enclosure, media tags, and entry/item boundaries.
- **JSON parsing delegation**: delegates to `JsonFeedParser` for JSON Feed documents.
- **Normalization**: sanitizes text, resolves absolute URLs, parses durations, and constructs canonical YouTube watch URLs.
- **Full-content fetching**: provides a separate method to fetch article HTML for reading.

```mermaid
flowchart TD
Entry(["parseFeed(url, feedId)"]) --> Fetch["FeedFetcher.fetchFeed(url, etag, lastModified)"]
Fetch --> Status{"notModified?"}
Status --> |Yes| ReturnEmpty["Return null feed and empty articles"]
Status --> |No| Dialect{"Declared JSON or looksLikeJsonFeed?"}
Dialect --> |Yes| Json["JsonFeedParser.parse(...)"]
Dialect --> |No| Xml["parseRssStream(...)"]
Json --> Result["Pair<Feed?, List<Article>>"]
Xml --> Result
ReturnEmpty --> End(["Exit"])
Result --> End
```

**Diagram sources**
- [RssParser.kt:39-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L92)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedFetcher.kt:54-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L57)

**Section sources**
- [RssParser.kt:25-321](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L321)

### JsonFeedParser: JSON Feed Support
`JsonFeedParser` implements JSON Feed 1.0/1.1 support with resilience against malformed entries.

Important design points:

- **Two-stage decoding**: the envelope is decoded once, then each item is decoded individually so one bad item does not invalidate the entire feed.
- **Expired feeds**: an expired feed is still well-formed; the parser accepts the feed but ingests no items.
- **Author resolution**: prefers item-level authors, falls back to feed-level authors.
- **Attachment precedence**: direct item attachment, optional YouTube video mapping, then feed-level default attachment.
- **Image resolution**: prefers item image, then image-type attachment, then feed-level image attachment.
- **GUID fallback**: uses explicit ID, link, or a synthetic identifier based on title and publication time.

```mermaid
flowchart TD
Start(["JsonFeedParser.parse(bytes, feedUrl, feedId, nowMillis)"]) --> DecodeEnvelope["Decode Envelope"]
DecodeEnvelope --> Valid{"Valid envelope?"}
Valid --> |No| Failure["ParseResult.failure()"]
Valid --> |Yes| BuildFeed["Build Feed from title/description/feed_url"]
BuildFeed --> Expired{"envelope.expired == true?"}
Expired --> |Yes| EmptyItems["Return feed with empty articles"]
Expired --> |No| IterateItems["Iterate items[] and decode each Item"]
IterateItems --> MapItem["Map Item to Article"]
MapItem --> Result["ParseResult.of(feed, articles)"]
Failure --> End(["Exit"])
EmptyItems --> End
Result --> End
```

**Diagram sources**
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

**Section sources**
- [JsonFeedParser.kt:19-226](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L226)

### Repository Integration and Transaction Safety
`NewsRepository` is the single persistence facade used by the service layer. It abstracts Room DAOs and adds transactional grouping where needed.

Key interactions:

- **Feed listing**: `getAllFeedsSync()` supplies the list for batch synchronization.
- **Article ingestion**: `upsertArticleFromFetch()` deduplicates by GUID and inserts only genuinely new rows.
- **Feed metadata updates**: `updateFeedSyncMetadata()` stores description and last update time.
- **Conditional request state**: `updateFeedValidators()` stores ETag and Last-Modified for future conditional requests.
- **Failure recording**: `recordFeedSyncFailure()` persists per-feed error history.
- **Transactional grouping**: `withTransaction()` wraps grouped writes so imports and sync updates are atomic when a database handle is available.

```mermaid
sequenceDiagram
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Repo as "NewsRepository"
participant DB as "Room Database"
Service->>Repo : "getAllFeedsSync()"
Repo-->>Service : "List<Feed>"
Service->>Parser : "parseFeed(url, feedId)"
Parser-->>Service : "(Feed?, List<Article>)"
Service->>Repo : "withTransaction { ... }"
Repo->>DB : "startTransaction()"
Service->>Repo : "upsertArticleFromFetch(article)"
Repo->>DB : "INSERT OR REPLACE"
Service->>Repo : "updateFeedSyncMetadata(...)"
Repo->>DB : "UPDATE feed"
Service->>Repo : "updateFeedValidators(...)"
Repo->>DB : "UPDATE validators"
Repo->>DB : "commitTransaction()"
```

**Diagram sources**
- [RssSyncService.kt:124-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L124-L139)
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)

**Section sources**
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [RssSyncService.kt:124-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L124-L139)

### Error Handling and Retry Semantics
Errors are classified explicitly rather than swallowed:

| Error Source | Classification | Behavior |
|---|---|---|
| No network | Deferred | Returns `SyncResult.deferred(DeferredReason.NO_NETWORK)`; WorkManager treats this as success without retry. |
| Global Wi-Fi-only restriction | Deferred | Returns `SyncResult.deferred(DeferredReason.WIFI_ONLY_RESTRICTED)`. |
| Per-feed Wi-Fi-only restriction | Skipped | Feed is skipped during iteration. |
| Transport error with retryable reason | Transient | Recorded as `FeedSyncFailure.Kind.TRANSIENT`; WorkManager retries. |
| Invalid URL or malformed document | Permanent | Recorded as `FeedSyncFailure.Kind.PERMANENT`; WorkManager fails instead of infinite retries. |
| Cancellation | Exception | Propagated upward; not treated as a feed failure. |

```mermaid
flowchart TD
Start(["syncFeed(feed)"]) --> Try["Try parse and persist"]
Try --> Cancelled{"CancellationException?"}
Cancelled --> |Yes| ThrowCancel["Throw cancellation"]
Cancelled --> |No| FetchError{"FeedFetchException?"}
FetchError --> |Yes| Classify["Classify retryable vs permanent"]
Classify --> Record["RecordFeedSyncFailure"]
Record --> OutcomeFailed["FeedSyncOutcome.Failed"]
FetchError --> |No| IoError{"IOException?"}
IoError --> |Yes| Transient["Mark TRANSIENT"]
Transient --> Record
IoError --> |No| OtherError{"Other Exception?"}
OtherError --> |Yes| Permanent["Mark PERMANENT"]
Permanent --> Record
OtherError --> |No| Success["Persist and return Synced"]
ThrowCancel --> End(["Exit"])
OutcomeFailed --> End
Success --> End
```

**Diagram sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [SyncResult.kt:71-83](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L71-L83)

**Section sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

### Threading Model, Progress Reporting, and Cancellation
The service layer uses Kotlin coroutines and WorkManager to manage long-running operations:

- **Threading model**:
  - `RssSyncService.syncAllFeeds` and `syncFeed` run on `Dispatchers.IO`.
  - `RssParser.parseFeed` and `fetchFullContent` also run on `Dispatchers.IO`.
  - `RssSyncWorker.doWork` runs on `Dispatchers.IO`.
  - Network I/O is handled asynchronously by OkHttp callbacks wrapped in suspend functions.

- **Cancellation**:
  - `CancellationException` is rethrown from `RssSyncService.syncFeed` and `RssParser.parseFeed` so WorkManager knows the job was deliberately stopped.
  - `FeedFetcher.request` cancels the underlying OkHttp call when the coroutine is cancelled.

- **Progress reporting**:
  - When adding a feed, `RssSyncWorker` sets progress with the newly saved feed ID.
  - Notifications summarize new articles after sync completion.

```mermaid
sequenceDiagram
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
Worker->>Service : "syncAllFeeds() on Dispatchers.IO"
Service->>Parser : "parseFeed() on Dispatchers.IO"
Parser->>Fetcher : "fetchFeed() async callback"
Note over Fetcher : "OkHttp callback resumes coroutine"
alt Coroutine cancelled
Fetcher-->>Parser : "cancellation"
Parser-->>Service : "throw CancellationException"
Service-->>Worker : "throw CancellationException"
else Normal flow
Fetcher-->>Parser : "FeedResponse"
Parser-->>Service : "parsed feed and articles"
Service-->>Worker : "SyncResult"
end
```

**Diagram sources**
- [RssSyncService.kt:34-91](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L91)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)

**Section sources**
- [RssSyncService.kt:34-91](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L91)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)

### Communication Patterns with Other Layers
The service layer communicates with other layers through clear contracts:

| Layer | Interface | Direction | Notes |
|---|---|---|---|
| UI | `SyncScheduler.trigger`, `RssSyncWorker.enqueueNewFeed` | UI → Service | UI requests work; it does not directly parse or persist. |
| Scheduling | `SyncScheduler` | Service ↔ System | Manages periodic, scheduled, manual, startup, and add-feed work. |
| Data | `NewsRepository` | Service → Data | Service calls repository methods; repository owns DAOs and transactions. |
| Remote | `FeedFetcher` | Parser → Network | Parser never touches OkHttp directly except through the injected fetcher. |
| Notifications | `NotificationService` | Worker → System | Worker reports sync outcomes; notification visibility depends on trigger and settings. |

**Section sources**
- [SyncScheduler.kt:35-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L87)
- [RssSyncWorker.kt:171-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L207)
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [FeedFetcher.kt:26-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L57)
- [NotificationService.kt:48-93](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L93)

## Dependency Analysis
The service layer has a layered dependency structure:

```mermaid
graph LR
UI["UI Layer"] --> Scheduler["SyncScheduler"]
Scheduler --> Worker["RssSyncWorker"]
Worker --> Service["RssSyncService"]
Service --> Parser["RssParser"]
Parser --> JsonParser["JsonFeedParser"]
Parser --> Fetcher["FeedFetcher"]
Service --> Repo["NewsRepository"]
Repo --> Dao["Room DAOs"]
Worker --> Notif["NotificationService"]
Service --> Network["ConnectivityManager"]
```

Coupling characteristics:

- **Low coupling to UI**: services do not import UI classes; they accept `Context`, repositories, and configuration.
- **Single responsibility per component**: `RssSyncService` orchestrates, `RssParser` parses, `JsonFeedParser` handles JSON, `NewsRepository` manages persistence.
- **Clear external boundaries**: network access is isolated in `FeedFetcher`; Android system APIs are confined to small helper methods.
- **Potential circular risk avoided**: `SyncTrigger` lives beside the service layer so both scheduler and worker can depend on it without creating cycles.

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:25-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L92)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [FeedFetcher.kt:26-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L57)
- [NotificationService.kt:48-93](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L93)

**Section sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:25-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L92)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [NewsRepository.kt:18-167](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L167)
- [FeedFetcher.kt:26-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L57)
- [NotificationService.kt:48-93](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L93)

## Performance Considerations
Several design choices protect performance and stability:

- **Bounded document size**: `FeedFetcher` enforces maximum bytes for feeds and articles and validates content types.
- **Gzip-safe limits**: compressed bodies are read through a bounded source to prevent oversized decompressed payloads.
- **Article cap**: `ParseResult.of` caps articles per feed to `FeedLimits.MAX_ARTICLES_PER_FEED`.
- **Text sanitization and length limits**: titles, authors, and descriptions are sanitized and clamped.
- **Conditional requests**: ETag and Last-Modified reduce bandwidth and parsing work for unchanged feeds.
- **Sequential feed processing**: batch sync avoids parallel network storms while keeping failure isolation per feed.
- **Retry strategy**: automatic retries for specific HTTP statuses are limited and bounded by a maximum wait.

Recommendations for further optimization:

- Consider batching article insertions where possible, though current upsert-by-GUID already avoids duplicate work.
- Monitor large feeds exceeding the article cap and consider pagination or feed-specific policies if publishers emit very large documents.
- Keep conditional request validation robust; servers may rotate ETags even on `304`, so validator updates must remain accurate.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | What to Check |
|---|---|---|
| Sync never runs | Auto-update disabled or schedule reconciled incorrectly | Verify `SyncScheduler.reconcile()` and `settings.autoUpdateEnabled`. |
| Sync runs once and stops | Scheduled occurrence did not rearm itself | Check `RssSyncWorker` calling `SyncScheduler.rearmScheduled()` for scheduled triggers. |
| No network errors but no articles fetched | `304 Not Modified` or Wi-Fi-only restriction | Inspect `SyncResult.wasDeferred` and `FeedFetcher.lastFetch.notModified`. |
| Feed retried forever | Permanent failure misclassified as transient | Review `FeedSyncFailure.Kind` and `FeedFetchException` classification. |
| Notification not shown | Manual trigger, deferred run, permission issue, or no new articles | Check `NotificationService.showSyncNotification` conditions. |
| Parsing fails silently | Malformed XML or JSON document | Look at `ParseResult.success` and `FeedParsing.FeedLimits`. |
| Full content fetch returns empty string | Network or parsing exception in `fetchFullContent` | Inspect logs from `RssParser.fetchFullContent`. |

**Section sources**
- [RssSyncWorker.kt:51-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L51-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssParser.kt:62-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L62-L71)
- [JsonFeedParser.kt:27-34](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L34)
- [FeedParsing.kt:16-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L32)
- [NotificationService.kt:48-93](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L93)

## Conclusion
NewsReader’s service layer cleanly separates background orchestration, feed parsing, and system integration from the UI. `RssSyncService` coordinates network checks, feed iteration, and persistence; `RssParser` selects and executes the correct dialect; `JsonFeedParser` adds resilient JSON Feed support. Errors are modeled as values, not swallowed exceptions, enabling WorkManager to make informed retry decisions. Threading is centralized on `Dispatchers.IO`, cancellation propagates correctly, and progress is reported through WorkManager. Together, these components provide a robust, testable, and maintainable foundation for long-running feed synchronization.

[No sources needed since this section summarizes without analyzing specific files]