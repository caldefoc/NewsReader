# Batch Processing and Progress Tracking

<cite>
**Referenced Files in This Document**
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [RssSyncServiceBatchTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceBatchTest.kt)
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
This document explains how the application processes multiple feeds in a batch, tracks progress during long-running operations, maintains overall synchronization state, and handles partial success when some feeds fail. It focuses on the service layer that iterates feeds sequentially, the result model that aggregates outcomes, the worker that maps results to WorkManager behavior, and the notification system that reports user-visible progress.

## Project Structure
The batch sync flow spans four main components:
- A service that fetches all feeds and collects per-feed outcomes.
- Result models that represent both successful and failed feed updates.
- A background worker that executes the batch and decides retry or failure.
- A notification helper that summarizes new articles for the user.

```mermaid
graph TB
Worker["RssSyncWorker<br/>Background execution"] --> Service["RssSyncService<br/>Batch feed loop"]
Service --> Repository["NewsRepository<br/>Feeds, articles, metadata"]
Service --> Parser["RssParser<br/>Fetch + parse"]
Worker --> Notification["NotificationService<br/>User summary"]
Repository --> Database["Database<br/>Feeds, articles, sync state"]
```

**Diagram sources**
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

**Section sources**
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssSyncWorker.kt:27-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L94)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Core Components
- RssSyncService.syncAllFeeds: Iterates every configured feed, applies network policy, performs one-by-one sync, and aggregates inserted article IDs, synced feed outcomes, and failures into a single SyncResult.
- FeedSyncOutcome and FeedSyncFailure: Represent per-feed success or failure with transient vs permanent classification.
- SyncResult: Aggregates batch-level information, including deferred reasons, trigger type, attempted count, inserted article IDs, and per-feed synced outcomes.
- RssSyncWorker: Executes either a single-feed sync or the full batch, converts SyncResult into WorkManager Result, and emits notifications.
- NotificationService.showSyncNotification: Builds a user-facing summary of newly inserted articles grouped by feed.

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SyncResult.kt:76-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L76-L105)
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Architecture Overview
The batch processing architecture is designed around sequential feed iteration with resilient error handling and clear result aggregation.

```mermaid
sequenceDiagram
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant Parser as "RssParser"
participant DB as "Database"
participant Notify as "NotificationService"
WM->>Worker : doWork()
Worker->>Service : syncAllFeeds(context, repository, trigger)
Service->>Repo : getAllFeedsSync()
Service->>Service : iterate feeds sequentially
Service->>Service : syncFeed(feed, repository, context)
Service->>Parser : parseFeed(url, id)
Parser-->>Service : parsedFeed + articles
Service->>Repo : upsertArticleFromFetch(article)
Service->>Repo : updateFeedSyncMetadata(...)
Service->>Repo : updateFeedValidators(...)
Service-->>Worker : SyncResult
Worker->>Notify : showSyncNotification(result)
Worker-->>WM : Result.success / Result.retry / Result.failure
```

**Diagram sources**
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Detailed Component Analysis

### Batch Loop and Sequential Processing
RssSyncService.syncAllFeeds performs the following:
- Checks network availability and Wi-Fi-only policy before starting.
- Retrieves all feeds from the repository.
- Iterates feeds sequentially, skipping feeds restricted to Wi-Fi when not connected.
- Calls syncFeed for each eligible feed.
- Aggregates:
  - Inserted article IDs across all feeds.
  - Successful FeedSyncOutcome.Synced entries.
  - Failed FeedSyncOutcome.Failed entries, recording each failure via recordSyncFailure.
- Returns a complete SyncResult containing attempted count, trigger, deferred reason (if any), and aggregated data.

