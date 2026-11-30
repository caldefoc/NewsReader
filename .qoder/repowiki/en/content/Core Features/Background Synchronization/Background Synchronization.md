# Background Synchronization

<cite>
**Referenced Files in This Document**
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [NetworkStatus.kt](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [BootReceiver.kt](file://app/src/main/java/com/newsreceiver/BootReceiver.kt)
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
This document explains the Background Synchronization system used by the NewsReader app to keep RSS, Atom, RDF, and JSON feeds up to date. The implementation is built around Android’s WorkManager: a scheduler owns all periodic, scheduled, manual, startup, and add-feed sync requests; a worker turns each request into a sync run; a service performs batched feed fetching with conditional network requests; and a repository persists articles and feed metadata consistently.

The key goals are:
- Reliable background synchronization using WorkManager scheduling and backoff.
- Conditional network requests using ETag and Last-Modified headers to avoid unnecessary downloads.
- Clear error classification between transient and permanent failures so retries are safe.
- Network connectivity monitoring that respects both global and per-feed Wi-Fi-only policies.
- Batch processing of multiple feeds without letting one failure block the rest.
- Progress reporting and user-visible notifications for sync runs.
- Deterministic lifecycle management for scheduled work across reboots and preference changes.

## Project Structure
The background sync feature spans several packages:

| Area | Responsibility |
|---|---|
| `work` | WorkManager scheduling, cleanup scheduling, and unique work naming. |
| `service` | Sync worker, sync orchestration, parsing, result modeling, and trigger tracking. |
| `data.remote` | HTTP transport, conditional requests, redirects, rate-limit handling, and response limits. |
| `data.repository` | Room-backed persistence, transactions, deduplication, and feed/article upserts. |
| `data.model` | Feed entity including validators and last-sync state. |
| `util` | UI-facing online/offline check. |
| `receiver` | Boot-time reconciliation of schedules. |

```mermaid
graph TB
Scheduler["SyncScheduler<br/>WorkManager owner"] --> Worker["RssSyncWorker<br/>CoroutineWorker"]
Worker --> Service["RssSyncService<br/>Batch sync + connectivity"]
Service --> Parser["RssParser<br/>Dialect selection + parsing"]
Parser --> Fetcher["FeedFetcher<br/>OkHttp transport"]
Service --> Repository["NewsRepository<br/>Room persistence"]
Model["Feed<br/>ETag / Last-Modified"] --> Service
Trigger["SyncTrigger<br/>Manual / Periodic / Scheduled / Startup / FeedAdded"] --> Scheduler
Cleanup["CleanupWorker<br/>Daily cache cleanup"] --> Scheduler
Boot["BootReceiver<br/>Reconcile on boot"] --> Scheduler
```

**Diagram sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:18-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L71)
- [FeedFetcher.kt:25-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L55)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [CleanupWorker.kt:15-39](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L39)
- [BootReceiver.kt:8-18](file://app/src/main/java/com/newsreceiver/BootReceiver.kt#L8-L18)

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)

## Core Components
The background sync system is composed of five primary components:

1. **SyncScheduler**: Single owner of all WorkManager schedules. It reconciles periodic sync, daily scheduled sync, legacy work cleanup, and auto-cleanup.
2. **RssSyncWorker**: One-time WorkManager worker that executes either a single-feed or full-app sync and maps outcomes to WorkManager retry/failure/success.
3. **RssSyncService**: Orchestrates connectivity checks, batch feed iteration, conditional parsing, database transactions, and failure recording.
4. **FeedFetcher**: OkHttp-based transport that supports ETag/Last-Modified, redirects, Retry-After, bounded retries, and strict size/content-type validation.
5. **NewsRepository**: Transactional Room access layer for feeds, articles, and sync metadata.

Key behaviors:
- Scheduling uses unique names and tags so repeated calls converge rather than stack.
- Sync results distinguish deferred runs from transient and permanent failures.
- Conditional requests reduce bandwidth when feeds have not changed.
- Connectivity checks support API 21+ while avoiding crashes on older devices.
- Per-feed Wi-Fi-only policy is enforced alongside global settings.

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [RssSyncWorker.kt:27-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L105)
- [RssSyncService.kt:19-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L171)
- [FeedFetcher.kt:25-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L101)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)

