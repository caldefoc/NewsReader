# Error Handling and Retry Logic

<cite>
**Referenced Files in This Document**
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [FeedResponse.kt](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [RssSyncServiceErrorTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceErrorTest.kt)
- [RssSyncServiceBatchTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceBatchTest.kt)
- [RssSyncWorkerSyncResultTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt)
- [FeedFetcherTest.kt](file://app/src/test/java/com/newsreader/data/remote/FeedFetcherTest.kt)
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
This document explains how the sync system handles errors, distinguishes temporary network problems from permanent configuration or server issues, and decides whether to retry a sync run. It covers:

- Failure classification into transient and permanent kinds.
- How HTTP-level transport behavior is mapped to user-visible outcomes.
- WorkManager-based retry policy and exponential backoff.
- How failures are recorded and surfaced to users.
- Examples for customizing retry behavior and debugging sync failures.

The goal is to make the error-handling model clear for both developers extending the sync pipeline and users diagnosing why a feed did not update.

## Project Structure
The error handling and retry logic spans several layers:

- Remote transport layer parses HTTP responses and throws typed fetch exceptions.
- Sync service converts those exceptions into structured failure records.
- Worker translates structured results into WorkManager verdicts.
- Scheduler configures scheduling constraints and backoff.
- Repository persists feed metadata and failure records.

```mermaid
graph TB
Transport["FeedFetcher<br/>HTTP transport"] --> Service["RssSyncService<br/>feed sync logic"]
Service --> Outcome["FeedSyncOutcome / FeedSyncFailure"]
Outcome --> Result["SyncResult<br/>batch result"]
Result --> Worker["RssSyncWorker<br/>WorkManager verdict"]
Worker --> Scheduler["SyncScheduler<br/>backoff & schedule"]
Service --> Repo["NewsRepository<br/>failure recording"]
```

**Diagram sources**
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)

**Section sources**
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssSyncWorker.kt:27-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L94)
- [SyncResult.kt:1-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L1-L68)
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [FeedFetcher.kt:25-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L102)
- [NewsRepository.kt:18-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L102)

## Core Components
The sync error model is built around three main ideas:

1. **Typed fetch exceptions**: The transport layer throws `FeedFetchException` with a reason that describes what went wrong.
2. **Structured failure classification**: The sync service maps exceptions to `FeedSyncFailure.Kind.TRANSIENT` or `PERMANENT`.
3. **WorkManager-driven retry**: The worker turns transient batch failures into retries and permanent failures into final failures.

Key responsibilities:

| Component | Responsibility |
|---|---|
| `FeedFetcher` | Performs HTTPS-only requests, enforces size limits, redirects, timeouts, and content-type checks; throws `FeedFetchException`. |
| `FeedFetchException` | Carries a safe message and a `retryable` flag based on the exception reason and status code. |
| `RssSyncService` | Orchestrates per-feed sync, classifies errors, updates validators, and records failures. |
| `SyncResult` | Aggregates batch results, separates transient and permanent failures, and produces one user-visible error line. |
| `RssSyncWorker` | Converts `SyncResult` into `Result.retry()` or `Result.failure()` and arms scheduled work. |
| `SyncScheduler` | Creates periodic, manual, startup, and scheduled work with exponential backoff and network constraints. |
| `NewsRepository` | Persists feed metadata, article data, and last-sync failure information. |

**Section sources**
- [FeedFetcher.kt:25-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L102)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)
- [RssSyncService.kt:82-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L82-L171)
- [SyncResult.kt:11-83](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L83)
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)

## Architecture Overview
At runtime, a sync request flows through these stages:

1. A scheduler creates a WorkManager request with exponential backoff and network constraints.
2. The worker runs the sync either for one feed or all feeds.
3. The service checks connectivity and Wi-Fi policy before fetching.
4. The parser uses the fetcher to retrieve feed documents.
5. Exceptions are converted into structured failures.
6. Failures are recorded in the database.
7. The worker returns a retry or failure verdict to WorkManager.

```mermaid
sequenceDiagram
participant Scheduler as "SyncScheduler"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Repo as "NewsRepository"
Scheduler->>Worker : Enqueue work with backoff
Worker->>Service : syncAllFeeds or syncFeed
Service->>Service : Check network and Wi-Fi policy
Service->>Parser : parseFeed(url, id)
Parser->>Fetcher : fetchFeed(url, etag, lastModified)
Fetcher-->>Parser : FeedResponse or FeedFetchException
alt Success
Parser-->>Service : Parsed feed and articles
Service->>Repo : Update metadata and validators
else Exception
Parser-->>Service : Throws exception
Service->>Service : Classify TRANSIENT or PERMANENT
Service->>Repo : recordFeedSyncFailure
end
Service-->>Worker : FeedSyncOutcome or SyncResult
Worker->>Worker : verdictFor(result)
Worker-->>Scheduler : Result.retry() or Result.failure()
```

