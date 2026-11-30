# WorkManager Integration

<cite>
**Referenced Files in This Document**
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [DownloadScheduler.kt](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [UpdateOnStartGate.kt](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [BootReceiver.kt](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt)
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
This document explains how NewsReader integrates with Android’s WorkManager to perform reliable background synchronization, scheduled cleanup, and user-initiated downloads. It focuses on the worker architecture pattern, unique work naming strategies, constraint management, backoff and retry behavior, and lifecycle coordination between the scheduler, workers, and service layer.

The integration is centered around:
- A single scheduling owner that reconciles periodic and one-time work against current settings.
- Workers that translate transient network or server failures into retryable outcomes and permanent errors into terminal failures.
- Separate concerns for feed sync, cache cleanup, and article media downloads.
- Explicit handling of battery optimization, Wi-Fi-only policies, and system resource limits.

## Project Structure
Work-related code lives under `work` and `service`:
- `work/SyncScheduler.kt` owns all sync scheduling decisions.
- `service/RssSyncWorker.kt` executes a sync run and maps service results to WorkManager verdicts.
- `work/CleanupWorker.kt` performs periodic local database cleanup.
- `work/DownloadScheduler.kt` and `work/DownloadWorker.kt` manage explicit article file downloads.
- `service/RssSyncService.kt` contains the actual feed fetching logic used by the worker.
- `service/SyncTrigger.kt` carries the reason a sync was requested.
- `receiver/BootReceiver.kt` triggers reconciliation after device boot.
- `work/UpdateOnStartGate.kt` ensures an “update on start” action runs once per process.

```mermaid
graph TB
BootReceiver["BootReceiver"] --> SyncScheduler["SyncScheduler"]
UI["App UI / Settings"] --> SyncScheduler
SyncScheduler --> RssSyncWorker["RssSyncWorker"]
SyncScheduler --> CleanupWorker["CleanupWorker"]
DownloadScheduler["DownloadScheduler"] --> DownloadWorker["DownloadWorker"]
RssSyncWorker --> RssSyncService["RssSyncService"]
```

**Diagram sources**
- [BootReceiver.kt:14-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L19)
- [SyncScheduler.kt:35-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L65)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [CleanupWorker.kt:26-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L49)
- [DownloadScheduler.kt:16-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L16-L36)
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [RssSyncWorker.kt:27-35](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L35)
- [CleanupWorker.kt:15-29](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L29)
- [DownloadScheduler.kt:9-15](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L15)
- [DownloadWorker.kt:37-47](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L47)

## Core Components
- **SyncScheduler**: The authoritative coordinator for background sync. It enforces unique names, tags, intervals, constraints, and backoff policies. It also manages daily scheduled runs and cleanup schedules.
- **RssSyncWorker**: Executes a sync operation and converts service-layer outcomes into WorkManager `Result.success`, `Result.retry`, or `Result.failure`. It also re-arms the next scheduled run when needed.
- **CleanupWorker**: Periodically removes old read articles according to retention settings while honoring favorites and avoiding undated items.
- **DownloadScheduler**: Entry point for explicit article downloads; it registers download rows and enqueues one unique request per article.
- **DownloadWorker**: Streams and validates downloadable content, enforcing size quotas, allowed types, redirects, and network policy.
- **RssSyncService**: Performs feed parsing, conditional requests, persistence, and failure recording.
- **SyncTrigger**: Enumerates why a sync was requested so the worker can adjust notifications and future behavior.
- **BootReceiver**: Calls reconciliation after boot instead of enqueueing raw work.
- **UpdateOnStartGate**: Ensures a one-time startup action runs only once per process.

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [CleanupWorker.kt:15-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L49)
- [DownloadScheduler.kt:9-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L36)
- [DownloadWorker.kt:37-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L118)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncTrigger.kt:3-34](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L34)
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [UpdateOnStartGate.kt:5-16](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L16)

## Architecture Overview
NewsReader uses a layered approach:
- Scheduling layer (`SyncScheduler`) decides what work exists and how often.
- Worker layer (`RssSyncWorker`, `CleanupWorker`, `DownloadWorker`) performs bounded, resilient operations.
- Service layer (`RssSyncService`) encapsulates feed parsing, validation, and persistence.
- System integration points (`BootReceiver`, WorkManager) ensure durability across reboots and process lifetimes.

```mermaid
sequenceDiagram
participant System as "Android System"
participant Boot as "BootReceiver"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
System->>Boot : "ACTION_BOOT_COMPLETED"
Boot->>Scheduler : "reconcile()"
Scheduler->>WM : "enqueueUniquePeriodicWork(feed-sync-periodic)"
WM-->>Worker : "execute periodic sync"
Worker->>Service : "syncAllFeeds(trigger)"
Service-->>Worker : "SyncResult"
Worker-->>WM : "Result.success / Result.retry / Result.failure"
```

**Diagram sources**
- [BootReceiver.kt:14-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L19)
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)

