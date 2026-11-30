# Sync Scheduling and Triggers

<cite>
**Referenced Files in This Document**
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [UpdateOnStartGate.kt](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt)
- [BootReceiver.kt](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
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
This document explains the sync scheduling system used by the app to run background feed updates through WorkManager. It covers:

- How periodic, scheduled, manual, startup, and new-feed triggers are created and executed.
- The update-on-start gate that ensures a process-level one-time sync on first launch.
- How scheduling intervals are read from settings and clamped to WorkManager limits.
- Network constraints and how battery optimization affects execution timing.
- How triggers propagate through the scheduler into the worker and downstream service logic.
- Practical examples for configuring custom sync intervals and handling different trigger scenarios.

## Project Structure
The sync scheduling system is centered around a small set of components:

| Area | Responsibility |
|---|---|
| `work/SyncScheduler` | Central owner of all sync schedules; reconciles WorkManager requests with current settings. |
| `service/RssSyncWorker` | Executes one sync run and maps service results to WorkManager verdicts. |
| `service/SyncTrigger` | Enumerates why a sync was requested and carries the trigger through request data. |
| `work/UpdateOnStartGate` | Process-scoped gate ensuring “update on start” runs once per process. |
| `receiver/BootReceiver` | Reconciles schedules after device boot instead of enqueuing anonymous work. |
| `data/prefs/SettingsRepository` | Typed access to user preferences such as interval, Wi-Fi-only, and scheduled time. |
| `ui/MainActivity` | Triggers reconcile on launch and optional startup sync. |

```mermaid
graph TB
MainActivity["MainActivity<br/>launch flow"] --> UpdateOnStartGate["UpdateOnStartGate<br/>process gate"]
MainActivity --> SyncScheduler["SyncScheduler<br/>schedule owner"]
BootReceiver["BootReceiver<br/>boot broadcast"] --> SyncScheduler
SettingsFragment["Settings screen<br/>preference changes"] --> SyncScheduler
SyncScheduler --> WorkManager["WorkManager API"]
WorkManager --> RssSyncWorker["RssSyncWorker<br/>sync executor"]
RssSyncWorker --> ServiceLayer["RssSyncService / Repository"]
```

**Diagram sources**
- [MainActivity.kt:79-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L79-L87)
- [UpdateOnStartGate.kt:10-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L10-L17)
- [BootReceiver.kt:14-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L20)
- [SyncScheduler.kt:35-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L65)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [RssSyncWorker.kt:27-35](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L35)
- [SyncTrigger.kt:3-15](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L15)
- [UpdateOnStartGate.kt:5-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L17)
- [BootReceiver.kt:8-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L20)
- [SettingsRepository.kt:7-14](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L7-L14)
- [MainActivity.kt:71-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L87)

## Core Components

### SyncScheduler
`SyncScheduler` is the single owner of background sync scheduling. Its main responsibilities are:

- Reconciling WorkManager state with current settings.
- Installing or cancelling the periodic background sync.
- Managing an optional daily scheduled sync at a user-chosen clock time.
- Creating one-time sync requests for manual refreshes, startup, and newly added feeds.
- Applying network constraints and backoff behavior.
- Cleaning up legacy unnamed WorkManager requests exactly once during upgrade.

Key behaviors:

| Behavior | Detail |
|---|---|
| Reconciliation | `reconcile()` cancels legacy work, reconciles cleanup, then either cancels sync when auto-update is disabled or installs a unique periodic request. |
| Launch reconciliation | `reconcileOnLaunch()` runs reconciliation once per process to avoid repeated preference reads and WorkManager calls on rotation. |
| Manual trigger | `trigger(SyncTrigger.MANUAL)` replaces any existing manual request and never touches the periodic schedule. |
| Scheduled re-arm | After a scheduled run finishes, the worker asks the scheduler to arm the next occurrence. |
| Cleanup schedule | A separate daily cleanup worker is kept alive independently of auto-update. |
| Legacy cleanup | Broad cancellation runs only once, guarded by a persisted flag. |

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:78-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L101)
- [SyncScheduler.kt:143-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L180)