```mermaid
flowchart TD
Start(["Start syncAllFeeds"]) --> CheckNetwork["Check network availability"]
CheckNetwork --> |No network| DeferNoNet["Return deferred NO_NETWORK"]
CheckNetwork --> |Has network| GetFeeds["Get all feeds"]
GetFeeds --> CheckWifiOnly["Check Wi-Fi only policy"]
CheckWifiOnly --> |Not on Wi-Fi| DeferWifi["Return deferred WIFI_ONLY_RESTRICTED"]
CheckWifiOnly --> |Allowed| Iterate["Iterate feeds sequentially"]
Iterate --> SkipWifi["Skip feed if wifiOnly and not on Wi-Fi"]
SkipWifi --> SyncOne["Call syncFeed(feed)"]
SyncOne --> Outcome{"Synced or Failed?"}
Outcome --> |Synced| CollectSuccess["Collect inserted IDs and synced outcome"]
Outcome --> |Failed| RecordFail["Record failure and collect failure"]
CollectSuccess --> NextFeed["Next feed"]
RecordFail --> NextFeed
NextFeed --> Done["Build SyncResult and return"]
DeferNoNet --> End(["End"])
DeferWifi --> End
Done --> End
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)

### Per-Feed Sync and Error Classification
For each feed, syncFeed:
- Seeds conditional request validators using stored ETag and Last-Modified.
- Parses the feed and obtains articles.
- If the server returns not modified, persists only validators and returns a synced outcome with no new articles.
- If parsing yields no readable document, returns a permanent failure.
- Otherwise, within a transaction:
  - Upserts articles.
  - Updates feed sync metadata (description, lastUpdateTime, attempt time).
  - Persists validators observed by the successful fetch.
  - Returns a synced outcome with inserted article IDs and initial import flag.
- Catches specific exceptions and classifies them:
  - FeedFetchException: transient or permanent based on error.reason.
  - MalformedURLException: permanent.
  - IOException: transient.
  - Generic Exception: permanent.

```mermaid
flowchart TD
Entry(["syncFeed(feed)"]) --> Validators["Set current validators from feed"]
Validators --> Parse["parseFeed(url, id)"]
Parse --> NotModified{"notModified?"}
NotModified --> |Yes| PersistValidators["Update feed validators only"]
PersistValidators --> ReturnSyncedNoArticles["Return Synced with empty insertedIds"]
NotModified --> |No| Readable{"Readable document?"}
Readable --> |No| PermanentFail["Return permanent failure"]
Readable --> |Yes| Transaction["withTransaction(...)"]
Transaction --> Upsert["Upsert articles"]
Upsert --> UpdateMeta["Update feed sync metadata"]
UpdateMeta --> SaveValidators["Persist validators if present"]
SaveValidators --> ReturnSynced["Return Synced with insertedIds"]
Parse --> CatchExceptions["Catch and classify errors"]
CatchExceptions --> Classify{"Transient or Permanent?"}
Classify --> Transient["Return transient failure"]
Classify --> Permanent["Return permanent failure"]
```

**Diagram sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)

**Section sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)

### Batch Result Aggregation and User Visibility
SyncResult aggregates:
- insertedArticleIds: globally collected IDs of genuinely new articles.
- failures: list of FeedSyncFailure with kind (transient/permanent).
- feedsAttempted: number of feeds actually fetched.
- deferredReason: why the run never started fetching.
- trigger: why the run was started.
- syncedFeeds: list of per-feed successful outcomes.

It also provides:
- transientFailures and permanentFailures helpers.
- hasTransientFailures and wasDeferred flags.
- userVisibleError: a concise message prioritizing permanent issues first.

```mermaid
classDiagram
class SyncResult {
+Long[] insertedArticleIds
+FeedSyncFailure[] failures
+Int feedsAttempted
+DeferredReason? deferredReason
+SyncTrigger trigger
+FeedSyncOutcome.Synced[] syncedFeeds
+FeedSyncFailure[] transientFailures
+FeedSyncFailure[] permanentFailures
+Boolean hasTransientFailures
+Boolean wasDeferred
+String? userVisibleError
}
class FeedSyncFailure {
+Long feedId
+String feedName
+String message
+Kind kind
}
class FeedSyncOutcome {
}
class Synced {
+Long[] insertedArticleIds
+Long feedId
+String displayName
+Boolean isInitialImport
}
class Failed {
+FeedSyncFailure failure
}
FeedSyncOutcome <|-- Synced
FeedSyncOutcome <|-- Failed
SyncResult --> FeedSyncFailure : "contains"
SyncResult --> FeedSyncOutcome.Synced : "aggregates"
```

**Diagram sources**
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SyncResult.kt:76-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L76-L105)

**Section sources**
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SyncResult.kt:76-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L76-L105)

### Worker Verdicts and Retry Behavior
RssSyncWorker maps SyncResult to WorkManager Result:
- Deferred runs are treated as success with deferred reason; they are not retried.
- Any transient failure causes Result.retry().
- Permanent failures cause Result.failure() with a user-visible error.
- Otherwise, success with inserted article count.

For single-feed sync, it shows a notification summarizing inserted articles and returns success or failure accordingly.

```mermaid
flowchart TD
WStart(["doWork()"]) --> DecideScope{"Single feed or batch?"}
DecideScope --> |Single| SyncOne["syncOneFeed()"]
DecideScope --> |Batch| SyncAll["syncEveryFeed()"]
SyncOne --> ShowNotifOne["showSyncNotification(single result)"]
ShowNotifOne --> OneVerdict{"Synced or Failed?"}
OneVerdict --> |Synced| OneSuccess["Result.success"]
OneVerdict --> |Failed| ReportFailOne["recordSyncFailure()"]
ReportFailOne --> OneRetryOrFail{"Transient or Permanent?"}
OneRetryOrFail --> |Transient| OneRetry["Result.retry()"]
OneRetryOrFail --> |Permanent| OneFailure["Result.failure()"]
SyncAll --> ShowNotifAll["showSyncNotification(batch result)"]
ShowNotifAll --> Verdict["verdictFor(SyncResult)"]
Verdict --> Deferred{"wasDeferred?"}
Deferred --> |Yes| SuccessDeferred["Result.success(deferred)"]
Deferred --> |No| HasTransient{"hasTransientFailures?"}
HasTransient --> |Yes| Retry["Result.retry()"]
HasTransient --> |No| HasPermanent{"permanentFailures.isNotEmpty()?"}
HasPermanent --> |Yes| Failure["Result.failure(userVisibleError)"]
HasPermanent --> |No| Success["Result.success(insertedCount)"]
```

**Diagram sources**
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

**Section sources**
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

### Progress Reporting to Users
NotificationService.showSyncNotification:
- Skips manual triggers, feed-added triggers, and deferred runs.
- Filters eligible synced feeds (non-initial-import and valid feed ID).
- Deduplicates inserted article IDs per feed.
- Hides notifications if none have new articles or settings disable notifications.
- Builds an Inbox-style notification listing feeds and counts, with a deep link to either a specific article or the main activity filtered by feed IDs.

Note: The current implementation does not emit incremental progress updates during the entire batch loop; instead, it reports a final summary after the batch completes. For add-feed operations, the worker sets a progress payload containing the created feed ID, which UI can observe.

```mermaid
flowchart TD
NStart(["showSyncNotification(result)"]) --> TriggerCheck{"Manual/FeedAdded/Deferred?"}
TriggerCheck --> |Yes| ExitEarly["Return without notification"]
TriggerCheck --> |No| FilterEligible["Filter eligible synced feeds"]
FilterEligible --> Dedup["Deduplicate inserted article IDs per feed"]
Dedup --> EmptyCheck{"Any eligible feeds?"}
EmptyCheck --> |No| ExitNoArticles["Return without notification"]
EmptyCheck --> |Yes| SettingsCheck{"Notifications enabled?"}
SettingsCheck --> |No| ExitDisabled["Return without notification"]
SettingsCheck --> |Yes| BuildNotif["Build Inbox-style notification"]
BuildNotif --> DeepLink["Create deep link to article or main screen"]
DeepLink --> Publish["Publish notification"]
```

**Diagram sources**
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

**Section sources**
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [RssSyncWorker.kt:40-45](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L40-L45)

### Partial Success Handling
When some feeds fail:
- The batch continues processing remaining feeds.
- Failures are recorded in the database via recordSyncFailure.
- SyncResult contains both successes and failures.
- RssSyncWorker.verdictFor prioritizes transient failures for retry and treats permanent failures as non-retryable.
- Tests verify that an unreachable feed does not skip later feeds and that unusable documents are marked permanent.

```mermaid
flowchart TD
BStart(["Batch starts"]) --> ProcessFeed["Process feed"]
ProcessFeed --> Success{"Success?"}
Success --> |Yes| Continue["Continue next feed"]
Success --> |No| Record["Record failure in DB"]
Record --> Continue
Continue --> Aggregate["Aggregate SyncResult"]
Aggregate --> Verdict["Worker verdict"]
Verdict --> RetryOrFail{"Transient or Permanent?"}
RetryOrFail --> |Transient| Retry["WorkManager retries"]
RetryOrFail --> |Permanent| Fail["WorkManager fails with message"]
```

**Diagram sources**
- [RssSyncService.kt:53-79](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L53-L79)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [RssSyncServiceBatchTest.kt:52-119](file://app/src/test/java/com/newsreader/service/RssSyncServiceBatchTest.kt#L52-L119)

**Section sources**
- [RssSyncService.kt:53-79](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L53-L79)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [RssSyncServiceBatchTest.kt:52-119](file://app/src/test/java/com/newsreader/service/RssSyncServiceBatchTest.kt#L52-L119)

## Dependency Analysis
Key dependencies and relationships:
- RssSyncWorker depends on RssSyncService for actual syncing and on NotificationService for user feedback.
- RssSyncService depends on NewsRepository for feed/article persistence and on RssParser for network fetch and parsing.
- FeedDao exposes methods used by repository to update sync metadata and record failures.
- SyncResult and FeedSyncOutcome provide structured outcomes consumed by worker and UI.

```mermaid
graph LR
RssSyncWorker --> RssSyncService
RssSyncWorker --> NotificationService
RssSyncService --> NewsRepository
RssSyncService --> RssParser
NewsRepository --> FeedDao
RssSyncWorker --> SyncResult
RssSyncService --> SyncResult
```

**Diagram sources**
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [FeedDao.kt:35-72](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L35-L72)

**Section sources**
- [RssSyncWorker.kt:36-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [FeedDao.kt:35-72](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L35-L72)

## Performance Considerations
- Sequential processing: Feeds are processed one at a time, ensuring deterministic ordering and avoiding concurrent write contention on shared repository/database resources.
- Conditional requests: Using ETag and Last-Modified reduces bandwidth and parsing overhead when content has not changed.
- Transactional persistence: Article upserts and metadata updates occur within a transaction to minimize database round-trips and ensure consistency.
- Network policy checks: Early deferral avoids unnecessary work when connectivity constraints are not met.
- Notification deduplication: New article IDs are deduplicated per feed to avoid redundant notification lines.
- Large feed collections: Because iteration is sequential, very large feed lists may take longer; consider batching strategies at higher levels (e.g., scheduling multiple workers) if needed, while preserving the resilience guarantees already implemented.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common scenarios and their handling:
- No network available: The batch returns a deferred result with reason NO_NETWORK; WorkManager treats it as success without retrying.
- Wi-Fi only restriction: The batch returns a deferred result with reason WIFI_ONLY_RESTRICTED; WorkManager treats it as success without retrying.
- Unreachable feed: Classified as transient; the batch continues and WorkManager will retry later.
- Unreadable document: Classified as permanent; WorkManager fails with a user-visible error and does not retry indefinitely.
- Unexpected exception: Treated as permanent so WorkManager stops rather than looping on a bug.

Operational tips:
- Verify connectivity checks and Wi-Fi-only settings when seeing deferred results.
- Inspect SyncResult.failures and SyncResult.userVisibleError to understand partial failures.
- Check database sync metadata columns updated by repository.updateFeedSyncMetadata and recordFeedSyncFailure to diagnose persistent issues.

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [FeedDao.kt:50-72](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L50-L72)

## Conclusion
The batch processing system ensures robust synchronization across multiple feeds by iterating sequentially, classifying errors precisely, and aggregating detailed results. It maintains overall sync state through repository transactions and metadata updates, provides user-visible summaries via notifications, and uses WorkManager verdicts to handle retries versus permanent failures appropriately. While the current design favors simplicity and reliability, performance considerations should be reviewed for very large feed collections, potentially leveraging additional scheduling layers if necessary.