## Architecture Overview
The sync flow starts with a trigger, passes through WorkManager, executes a worker, and then delegates to the sync service. The service checks connectivity, iterates feeds, parses documents, persists data, and returns structured results.

```mermaid
sequenceDiagram
participant System as "Android System"
participant Scheduler as "SyncScheduler"
participant WorkManager as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Repo as "NewsRepository"
System->>Scheduler : "reconcile()"
Scheduler->>WorkManager : "enqueueUniquePeriodicWork(...)"
WorkManager-->>Worker : "doWork()"
Worker->>Service : "syncAllFeeds(context, repository, trigger)"
Service->>Service : "isNetworkAvailable() / isWifiConnected()"
Service->>Repo : "getAllFeedsSync()"
loop "For each feed"
Service->>Parser : "parseFeed(url, feedId)"
Parser->>Fetcher : "fetchFeed(url, etag, lastModified)"
Fetcher-->>Parser : "FeedResponse (200/304)"
Parser-->>Service : "parsed feed + articles or null"
alt "304 Not Modified"
Service->>Repo : "updateFeedValidators(id, etag, lastModified)"
else "200 OK"
Service->>Repo : "withTransaction { upsertArticleFromFetch(...) }"
Service->>Repo : "updateFeedSyncMetadata(...)"
end
end
Service-->>Worker : "SyncResult"
Worker-->>WorkManager : "Result.success / Result.retry / Result.failure"
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)

## Detailed Component Analysis

### WorkManager-Based Sync Architecture
The architecture separates scheduling from execution:
- `SyncScheduler` decides whether sync should be enabled, what interval to use, and which unique name/tag combination to apply.
- `RssSyncWorker` converts a WorkManager job into an actual sync operation and maps outcomes to WorkManager verdicts.
- `RssSyncService` contains the business logic for connectivity, batching, parsing, and persistence.

Important design points:
- Periodic work uses `ExistingPeriodicWorkPolicy.UPDATE`, so changing the interval updates the schedule without restarting the delay.
- Scheduled daily work is implemented as one-time requests armed after each run, because WorkManager does not provide a durable daily-at-clock-time primitive.
- Legacy unnamed work is cancelled once during reconciliation to prevent stacking.
- Backoff is exponential with a fixed delay, applied to periodic, scheduled, and one-time requests.

```mermaid
flowchart TD
Start(["App start / Preference change / Boot"]) --> Reconcile["SyncScheduler.reconcile()"]
Reconcile --> CheckEnabled{"Auto update enabled?"}
CheckEnabled --> |No| Cancel["Cancel periodic + scheduled work"]
CheckEnabled --> |Yes| Enqueue["enqueueUniquePeriodicWork(feed-sync-periodic)"]
Enqueue --> ArmScheduled["reconcileScheduled()"]
ArmScheduled --> HasTime{"Scheduled time set?"}
HasTime --> |No| End(["Schedule stable"])
HasTime --> |Yes| NextRun["Arm next scheduled one-time request"]
NextRun --> End
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:110-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L134)
- [SyncScheduler.kt:136-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L136-L180)

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [SyncScheduler.kt:78-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L101)
- [SyncScheduler.kt:136-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L136-L180)

### Scheduling Strategies
The scheduler supports multiple strategies:

| Strategy | Work Type | Unique Name / Tag | Behavior |
|---|---|---|---|
| Periodic background sync | `PeriodicWorkRequest` | `feed-sync-periodic` | Respects configured interval, minimum 15 minutes, exponential backoff. |
| Daily scheduled sync | `OneTimeWorkRequest` | `feed-sync-scheduled-{timestamp}` | Arms next occurrence at user-selected hour/minute; approximate timing. |
| Manual refresh | `OneTimeWorkRequest` | `feed-sync-manual` | Replaces any pending manual request. |
| Startup refresh | `OneTimeWorkRequest` | `feed-sync-startup` | Runs once per process launch if enabled. |
| Add-feed initial fetch | `OneTimeWorkRequest` | `feed-sync-added-{requestId}` | Persists the feed row before syncing. |

Scheduling details:
- Minimum periodic interval is enforced to avoid dropping schedules.
- Network constraints use `CONNECTED` unless Wi-Fi only is enabled, in which case `UNMETERED` is required at the WorkManager level.
- Exact Wi-Fi transport enforcement happens inside the service, allowing per-feed Wi-Fi-only behavior.
- Scheduled work is tagged so it can be cancelled independently of other sync work.

**Section sources**
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)
- [SyncScheduler.kt:244-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L244-L270)
- [SyncScheduler.kt:278-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L278-L290)

### Conditional Requests: ETag and Last-Modified
Conditional requests are implemented across three layers:

1. **Model storage**: `Feed` stores `etag` and `lastModified` from the last successful fetch.
2. **Parser seeding**: Before parsing, `RssSyncService` sets `currentValidators` on the parser.
3. **Transport usage**: `FeedFetcher.fetchFeed` sends `If-None-Match` and `If-Modified-Since`; a `304` becomes a `FeedResponse` with `notModified = true`.

When a `304` is received:
- No article list is parsed.
- Only validators are updated.
- The last good state remains unchanged.

When a `200` is received:
- Articles are upserted.
- Feed description and last update time are persisted.
- New validators are stored for the next conditional request.

```mermaid
flowchart TD
Start(["Sync one feed"]) --> Seed["Seed currentValidators from Feed.etag / Feed.lastModified"]
Seed --> Fetch["FeedFetcher.fetchFeed(url, etag, lastModified)"]
Fetch --> Response{"Response type"}
Response --> |304 Not Modified| UpdateValidators["Update feed validators only"]
UpdateValidators --> ReturnNoArticles["Return synced outcome with no new articles"]
Response --> |200 OK| Parse["Parse feed document"]
Parse --> Persist["Upsert articles + update feed metadata"]
Persist --> StoreValidators["Store new ETag / Last-Modified"]
StoreValidators --> ReturnNewArticles["Return synced outcome with inserted article IDs"]
```

**Diagram sources**
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)
- [RssSyncService.kt:91-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L91-L139)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:54-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L55)
- [FeedFetcher.kt:133-145](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L133-L145)

**Section sources**
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)
- [RssSyncService.kt:91-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L91-L139)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)

### Error Handling and Retry Logic
Errors are classified explicitly:

| Failure Kind | Meaning | WorkManager Verdict |
|---|---|---|
| Transient | Temporary network issue, timeout, or server-side temporary problem. | `Result.retry()` |
| Permanent | Invalid URL, malformed feed, unsupported content, or unrecoverable transport error. | `Result.failure()` |
| Deferred | No network or Wi-Fi-only restriction. | `Result.success()` with deferred reason |

Retry rules:
- A single feed failure does not stop the rest of the batch.
- If any feed has a transient failure, the whole sync run is retried.
- Permanent failures are reported to the user but do not cause infinite retries.
- Cancellation exceptions escape without being treated as feed failures.

```mermaid
flowchart TD
Start(["SyncResult"]) --> Deferred{"Deferred?"}
Deferred --> |Yes| Success["Result.success(deferred reason)"]
Deferred --> |No| Transient{"Has transient failures?"}
Transient --> |Yes| Retry["Result.retry()"]
Transient --> |No| Permanent{"Has permanent failures?"}
Permanent --> |Yes| Fail["Result.failure(userVisibleError)"]
Permanent --> |No| Done["Result.success(inserted count)"]
```