**Diagram sources**
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)

## Detailed Component Analysis

### Failure Classification: Transient vs Permanent
The system distinguishes two failure kinds:

- **Transient**: Temporary conditions that may resolve without user intervention, such as network timeouts, truncated responses, general network errors, and some HTTP status codes.
- **Permanent**: Conditions that require correction, such as invalid URLs, unsupported content types, oversized documents, redirect loops, clear-text restrictions, malformed addresses, or unknown exceptions.

The classification happens at the boundary between the transport layer and the sync service:

- `FeedFetchException.reason` identifies the root cause.
- `FeedFetchException.retryable` marks transport-level retryability.
- `RssSyncService.syncFeed` maps exceptions to `FeedSyncFailure.Kind`:
  - `FeedFetchException` uses its `retryable` flag.
  - `MalformedURLException` is permanent.
  - `IOException` is transient.
  - Other exceptions are treated as permanent.

```mermaid
flowchart TD
Start(["Feed sync starts"]) --> TryParse["Try parsing feed"]
TryParse --> Success{"Parsed successfully?"}
Success --> |Yes| Persist["Persist articles and metadata"]
Success --> |No| CatchExceptions["Catch exceptions"]
CatchExceptions --> FeedFetch["FeedFetchException?"]
FeedFetch --> |Yes| MapRetryable["Use error.retryable"]
FeedFetch --> |No| MalformedUrl["MalformedURLException?"]
MalformedUrl --> |Yes| MarkPermanent["Mark PERMANENT"]
MalformedUrl --> |No| IoError["IOException?"]
IoError --> |Yes| MarkTransient["Mark TRANSIENT"]
IoError --> |No| OtherError["Other exception"]
OtherError --> MarkPermanent
MarkRetryable["Map to TRANSIENT or PERMANENT"] --> Record["Record failure"]
MarkPermanent --> Record
MarkTransient --> Record
Record --> End(["Return failed outcome"])
Persist --> EndSuccess(["Return synced outcome"])
```

**Diagram sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)

**Section sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)

### HTTP Transport Behavior and Automatic Retries
`FeedFetcher` implements bounded, explicit retry behavior for specific HTTP responses:

- Redirects are followed up to a configured limit.
- Responses with status codes indicating temporary overload or throttling receive at most one automatic retry.
- The wait honors `Retry-After`, but is clamped to a maximum so a hostile server cannot delay indefinitely.
- Timeouts, truncated bodies, and network errors become transient fetch exceptions.
- Invalid URLs, clear-text restrictions, unsupported content types, oversized documents, and redirect loops are permanent.

```mermaid
flowchart TD
Request["Send HTTP request"] --> Response["Receive response"]
Response --> Document{"Document received?"}
Document --> |Yes| Validate["Validate type, encoding, size"]
Validate --> ReturnDoc["Return FeedResponse"]
Document --> |No| Redirect{"Redirect status?"}
Redirect --> |Yes| Follow["Follow redirect with limit"]
Follow --> Request
Redirect --> |No| RetryStatus{"Retryable status?"}
RetryStatus --> |Yes| Wait["Wait Retry-After or default backoff"]
Wait --> AutoRetry["Automatic retry once"]
AutoRetry --> Request
RetryStatus --> |No| ThrowHttp["Throw FeedFetchException(HTTP_STATUS)"]
```

**Diagram sources**
- [FeedFetcher.kt:59-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L59-L102)
- [FeedFetcher.kt:231-251](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L231-L251)

