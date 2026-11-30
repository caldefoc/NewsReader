# Service APIs

<cite>
**Referenced Files in This Document**
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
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
This document provides API documentation for the background service layer used by the NewsReader Android application. It focuses on:

- `RssSyncService`: RSS synchronization logic, including batch and per-feed sync operations, network policy checks, and error classification.
- `NotificationService`: System notification creation, channel management, permission checks, and user interaction routing.
- `SyncResult` and related types: operation outcomes, failure classification, deferred reasons, and feed-level results.
- Worker integration with WorkManager through `RssSyncWorker` and `SyncScheduler`.
- Lifecycle, configuration parameters, callback mechanisms, error handling patterns, constraints, and best practices for background task management.

The goal is to help developers initialize services, schedule sync operations, handle notifications, and process sync results safely and predictably.

## Project Structure
The relevant background-service code lives under two packages:

- `com.newsreader.service`: Core service APIs (`RssSyncService`, `NotificationService`, `SyncResult`, `SyncTrigger`) and the WorkManager worker (`RssSyncWorker`).
- `com.newsreader.work`: Scheduling and lifecycle coordination (`SyncScheduler`).

```mermaid
graph TB
subgraph "Background Services"
RssSyncService["RssSyncService"]
NotificationService["NotificationService"]
SyncResult["SyncResult<br/>FeedSyncFailure<br/>DeferredReason<br/>FeedSyncOutcome"]
RssSyncWorker["RssSyncWorker"]
end
subgraph "Scheduling"
SyncScheduler["SyncScheduler"]
end
subgraph "External"
WorkManager["WorkManager"]
Repo["NewsRepository"]
Parser["RssParser"]
Settings["SettingsRepository"]
Net["ConnectivityManager"]
NotifMgr["NotificationManager"]
end
SyncScheduler --> WorkManager
SyncScheduler --> RssSyncWorker
RssSyncWorker --> RssSyncService
RssSyncWorker --> NotificationService
RssSyncService --> Repo
RssSyncService --> Parser
RssSyncService --> Settings
RssSyncService --> Net
NotificationService --> NotifMgr
NotificationService --> Settings
```

**Diagram sources**
- [RssSyncService.kt:19-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L209)
- [NotificationService.kt:22-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L121)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [RssSyncWorker.kt:35-226](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L226)
- [SyncScheduler.kt:35-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L290)

**Section sources**
- [RssSyncService.kt:19-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L209)
- [NotificationService.kt:22-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L121)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [RssSyncWorker.kt:35-226](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L226)
- [SyncScheduler.kt:35-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L290)

## Core Components

### RssSyncService
`RssSyncService` is a stateless object that performs RSS synchronization. It exposes:

- `syncAllFeeds(context, repository, trigger)`: Batch sync across all feeds. Returns a `SyncResult` describing inserted articles, failures, attempted count, deferred reason, trigger, and per-feed outcomes.
- `syncFeed(feed, repository, context)`: Syncs one feed and returns `FeedSyncOutcome.Synced` or `FeedSyncOutcome.Failed`.
- `recordSyncFailure(repository, failure)`: Persists a failure record for a feed.

Key behaviors:

- Runs on `Dispatchers.IO`.
- Defers when no network is available or when Wi-Fi-only restrictions apply.
- Uses conditional requests via `RssParser` to avoid re-downloading unchanged documents.
- Classifies errors as transient or permanent using `FeedFetchException`, URL validation, and I/O exceptions.
- Records failures consistently through `recordSyncFailure`.

Configuration and constraints:

- Respects global `wifiOnly` from `SettingsRepository`.
- Per-feed `wifiOnly` flags are respected during iteration.
- Network availability and Wi-Fi transport checks are implemented with backward compatibility for older Android versions.

Error handling:

- Cancellation exceptions escape without being converted into feed failures.
- Transport and network errors are logged and mapped to transient or permanent failures.
- Malformed URLs and generic exceptions are treated as permanent failures.

Lifecycle:

- No explicit start/stop lifecycle; it is invoked synchronously from UI threads (via coroutines), workers, or tests.
- Intended to be called from short-lived scopes such as Activity refresh actions or WorkManager workers.

**Section sources**
- [RssSyncService.kt:19-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L209)

### NotificationService
`NotificationService` manages system notifications for new articles after sync runs. It exposes:

- `createNotificationChannel(context)`: Creates the notification channel on supported Android versions.
- `isChannelEnabled(context)`: Checks whether the channel exists and is not disabled.
- `showSyncNotification(context, result)`: Builds and posts a notification based on `SyncResult`.

Key behaviors:

- Skips notifications for manual triggers, feed-added triggers, and deferred runs.
- Deduplicates article IDs per feed and excludes initial imports.
- Honors user preferences (`notificationsEnabled`) and system permissions (`POST_NOTIFICATIONS` on newer Android).
- Routes single-article notifications to the article detail screen; otherwise routes to the main activity with selected feed identifiers.
- Uses a persisted sequence to generate stable notification IDs.

Callback mechanism:

- Notifications carry a deep link-style data URI and a `PendingIntent` that opens either an article or the main list.
- The app can use this navigation to present newly fetched content.

Constraints:

- Requires notification channel creation before posting notifications on Android O+.
- On Android TIRAMISU and later, runtime permission for posting notifications is required.

**Section sources**
- [NotificationService.kt:22-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L121)

### SyncResult and Related Types
`SyncResult` represents the outcome of a complete sync run. It includes:

- `insertedArticleIds`: Row IDs of genuinely new articles.
- `failures`: List of `FeedSyncFailure` objects.
- `feedsAttempted`: Number of feeds actually fetched.
- `deferredReason`: Why the run did not fetch any feeds.
- `trigger`: Why the run was started.
- `syncedFeeds`: Per-feed successful outcomes.

Derived properties:

- `transientFailures`, `permanentFailures`, `hasTransientFailures`, `wasDeferred`.
- `userVisibleError`: A concise message suitable for UI display, prioritizing permanent failures.

Factory helpers:

- `EMPTY`: An empty successful result.
- `deferred(reason, trigger)`: Constructs a deferred result.

Per-feed outcome model:

- `FeedSyncOutcome.Synced`: Successful sync with inserted article IDs, feed ID, display name, and initial-import flag.
- `FeedSyncOutcome.Failed`: Failed sync carrying a `FeedSyncFailure`.

Failure classification:

- `FeedSyncFailure.Kind.TRANSIENT`: Retryable problems such as temporary network issues.
- `FeedSyncFailure.Kind.PERMANENT`: Problems requiring user action or URL correction.

Deferred reasons:

- `NO_NETWORK`: No connectivity at all.
- `WIFI_ONLY_RESTRICTED`: Global or per-feed Wi-Fi-only policy prevented fetching.

**Section sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

### SyncTrigger
`SyncTrigger` describes why a sync run was requested:

- `MANUAL`: User-initiated refresh.
- `PERIODIC`: Recurring background schedule.
- `SCHEDULED`: Optional once-a-day run at a chosen time.
- `STARTUP`: Update-on-start for the first launch of the process.
- `FEED_ADDED`: First fetch for a newly added feed.

It is carried through WorkManager input data so the worker can distinguish user-driven runs from background runs.

**Section sources**
- [SyncTrigger.kt:16-34](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L34)

## Architecture Overview
The background sync architecture combines scheduling, execution, synchronization, and notification:

```mermaid
sequenceDiagram
participant User as "User"
participant UI as "MainActivity"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant Parser as "RssParser"
participant Notif as "NotificationService"
User->>UI : Pull-to-refresh / Manual refresh
UI->>Scheduler : trigger(MANUAL)
Scheduler->>WM : enqueueUniqueWork("manual")
WM-->>Worker : execute doWork()
Worker->>Service : syncAllFeeds(context, repository, MANUAL)
Service->>Repo : getAllFeedsSync()
Service->>Parser : parseFeed(url, id)
Parser-->>Service : parsedFeed + articles
Service->>Repo : upsertArticleFromFetch(...)
Service-->>Worker : SyncResult
Worker->>Notif : showSyncNotification(context, result)
Notif-->>WM : notify(id, notification)
Worker-->>WM : Result.success/failure/retry
```

**Diagram sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Detailed Component Analysis

### RssSyncService API

#### Methods

| Method | Parameters | Return Type | Description |
|---|---|---|---|
| `syncAllFeeds` | `context: Context`, `repository: NewsRepository`, `trigger: SyncTrigger = MANUAL` | `SyncResult` | Fetches every feed according to network and Wi-Fi policies, aggregates per-feed outcomes, and returns a comprehensive result. |
| `syncFeed` | `feed: Feed`, `repository: NewsRepository`, `context: Context` | `FeedSyncOutcome` | Fetches and persists one feed’s articles, updates validators, and classifies success or failure. |
| `recordSyncFailure` | `repository: NewsRepository`, `failure: FeedSyncFailure` | `suspend void` | Persists a failure record for a feed. |

#### Behavior Summary