**Diagram sources**
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)

**Section sources**
- [RssSyncWorker.kt:51-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L51-L66)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)

### Network Connectivity Monitoring
Connectivity checks are performed before any network activity:

- Global check: `RssSyncService.isNetworkAvailable` verifies internet capability.
- Wi-Fi-only check: `RssSyncService.isWifiConnected` verifies Wi-Fi transport.
- Per-feed policy: Feeds marked Wi-Fi-only are skipped when Wi-Fi is unavailable.
- UI check: `NetworkStatus.isOnline` answers whether the device is online for image loading and offline labels.

Compatibility:
- Both modern API 23+ and legacy pre-API 23 paths are supported.
- Errors accessing connectivity APIs do not crash scheduled syncs.

```mermaid
flowchart TD
Start(["Start syncAllFeeds"]) --> Online{"Internet available?"}
Online --> |No| DeferNoNet["Defer: NO_NETWORK"]
Online --> |Yes| WifiOnlyGlobal{"Global Wi-Fi only?"}
WifiOnlyGlobal --> |Yes| WifiCheck{"Wi-Fi connected?"}
WifiOnlyGlobal --> |No| IterateFeeds["Iterate feeds"]
WifiCheck --> |No| DeferWifi["Defer: WIFI_ONLY_RESTRICTED"]
WifiCheck --> |Yes| IterateFeeds
IterateFeeds --> PerFeed{"Per-feed Wi-Fi only?"}
PerFeed --> |Yes| SkipFeed["Skip this feed"]
PerFeed --> |No| FetchFeed["Fetch feed"]
```

**Diagram sources**
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)
- [RssSyncService.kt:57-72](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L57-L72)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)

**Section sources**
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)

### Batch Processing of Feeds
Batch processing ensures resilience:
- All feeds are loaded synchronously.
- Each feed is attempted independently.
- Successful feeds contribute inserted article IDs and tracked sync outcomes.
- Failed feeds are recorded and included in the final result.
- Zero attempted feeds is distinguishable from zero failures.

This design prevents one broken feed from blocking the rest and gives callers enough information to decide retry versus failure.

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L25)

### Progress Notifications
Progress and notifications are handled at two levels:

- Worker-level progress: When adding a new feed, the worker sets progress with the persisted feed ID.
- Run-level notification: After a sync completes, `NotificationService.showSyncNotification` receives a `SyncResult` containing inserted article IDs, number of feeds attempted, trigger, and synced feed details.

Notifications are shown even when some feeds fail, so users see partial success rather than silence.

**Section sources**
- [RssSyncWorker.kt:40-48](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L40-L48)
- [RssSyncWorker.kt:73-84](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L73-L84)
- [RssSyncWorker.kt:90-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L94)

### Sync Triggers
Triggers identify why a sync ran:

| Trigger | Typical Source | Purpose |
|---|---|---|
| `MANUAL` | User pull-to-refresh or menu action | Distinguish user-initiated runs. |
| `PERIODIC` | WorkManager periodic schedule | Background maintenance. |
| `SCHEDULED` | Daily clock-time request | Approximate daily sync. |
| `STARTUP` | First launch of the process | Optional initial sync. |
| `FEED_ADDED` | Add-feed workflow | Initial fetch for a newly added feed. |

The trigger is passed through WorkManager input data and read back by the worker so the same code path can behave differently depending on context.

**Section sources**
- [SyncTrigger.kt:3-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L35)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [SyncScheduler.kt:225-242](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L225-L242)

### Worker Lifecycle Management
The worker lifecycle is designed around WorkManager semantics:

- `doWork` runs on `Dispatchers.IO`.
- Cancellation exceptions are rethrown so WorkManager does not treat them as failures.
- Unexpected exceptions become permanent failures so WorkManager stops retrying bugs.
- Scheduled runs re-arm themselves after completion.
- Add-feed requests enqueue unique work with a UUID-based name.

