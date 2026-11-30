# RSS Sync Service

<cite>
**Referenced Files in This Document**   
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [NetworkStatus.kt](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt)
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
This document provides comprehensive API documentation for the RSS synchronization layer, centered on `RssSyncService`. It explains how batch and individual feed updates are executed, how WorkManager integrates with the service, how network connectivity is checked, and how conditional HTTP requests (`ETag` / `Last-Modified`) and Wi-Fi-only restrictions are enforced. It also covers error handling patterns, transaction management, performance considerations, and best practices for background RSS synchronization in Android applications.

## Project Structure
The RSS sync functionality spans several layers:

- **Scheduling**: `SyncScheduler` owns periodic, scheduled, manual, startup, and add-feed WorkManager requests.
- **Work execution**: `RssSyncWorker` converts a WorkManager run into a `Result`, invoking either single-feed or batch sync.
- **Service logic**: `RssSyncService` performs connectivity checks, iterates feeds, applies per-feed constraints, and delegates parsing and persistence.
- **Parsing and transport**: `RssParser` fetches and parses feeds; `FeedFetcher` handles OkHttp networking, redirects, retries, and conditional responses.
- **Data access**: `NewsRepository` abstracts Room DAO operations and optional database transactions.
- **Models and results**: `Feed`, `SyncResult`, `FeedSyncFailure`, `FeedSyncOutcome`, and `SyncTrigger` describe data and outcomes.

```mermaid
graph TB
Scheduler["SyncScheduler"] --> Worker["RssSyncWorker"]
Worker --> Service["RssSyncService"]
Service --> Parser["RssParser"]
Parser --> Fetcher["FeedFetcher"]
Service --> Repository["NewsRepository"]
Repository --> Database["Room Database"]
Service --> NetworkChecks["Connectivity Checks"]
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:25-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L71)
- [FeedFetcher.kt:25-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L57)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)

## Core Components
- `RssSyncService`: The core synchronization service exposing `syncAllFeeds()` and `syncFeed()`, plus network checks and failure recording.
- `RssSyncWorker`: A `CoroutineWorker` that maps sync outcomes to WorkManager `Result` values, including retry vs permanent failure decisions.
- `SyncScheduler`: The single owner of background sync scheduling, reconciling periodic and scheduled work with app settings.
- `RssParser`: Transport-aware feed parser that supports RSS, Atom, RDF, and JSON Feed, and exposes conditional request metadata.
- `FeedFetcher`: HTTPS-only OkHttp-based transport with redirect handling, bounded retries, size limits, and conditional headers.
- `NewsRepository`: Data abstraction over Room DAOs, including transactional write helpers used during successful syncs.
- `SyncResult`, `FeedSyncFailure`, `FeedSyncOutcome`, `SyncTrigger`: Result types describing sync outcomes, failures, and triggers.

**Section sources**
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)
- [SyncScheduler.kt:35-293](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L293)
- [RssParser.kt:25-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L71)
- [FeedFetcher.kt:25-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L57)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [SyncResult.kt:1-106](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L1-L106)
- [SyncTrigger.kt:16-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L35)

## Architecture Overview
The sync architecture separates scheduling, execution, parsing, networking, and persistence:

```mermaid
sequenceDiagram
participant App as "App"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Repo as "NewsRepository"
participant DB as "Room Database"
App->>Scheduler : reconcile() / trigger()
Scheduler->>WM : enqueueUniquePeriodicWork / enqueueUniqueWork
WM-->>Worker : doWork()
Worker->>Service : syncAllFeeds() or syncFeed()
Service->>Repo : getAllFeedsSync()
Service->>Service : isNetworkAvailable() / isWifiConnected()
Service->>Parser : parseFeed(url, id)
Parser->>Fetcher : fetchFeed(url, etag, lastModified)
Fetcher-->>Parser : FeedResponse (200 or 304)
Parser-->>Service : parsed feed + articles or not-modified
Service->>Repo : withTransaction { upsertArticleFromFetch(), updateFeedSyncMetadata(), updateFeedValidators() }
Repo->>DB : insert/update rows
Service-->>Worker : FeedSyncOutcome
Worker-->>WM : Result.success / Result.retry / Result.failure
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [NewsRepository.kt:35-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L36)

