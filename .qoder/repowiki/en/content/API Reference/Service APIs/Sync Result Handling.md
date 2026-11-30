# Sync Result Handling

<cite>
**Referenced Files in This Document**
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [SyncResultTest.kt](file://app/src/test/java/com/newsreader/service/SyncResultTest.kt)
- [RssSyncWorkerSyncResultTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt)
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
This document explains how the RSS synchronization layer reports what happened during a sync run, how it distinguishes between temporary and permanent problems, and how that information flows from background work into user-visible status. The central idea is simple: instead of returning only success or failure for an entire batch, the system records per-feed outcomes so callers can retry transient issues, stop retrying broken URLs, and show meaningful messages to users.

The key types are:
- `SyncResult`: the overall outcome of one sync run.
- `FeedSyncOutcome`: the result of fetching one feed, either successful or failed.
- `FeedSyncFailure`: a single failed feed attempt with a classification that drives retry behavior.
- `DeferredReason` and `SyncTrigger`: metadata describing why no network fetch occurred and why the run was started.

## Project Structure
The synchronization result model lives in the service package alongside the worker and service that produce and consume it. Tests validate both the result model itself and the worker’s mapping from results to WorkManager verdicts.

```mermaid
graph TB
subgraph "service"
SR["SyncResult.kt"]
RssSvc["RssSyncService.kt"]
RssWrk["RssSyncWorker.kt"]
Trig["SyncTrigger.kt"]
end
subgraph "tests"
SRT["SyncResultTest.kt"]
RSWRT["RssSyncWorkerSyncResultTest.kt"]
end
RssWrk --> RssSvc
RssSvc --> SR
RssWrk --> SR
SRT --> SR
RSWRT --> RssWrk
Trig --> SR
```

**Diagram sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [RssSyncService.kt:34-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L178)
- [RssSyncWorker.kt:35-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L153)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [SyncResultTest.kt:14-93](file://app/src/test/java/com/newsreader/service/SyncResultTest.kt#L14-L93)
- [RssSyncWorkerSyncResultTest.kt:43-69](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt#L43-L69)

**Section sources**
- [SyncResult.kt:1-106](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L1-L106)
- [RssSyncService.kt:1-211](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L1-L211)
- [RssSyncWorker.kt:1-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L1-L228)
- [SyncTrigger.kt:1-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L1-L35)
- [SyncResultTest.kt:1-94](file://app/src/test/java/com/newsreader/service/SyncResultTest.kt#L1-L94)
- [RssSyncWorkerSyncResultTest.kt:1-69](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt#L1-L69)

## Core Components
This section summarizes the data structures used throughout the sync pipeline.

| Component | Purpose | Key Properties / Members | Important Behavior |
|---|---|---|---|
| `SyncResult` | Summarizes one complete sync run across all feeds | `insertedArticleIds`, `failures`, `feedsAttempted`, `deferredReason`, `trigger`, `syncedFeeds` | Provides derived properties such as `transientFailures`, `permanentFailures`, `hasTransientFailures`, `wasDeferred`, and `userVisibleError`. Also exposes `EMPTY` and a `deferred(reason, trigger)` factory. |
| `FeedSyncOutcome` | Represents the result of syncing one feed | `Synced`, `Failed` | A sealed interface; callers branch on the concrete type rather than using exceptions for normal failure flow. |
| `FeedSyncOutcome.Synced` | Successful feed sync | `insertedArticleIds`, `feedId`, `displayName`, `isInitialImport` | Carries newly inserted article IDs and whether this was an initial import. |
| `FeedSyncOutcome.Failed` | Failed feed sync | `failure` | Wraps a `FeedSyncFailure` so failures travel as values through the batch. |
| `FeedSyncFailure` | One failed feed attempt | `feedId`, `feedName`, `message`, `kind` | `kind` is either `TRANSIENT` or `PERMANENT`; this classification controls retry policy. |
| `DeferredReason` | Why no feed was fetched at all | `NO_NETWORK`, `WIFI_ONLY_RESTRICTED` | Not treated as a failure; it indicates a policy-based deferral. |
| `SyncTrigger` | Why the sync run was started | `MANUAL`, `PERIODIC`, `SCHEDULED`, `STARTUP`, `FEED_ADDED` | Preserved on `SyncResult` so UI and notification logic can distinguish user-initiated runs from background runs. |

**Section sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)

## Architecture Overview
The sync result model sits between the background fetcher and the scheduler/worker layer.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant WM as "WorkManager"
Caller->>Worker : enqueue()
Worker->>Service : syncAllFeeds(trigger)
Service->>Repo : read feeds
Service->>Service : parse & upsert articles
Service-->>Worker : SyncResult
Worker->>WM : verdictFor(SyncResult)
alt deferred
WM-->>Worker : success(deferred reason)
else transient failures
WM-->>Worker : retry()
else permanent failures
WM-->>Worker : failure(message)
else clean
WM-->>Worker : success(inserted count)
end
```

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)

## Detailed Component Analysis

### SyncResult
`SyncResult` is the primary contract returned by a full sync run. It replaces the old all-or-nothing approach by carrying:
- Which articles were actually inserted.
- Which feeds failed and why.
- How many feeds were attempted.
- Whether the run was deferred before any network fetch.
- Why the run was started.
- Per-feed successful outcomes.

It also centralizes two important responsibilities:
1. **Failure classification helpers**: `transientFailures`, `permanentFailures`, and `hasTransientFailures` let callers avoid re-implementing filtering logic.
2. **User-facing messaging**: `userVisibleError` chooses a concise message, preferring permanent errors over transient ones because permanent errors usually require user action.

Important construction patterns:
- Use `SyncResult.EMPTY` when there is nothing to report.
- Use `SyncResult.deferred(reason, trigger)` when connection policy prevents fetching.
- Populate `syncedFeeds` when you need per-feed details beyond aggregated counts.

Complexity notes:
- Derived collections like `transientFailures` and `permanentFailures` scan the failure list each time they are accessed. For very large batches, cache them if you iterate repeatedly.
- `userVisibleError` is O(n) due to filtering and selection, but is typically called once for UI presentation.

**Section sources**
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SyncResultTest.kt:16-86](file://app/src/test/java/com/newsreader/service/SyncResultTest.kt#L16-L86)

#### Class Diagram
```mermaid
classDiagram
class SyncResult {
+Long[] insertedArticleIds
+FeedSyncFailure[] failures
+Int feedsAttempted
+DeferredReason deferredReason
+SyncTrigger trigger
+FeedSyncOutcome.Synced[] syncedFeeds
+FeedSyncFailure[] transientFailures
+FeedSyncFailure[] permanentFailures
+Boolean hasTransientFailures
+Boolean wasDeferred
+String userVisibleError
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
class FeedSyncFailure {
+Long feedId
+String feedName
+String message
+Kind kind
}
class DeferredReason {
}
class SyncTrigger {
}
SyncResult --> FeedSyncFailure : "contains"
SyncResult --> Synced : "contains"
Synced <|-- FeedSyncOutcome : "implements"
Failed <|-- FeedSyncOutcome : "implements"
FeedSyncFailure --> Kind : "uses"
SyncResult --> DeferredReason : "may reference"
SyncResult --> SyncTrigger : "carries"
```

**Diagram sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)

### FeedSyncOutcome Hierarchy
`FeedSyncOutcome` is a sealed interface with exactly two implementations:
- `Synced`: represents a successful feed sync.
- `Failed`: represents a failed feed sync.

This design makes error handling explicit and safe: callers must handle both branches, and normal failure does not escape as an exception. That matters because a batch sync should continue processing other feeds even if one fails.

Usage pattern:
- Branch on `is FeedSyncOutcome.Synced` to collect inserted IDs and per-feed metadata.
- Branch on `is FeedSyncOutcome.Failed` to record the failure and decide whether to retry.

**Section sources**
- [SyncResult.kt:97-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L97-L105)
- [RssSyncService.kt:62-70](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L62-L70)

### FeedSyncFailure and Error Classification
`FeedSyncFailure` carries enough context to identify the affected feed and explain what went wrong:
- `feedId`: database row identifier.
- `feedName`: human-readable name.
- `message`: localized-friendly error description.
- `kind`: `TRANSIENT` or `PERMANENT`.

Classification rules implemented in the service:
- Network transport errors marked retryable become `TRANSIENT`.
- Malformed URLs and invalid feed documents become `PERMANENT`.
- Generic I/O errors become `TRANSIENT`.
- Other unexpected exceptions become `PERMANENT`.

This distinction is critical:
- `TRANSIENT` failures should lead to retry.
- `PERMANENT` failures should not be retried indefinitely; they should be surfaced to the user.

**Section sources**
- [SyncResult.kt:76-83](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L76-L83)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)

### Deferred Reason and Trigger Metadata
`DeferredReason` describes cases where no feed was fetched because of app policy:
- `NO_NETWORK`: no usable network connection.
- `WIFI_ONLY_RESTRICTED`: Wi-Fi-only mode is enabled but the device is not on Wi-Fi.

These are not failures. They are reported via `SyncResult.wasDeferred` and `SyncResult.deferredReason`, and the worker treats them as successful deferrals rather than retryable or permanent failures.

`SyncTrigger` preserves the reason a sync was requested:
- `MANUAL`: user-triggered refresh.
- `PERIODIC`: recurring background sync.
- `SCHEDULED`: optional daily scheduled run.
- `STARTUP`: update-on-start.
- `FEED_ADDED`: first fetch after adding a feed.

Preserving the trigger allows later stages to decide whether to show notifications or treat the run differently.

**Section sources**
- [SyncResult.kt:17-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L17-L25)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [RssSyncWorker.kt:126-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L126-L129)

### Processing Sync Results
There are two main consumers of sync results:

1. **Worker-level per-feed processing**: When syncing a single feed, the worker converts `FeedSyncOutcome` directly into a WorkManager `Result`.
2. **Batch-level verdict**: When syncing all feeds, the worker uses `verdictFor(SyncResult)` to decide retry, success, or failure.

Recommended processing steps:
- Check `wasDeferred` first. A deferral is not a failure.
- If not deferred, check `hasTransientFailures`. If true, request a retry.
- If there are permanent failures, return a failure result with a user-visible message.
- Otherwise, return success with the number of inserted articles.

Example decision flow:

```mermaid
flowchart TD
Start(["Process SyncResult"]) --> Deferred{"Was deferred?"}
Deferred --> |Yes| SuccessDeferred["Return success with deferred reason"]
Deferred --> |No| Transient{"Has transient failures?"}
Transient --> |Yes| Retry["Return retry()"]
Transient --> |No| Permanent{"Has permanent failures?"}
Permanent --> |Yes| Fail["Return failure with userVisibleError"]
Permanent --> |No| SuccessClean["Return success with inserted count"]
```

**Diagram sources**
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

**Section sources**
- [RssSyncWorker.kt:68-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L68-L105)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

### Handling Different Outcome Types
When working with `FeedSyncOutcome`:
- Treat `Synced` as a successful operation.
- Treat `Failed` as recoverable or terminal depending on `failure.kind`.
- Avoid converting normal failures into exceptions inside the batch loop.
- Always record the failure through the shared recording path so database state stays consistent.

Best practice:
- Keep the batch running even if one feed fails.
- Aggregate failures into `SyncResult.failures`.
- Let higher layers decide retry vs failure based on `FeedSyncFailure.Kind`.

**Section sources**
- [RssSyncService.kt:57-70](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L57-L70)
- [RssSyncService.kt:165-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L178)

### Implementing Retry Logic Based on Failure Types
Retry logic should follow these rules:
- Retry only `TRANSIENT` failures.
- Do not retry `PERMANENT` failures.
- Prefer transient retries over permanent failures when both exist, because a transient issue may resolve while a permanent issue requires manual correction.
- Ensure cancellation is propagated correctly so WorkManager does not waste retries on intentionally stopped jobs.

Implementation guidance:
- Use `Result.retry()` for transient failures.
- Use `Result.failure(...)` for permanent failures.
- Preserve error context in the output data so the caller can display a meaningful message.

**Section sources**
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)

### Reporting Sync Status to the UI Layer
The UI layer should use `SyncResult.userVisibleError` for concise feedback. Its priority rules are intentional:
- Permanent errors come first because they usually require user action.
- Transient errors are collapsed into a shorter message when multiple feeds fail.
- No failures means no error message.

For richer UI states:
- Use `insertedArticleIds.size` to indicate new content.
- Use `syncedFeeds` to highlight which feeds updated successfully.
- Use `trigger` to decide whether to suppress notifications for background runs.
- Use `wasDeferred` to explain skipped syncs without alarming the user.

**Section sources**
- [SyncResult.kt:39-61](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L39-L61)
- [RssSyncWorker.kt:73-84](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L73-L84)

### Error Propagation Patterns
The codebase deliberately separates three concerns:
1. **Fetching and parsing**: handled by the service.
2. **Recording persistent failure state**: handled by a dedicated recording step.
3. **Deciding retry vs failure**: handled by the worker.

Key propagation rules:
- Normal feed failures are represented as `FeedSyncOutcome.Failed`, not thrown as exceptions.
- Cancellation is rethrown so background work can stop cleanly.
- Unexpected exceptions are converted into permanent failures so WorkManager stops retrying bugs.
- Deferrals are not failures and should not trigger retries.

```mermaid
flowchart TD
Fetch["Fetch feed"] --> Parse["Parse feed"]
Parse --> Success{"Parsed successfully?"}
Success --> |Yes| Upsert["Upsert articles"]
Upsert --> OutcomeSuccess["FeedSyncOutcome.Synced"]
Success --> |No| Classify["Classify error"]
Classify --> Transient{"Transient?"}
Transient --> |Yes| OutcomeTransient["FeedSyncOutcome.Failed(kind=TRANSIENT)"]
Transient --> |No| OutcomePermanent["FeedSyncOutcome.Failed(kind=PERMANENT)"]
OutcomeTransient --> Record["RecordSyncFailure"]
OutcomePermanent --> Record
Record --> WorkerVerdict["Worker verdictFor"]
```

**Diagram sources**
- [RssSyncService.kt:87-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L156)
- [RssSyncService.kt:165-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L178)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

**Section sources**
- [RssSyncService.kt:87-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L178)
- [RssSyncWorker.kt:35-57](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L57)

## Dependency Analysis
The sync result model is consumed by both the service and the worker. The worker depends on the service’s output to make WorkManager decisions. Tests verify both the model’s derived behavior and the worker’s verdict table.

```mermaid
graph LR
SR["SyncResult.kt"] --> RssSvc["RssSyncService.kt"]
SR --> RssWrk["RssSyncWorker.kt"]
Trig["SyncTrigger.kt"] --> SR
SRT["SyncResultTest.kt"] --> SR
RSWRT["RssSyncWorkerSyncResultTest.kt"] --> RssWrk
```

**Diagram sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [RssSyncService.kt:34-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L178)
- [RssSyncWorker.kt:35-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L153)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [SyncResultTest.kt:14-93](file://app/src/test/java/com/newsreader/service/SyncResultTest.kt#L14-L93)
- [RssSyncWorkerSyncResultTest.kt:43-69](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt#L43-L69)

**Section sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [RssSyncService.kt:34-178](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L178)
- [RssSyncWorker.kt:35-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L153)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [SyncResultTest.kt:14-93](file://app/src/test/java/com/newsreader/service/SyncResultTest.kt#L14-L93)
- [RssSyncWorkerSyncResultTest.kt:43-69](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt#L43-L69)

## Performance Considerations
- Batch aggregation: `SyncResult` collects lists of inserted IDs, failures, and synced feeds. For very large feed sets, avoid repeatedly accessing derived properties like `transientFailures` and `permanentFailures` in tight loops.
- User-visible message generation: `userVisibleError` performs filtering and string formatting; call it once per UI update.
- Network checks: connectivity checks are performed before starting the batch to avoid unnecessary work.
- Conditional requests: the service uses validators to reduce bandwidth and improve performance when feeds have not changed.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common scenarios and how the result model helps diagnose them:

| Symptom | Likely Cause | What to Inspect | Recommended Action |
|---|---|---|---|
| Sync appears successful but no articles were inserted | Feed did not change or only validators were updated | `insertedArticleIds`, `syncedFeeds` | Verify conditional request behavior and feed freshness. |
| WorkManager keeps retrying forever | A permanent failure was misclassified as transient | `failures`, `FeedSyncFailure.kind` | Review error classification in the fetch/parsing layer. |
| User sees timeout messages but never sees broken URL warnings | Transient errors overshadow permanent ones | `userVisibleError`, `permanentFailures` | Ensure permanent failures are prioritized in UI messaging. |
| Scheduled syncs do not rearm | Trigger handling or scheduling logic is bypassed | `trigger`, `SyncTrigger` | Confirm the worker arms the next scheduled run when appropriate. |
| Background syncs are skipped unexpectedly | Policy deferral | `wasDeferred`, `deferredReason` | Check network availability and Wi-Fi-only settings. |

**Section sources**
- [SyncResult.kt:39-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L39-L68)
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)
- [RssSyncWorker.kt:126-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L126-L153)

## Conclusion
The sync result model turns background RSS synchronization from a black box into a transparent, actionable workflow. By separating per-feed outcomes, classifying failures as transient or permanent, preserving triggers and deferral reasons, and providing derived helpers for retry and UI messaging, the system supports reliable background execution and clear user communication.

When extending this area:
- Keep failure classification close to the source of the error.
- Never swallow normal failures as exceptions in batch processing.
- Always route retry decisions through `FeedSyncFailure.Kind`.
- Use `SyncResult.userVisibleError` for concise, prioritized user feedback.
- Preserve `trigger` and `deferredReason` so later stages can make informed UI and scheduling decisions.

[No sources needed since this section summarizes without analyzing specific files]