### RssSyncWorker
`RssSyncWorker` turns one sync run into a WorkManager result. It:

- Reads the trigger from request input data.
- Syncs either one specific feed or every feed.
- Shows notifications based on the sync result.
- Maps transient failures to retry and permanent failures to failure.
- Arms the next scheduled run when the trigger is `SCHEDULED`.

Important mapping rules:

| Outcome | WorkManager Result |
|---|---|
| Deferred because of policy (for example, Wi-Fi-only) | Success with deferred reason |
| Any transient feed failure | Retry |
| Permanent feed failure | Failure with error details |
| Successful sync | Success with inserted article count |

**Section sources**
- [RssSyncWorker.kt:27-35](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L35)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncWorker.kt:68-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L68-L105)
- [RssSyncWorker.kt:117-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L153)

### SyncTrigger
`SyncTrigger` describes why a sync was requested:

| Trigger | Meaning |
|---|---|
| `MANUAL` | User pulled to refresh or tapped refresh. |
| `PERIODIC` | Recurring background schedule. |
| `SCHEDULED` | Optional once-a-day run at the user’s chosen time. |
| `STARTUP` | Update-on-start fired for the first launch of this process. |
| `FEED_ADDED` | A newly added feed is being fetched for the first time. |

The trigger is carried in WorkManager request data under a stable key so the worker can distinguish user-visible runs from background runs.

**Section sources**
- [SyncTrigger.kt:3-15](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L15)
- [SyncTrigger.kt:16-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L35)

### UpdateOnStartGate
`UpdateOnStartGate` is a process-scoped atomic flag. It ensures that “update on start” runs once per process, not once per Activity recreation or configuration change.

- `claim()` returns true only for the first caller in the process.
- Tests reset the gate to simulate multiple launches.

**Section sources**
- [UpdateOnStartGate.kt:5-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L17)

### BootReceiver
`BootReceiver` no longer enqueues its own anonymous periodic request. Instead, it calls `SyncScheduler.reconcile()`, which:

- Leaves already-satisfied periodic work alone.
- Applies settings changed while the device was off.
- Avoids stacking multiple repeating fetches across boots.

**Section sources**
- [BootReceiver.kt:8-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L20)

### SettingsRepository
`SettingsRepository` provides typed access to preferences relevant to scheduling:

| Setting | Scheduling Effect |
|---|---|
| `autoUpdateEnabled` | Enables or disables the periodic background sync. |
| `updateIntervalMillis` | Base interval for periodic sync; clamped to a minimum. |
| `wifiOnly` | Chooses between unmetered and connected network constraints. |
| `scheduledHour` / `scheduledMinute` | Determines the approximate daily scheduled sync time. |
| `scheduledTimeSet` | Indicates whether the user has configured a scheduled time. |
| `updateOnStart` | Controls whether the first launch triggers a startup sync. |

Defaults and bounds:

| Value | Default or Bound |
|---|---|
| Default interval | 3,600,000 milliseconds |
| Minimum interval | 15 minutes |
| Default scheduled hour | 0 |
| Default scheduled minute | 0 |
| Default Wi-Fi-only | false |
| Default notifications enabled | true |

**Section sources**
- [SettingsRepository.kt:11-27](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L27)
- [SettingsRepository.kt:49-69](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L49-L69)
- [SettingsRepository.kt:84-103](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L84-L103)

## Architecture Overview
The sync pipeline connects UI and system events to WorkManager and then to the sync service layer.

```mermaid
sequenceDiagram
participant System as "Android System"
participant MainActivity as "MainActivity"
participant Gate as "UpdateOnStartGate"
participant Scheduler as "SyncScheduler"
participant WorkManager as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
System->>MainActivity : App process starts
MainActivity->>Scheduler : reconcileOnLaunch()
alt Update on start enabled and first claim
MainActivity->>Gate : claim()
Gate-->>MainActivity : true
MainActivity->>Scheduler : trigger(STARTUP)
end
System->>Scheduler : reconcile() on boot or settings change
Scheduler->>WorkManager : enqueueUniquePeriodicWork(PERIODIC_WORK_NAME)
WorkManager->>Worker : execute sync
Worker->>Service : syncAllFeeds or syncFeed
Service-->>Worker : SyncResult
Worker->>Worker : verdictFor(result)
opt Scheduled trigger
Worker->>Scheduler : rearmScheduled()
end
```