- **Batch sync**: Iterates all feeds, skips per-feed Wi-Fi-only feeds when not on Wi-Fi, counts attempted feeds, collects inserted article IDs, synced feed outcomes, and failures.
- **Conditional requests**: Seeds ETag and Last-Modified values; if the server responds with not modified, only validators are updated.
- **Transaction safety**: Article upserts and metadata updates occur within a repository transaction.
- **Error mapping**:
  - `FeedFetchException.retryable == true` → transient.
  - `IOException` → transient.
  - `MalformedURLException` → permanent.
  - Generic exceptions → permanent.
- **Cancellation**: `CancellationException` escapes without conversion to a feed failure.

#### Configuration Parameters

- Global Wi-Fi-only mode from `SettingsRepository.wifiOnly`.
- Per-feed `wifiOnly` flag.
- Trigger passed through to `SyncResult` for downstream consumers.

#### Error Handling Patterns

- Failures are recorded and returned as structured values rather than thrown.
- Transient vs permanent distinction drives retry behavior in the worker.
- Logging includes safe host names for privacy.

**Section sources**
- [RssSyncService.kt:34-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L178)

### NotificationService API

#### Methods

| Method | Parameters | Return Type | Description |
|---|---|---|---|
| `createNotificationChannel` | `context: Context` | `void` | Creates the notification channel on Android O+ if it does not already exist. |
| `isChannelEnabled` | `context: Context` | `Boolean` | Checks whether the channel exists and is enabled. |
| `showSyncNotification` | `context: Context`, `result: SyncResult` | `void` | Posts a notification summarizing new articles, respecting permissions, settings, and trigger rules. |

#### Behavior Summary

- Skips notifications for manual and feed-added triggers, and for deferred runs.
- Filters eligible feeds: excludes initial imports and invalid feed IDs.
- Deduplicates article IDs per feed.
- Honors `notificationsEnabled` preference and system notification permissions.
- Builds an inbox-style notification with per-feed lines.
- Sets a pending intent to open either a specific article or the main activity with selected feed IDs.
- Uses a persisted sequence to generate incrementing notification IDs.

#### Callback Mechanism

- The notification’s `PendingIntent` navigates to:
  - `ArticleDetailActivity` for a single article.
  - `MainActivity` with extra feed IDs for multiple articles.
- The data URI carries a unique identifier for tracking purposes.

**Section sources**
- [NotificationService.kt:27-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L121)