**Section sources**
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:221-251](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L221-L251)
- [FeedFetcherTest.kt:355-370](file://app/src/test/java/com/newsreader/data/remote/FeedFetcherTest.kt#L355-L370)

### Batch Sync and Failure Recording
`RssSyncService.syncAllFeeds` iterates over configured feeds and does not let one unreachable feed block later ones. For each feed:

- Per-feed Wi-Fi policy can skip individual feeds.
- Successful syncs collect inserted article IDs.
- Failed syncs add a `FeedSyncFailure` to the batch result.
- Each failure is persisted via `recordSyncFailure`.
- The final `SyncResult` contains attempted count, inserted IDs, deferred reason, trigger, and categorized failures.

```mermaid
flowchart TD
Start(["syncAllFeeds"]) --> NetworkCheck["Check global network availability"]
NetworkCheck --> Deferred{"Deferred by policy?"}
Deferred --> |Yes| ReturnDeferred["Return SyncResult.deferred"]
Deferred --> |No| LoadFeeds["Load feeds"]
LoadFeeds --> Iterate["Iterate feeds"]
Iterate --> SkipWifi["Skip per-feed Wi-Fi-only feeds"]
SkipWifi --> Attempt["Attempt syncFeed"]
Attempt --> Outcome{"Synced or Failed?"}
Outcome --> |Synced| Collect["Collect inserted IDs"]
Outcome --> |Failed| AddFailure["Add FeedSyncFailure"]
AddFailure --> Record["recordSyncFailure"]
Record --> Next["Next feed"]
Collect --> Next
Next --> Aggregate["Build SyncResult"]
Aggregate --> End(["Return result"])
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)
- [RssSyncServiceBatchTest.kt:66-100](file://app/src/test/java/com/newsreader/service/RssSyncServiceBatchTest.kt#L66-L100)

### WorkManager Verdicts and User-Facing Errors
`RssSyncWorker` converts `SyncResult` into a WorkManager verdict:

- Deferrals are success cases, not failures.
- Any transient failure causes a retry.
- If there are no transient failures but permanent failures exist, the worker returns a final failure with the user-visible error.
- Otherwise, it returns success with the number of inserted articles.

`SyncResult.userVisibleError` prioritizes permanent failures because they usually need user action, while transient failures are collapsed into a shorter summary when multiple feeds fail temporarily.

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
SyncResult --> FeedSyncFailure : "contains"
FeedSyncOutcome <|-- Synced
FeedSyncOutcome <|-- Failed
```

**Diagram sources**
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

**Section sources**
- [RssSyncWorker.kt:90-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L153)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [RssSyncWorkerSyncResultTest.kt:65-97](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt#L65-L97)

### Exponential Backoff and Scheduling Policy
`SyncScheduler` configures WorkManager requests with exponential backoff:

- Periodic, scheduled, and one-time sync requests use `BackoffPolicy.EXPONENTIAL`.
- The base backoff delay is ten minutes.
- Network constraints depend on the user’s Wi-Fi-only setting:
  - Wi-Fi-only mode uses an unmetered network constraint.
  - Non-Wi-Fi-only mode requires any connected network.
- The service also enforces per-feed Wi-Fi policy after connectivity is confirmed.

```mermaid
flowchart TD
Settings["User settings"] --> Reconcile["reconcile()"]
Reconcile --> Cleanup["Reconcile cleanup schedule"]
Reconcile --> AutoUpdate{"Auto-update enabled?"}
AutoUpdate --> |No| Cancel["Cancel periodic work"]
AutoUpdate --> |Yes| Periodic["Enqueue periodic work"]
Periodic --> Constraints["Network constraints"]
Constraints --> Backoff["Exponential backoff"]
Backoff --> Tags["Tags for cancellation and tracking"]
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:182-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L223)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)

**Section sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:182-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L223)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)

### Connectivity Checks and Deferral
Before attempting network access, the service checks:

- Global network availability.
- Wi-Fi-only policy for the whole sync run.
- Per-feed Wi-Fi policy during iteration.

If the device lacks internet or Wi-Fi-only mode is active, the service returns a deferred result rather than a failure. This prevents WorkManager from repeatedly retrying a condition that will not change until the user changes connectivity or settings.

**Section sources**
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [SyncResult.kt:85-89](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L85-L89)

### Cancellation Safety
Cancellation is intentionally allowed to escape the sync path. A cancelled job is not treated as a feed failure because doing so would make WorkManager burn through retries for a run the system deliberately stopped.

**Section sources**
- [RssSyncService.kt:82-91](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L82-L91)
- [RssSyncWorker.kt:51-57](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L51-L57)

## Dependency Analysis
The error-handling dependencies form a layered chain:

```mermaid
graph LR
FeedFetcher["FeedFetcher"] --> FeedResponse["FeedFetchException"]
FeedResponse --> RssSyncService["RssSyncService"]
RssSyncService --> NewsRepository["NewsRepository"]
RssSyncService --> SyncResult["SyncResult"]
SyncResult --> RssSyncWorker["RssSyncWorker"]
RssSyncWorker --> SyncScheduler["SyncScheduler"]
```

**Diagram sources**
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)
- [RssSyncService.kt:87-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L171)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [RssSyncWorker.kt:90-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L153)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)

**Section sources**
- [FeedFetcher.kt:25-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L102)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)
- [RssSyncService.kt:87-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L171)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)
- [RssSyncWorker.kt:90-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L153)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)

## Performance Considerations
- **Conditional requests**: ETag and Last-Modified headers reduce bandwidth and server load when feed content has not changed.
- **Bounded downloads**: Feed and article bodies are limited to prevent memory exhaustion.
- **Gzip handling**: Decompression is bounded and checked against wire and decoded limits.
- **One automatic retry for throttled servers**: Prevents immediate retry storms while still handling temporary server overload.
- **Exponential backoff**: Reduces pressure on the system and network when repeated failures occur.
- **Per-feed skipping**: Feeds marked Wi-Fi-only are skipped under cellular connections instead of failing every time.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Understanding Common Failure Messages
| Symptom | Likely Cause | Retry Behavior | User Action |
|---|---|---|---|
| Timeout or slow response | Server took too long or connection stalled | Transient; retry possible | Wait and retry; check network stability |
| Incomplete or damaged response | Truncated body or interrupted download | Transient; retry possible | Retry; check unstable networks |
| Could not reach the feed | General network error | Transient; retry possible | Check connectivity and DNS |
| Unsupported content type or encoding | Server returned wrong MIME type or encoding | Permanent | Fix feed URL or server configuration |
| Document exceeds download size limit | Feed or article too large | Permanent | Remove or replace oversized feed |
| Redirect loop or too many redirects | Misconfigured server redirects | Permanent | Fix redirect chain |
| Unencrypted HTTP is not supported | Clear-text URL used | Permanent | Use HTTPS |
| That address is not a valid URL | Malformed URL | Permanent | Correct the saved URL |
| Server returned HTTP status | Depends on status code | Retryable for 408, 429, and 5xx | Investigate server health or rate limiting |

**Section sources**
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)
- [FeedFetcherTest.kt:355-370](file://app/src/test/java/com/newsreader/data/remote/FeedFetcherTest.kt#L355-L370)

### Customizing Retry Behavior
There are two levels of retry customization:

1. **Transport-level automatic retry**:
   - Controlled inside `FeedFetcher`.
   - Applies to specific HTTP statuses and respects `Retry-After`.
   - Maximum automatic retries and wait duration are bounded.

2. **WorkManager-level retry**:
   - Controlled by `SyncScheduler` using exponential backoff.
   - Triggered when `SyncResult.hasTransientFailures` is true.
   - Base backoff delay is ten minutes.

To customize:

- Change automatic HTTP retry behavior by modifying the retry-status handling and backoff constants in the fetcher.
- Change WorkManager retry timing by adjusting the exponential backoff delay in the scheduler.
- Change classification rules by updating the mapping from `FeedFetchException` and other exceptions to `FeedSyncFailure.Kind` in the sync service.

**Section sources**
- [FeedFetcher.kt:82-98](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L82-L98)
- [FeedFetcher.kt:243-251](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L243-L251)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [SyncScheduler.kt:260-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L260-L270)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)

### Debugging Sync Failures
Recommended steps:

1. **Check whether the run was deferred**:
   - No network or Wi-Fi-only restrictions produce a deferred result, not a failure.
2. **Inspect the failure kind**:
   - Transient failures should be retried automatically.
   - Permanent failures indicate a problem that needs correction.
3. **Look at the user-visible error**:
   - Permanent failures are shown first because they usually require user action.
   - Multiple transient failures are summarized to avoid noise.
4. **Verify failure recording**:
   - Each failed feed is persisted with attempt time and error message.
5. **Review network constraints**:
   - Wi-Fi-only mode affects both WorkManager constraints and per-feed policy.
6. **Use tests as reference**:
   - Tests cover transient IO classification, batch isolation, and worker verdicts.

**Section sources**
- [SyncResult.kt:39-61](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L39-L61)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)
- [RssSyncServiceErrorTest.kt:20-35](file://app/src/test/java/com/newsreader/service/RssSyncServiceErrorTest.kt#L20-L35)
- [RssSyncServiceBatchTest.kt:66-100](file://app/src/test/java/com/newsreader/service/RssSyncServiceBatchTest.kt#L66-L100)
- [RssSyncWorkerSyncResultTest.kt:65-97](file://app/src/test/java/com/newsreader/service/RssSyncWorkerSyncResultTest.kt#L65-L97)

## Conclusion
The sync system uses a layered error model:

- The transport layer produces typed, safe exceptions.
- The sync service classifies failures as transient or permanent.
- The worker translates those classifications into WorkManager retry or failure decisions.
- The scheduler applies exponential backoff and network constraints.
- Failures are recorded and surfaced in a way that prioritizes actionable problems.

This design avoids infinite retries on broken URLs, preserves batch progress despite individual feed failures, and gives users clear signals about when to act versus when to wait for recovery.

[No sources needed since this section summarizes without analyzing specific files]