## Detailed Component Analysis

### RssSyncService API
`RssSyncService` is an object providing suspend functions for batch and individual feed synchronization, along with network checks and failure recording.

#### Batch Synchronization: `syncAllFeeds(context, repository, trigger)`
- Executes on `Dispatchers.IO`.
- Defers immediately if no network is available.
- Applies global Wi-Fi-only policy from `SettingsRepository`; defers when Wi-Fi-only is enabled but the device is not on Wi-Fi.
- Iterates all feeds via `repository.getAllFeedsSync()`.
- Skips individual feeds marked `wifiOnly` when not on Wi-Fi.
- Calls `syncFeed()` for each eligible feed.
- Aggregates inserted article IDs, synced feed outcomes, and failures.
- Returns a `SyncResult` containing attempted count, trigger, synced feeds, and failures.

Key behaviors:
- Deferred runs are not failures; they carry `DeferredReason.NO_NETWORK` or `DeferredReason.WIFI_ONLY_RESTRICTED`.
- Failures are recorded through `recordSyncFailure()` so the feed row reflects recent errors.
- Cancellation is preserved; it does not become a feed failure.

**Section sources**
- [RssSyncService.kt:22-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L22-L80)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)

#### Individual Feed Synchronization: `syncFeed(feed, repository, context)`
- Seeds conditional request validators (`ETag`, `Last-Modified`) from the stored feed row.
- Parses the feed using `RssParser.parseFeed()`.
- If the server responds with “not modified,” only validators are updated; no articles or timestamps change.
- On a readable feed:
  - Wraps article upserts and feed metadata updates in a database transaction.
  - Persists new validators observed by the successful 200 response.
  - Returns `FeedSyncOutcome.Synced` with inserted article IDs and initial-import flag.
- Error mapping:
  - `FeedFetchException` → transient or permanent based on `error.retryable`.
  - `MalformedURLException` → permanent.
  - `IOException` → transient.
  - Other exceptions → permanent.
- Cancellation is rethrown rather than treated as a failure.

**Section sources**
- [RssSyncService.kt:82-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L82-L157)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)

#### Network Connectivity Checks
- `isNetworkAvailable(context)`:
  - Uses legacy `NetworkInfo` on pre-API 23 devices.
  - Uses `activeNetwork` and `getNetworkCapabilities` on API 23+.
  - Requires internet capability.
- `isWifiConnected(context)`:
  - Uses legacy Wi-Fi info on pre-API 23 devices.
  - Uses `TRANSPORT_WIFI` capability on API 23+.

These checks support both global Wi-Fi-only policy enforcement and per-feed Wi-Fi restrictions.

**Section sources**
- [RssSyncService.kt:180-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L180-L209)

#### Failure Recording: `recordSyncFailure(repository, failure)`
- Writes attempt time and error message to the feed row.
- Is intentionally separate from `syncFeed()` so batch logic and other callers share one recording rule.

**Section sources**
- [RssSyncService.kt:159-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L159-L171)

### RssSyncWorker Integration with WorkManager
`RssSyncWorker` translates sync outcomes into WorkManager verdicts:

- Single-feed mode:
  - Loads the feed by ID.
  - Calls `RssSyncService.syncFeed()`.
  - Shows a notification summarizing inserted articles.
  - Maps success to `Result.success`, transient failure to `Result.retry`, permanent failure to `Result.failure`.
- Batch mode:
  - Calls `RssSyncService.syncAllFeeds()`.
  - Shows a notification summarizing the batch result.
  - Uses `verdictFor(result)` to decide retry vs failure vs success.
- Scheduled runs arm their next occurrence after completion.
- Add-feed workflow constructs a unique WorkManager request with required network constraints.