**Diagram sources**
- [MainActivity.kt:79-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L79-L87)
- [UpdateOnStartGate.kt:10-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L10-L17)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:98-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L101)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)

## Detailed Component Analysis

### Trigger Types and Propagation

#### Manual Trigger
A manual refresh creates a one-time request with `SyncTrigger.MANUAL`. It:

- Uses a unique work name for manual syncs.
- Adds both the general sync tag and the manual-specific tag.
- Does not create or modify the periodic schedule.
- Is replaced if another manual trigger arrives before completion.

Propagation path:

1. UI calls `SyncScheduler.trigger(MANUAL)`.
2. Scheduler builds a one-time request with manual data and tags.
3. WorkManager executes `RssSyncWorker`.
4. Worker reads the trigger and runs the appropriate sync path.

**Section sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:203-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L203-L210)
- [SyncScheduler.kt:228-242](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L228-L242)
- [RssSyncWorker.kt:36-50](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L50)

#### Periodic Trigger
The periodic trigger represents the recurring background sync. It is installed through `enqueueUniquePeriodicWork` with:

- A fixed unique name: `feed-sync-periodic`.
- An UPDATE policy so changing the interval updates the existing schedule without restarting the delay.
- A minimum enforced interval of 15 minutes.
- Tags for general sync and periodic identification.
- Exponential backoff starting at 10 minutes.

**Section sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)
- [SyncScheduler.kt:244-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L244-L270)

#### Scheduled Trigger
The scheduled trigger represents an approximate daily sync at a user-selected time. It is implemented as a chain of one-time requests:

1. On reconcile, pending scheduled work is cancelled by tag.
2. If the user has configured a scheduled time, the scheduler arms the next occurrence.
3. The next occurrence uses a unique name including the target instant.
4. When the scheduled run completes, the worker asks the scheduler to arm the next one.

Because WorkManager does not provide a durable daily-at-clock-time primitive, each occurrence owns its successor.

```mermaid
flowchart TD
Start["Reconcile or Scheduled Run Completes"] --> CheckTime["Has User Configured Scheduled Time?"]
CheckTime --> |No| End["No Scheduled Work"]
CheckTime --> |Yes| CalculateDelay["Calculate Delay Until Next Hour:Minute"]
CalculateDelay --> EnqueueNext["Enqueue Unique One-Time Request<br/>Name Includes Target Instant"]
EnqueueNext --> Execute["WorkManager Executes Scheduled Request"]
Execute --> ArmSuccessor["Worker Calls rearmScheduled()"]
ArmSuccessor --> CalculateDelay
```

**Diagram sources**
- [SyncScheduler.kt:98-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L134)
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [RssSyncWorker.kt:59-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L64)

**Section sources**
- [SyncScheduler.kt:89-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L89-L134)
- [RssSyncWorker.kt:59-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L64)

#### Startup Trigger
The startup trigger is controlled by two layers:

1. **Process gate**: `UpdateOnStartGate.claim()` ensures the action happens once per process.
2. **User setting**: `settings.updateOnStart` controls whether the app should trigger a startup sync.

In `MainActivity`:

- `reconcileOnLaunch()` is always called.
- If the activity is the initial launch, the setting is enabled, and the gate claims successfully, the scheduler receives `SyncTrigger.STARTUP`.

```mermaid
flowchart TD
Launch["App Process Starts"] --> Reconcile["reconcileOnLaunch()"]
Reconcile --> InitialLaunch{"Initial Activity Launch?"}
InitialLaunch --> |No| End["No Startup Sync"]
InitialLaunch --> |Yes| CheckSetting{"updateOnStart Enabled?"}
CheckSetting --> |No| End
CheckSetting --> |Yes| Claim["UpdateOnStartGate.claim()"]
Claim --> Claimed{"First Caller in Process?"}
Claimed --> |No| End
Claimed --> |Yes| Trigger["scheduler.trigger(STARTUP)"]
```