```mermaid
stateDiagram-v2
[*] --> Queued
Queued --> Running : "doWork()"
Running --> Success : "Sync completed"
Running --> Retry : "Transient failure"
Running --> Failure : "Permanent failure"
Running --> Cancelled : "CancellationException"
Success --> ScheduledNext : "trigger == SCHEDULED"
ScheduledNext --> Running
Retry --> Queued
Failure --> [*]
Cancelled --> [*]
```

**Diagram sources**
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

**Section sources**
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [RssSyncWorker.kt:171-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L207)

### Data Consistency Mechanisms
Data consistency is enforced through:

- Transactions: Article upserts and feed metadata updates happen inside `repository.withTransaction`.
- Validator persistence: ETag and Last-Modified are updated only after a successful fetch.
- Attempt vs success separation: `lastSyncAttemptTime` records attempts, while `lastUpdateTime` moves only on success.
- Deduplication: Feed URLs are normalized and checked against existing feeds.
- Idempotent add-feed: `insertFeedForAddRequest` uses `addRequestId` so retries find the original row.

```mermaid
flowchart TD
Start(["Successful parse"]) --> BeginTx["Begin transaction"]
BeginTx --> Upsert["Upsert articles by guid/feedId"]
Upsert --> UpdateMeta["Update feed description + lastUpdateTime"]
UpdateMeta --> SaveValidators["Save ETag + Last-Modified"]
SaveValidators --> Commit["Commit transaction"]
Commit --> End(["Consistent state"])
```

**Diagram sources**
- [NewsRepository.kt:30-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L30-L36)
- [NewsRepository.kt:58-68](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L68)
- [RssSyncService.kt:124-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L124-L139)
- [Feed.kt:38-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L38-L60)

**Section sources**
- [NewsRepository.kt:30-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L30-L36)
- [NewsRepository.kt:58-68](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L68)
- [RssSyncService.kt:124-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L124-L139)
- [Feed.kt:38-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L38-L60)

## Dependency Analysis
The background sync system has clear directional dependencies:

```mermaid
graph LR
SyncTrigger --> RssSyncWorker
SyncTrigger --> SyncScheduler
RssSyncWorker --> RssSyncService
RssSyncWorker --> NotificationService
RssSyncService --> RssParser
RssSyncService --> NewsRepository
RssParser --> FeedFetcher
NewsRepository --> Feed
SyncScheduler --> CleanupWorker
BootReceiver --> SyncScheduler
```

Coupling observations:
- `SyncTrigger` is shared between scheduler and worker, keeping dependency direction consistent.
- `RssSyncWorker` depends on both the service layer and the scheduler for rearming.
- `RssSyncService` depends on parsing and repository layers but not on WorkManager.
- `FeedFetcher` is isolated behind `RssParser`, making transport behavior testable.
- `CleanupWorker` is independent of network sync but coordinated by `SyncScheduler`.