```mermaid
flowchart TD
Start(["doWork"]) --> ReadInput["Read trigger and feedId"]
ReadInput --> Mode{"Single feed?"}
Mode --> |Yes| OneFeed["Load feed<br/>Call syncFeed()"]
Mode --> |No| AllFeeds["Call syncAllFeeds()"]
OneFeed --> OutcomeOne{"Synced or Failed?"}
OutcomeOne --> |Synced| SuccessOne["Result.success"]
OutcomeOne --> |Failed| MapFailureOne["Map kind to retry/failure"]
AllFeeds --> OutcomeAll["Build SyncResult"]
OutcomeAll --> Verdict["verdictFor(SyncResult)"]
Verdict --> Retry{"Has transient failures?"}
Retry --> |Yes| RetryResult["Result.retry"]
Retry --> |No| Permanent{"Permanent failures?"}
Permanent --> |Yes| FailResult["Result.failure"]
Permanent --> |No| SuccessAll["Result.success"]
SuccessOne --> End(["Return"])
RetryResult --> End
FailResult --> End
SuccessAll --> End
```

**Diagram sources**
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [RssSyncWorker.kt:131-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L131-L153)

**Section sources**
- [RssSyncWorker.kt:27-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L105)
- [RssSyncWorker.kt:131-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L131-L153)
- [RssSyncWorker.kt:171-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L228)

### Conditional Request Support (ETag / Last-Modified)
Conditional requests reduce bandwidth and improve responsiveness:

1. `RssSyncService.syncFeed()` seeds `parser.currentValidators` with the feed’s persisted `etag` and `lastModified`.
2. `RssParser.parseFeed()` calls `FeedFetcher.fetchFeed(url, etag, lastModified)`.
3. `FeedFetcher` sends `If-None-Match` and `If-Modified-Since` when present.
4. A `304 Not Modified` response becomes `FeedResponse.notModified = true`.
5. `RssParser` returns no body; `RssSyncService` updates only validators and reports a successful sync without inserting articles.
6. On a normal 200 response, `RssParser` stores the observed validators in `lastFetch`, which `RssSyncService` persists via `updateFeedValidators()`.

```mermaid
sequenceDiagram
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Repo as "NewsRepository"
Service->>Parser : set currentValidators(etag, lastModified)
Parser->>Fetcher : fetchFeed(url, etag, lastModified)
alt Server returns 304
Fetcher-->>Parser : notModified=true
Parser-->>Service : null feed, empty articles
Service->>Repo : updateFeedValidators(id, etag, lastModified)
Service-->>Caller : Synced with no inserted articles
else Server returns 200
Fetcher-->>Parser : bytes + new validators
Parser-->>Service : parsed feed + articles
Service->>Repo : withTransaction { upsert articles, update metadata, update validators }
Service-->>Caller : Synced with inserted article IDs
end
```

**Diagram sources**
- [RssSyncService.kt:92-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L92-L139)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)

**Section sources**
- [RssSyncService.kt:92-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L92-L139)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)

### WiFi-Only Restrictions
Wi-Fi-only behavior is enforced at two levels:

- **Global policy**:
  - `SyncScheduler.networkConstraints()` uses `NetworkType.UNMETERED` when `settings.wifiOnly` is true, preventing WorkManager from running on metered connections.
  - `RssSyncService.syncAllFeeds()` additionally checks `SettingsRepository.wifiOnly` and skips the entire batch when not on Wi-Fi.
- **Per-feed policy**:
  - Each `Feed` has a `wifiOnly` flag.
  - During batch iteration, feeds marked Wi-Fi-only are skipped when the device is not on Wi-Fi.

```mermaid
flowchart TD
Start(["Batch sync start"]) --> GlobalCheck["Global wifiOnly setting?"]
GlobalCheck --> |True and not on Wi-Fi| DeferGlobal["Defer: WIFI_ONLY_RESTRICTED"]
GlobalCheck --> |False or on Wi-Fi| IterateFeeds["Iterate feeds"]
IterateFeeds --> PerFeedCheck{"Feed wifiOnly?"}
PerFeedCheck --> |True and not on Wi-Fi| SkipFeed["Skip this feed"]
PerFeedCheck --> |False or on Wi-Fi| SyncFeed["syncFeed()"]
SkipFeed --> NextFeed["Next feed"]
SyncFeed --> NextFeed
NextFeed --> Done(["Build SyncResult"])
DeferGlobal --> Done
```

**Diagram sources**
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [RssSyncService.kt:45-60](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L45-L60)
- [Feed.kt:34](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L34)

**Section sources**
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [RssSyncService.kt:45-60](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L45-L60)
- [Feed.kt:34](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L34)