## Detailed Component Analysis

### SyncScheduler: Scheduling Owner and Lifecycle Manager
`SyncScheduler` centralizes all scheduling decisions:
- Reconciliation prevents duplicate schedules after app start, preference changes, or reboot.
- Periodic sync uses a unique name and tags, with exponential backoff and minimum interval enforcement.
- Daily scheduled runs are implemented as one-time requests armed after each execution.
- Cleanup schedule is independent of auto-update toggles.
- Legacy unnamed work is cancelled once during the first reconciliation.

Key behaviors:
- Unique names:
  - Periodic sync: `"feed-sync-periodic"`
  - Scheduled sync base: `"feed-sync-scheduled"` (occurrence-specific suffix added)
  - Manual sync: `"feed-sync-manual"`
  - Startup sync: `"feed-sync-startup"`
  - Added-feed sync prefix: `"feed-sync-added"`
- Tags:
  - `"feed-sync"`, `"feed-sync-periodic"`, `"feed-sync-scheduled"`, `"feed-sync-startup"`, `"feed-sync-manual"`
- Backoff:
  - Exponential backoff with a fixed delay for sync requests.
- Constraints:
  - Wi-Fi-only mode uses `UNMETERED`; otherwise `CONNECTED`.
- Minimum periodic interval:
  - Enforced at least 15 minutes.

```mermaid
flowchart TD
Start(["reconcile()"]) --> CancelLegacy["Cancel legacy unnamed work once"]
CancelLegacy --> ReconcileCleanup["Reconcile cleanup schedule"]
ReconcileCleanup --> AutoUpdate{"Auto update enabled?"}
AutoUpdate --> |No| CancelPeriodic["Cancel periodic sync"]
AutoUpdate --> |Yes| EnqueuePeriodic["Enqueue unique periodic sync"]
EnqueuePeriodic --> ReconcileScheduled["Reconcile daily scheduled run"]
CancelPeriodic --> End(["Done"])
ReconcileScheduled --> End
```

**Diagram sources**
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:98-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L134)
- [SyncScheduler.kt:136-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L136-L141)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)
- [SyncScheduler.kt:244-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L244-L290)

### RssSyncWorker: Worker Verdict Mapping and Scheduled Re-arm
`RssSyncWorker` turns a sync run into a WorkManager verdict:
- Reads trigger from input data.
- Either syncs one feed or all feeds.
- Maps service outcomes:
  - Deferred due to policy → success with deferred reason.
  - Any transient failure → retry.
  - Permanent failures → failure with message.
  - Otherwise → success with inserted article count.
- After a scheduled run completes, it arms the next occurrence.

```mermaid
classDiagram
class RssSyncWorker {
+doWork() Result
-syncOneFeed(app, feedId, trigger) Result
-syncEveryFeed(app, trigger) Result
-reportFailure(feedId, failure) Result
-savedFeedId() Long
-errorOutput(feedId, message) Data
}
class SyncResult {
+wasDeferred : boolean
+hasTransientFailures : boolean
+permanentFailures : List
+insertedArticleIds : List
+userVisibleError : String
}
class FeedSyncFailure {
+kind : Kind
+message : String
}
RssSyncWorker --> SyncResult : "verdictFor(result)"
RssSyncWorker --> FeedSyncFailure : "reportFailure(...)"
```