**Diagram sources**
- [MainActivity.kt:79-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L79-L87)
- [UpdateOnStartGate.kt:10-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L10-L17)
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)

**Section sources**
- [MainActivity.kt:79-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L79-L87)
- [UpdateOnStartGate.kt:5-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L17)
- [SyncTrigger.kt:26-30](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L26-L30)

#### New Feed Trigger
When a feed is added, the worker creates a dedicated one-time request tagged as an add-feed operation. This request:

- Carries `SyncTrigger.FEED_ADDED`.
- Contains feed metadata such as name, URL, category, full-text preference, picture download preference, and Wi-Fi-only policy.
- Requires a connected network.
- Uses a unique ID derived from the operation ID.

**Section sources**
- [RssSyncWorker.kt:171-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L207)
- [SyncScheduler.kt:228-242](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L228-L242)

### Scheduling Intervals and Constraints

#### Interval Rules
| Rule | Value or Behavior |
|---|---|
| User-configured interval | Read from settings as milliseconds. |
| Minimum periodic interval | 15 minutes. |
| Effective interval | Maximum of user value and minimum. |
| Backoff delay | 10 minutes exponential backoff. |
| Scheduled sync | Approximate daily time; not an exact alarm. |

The effective periodic interval is computed by taking the maximum of the requested interval and the minimum floor. This prevents WorkManager from dropping the schedule due to too-short intervals.

**Section sources**
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SettingsRepository.kt:98-100](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L98-L100)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)

#### Network Constraints
Network constraints depend on the `wifiOnly` setting:

| Setting | Constraint |
|---|---|
| `wifiOnly = true` | Unmetered network. |
| `wifiOnly = false` | Any connected network. |

Important distinction:

- `UNMETERED` is not identical to “Wi-Fi Only.” It also matches unmetered cellular and Ethernet.
- Per-feed Wi-Fi policy enforcement remains in the sync service layer because one request may cover multiple feeds.

Battery optimization:

- WorkManager applies its own flex window.
- Scheduled runs are approximate and defer to battery optimizations.
- Deferred runs are treated as success rather than failure, avoiding infinite retry loops when network policy defers execution.

**Section sources**
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [RssSyncWorker.kt:135-140](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L140)

### Error Handling and Verdicts
`RssSyncWorker` classifies outcomes carefully:

- Transient failures cause retry.
- Permanent failures stop retry and report a user-visible error.
- Unknown exceptions are reported as permanent failures.
- Deferred runs succeed so WorkManager does not loop waiting for connectivity.

```mermaid
flowchart TD
Start["Sync Result Received"] --> Deferred{"Was Deferred?"}
Deferred --> |Yes| SuccessDeferred["Return Success With Deferred Reason"]
Deferred --> |No| HasTransient{"Any Transient Failures?"}
HasTransient --> |Yes| Retry["Return Retry"]
HasTransient --> |No| HasPermanent{"Any Permanent Failures?"}
HasPermanent --> |Yes| Failure["Return Failure With Error"]
HasPermanent --> |No| Success["Return Success With Article Count"]
```

**Diagram sources**
- [RssSyncWorker.kt:131-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L131-L153)

**Section sources**
- [RssSyncWorker.kt:51-57](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L51-L57)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [RssSyncWorker.kt:131-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L131-L153)

## Dependency Analysis
The scheduling system has clear ownership and directionality:

- `MainActivity` and `BootReceiver` call `SyncScheduler`.
- `SyncScheduler` depends on `SettingsRepository` and `WorkManager`.
- `SyncScheduler` enqueues `RssSyncWorker`.
- `RssSyncWorker` depends on the service layer and can call back into `SyncScheduler` only to re-arm the next scheduled run.
- `SyncTrigger` is shared between scheduler and worker but lives in the service package to keep dependency direction clean.

```mermaid
graph LR
MainActivity["MainActivity"] --> SyncScheduler["SyncScheduler"]
BootReceiver["BootReceiver"] --> SyncScheduler
SettingsRepository["SettingsRepository"] --> SyncScheduler
SyncScheduler --> WorkManager["WorkManager"]
WorkManager --> RssSyncWorker["RssSyncWorker"]
RssSyncWorker --> SyncScheduler
SyncTrigger["SyncTrigger"] --> SyncScheduler
SyncTrigger --> RssSyncWorker
```