### Error Handling Patterns
Error handling distinguishes between transient and permanent problems:

- Transient errors (e.g., network I/O, some HTTP statuses) lead to `Result.retry()`.
- Permanent errors (e.g., malformed URL, non-retryable fetch exception, unexpected exceptions) lead to `Result.failure()`.
- Deferred runs (no network or Wi-Fi-only restriction) are reported as success with a deferred reason, not as failures.
- Failures are persisted on the feed row so the UI can show “failing since...” alongside last successful update time.

```mermaid
flowchart TD
TrySync["Try syncFeed()"] --> Success{"Parsed feed?"}
Success --> |No| NoReadable["Permanent failure"]
Success --> |Yes| Persist["Persist in transaction"]
Persist --> Done(["Success"])
NoReadable --> Record["recordSyncFailure()"]
Record --> Kind{"Kind?"}
Kind --> |TRANSIENT| Retry["Result.retry()"]
Kind --> |PERMANENT| Fail["Result.failure()"]
```

**Diagram sources**
- [RssSyncService.kt:140-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L157)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [SyncResult.kt:71-83](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L71-L83)

**Section sources**
- [RssSyncService.kt:140-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L157)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [SyncResult.kt:71-83](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L71-L83)

### Transaction Management
Successful feed updates group related writes into a single transaction:

- Article upserts.
- Feed description and last-update timestamp updates.
- Validator updates for the successful response.

This ensures atomicity: either all changes apply or none do. In unit tests without a real database handle, `withTransaction` executes the block directly, preserving test compatibility.

**Section sources**
- [RssSyncService.kt:124-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L124-L139)
- [NewsRepository.kt:30-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L30-L36)

### Service Initialization and Trigger Configuration
- **Initialization**:
  - `SyncScheduler.reconcile()` sets up periodic sync work and cleanup schedules based on `SettingsRepository`.
  - `reconcileOnLaunch()` ensures reconciliation happens once per process launch.
- **Triggers**:
  - Manual: `SyncScheduler.trigger(SyncTrigger.MANUAL)`.
  - Startup: handled by scheduler reconciliation and explicit startup naming.
  - Periodic: automatic periodic work with exponential backoff.
  - Scheduled: approximate daily clock-time run, re-armed after each occurrence.
  - Feed added: unique add-feed request with required network constraint.

**Section sources**
- [SyncScheduler.kt:41-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L101)
- [SyncScheduler.kt:103-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L103-L141)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [RssSyncWorker.kt:171-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L228)

### Handling Different Sync Outcomes
- **Deferred**:
  - No network or Wi-Fi-only restriction.
  - Reported as success with `deferredReason`; WorkManager does not retry.
- **Transient failures**:
  - Some feeds could not be reached temporarily.
  - WorkManager retries later.
- **Permanent failures**:
  - Invalid URLs or unrecoverable parse/network issues.
  - WorkManager stops retrying; user-visible error is surfaced.
- **Success**:
  - Articles inserted; notifications summarize inserted counts.

**Section sources**
- [RssSyncWorker.kt:131-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L131-L153)
- [SyncResult.kt:36-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L36-L68)

## Dependency Analysis
The following diagram shows key dependencies among sync components:

```mermaid
classDiagram
class RssSyncService {
+syncAllFeeds(context, repository, trigger)
+syncFeed(feed, repository, context)
+recordSyncFailure(repository, failure)
+isNetworkAvailable(context)
+isWifiConnected(context)
}
class RssSyncWorker {
+doWork()
+createAddFeedRequest(feed, requestId)
+enqueueNewFeed(context, feed, requestId)
+triggerOf(data)
+verdictFor(result)
}
class SyncScheduler {
+reconcile()
+reconcileOnLaunch()
+trigger(trigger)
+rearmScheduled()
+cancel()
}
class RssParser {
+parseFeed(url, feedId)
+parseDocument(bytes, charset, nowMillis, feedUrl, feedId, declaredJson)
+currentValidators
+lastFetch
}
class FeedFetcher {
+fetchFeed(url, etag, lastModified)
+fetchArticle(url)
}
class NewsRepository {
+getAllFeedsSync()
+upsertArticleFromFetch(article)
+updateFeedSyncMetadata(feedId, description, lastUpdateTime)
+updateFeedValidators(feedId, etag, lastModified)
+withTransaction(block)
}
class Feed {
+id
+url
+wifiOnly
+etag
+lastModified
}
class SyncResult {
+insertedArticleIds
+failures
+feedsAttempted
+deferredReason
+trigger
+syncedFeeds
}
RssSyncWorker --> RssSyncService : "calls"
RssSyncWorker --> SyncResult : "maps to Result"
RssSyncService --> RssParser : "parses feed"
RssParser --> FeedFetcher : "fetches feed"
RssSyncService --> NewsRepository : "persists data"
RssSyncService --> Feed : "reads feed metadata"
RssSyncWorker --> SyncScheduler : "rearms scheduled"
```