### SyncResult Data Model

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
class DeferredReason {
<<enumeration>>
NO_NETWORK
WIFI_ONLY_RESTRICTED
}
class FeedSyncOutcome {
<<interface>>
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
SyncResult --> FeedSyncFailure : "contains"
SyncResult --> FeedSyncOutcome.Synced : "contains"
FeedSyncOutcome <|-- Synced
FeedSyncOutcome <|-- Failed
SyncResult --> DeferredReason : "may have"
```

**Diagram sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

**Section sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

### Worker Integration with WorkManager

`RssSyncWorker` bridges WorkManager and `RssSyncService`:

- Reads the trigger from input data.
- Supports adding a new feed through a unique operation ID.
- Calls `syncOneFeed` or `syncEveryFeed` depending on input.
- Shows notifications for successful outcomes.
- Maps `SyncResult` to `Result.success`, `Result.failure`, or `Result.retry` based on transient/permanent failures and deferral.
- Arms the next scheduled run when the trigger is `SCHEDULED`.

```mermaid
flowchart TD
Start(["doWork"]) --> ReadTrigger["Read trigger from inputData"]
ReadTrigger --> DecideScope{"Add feed?"}
DecideScope --> |Yes| AddFeed["Insert feed and set progress"]
DecideScope --> |No| CheckFeedId{"Single feed ID?"}
AddFeed --> CheckFeedId
CheckFeedId --> |Yes| SyncOne["syncOneFeed"]
CheckFeedId --> |No| SyncAll["syncEveryFeed"]
SyncOne --> NotifyOne["Show notification for one feed"]
SyncAll --> NotifyAll["Show notification for batch"]
NotifyOne --> VerdictOne["Map outcome to Result"]
NotifyAll --> VerdictAll["verdictFor(SyncResult)"]
VerdictOne --> MaybeRearm{"trigger == SCHEDULED?"}
VerdictAll --> MaybeRearm
MaybeRearm --> |Yes| Rearm["rearmScheduled()"]
MaybeRearm --> |No| End(["Return Result"])
Rearm --> End
```

**Diagram sources**
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [RssSyncWorker.kt:62-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L62-L64)

**Section sources**
- [RssSyncWorker.kt:35-226](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L226)

### Scheduling with SyncScheduler

`SyncScheduler` is the single owner of background sync scheduling:

- `reconcile()`: Brings scheduled work in line with current settings, cancels legacy work once, reconciles cleanup, and enqueues periodic sync when auto-update is enabled.
- `reconcileOnLaunch()`: Ensures reconciliation happens once per process launch.
- `trigger(trigger)`: Enqueues a one-time sync request with a unique name and tag.
- `rearmScheduled()`: Arms the next approximate daily run after a scheduled run completes.
- `cancel()`: Cancels periodic and scheduled work.

Network constraints:

- Uses `UNMETERED` when `wifiOnly` is enabled, otherwise `CONNECTED`.
- Applies exponential backoff for failed runs.

Periodic interval policy:

- Minimum periodic interval is enforced to avoid dropping schedules.

Scheduled time policy:

- Calculates delay until the next hour:minute in local time.
- If the target time has already passed today, schedules for the next day.

**Section sources**
- [SyncScheduler.kt:41-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L141)
- [SyncScheduler.kt:182-226](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L226)
- [SyncScheduler.kt:269-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L269-L290)

## Dependency Analysis

```mermaid
graph LR
MainActivity["MainActivity"] --> SyncScheduler
MainActivity --> RssSyncService
SyncScheduler --> WorkManager
SyncScheduler --> RssSyncWorker
RssSyncWorker --> RssSyncService
RssSyncWorker --> NotificationService
RssSyncService --> NewsRepository
RssSyncService --> RssParser
RssSyncService --> SettingsRepository
RssSyncService --> ConnectivityManager
NotificationService --> NotificationManager
NotificationService --> SettingsRepository
```

**Diagram sources**
- [RssSyncService.kt:19-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L209)
- [NotificationService.kt:22-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L121)
- [RssSyncWorker.kt:35-226](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L226)
- [SyncScheduler.kt:35-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L290)

**Section sources**
- [RssSyncService.kt:19-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L209)
- [NotificationService.kt:22-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L121)
- [RssSyncWorker.kt:35-226](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L226)
- [SyncScheduler.kt:35-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L290)

## Performance Considerations

- Use `syncAllFeeds` for batch operations and `syncFeed` for targeted updates.
- Prefer WorkManager-managed schedules over ad-hoc long-running tasks.
- Respect Wi-Fi-only constraints to reduce unnecessary mobile data usage.
- Leverage conditional requests to minimize bandwidth and improve performance.
- Avoid excessive logging in hot paths; the service already logs important errors.
- Keep notification payloads minimal and deduplicated to reduce UI overhead.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common Issues

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Sync never starts | Auto-update disabled or legacy work not reconciled | Call `SyncScheduler.reconcile()` or `reconcileOnLaunch()` and ensure auto-update is enabled. |
| Sync defers repeatedly | No network or Wi-Fi-only restriction active | Check connectivity and Wi-Fi status; adjust global or per-feed Wi-Fi-only settings. |
| Notifications not shown | Channel not created, permissions denied, or notifications disabled | Create the channel, grant `POST_NOTIFICATIONS` on Android TIRAMISU+, and enable notifications in system settings. |
| Repeated retries on bad URL | Permanent failure misclassified | Ensure malformed URLs are classified as permanent; verify `FeedFetchException` retryability. |
| Scheduled sync fires once then stops | Missing re-arm after completion | Ensure `rearmScheduled()` is called when trigger is `SCHEDULED`. |

### Debugging Steps

1. Inspect `SyncResult.userVisibleError` for human-readable failure summaries.
2. Check `SyncResult.hasTransientFailures` to determine whether WorkManager should retry.
3. Verify `SyncResult.wasDeferred` to understand policy-based deferrals.
4. Confirm notification channel existence and enabled state.
5. Review WorkManager tags and unique names to ensure schedules are not duplicated or lost.

**Section sources**
- [SyncResult.kt:43-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L43-L68)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Conclusion
The background service layer in NewsReader separates concerns cleanly:

- `RssSyncService` encapsulates synchronization logic, network policy enforcement, and error classification.
- `NotificationService` handles user-facing notifications with robust permission and preference checks.
- `SyncResult` and related models provide rich, actionable outcomes for callers.
- `RssSyncWorker` integrates with WorkManager to manage retries, deferrals, and scheduled runs.
- `SyncScheduler` centralizes scheduling decisions, ensuring consistent, durable background behavior.

Best practices include using WorkManager for all background tasks, classifying failures correctly, honoring Wi-Fi-only constraints, creating notification channels early, and relying on `SyncResult` to drive UI and retry logic.

[No sources needed since this section summarizes without analyzing specific files]