**Diagram sources**
- [MainActivity.kt:79-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L79-L87)
- [BootReceiver.kt:14-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L20)
- [SettingsRepository.kt:11-13](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L13)
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [RssSyncWorker.kt:18-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L18-L21)
- [SyncTrigger.kt:3-15](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L15)

**Section sources**
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [RssSyncWorker.kt:18-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L18-L21)
- [SyncTrigger.kt:3-15](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L15)

## Performance Considerations
- Use reconciliation instead of ad-hoc WorkManager calls. This converges repeated application starts, preference changes, and boots into one consistent schedule.
- Respect the 15-minute minimum periodic interval. Shorter values are clamped, but relying on them can make behavior harder to predict.
- Prefer unique names and tags. Legacy unnamed requests cannot be reliably found or cancelled and can stack across boots.
- Treat deferred runs as success. Retrying indefinitely when the user is on metered data or Wi-Fi-only would waste resources.
- Keep scheduled runs approximate. They are designed to cooperate with WorkManager’s flex window and battery optimization, not to act as precise alarms.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Symptom: Multiple Background Syncs After Reboot
**Likely cause:** Old code or a custom integration enqueued anonymous periodic work instead of using `SyncScheduler.reconcile()`.

**What to check:**

- Ensure boot handling calls `SyncScheduler(context.applicationContext).reconcile()`.
- Verify no other component calls `WorkManager.enqueue()` for sync without a unique name.
- Confirm the legacy reconciliation flag has been written so broad cancellation runs only once.

**Section sources**
- [BootReceiver.kt:8-20](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L20)
- [SyncScheduler.kt:169-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L169-L180)

### Symptom: Scheduled Sync Fires Once and Stops
**Likely cause:** The worker did not re-arm the next scheduled occurrence.

**What to check:**

- Confirm the trigger is `SCHEDULED`.
- Confirm `rearmScheduled()` is called after the sync completes.
- Confirm the user has configured a scheduled time.

**Section sources**
- [RssSyncWorker.kt:59-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L64)
- [SyncScheduler.kt:98-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L101)
- [SettingsRepository.kt:55-61](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L55-L61)

### Symptom: Update on Start Runs Too Often
**Likely cause:** The gate is not used, or the check is placed inside a lifecycle callback that recreates frequently.

**What to check:**

- Ensure `UpdateOnStartGate.claim()` is used.
- Ensure the condition checks for the initial activity launch.
- Ensure the setting `updateOnStart` is respected.

**Section sources**
- [MainActivity.kt:79-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L79-L87)
- [UpdateOnStartGate.kt:5-17](file://app/src/main/java/com/newsreader/work/UpdateOnStartGate.kt#L5-L17)

### Symptom: Sync Never Runs on Cellular
**Likely cause:** Wi-Fi-only mode is enabled.

**What to check:**

- If `wifiOnly` is true, only unmetered networks satisfy the constraint.
- If cellular is metered, it will not satisfy `UNMETERED`.
- If `wifiOnly` is false, any connected network satisfies the constraint.

**Section sources**
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

### Symptom: Changing the Sync Interval Does Not Take Effect Immediately
**Likely cause:** WorkManager UPDATE policy updates the existing schedule rather than restarting the delay.

**Explanation:** This is intentional. Updating the interval preserves the remaining delay of the current cycle instead of resetting it.

**Section sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)

## Conclusion
The sync scheduling system centralizes all WorkManager decisions in `SyncScheduler`. It supports manual, periodic, scheduled, startup, and new-feed triggers while keeping schedules idempotent through unique names, tags, and reconciliation. Intervals are bounded, network constraints are configurable, and battery optimization is respected through approximate scheduling and deferred-run handling. For most integrations, the correct pattern is to call `reconcile()` on boot and settings changes, use `trigger()` for user-initiated actions, and rely on the worker to map service outcomes to WorkManager verdicts.

[No sources needed since this section summarizes without analyzing specific files]