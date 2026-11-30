# Background Processing

<cite>
**Referenced Files in This Document**
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [DownloadScheduler.kt](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [UpdateOnStartGate.kt](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt)
- [BootReceiver.kt](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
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
This document explains how NewsReader uses WorkManager for background processing. It covers:

- Sync scheduling strategies: periodic, scheduled, startup, manual, and per-feed-add triggers.
- Constraint management: network type, Wi-Fi-only policy, roaming handling, and battery optimization.
- Result handling patterns: transient versus permanent failures, deferral, retry, and final failure.
- Cleanup procedures: automatic retention of read articles.
- Download management: admission, quota, bounded I/O, redirection, cancellation, and storage cleanup.
- Foreground services and notifications: sync result notifications and channel setup.
- System resource management: WorkManager unique names, tags, backoff, process-scoped gates, and legacy schedule reconciliation.

The goal is to make the background processing model understandable for both developers and maintainers while preserving implementation details from the codebase.

## Project Structure
Background processing is split into two layers:

- Scheduling layer (`work/`): decides when work runs, under which constraints, and how schedules are reconciled across app lifecycle events.
- Execution layer (`service/` and `data/download/`): performs feed synchronization, download I/O, state transitions, and user-facing notifications.

```mermaid
graph TB
Boot["BootReceiver"] --> Scheduler["SyncScheduler"]
UI["App UI / Settings"] --> Scheduler
Scheduler --> Periodic["Periodic RssSyncWorker"]
Scheduler --> Scheduled["Scheduled RssSyncWorker"]
Scheduler --> Manual["Manual RssSyncWorker"]
Scheduler --> Startup["Startup RssSyncWorker"]
Scheduler --> AddFeed["Add Feed RssSyncWorker"]
Scheduler --> Cleanup["CleanupWorker"]
Periodic --> Service["RssSyncService"]
Scheduled --> Service
Manual --> Service
Startup --> Service
AddFeed --> Service
Service --> Worker["RssSyncWorker verdict mapping"]
Service --> Notification["NotificationService"]
UserRequest["User download request"] --> DLSched["DownloadScheduler"]
DLSched --> DLWorker["DownloadWorker"]
DLWorker --> Store["DownloadStore"]
```

**Diagram sources**
- [BootReceiver.kt:14-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L20)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [DownloadScheduler.kt:18-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L36)
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadStore.kt:51-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L142)

**Section sources**
- [BootReceiver.kt:14-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L20)
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [CleanupWorker.kt:15-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L49)
- [DownloadScheduler.kt:9-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L36)
- [DownloadWorker.kt:37-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L118)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [NotificationService.kt:22-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L113)
- [DownloadStore.kt:19-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L142)

## Core Components
- **SyncScheduler**: Central owner of all sync schedules. Reconciles periodic, scheduled, startup, manual, add-feed, and cleanup requests so repeated calls converge on one consistent schedule.
- **RssSyncWorker**: Converts service outcomes into WorkManager results, maps transient versus permanent failures, and arms the next scheduled run.
- **RssSyncService**: Performs actual feed fetching, conditional requests, transactional persistence, deferred execution, and failure recording.
- **DownloadScheduler**: Single entry point for explicit user download requests; enqueues unique per-article work with appropriate constraints.
- **DownloadWorker**: Downloads article media with bounded I/O, redirect handling, content-type checks, retry logic, and strict quota enforcement through `DownloadStore`.
- **CleanupWorker**: Deletes old read articles according to settings, independent of auto-update.
- **NotificationService**: Creates notification channels and posts sync result notifications based on trigger and user preferences.
- **DownloadStore**: Owns download candidates, file naming, admission, completion, failure, retry, and storage cleanup.
- **UpdateOnStartGate**: Process-scoped gate ensuring “update on start” runs once per process.
- **BootReceiver**: Calls `SyncScheduler.reconcile()` on boot instead of enqueueing raw work.

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [DownloadScheduler.kt:9-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L36)
- [DownloadWorker.kt:37-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L118)
- [CleanupWorker.kt:15-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L49)
- [NotificationService.kt:22-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L113)
- [DownloadStore.kt:19-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L142)
- [UpdateOnStartGate.kt:5-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L17)
- [BootReceiver.kt:8-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L20)

## Architecture Overview
NewsReader separates scheduling decisions from execution logic. The scheduler owns WorkManager interactions and guarantees idempotent schedules. Workers delegate business logic to service classes and repositories. Notifications are decoupled from sync logic and only post when appropriate.

```mermaid
sequenceDiagram
participant Boot as "BootReceiver"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Notify as "NotificationService"
Boot->>Scheduler : reconcile()
Scheduler->>WM : enqueueUniquePeriodicWork("feed-sync-periodic")
Scheduler->>WM : enqueueUniquePeriodicWork("feed-cleanup-daily")
WM-->>Worker : execute periodic request
Worker->>Service : syncAllFeeds(trigger)
Service-->>Worker : SyncResult
Worker->>Notify : showSyncNotification(result)
Worker-->>WM : Result.retry or Result.success
```

**Diagram sources**
- [BootReceiver.kt:14-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L20)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Detailed Component Analysis

### Sync Scheduling Strategy
`SyncScheduler` is the single owner of background sync scheduling. It reconciles:

- Periodic sync using a minimum enforced interval.
- Scheduled daily sync at a user-selected time.
- Cleanup schedule independent of auto-update.
- Legacy work cleanup to prevent duplicate schedules after upgrades.
- Manual, startup, and add-feed one-time requests.

Key behaviors:

- Uses `ExistingPeriodicWorkPolicy.UPDATE` so changing intervals does not restart delays unnecessarily.
- Uses unique names and tags to avoid stacking unnamed requests.
- Cancels legacy work once during reconciliation.
- Arms the next scheduled occurrence after each scheduled run completes.

```mermaid
flowchart TD
Start(["reconcile"]) --> CancelLegacy["Cancel legacy unnamed work once"]
CancelLegacy --> Cleanup["Reconcile cleanup schedule"]
Cleanup --> AutoEnabled{"Auto update enabled?"}
AutoEnabled --> |No| CancelPeriodic["Cancel periodic sync"]
AutoEnabled --> |Yes| EnqueuePeriodic["Enqueue unique periodic work"]
EnqueuePeriodic --> Schedule["Reconcile scheduled daily work"]
Schedule --> End(["Done"])
CancelPeriodic --> End
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:136-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L136-L141)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [SyncScheduler.kt:78-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L101)
- [SyncScheduler.kt:110-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L141)
- [SyncScheduler.kt:154-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L180)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [SyncScheduler.kt:244-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L244-L290)

### Constraint Management and Battery Optimization
Network constraints are applied at two levels:

- WorkManager-level constraints: `CONNECTED` or `UNMETERED`, depending on global Wi-Fi-only preference.
- Runtime policy checks: exact transport validation, roaming refusal, and per-feed Wi-Fi-only behavior.

For downloads:

- `DownloadWorker.request` sets `UNMETERED` when Wi-Fi-only is enabled.
- `DownloadNetworkPolicy.evaluate` refuses no-network, needs-Wi-Fi, and roaming cases.
- For sync, `RssSyncService` explicitly checks network availability and Wi-Fi-only mode before fetching.

Battery optimization is achieved by:

- Using approximate scheduling for daily sync.
- Deferring rather than failing when connectivity policy forbids a run.
- Avoiding unnecessary retries for policy-based deferrals.
- Using exponential backoff for failed work.

```mermaid
flowchart TD
Start(["Network decision"]) --> CheckGlobal["Check global Wi-Fi-only setting"]
CheckGlobal --> SetConstraint["Set WorkManager constraint<br/>CONNECTED or UNMETERED"]
SetConstraint --> RuntimeCheck["Runtime transport check"]
RuntimeCheck --> NoNet{"No internet?"}
NoNet --> |Yes| Defer["Defer or retry"]
NoNet --> |No| Roaming{"Roaming?"}
Roaming --> |Yes| Defer
Roaming --> |No| WifiOnly{"Wi-Fi required?"}
WifiOnly --> |Yes| NeedsWifi["Needs Wi-Fi"]
WifiOnly --> |No| Allowed["Allowed"]
```

**Diagram sources**
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)
- [DownloadWorker.kt:272-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L272-L284)
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)

**Section sources**
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [DownloadWorker.kt:267-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L267-L284)
- [DownloadWorker.kt:290-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L290-L330)
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)

### Result Handling Patterns
`RssSyncWorker` maps service outcomes to WorkManager results:

- Deferred runs return success without retry.
- Any transient failure causes `Result.retry()`.
- Permanent failures cause `Result.failure()` with an error message.
- Successful runs carry inserted article counts.

`SyncResult` centralizes this information, including per-feed outcomes, attempted feeds, deferred reasons, and user-visible errors.

```mermaid
flowchart TD
Start(["SyncResult"]) --> Deferred{"Was deferred?"}
Deferred --> |Yes| Success["Return success"]
Deferred --> |No| Transient{"Has transient failures?"}
Transient --> |Yes| Retry["Return retry"]
Transient --> |No| Permanent{"Has permanent failures?"}
Permanent --> |Yes| Failure["Return failure with message"]
Permanent --> |No| Success
```

**Diagram sources**
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)

**Section sources**
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SyncResult.kt:71-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L71-L105)

### Cleanup Procedures
`CleanupWorker` deletes read articles older than a configured number of days. It:

- Reads retention settings at runtime.
- Honors favorites protection.
- Refuses undated articles via repository rules.
- Retries on database-related failures.
- Runs independently of auto-update.

```mermaid
flowchart TD
Start(["CleanupWorker.doWork"]) --> ReadSettings["Read autoCleanupDays"]
ReadSettings --> Enabled{"Retention enabled?"}
Enabled --> |No| ExitSuccess["Return success"]
Enabled --> |Yes| CleanupNow["Delete old read articles"]
CleanupNow --> Success["Return success"]
CleanupNow --> Error["Log and retry"]
```

**Diagram sources**
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [CleanupWorker.kt:66-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L66-L74)

**Section sources**
- [CleanupWorker.kt:15-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L49)
- [CleanupWorker.kt:51-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L51-L74)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)

### Download Management
Downloads are user-requested and isolated from background feed parsing.

Scheduling:

- `DownloadScheduler.enqueueArticle` registers items, requeues previous failures, chooses Wi-Fi-only constraints, and enqueues unique work per article.
- Cancellation removes pending or running work for an article.

Execution:

- `DownloadWorker` validates input, checks network policy, reclaims interrupted rows, admits items under quota, streams bounded I/O, handles redirects, validates content types, and persists completed files atomically.
- Errors are classified as too large, permanent, or retryable.

Storage:

- `DownloadStore` manages candidate discovery, file naming, scratch files, admission mutex, quota limits, completion checks, and cleanup of owned files.

```mermaid
sequenceDiagram
participant UI as "UI"
participant DLSched as "DownloadScheduler"
participant Store as "DownloadStore"
participant WM as "WorkManager"
participant DLWorker as "DownloadWorker"
participant Net as "Network"
participant FS as "File System"
UI->>DLSched : enqueueArticle(articleId)
DLSched->>Store : register + requeueFailed
DLSched->>WM : enqueueUniqueWork(uniqueName)
WM-->>DLWorker : execute
DLWorker->>Store : reclaimInterrupted + admit
DLWorker->>Net : fetch with bounded stream
Net-->>DLWorker : response
DLWorker->>FS : write scratch then rename
DLWorker->>Store : complete or fail or retryLater
Store-->>DLWorker : admission outcome
DLWorker-->>WM : Result.success or Result.retry
```

**Diagram sources**
- [DownloadScheduler.kt:18-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L42)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)
- [DownloadStore.kt:77-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L142)
- [DownloadStore.kt:149-188](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L149-L188)

**Section sources**
- [DownloadScheduler.kt:9-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L42)
- [DownloadWorker.kt:37-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)
- [DownloadWorker.kt:240-287](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L240-L287)
- [DownloadWorker.kt:290-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L290-L330)
- [DownloadStore.kt:19-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L142)
- [DownloadStore.kt:149-220](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L149-L220)
- [DownloadStore.kt:222-358](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L222-L358)

### Error Recovery Strategies
- **Sync failures**: `RssSyncService` classifies exceptions into transient or permanent failures. `RssSyncWorker` maps them to retry or failure.
- **Download failures**: `DownloadWorker` distinguishes retryable network issues, permanent server responses, and size/quota violations.
- **Interruption recovery**: `DownloadStore.reclaimInterrupted` reopens partially downloaded items when a process dies mid-stream.
- **Cancellation safety**: Both workers propagate `CancellationException` without treating it as a failure.
- **Database locking**: `CleanupWorker` retries on unexpected database errors because local cleanup should not be treated as hopeless.

**Section sources**
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [RssSyncWorker.kt:51-57](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L51-L57)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [DownloadWorker.kt:82-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L82-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)
- [CleanupWorker.kt:40-48](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L40-L48)

### Foreground Services and Notification Updates
NewsReader does not implement a custom foreground service for sync or downloads. Instead, it uses:

- WorkManager workers for background execution.
- `NotificationService` to post sync result notifications when appropriate.
- A notification channel created once per device.
- Trigger-aware notification suppression for manual refreshes, feed additions, and deferred runs.

```mermaid
flowchart TD
Start(["Sync result"]) --> Manual{"Manual or feed added?"}
Manual --> |Yes| Skip["Skip notification"]
Manual --> |No| Deferred{"Deferred?"}
Deferred --> |Yes| Skip
Deferred --> |No| Enabled{"Notifications enabled?"}
Enabled --> |No| Skip
Enabled --> |Yes| Build["Build Inbox-style notification"]
Build --> Post["Post notification"]
```

**Diagram sources**
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [NotificationService.kt:27-40](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L40)

**Section sources**
- [NotificationService.kt:22-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L113)
- [RssSyncWorker.kt:73-84](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L73-L84)
- [RssSyncWorker.kt:90-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L94)

### System Resource Management
- **Unique names**: Per-article downloads use `uniqueName(articleId)` to avoid duplicate work.
- **Tags**: Sync and cleanup work use tags for broad cancellation and reconciliation.
- **Backoff**: Exponential backoff prevents aggressive retries.
- **Process-scoped gates**: `UpdateOnStartGate` ensures startup updates run once per process.
- **Legacy schedule cleanup**: Broad cancellation runs once to remove unnamed work from earlier versions.
- **Minimum periodic interval**: Prevents WorkManager from dropping schedules below 15 minutes.

**Section sources**
- [DownloadWorker.kt:240-287](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L240-L287)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)
- [SyncScheduler.kt:244-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L244-L290)
- [UpdateOnStartGate.kt:5-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L17)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

## Dependency Analysis
The background processing components have clear directional dependencies:

- `BootReceiver` depends on `SyncScheduler`.
- `SyncScheduler` depends on `SettingsRepository`, `WorkManager`, `RssSyncWorker`, and `CleanupWorker`.
- `RssSyncWorker` depends on `RssSyncService`, `NotificationService`, and `SyncScheduler`.
- `RssSyncService` depends on `NewsRepository`, `SettingsRepository`, and network utilities.
- `DownloadScheduler` depends on `DownloadWorker`, `DownloadStore`, and `SettingsRepository`.
- `DownloadWorker` depends on `DownloadStore`, `SettingsRepository`, and network policy.
- `NotificationService` depends on system notification APIs and app UI targets.

```mermaid
graph LR
BootReceiver --> SyncScheduler
SyncScheduler --> RssSyncWorker
SyncScheduler --> CleanupWorker
RssSyncWorker --> RssSyncService
RssSyncWorker --> NotificationService
RssSyncService --> NewsRepository
RssSyncService --> SettingsRepository
DownloadScheduler --> DownloadWorker
DownloadScheduler --> DownloadStore
DownloadWorker --> DownloadStore
DownloadWorker --> SettingsRepository
```

**Diagram sources**
- [BootReceiver.kt:14-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L20)
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:19-33](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L33)
- [DownloadScheduler.kt:16-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L16-L36)
- [DownloadWorker.kt:48-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L75)

**Section sources**
- [BootReceiver.kt:14-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L20)
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:19-33](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L33)
- [DownloadScheduler.kt:16-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L16-L36)
- [DownloadWorker.kt:48-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L75)

## Performance Considerations
- Use unique work names and tags to avoid duplicate schedules and enable targeted cancellation.
- Prefer `UPDATE` policy for periodic work when changing intervals.
- Apply WorkManager constraints to avoid waking the app unnecessarily.
- Defer rather than fail when connectivity policy forbids execution.
- Use bounded streaming for downloads to protect memory and disk.
- Enforce per-file and total quotas to prevent runaway storage growth.
- Use exponential backoff for transient failures.
- Keep cleanup independent of sync to allow cache trimming even when network access is disabled.
- Avoid main-thread work; both workers use `Dispatchers.IO`.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

- **Sync never runs after reboot**: Ensure `SyncScheduler.reconcile()` is called on boot and that legacy work has been cleared once.
- **Too many repeating syncs**: Verify unique names and tags are used; avoid unnamed periodic requests.
- **Downloads stuck in pending**: Check `DownloadStore.admit` quota, Wi-Fi-only policy, and whether the article still exists.
- **Downloads fail permanently**: Inspect HTTP status codes, content-type filtering, redirect limits, and URL policy restrictions.
- **Cleanup not deleting old articles**: Confirm `autoCleanupDays` is set and that favorites protection is configured correctly.
- **Notifications not appearing**: Check notification permissions, channel importance, and trigger-based suppression.
- **Excessive retries**: Review whether failures are truly transient; policy deferrals should not retry indefinitely.

**Section sources**
- [BootReceiver.kt:8-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L20)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)
- [DownloadWorker.kt:218-229](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L218-L229)
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Conclusion
NewsReader’s background processing relies on a clean separation between scheduling and execution. `SyncScheduler` guarantees stable, idempotent schedules, while `RssSyncWorker` and `RssSyncService` translate network and persistence outcomes into reliable WorkManager verdicts. Downloads are isolated, quota-controlled, and resilient to interruption. Notifications provide user feedback without coupling to sync internals. Together, these components deliver robust, battery-friendly background processing suitable for an RSS reader.

[No sources needed since this section summarizes without analyzing specific files]