**Diagram sources**
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)
- [SyncScheduler.kt:35-293](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L293)
- [RssParser.kt:25-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L71)
- [FeedFetcher.kt:25-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L57)
- [NewsRepository.kt:18-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L102)
- [Feed.kt:24-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L60)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)

**Section sources**
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)
- [SyncScheduler.kt:35-293](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L293)
- [RssParser.kt:25-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L71)
- [FeedFetcher.kt:25-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L57)
- [NewsRepository.kt:18-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L102)
- [Feed.kt:24-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L60)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)

## Performance Considerations
- **Background execution**: Both `syncAllFeeds()` and `syncFeed()` run on `Dispatchers.IO`, avoiding main-thread blocking.
- **Conditional requests**: Using `ETag` and `Last-Modified` avoids full downloads when content is unchanged, reducing bandwidth and CPU usage.
- **Bounded network behavior**:
  - `FeedFetcher` enforces connect/read/call timeouts, redirect limits, and response size limits.
  - Automatic retries are limited to specific HTTP statuses and include bounded backoff honoring `Retry-After`.
- **Batch resilience**: Individual feed failures do not stop the rest of the batch; results are aggregated for accurate reporting.
- **Database transactions**: Successful syncs group writes into a single transaction, minimizing lock contention and ensuring consistency.
- **Scheduling constraints**:
  - Periodic intervals are clamped to a minimum to avoid excessive wakeups.
  - Exponential backoff reduces pressure on flaky networks.
  - Wi-Fi-only policies prevent unnecessary cellular usage.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and how the code surfaces them:

- **No network available**:
  - `syncAllFeeds()` returns a deferred result with `DeferredReason.NO_NETWORK`.
  - UI should inform users that sync was skipped due to connectivity.
- **Wi-Fi-only restriction**:
  - Global or per-feed Wi-Fi-only settings cause deferral or skipping.
  - Check device network type and feed-level `wifiOnly` flags.
- **Transient network errors**:
  - Mapped to `FeedSyncFailure.Kind.TRANSIENT`.
  - WorkManager retries automatically; expect eventual success if the network recovers.
- **Permanent feed errors**:
  - Malformed URLs or unrecoverable parse/network errors map to `PERMANENT`.
  - WorkManager stops retrying; surface a user-visible error tied to the affected feed.
- **Unexpected exceptions**:
  - Classified as permanent so WorkManager does not loop indefinitely.
  - Inspect logs and ensure feed URLs and parsers are valid.
- **Stale schedule state**:
  - `SyncScheduler.cancelLegacyWorkOnce()` clears old unnamed work on first reconcile.
  - Use `reconcile()` after preference changes to converge on a single schedule.

**Section sources**
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [RssSyncService.kt:140-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L157)
- [RssSyncWorker.kt:51-57](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L51-L57)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

## Conclusion
`RssSyncService` provides a robust, resilient RSS synchronization layer that integrates cleanly with WorkManager. It supports batch and individual feed updates, conditional HTTP requests, Wi-Fi-only restrictions, and clear error classification. Combined with `SyncScheduler` and `RssSyncWorker`, it delivers reliable background synchronization while protecting battery, bandwidth, and data integrity. For production use, configure appropriate sync triggers, honor Wi-Fi-only policies, monitor deferred reasons, and rely on transient/permanent failure semantics to guide retries and user feedback.

[No sources needed since this section summarizes without analyzing specific files]