**Diagram sources**
- [SyncTrigger.kt:3-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L35)
- [RssSyncWorker.kt:16-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L16-L21)
- [RssSyncService.kt:3-13](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L3-L13)
- [RssParser.kt:3-7](file://app/src/main/java/com/newsreader/service/RssParser.kt#L3-L7)
- [FeedFetcher.kt:1-23](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L1-L23)
- [CleanupWorker.kt:1-13](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L1-L13)
- [BootReceiver.kt:3-7](file://app/src/main/java/com/newsreceiver/BootReceiver.kt#L3-L7)

**Section sources**
- [RssSyncWorker.kt:16-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L16-L21)
- [RssSyncService.kt:3-13](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L3-L13)
- [RssParser.kt:3-7](file://app/src/main/java/com/newsreader/service/RssParser.kt#L3-L7)
- [FeedFetcher.kt:1-23](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L1-L23)
- [CleanupWorker.kt:1-13](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L1-L13)
- [BootReceiver.kt:3-7](file://app/src/main/java/com/newsreceiver/BootReceiver.kt#L3-L7)

## Performance Considerations
Several design choices improve performance and reliability:

- Conditional requests reduce bandwidth and CPU usage when feeds have not changed.
- Gzip decoding and body size limits protect against oversized responses.
- Redirects are limited and validated through `FeedUrlPolicy`.
- Automatic retries for `429` and `503` honor `Retry-After` but are clamped.
- Periodic intervals below 15 minutes are rejected by WorkManager.
- Exponential backoff avoids thundering herds on repeated failures.
- Cleanup worker runs independently of sync, preventing unbounded local storage growth.
- Database writes are grouped in transactions to reduce lock contention and ensure atomicity.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common Sync Symptoms and Causes

| Symptom | Likely Cause | What to Check |
|---|---|---|
| Sync never runs | Auto-update disabled or invalid interval | Verify `autoUpdateEnabled` and effective periodic interval. |
| Sync runs only once | Missing rearm of scheduled work | Confirm `rearmScheduled()` is called after a scheduled run. |
| Sync defers immediately | No internet or Wi-Fi-only restriction | Check `isNetworkAvailable` and `isWifiConnected`. |
| Some feeds fail repeatedly | Transient network or server error | Inspect `FeedSyncFailure.Kind.TRANSIENT` and retry behavior. |
| Some feeds never succeed | Permanent error such as invalid URL or malformed feed | Inspect `FeedSyncFailure.Kind.PERMANENT` and user-visible error. |
| Old data stays forever | Validators not updated or server ignores ETag/Last-Modified | Check `etag` and `lastModified` columns. |
| Duplicate feeds appear | URL normalization or deduplication issue | Validate `FeedUrlPolicy.normalize` and duplicate checks. |
| Cleanup deletes unexpected articles | Retention rule mismatch | Compare `autoCleanupDays` and retention logic. |

### Configuring Sync Intervals
- Use `SettingsRepository.updateIntervalMillis` to configure the periodic interval.
- Remember that intervals below 15 minutes are increased to the minimum.
- Wi-Fi-only mode affects both WorkManager constraints and per-feed filtering.
- Scheduled daily sync requires a valid hour and minute; otherwise it is not armed.

**Section sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SyncScheduler.kt:278-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L278-L290)

### Diagnosing Sync Failures
To diagnose failures:
1. Check whether the run was deferred due to connectivity.
2. Inspect `SyncResult.userVisibleError` for the most important failure.
3. Look at `transientFailures` and `permanentFailures` separately.
4. For individual feed failures, inspect `lastSyncAttemptTime` and `lastSyncError`.
5. For network issues, verify OkHttp timeouts, redirects, and `Retry-After` behavior.
6. For parsing issues, confirm content type and document structure.

**Section sources**
- [SyncResult.kt:43-61](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L43-L61)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)
- [Feed.kt:38-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L38-L60)
- [FeedFetcher.kt:82-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L82-L101)

### Reconciling Schedules After Changes
If schedules appear duplicated or missing:
- Call `SyncScheduler.reconcile()` on app start, boot, and preference changes.
- Ensure legacy unnamed work is cleared once.
- Verify that cleanup scheduling is independent of auto-update.
- Confirm that scheduled work is cancelled by tag when the time changes.

**Section sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [BootReceiver.kt:8-18](file://app/src/main/java/com/newsreceiver/BootReceiver.kt#L8-L18)

## Conclusion
The Background Synchronization system combines WorkManager scheduling, conditional networking, resilient batch processing, and transactional persistence. Its main strengths are predictable scheduling, clear error classification, bandwidth-efficient conditional requests, and robust lifecycle management across reboots and configuration changes. For reliable operation, ensure that auto-update settings are correct, connectivity policies match user expectations, and scheduled work is reconciled whenever preferences change.

[No sources needed since this section summarizes without analyzing specific files]