**Diagram sources**
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncWorker.kt:68-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L68-L105)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

**Section sources**
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [RssSyncWorker.kt:68-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L68-L105)
- [RssSyncWorker.kt:117-169](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L169)
- [RssSyncWorker.kt:171-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L207)

### CleanupWorker: Deterministic Cache Aging
`CleanupWorker` deletes old read articles based on configured retention days:
- Re-reads settings at runtime to avoid deleting recently saved favorites.
- Uses deterministic cutoff time arithmetic.
- Retries on local I/O failures but throws cancellation through without marking it failed.

```mermaid
flowchart TD
Start(["CleanupWorker.doWork()"]) --> ReadSettings["Read autoCleanupDays and keepFavorites"]
ReadSettings --> ValidDays{"keepDays > 0?"}
ValidDays --> |No| Success["Return success"]
ValidDays --> |Yes| ComputeCutoff["Compute cutoffTime = now - keepDays * day"]
ComputeCutoff --> DeleteOld["Delete old read articles"]
DeleteOld --> Success
```

**Diagram sources**
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

**Section sources**
- [CleanupWorker.kt:15-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L49)
- [CleanupWorker.kt:51-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L51-L74)

### DownloadScheduler and DownloadWorker: User-Requested Downloads
`DownloadScheduler` is the single entry point for explicit downloads:
- Registers article files in the download store.
- Requeues previously failed items.
- Enqueues one unique request per article using `APPEND` policy.
- Cancels pending/running work by unique name.

`DownloadWorker` performs bounded, safe downloads:
- Validates network policy before downloading.
- Streams content with strict byte limits.
- Handles redirects, content types, HTTP status codes, and quota violations.
- Tracks attempts and marks terminal failures when retries are exhausted.

```mermaid
sequenceDiagram
participant UI as "UI"
participant DS as "DownloadScheduler"
participant WM as "WorkManager"
participant DW as "DownloadWorker"
participant Store as "DownloadStore"
UI->>DS : "enqueueArticle(articleId)"
DS->>Store : "register(article)"
DS->>Store : "requeueFailed(article.id)"
DS->>WM : "enqueueUniqueWork(uniqueName, APPEND, request)"
WM-->>DW : "execute"
DW->>Store : "nextPending(articleId)"
DW->>Store : "admit(item)"
DW->>DW : "fetch(...) with bounded I/O"
DW->>Store : "complete/fail/retryLater"
DW-->>WM : "Result.success / Result.retry"
```

**Diagram sources**
- [DownloadScheduler.kt:18-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L36)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:272-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L272-L284)

**Section sources**
- [DownloadScheduler.kt:9-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L36)
- [DownloadWorker.kt:37-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L118)
- [DownloadWorker.kt:120-236](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L236)
- [DownloadWorker.kt:240-287](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L240-L287)
- [DownloadWorker.kt:297-331](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L331)

### UpdateOnStartGate: Process-Scope One-Time Execution
`UpdateOnStartGate` ensures a startup action runs exactly once per process:
- Uses an atomic flag to prevent repeated execution after rotation or process recreation.
- Provides a reset method for tests.

**Section sources**
- [UpdateOnStartGate.kt:5-16](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L16)

### BootReceiver: Reboot Reconciliation
`BootReceiver` calls reconciliation rather than enqueueing raw work:
- Avoids stacking periodic requests after multiple boots.
- Applies settings changes made while the device was off.

**Section sources**
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)

## Dependency Analysis
The following diagram shows how components depend on each other:

```mermaid
graph LR
BootReceiver --> SyncScheduler
SyncScheduler --> RssSyncWorker
SyncScheduler --> CleanupWorker
DownloadScheduler --> DownloadWorker
RssSyncWorker --> RssSyncService
RssSyncWorker --> SyncScheduler
RssSyncWorker --> SyncTrigger
SyncScheduler --> SyncTrigger
DownloadWorker --> DownloadScheduler
```

**Diagram sources**
- [BootReceiver.kt:6-17](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L6-L17)
- [SyncScheduler.kt:17-20](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L17-L20)
- [RssSyncWorker.kt:16-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L16-L21)
- [RssSyncWorker.kt:117-169](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L169)
- [DownloadScheduler.kt:6-7](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L6-L7)
- [DownloadWorker.kt:15-21](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L15-L21)

**Section sources**
- [SyncScheduler.kt:17-20](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L17-L20)
- [RssSyncWorker.kt:16-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L16-L21)
- [DownloadScheduler.kt:6-7](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L6-L7)
- [DownloadWorker.kt:15-21](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L15-L21)

## Performance Considerations
- **Battery optimization**:
  - Sync requests use `UNMETERED` when Wi-Fi-only is enabled, preventing wakeups on metered networks.
  - Scheduled runs are approximate; WorkManager applies its own flex window and defers to battery optimizations.
- **Network constraints**:
  - Global Wi-Fi-only setting plus per-feed Wi-Fi-only policy are enforced both at scheduling and runtime.
  - Download policy explicitly refuses roaming and unmetered cellular when Wi-Fi-only is required.
- **Resource management**:
  - Downloads stream content with bounded buffers and strict byte limits.
  - Redirects are limited and validated.
  - Cleanup avoids touching undated articles and honors favorites.
- **Retry and backoff**:
  - Sync uses exponential backoff with a fixed delay.
  - Downloads track attempt counts and mark terminal failures after exhausting retries.
- **Minimum intervals**:
  - Periodic sync cannot be set below 15 minutes, preventing aggressive scheduling.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:
- **Duplicate periodic syncs after reboot**:
  - Cause: Old unnamed work or missing reconciliation.
  - Resolution: Ensure `BootReceiver` calls `SyncScheduler.reconcile()` and that legacy work is cancelled once.
- **Scheduled sync fires only once**:
  - Cause: Missing re-arm after completion.
  - Resolution: Verify `RssSyncWorker` calls `SyncScheduler.rearmScheduled()` for scheduled triggers.
- **Sync never runs on cellular**:
  - Cause: Wi-Fi-only mode or `UNMETERED` constraint.
  - Resolution: Check global Wi-Fi-only setting and per-feed policy; confirm constraints allow the current transport.
- **Downloads fail repeatedly**:
  - Cause: Network unavailable, roaming, unsupported type, too large, or transient server error.
  - Resolution: Inspect `DownloadNetworkPolicy` decision, content-type checks, redirect limits, and HTTP status mapping.
- **Cleanup deletes unexpected articles**:
  - Cause: Incorrect retention days or favorites setting.
  - Resolution: Confirm `autoCleanupDays` and `keepFavorites`; verify deterministic cutoff calculation.

**Section sources**
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [SyncScheduler.kt:98-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L134)
- [RssSyncWorker.kt:59-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L64)
- [DownloadWorker.kt:297-331](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L331)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

## Conclusion
NewsReader’s WorkManager integration follows a disciplined architecture:
- A single scheduler owns all sync decisions and guarantees convergence across app starts, preferences, and reboots.
- Workers map service outcomes to robust WorkManager verdicts, preserving retry semantics for transient issues and terminating hopeless cases.
- Scheduling uses unique names and tags to avoid duplication and enable precise cancellation.
- Constraints and runtime checks respect battery optimization, Wi-Fi-only policies, and roaming restrictions.
- Downloads are bounded and safe, while cleanup is deterministic and user-policy-aware.

This design balances reliability, resource efficiency, and user control, making background sync resilient across device states and network conditions.

[No sources needed since this section summarizes without analyzing specific files]