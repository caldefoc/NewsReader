# Sync Scheduling

<cite>
**Referenced Files in This Document**
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [BootReceiver.kt](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt)
- [SettingsFragment.kt](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt)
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
This document explains how NewsReader schedules and executes background feed synchronization. It focuses on the reconciliation pattern that prevents duplicate schedules, the four sync trigger types, interval management, network constraints, scheduled time calculation, request lifecycle, conflict resolution, persistence across restarts, and performance optimizations.

The implementation centers around WorkManager: `SyncScheduler` is the single owner of all sync-related scheduling decisions, `RssSyncWorker` turns a scheduled or manual request into a concrete sync operation, and `RssSyncService` performs the actual feed fetching while classifying failures as transient or permanent.

## Project Structure
The sync scheduling logic spans three layers:

- **Scheduling layer**: `SyncScheduler` owns periodic, one-time, and daily scheduled requests.
- **Execution layer**: `RssSyncWorker` runs the sync and maps results to WorkManager verdicts.
- **Service layer**: `RssSyncService` fetches feeds, applies Wi-Fi-only rules, and records per-feed outcomes.

```mermaid
graph TB
Settings["SettingsFragment<br/>Preference changes"] --> Scheduler["SyncScheduler<br/>Reconcile & schedule"]
Boot["BootReceiver<br/>Device reboot"] --> Scheduler
Scheduler --> Worker["RssSyncWorker<br/>WorkManager execution"]
Worker --> Service["RssSyncService<br/>Feed fetching"]
Service --> Repo["NewsRepository<br/>Database access"]
Scheduler --> Cleanup["CleanupWorker<br/>Daily cache cleanup"]
```

**Diagram sources**
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [BootReceiver.kt:14-18](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L18)
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [CleanupWorker.kt:26-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L49)

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [RssSyncWorker.kt:27-35](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L35)
- [RssSyncService.kt:19-33](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L33)

## Core Components
- **SyncScheduler**: Central coordinator for all sync work. It reconciles settings, cancels legacy work, enforces minimum intervals, manages Wi-Fi constraints, arms scheduled runs, and keeps cleanup independent from auto-update.
- **RssSyncWorker**: Converts a sync run into a WorkManager result. It distinguishes between syncing one feed and syncing all feeds, handles add-feed requests, reports deferred runs, and re-arms the next scheduled run after a scheduled sync completes.
- **RssSyncService**: Performs feed fetching, conditional requests, per-feed success/failure classification, and global network/Wi-Fi policy checks.
- **SyncTrigger**: Enumerates why a sync was requested: manual, periodic, scheduled, startup, or feed added.
- **SyncResult**: Carries per-run outcomes including inserted articles, deferred reasons, triggers, and per-feed results.
- **SettingsRepository**: Typed view over SharedPreferences for update interval, auto-update, Wi-Fi-only, scheduled time, and cleanup preferences.
- **CleanupWorker**: Daily worker that ages out read articles according to user retention settings.
- **BootReceiver**: Reconciles the schedule after device boot instead of blindly enqueueing new work.
- **SettingsFragment**: Wires preference changes to immediate schedule reconciliation.

**Section sources**
- [SyncScheduler.kt:42-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L141)
- [RssSyncWorker.kt:36-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L105)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SettingsRepository.kt:15-76](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L76)
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)
- [BootReceiver.kt:14-18](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L18)
- [SettingsFragment.kt:439-463](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L463)

## Architecture Overview
The sync system uses a reconciliation-first architecture. Instead of each caller independently enqueueing work, every change to scheduling-relevant settings flows through `SyncScheduler.reconcile()`. This guarantees convergence to exactly one periodic sync, zero duplicate scheduled occurrences, and correct cleanup behavior.

```mermaid
sequenceDiagram
participant User as "User"
participant Settings as "SettingsFragment"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
User->>Settings : Change sync interval or Wi-Fi-only
Settings->>Scheduler : reconcile()
Scheduler->>Scheduler : cancelLegacyWorkOnce()
Scheduler->>Scheduler : reconcileCleanup()
alt Auto-update disabled
Scheduler->>WM : cancelUniqueWork(periodic)
Scheduler->>WM : cancelAllWorkByTag(scheduled)
else Auto-update enabled
Scheduler->>WM : enqueueUniquePeriodicWork(periodic, UPDATE)
Scheduler->>Scheduler : reconcileScheduled()
Scheduler->>WM : cancelAllWorkByTag(scheduled)
Scheduler->>WM : enqueueUniqueWork(scheduled-next)
end
Note over WM,Worker : Later, WorkManager executes the sync
WM->>Worker : doWork()
Worker->>Service : syncAllFeeds(trigger)
Service-->>Worker : SyncResult
Worker->>WM : Result.retry / Result.failure / Result.success
opt Scheduled trigger
Worker->>Scheduler : rearmScheduled()
Scheduler->>WM : enqueueUniqueWork(next-scheduled)
end
```

**Diagram sources**
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [SyncScheduler.kt:42-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L141)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)

## Detailed Component Analysis

### Reconciliation Pattern and Duplicate Prevention
`SyncScheduler` is explicitly designed as the single owner of background sync scheduling. Its `reconcile()` method:

1. Cancels legacy unnamed work once using a persisted flag.
2. Reconciles cleanup independently of auto-update.
3. Cancels all sync work if auto-update is disabled.
4. Enqueues one periodic sync with `ExistingPeriodicWorkPolicy.UPDATE`, so changing the interval updates the existing schedule rather than stacking another.
5. Reconciles the daily scheduled occurrence by cancelling all scheduled-tagged work and arming the next one.

This design solves the historical problem where `BootReceiver` used plain `enqueue()`, creating unnamed repeating requests that could not be found or cancelled and stacked on every reboot.

```mermaid
flowchart TD
Start(["reconcile()"]) --> Legacy["cancelLegacyWorkOnce()"]
Legacy --> Cleanup["reconcineCleanup()"]
Cleanup --> AutoUpdate{"autoUpdateEnabled?"}
AutoUpdate --> |No| Cancel["Cancel periodic & scheduled work"]
AutoUpdate --> |Yes| Periodic["enqueueUniquePeriodicWork(UPDATE)"]
Periodic --> Scheduled["reconcileScheduled()"]
Scheduled --> End(["Converged schedule"])
Cancel --> End
```

**Diagram sources**
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [SyncScheduler.kt:110-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L141)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

### Trigger Types and Lifecycle
`SyncTrigger` defines five distinct reasons for a sync:

| Trigger | Meaning | Typical Owner |
|---|---|---|
| MANUAL | User pulled to refresh or tapped refresh | UI or foreground action |
| PERIODIC | Recurring background schedule | `SyncScheduler.periodicRequest()` |
| SCHEDULED | Optional once-a-day run at user-chosen time | `SyncScheduler.armNextScheduled()` |
| STARTUP | Update-on-start for first launch of process | Startup path |
| FEED_ADDED | First fetch for a newly added feed | `RssSyncWorker.createAddFeedRequest()` |

Each trigger is stored in WorkManager input data under the key `EXTRA_SYNC_TRIGGER`. The worker reads it safely; unknown or missing values fall back to `PERIODIC`, which is the safer default because background runs should not produce intrusive notifications.

```mermaid
classDiagram
class SyncTrigger {
<<enum>>
MANUAL
PERIODIC
SCHEDULED
STARTUP
FEED_ADDED
}
class RssSyncWorker {
+doWork() Result
+triggerOf(data) SyncTrigger
+createAddFeedRequest(feed, requestId) OneTimeWorkRequest
+enqueueNewFeed(context, feed, requestId) Operation
}
class SyncScheduler {
+trigger(trigger) UUID
+reconcile() void
+rearmScheduled() void
-oneTimeRequest(trigger) OneTimeWorkRequest
-inputData(trigger) Data
-workNameFor(trigger) String
-workTagFor(trigger) String
}
SyncScheduler --> SyncTrigger : "enqueues with"
RssSyncWorker --> SyncTrigger : "reads from input data"
```

**Diagram sources**
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [RssSyncWorker.kt:171-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L207)
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:225-242](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L225-L242)

**Section sources**
- [SyncTrigger.kt:1-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L1-L35)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)

### Interval Management
Interval handling has two layers:

1. **SettingsRepository.updateIntervalMillis**: Reads the stored interval string, converts it to milliseconds, and coerces it to at least `MIN_INTERVAL_MILLIS`.
2. **SyncScheduler.effectivePeriodicIntervalMillis**: Applies WorkManager’s own minimum periodic interval (`MIN_PERIODIC_INTERVAL_MILLIS = 15 minutes`) when building the periodic request.

This double-bound approach ensures both user-facing preferences and WorkManager constraints are respected. If a user selects an interval shorter than 15 minutes, the scheduler still honors the setting but enforces the system-level floor.

```mermaid
flowchart TD
ReadPref["Read update_interval from SharedPreferences"] --> Parse["Parse to Long or use default"]
Parse --> CoerceMin["CoerceAtLeast(MIN_INTERVAL_MILLIS)"]
CoerceMin --> Effective["effectivePeriodicIntervalMillis(requested)"]
Effective --> WorkManagerFloor["maxOf(requested, MIN_PERIODIC_INTERVAL_MILLIS)"]
WorkManagerFloor --> Build["Build PeriodicWorkRequest"]
```

**Diagram sources**
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SyncScheduler.kt:269-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L269-L270)
- [SyncScheduler.kt:257-260](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L260)

**Section sources**
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)
- [SyncScheduler.kt:269-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L269-L270)

### Network Constraints and Wi-Fi-Only Policy
Network enforcement is split between scheduling and execution:

- **Scheduling constraint**: When `wifiOnly` is enabled, WorkManager requires `UNMETERED` connectivity. This prevents WorkManager from waking the app on metered cellular networks.
- **Execution constraint**: `RssSyncService.syncAllFeeds` checks whether the device is actually on Wi-Fi. If Wi-Fi-only is enabled but the device is not on Wi-Fi, the run is deferred with `DeferredReason.WIFI_ONLY_RESTRICTED`.
- **Per-feed constraint**: Each feed can also have its own `wifiOnly` flag, causing that specific feed to be skipped when not on Wi-Fi.

This separation keeps WorkManager’s constraint honest about spending data while allowing the service to enforce the exact Wi-Fi transport policy described by the UI label.

```mermaid
flowchart TD
Request["Sync request created"] --> ScheduleConstraint["WorkManager constraint:<br/>CONNECTED or UNMETERED"]
ScheduleConstraint --> Execute["RssSyncService.syncAllFeeds"]
Execute --> GlobalWifi{"Global wifiOnly enabled?"}
GlobalWifi --> |No| PerFeedLoop["Iterate feeds"]
GlobalWifi --> |Yes| WifiCheck{"isWifiConnected?"}
WifiCheck --> |No| Defer["Defer: WIFI_ONLY_RESTRICTED"]
WifiCheck --> |Yes| PerFeedLoop
PerFeedLoop --> FeedWifi{"feed.wifiOnly?"}
FeedWifi --> |Yes| SkipFeed["Skip this feed"]
FeedWifi --> |No| Fetch["Fetch feed"]
```

**Diagram sources**
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)
- [RssSyncService.kt:57-61](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L57-L61)

**Section sources**
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [RssSyncService.kt:34-61](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L61)
- [RssSyncService.kt:198-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L198-L209)

### Scheduled Time Calculation
The scheduled sync is approximate, not an exact alarm. `nextScheduledDelayMillis`:

1. Creates a `Calendar` set to the current time.
2. Sets hour, minute, second, and millisecond to the target time.
3. If the target time has already passed today, adds one day.
4. Returns the delay in milliseconds until the next occurrence.

After a scheduled sync completes, `RssSyncWorker` calls `SyncScheduler.rearmScheduled()`, which arms the next occurrence. Because each occurrence is enqueued under a unique name containing its target instant, repeated arming collapses into one request via `ExistingWorkPolicy.KEEP`.

```mermaid
flowchart TD
Now["Current time"] --> Target["Set Calendar to hour:minute"]
Target --> Passed{"Target <= now?"}
Passed --> |Yes| NextDay["Add one day"]
Passed --> |No| KeepToday["Keep today"]
NextDay --> Delay["Compute delay in milliseconds"]
KeepToday --> Delay
Delay --> Enqueue["enqueueUniqueWork(name-instant, KEEP)"]
```

**Diagram sources**
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [RssSyncWorker.kt:59-65](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L65)

**Section sources**
- [SyncScheduler.kt:89-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L89-L101)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [RssSyncWorker.kt:59-65](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L65)

### Sync Request Creation, Tagging, and Lifecycle
Sync requests are created differently depending on their purpose:

| Request Type | Unique Name Strategy | Tags | Notes |
|---|---|---|---|
| Manual | `MANUAL_WORK_NAME` | `SYNC_WORK_TAG`, `MANUAL_WORK_TAG` | Replaced by `ExistingWorkPolicy.REPLACE` |
| Startup | `STARTUP_WORK_NAME` | `SYNC_WORK_TAG`, `STARTUP_WORK_TAG` | One-time startup sync |
| Scheduled | `SCHEDULED_WORK_NAME-${targetInstant}` | `SYNC_WORK_TAG`, `SCHEDULED_WORK_TAG` | Occurrence-specific name |
| Periodic | `PERIODIC_WORK_NAME` | `SYNC_WORK_TAG`, `PERIODIC_WORK_TAG` | Reuses same name with `UPDATE` |
| Feed Added | `ADD_FEED_WORK_NAME_PREFIX + requestId` | `SYNC_WORK_TAG`, `ADD_FEED_WORK_TAG` | Uses `ExistingWorkPolicy.KEEP` |

The lifecycle is:

1. A caller creates a request with a trigger and tags.
2. WorkManager assigns a stable ID.
3. `RssSyncWorker.doWork()` reads the trigger and executes either one-feed or all-feeds sync.
4. `RssSyncService` returns a `SyncResult`.
5. `RssSyncWorker.verdictFor` maps the result to retry, failure, or success.
6. For scheduled triggers, the worker re-arms the next occurrence.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
Caller->>Scheduler : trigger(trigger)
Scheduler->>Scheduler : oneTimeRequest(trigger)
Scheduler->>WM : enqueueUniqueWork(uniqueName, REPLACE)
WM->>Worker : doWork()
Worker->>Service : syncAllFeeds(trigger)
Service-->>Worker : SyncResult
Worker->>Worker : verdictFor(result)
Worker->>WM : Result.retry / Result.failure / Result.success
opt trigger == SCHEDULED
Worker->>Scheduler : rearmScheduled()
Scheduler->>WM : enqueueUniqueWork(next-occurrence, KEEP)
end
```

**Diagram sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:203-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L203-L210)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncWorker.kt:90-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L94)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

**Section sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:228-242](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L228-L242)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

### Conflict Resolution
Conflict resolution is handled through WorkManager’s unique names and policies:

- **Duplicate periodic syncs**: Prevented by using `PERIODIC_WORK_NAME` with `ExistingPeriodicWorkPolicy.UPDATE`.
- **Duplicate scheduled occurrences**: Prevented by cancelling all work tagged `SCHEDULED_WORK_TAG` before arming the next occurrence.
- **Manual refresh duplicates**: Prevented by replacing any pending manual request with `ExistingWorkPolicy.REPLACE`.
- **Add-feed duplicates**: Prevented by using a unique name derived from the operation ID and `ExistingWorkPolicy.KEEP`.
- **Legacy unnamed work**: Cleared once via `cancelAllWork()` behind a persisted flag.

```mermaid
flowchart TD
NewRequest["New sync request"] --> CheckType{"Request type"}
CheckType --> |Periodic| Update["ExistingPeriodicWorkPolicy.UPDATE"]
CheckType --> |Manual| Replace["ExistingWorkPolicy.REPLACE"]
CheckType --> |Scheduled| CancelTag["cancelAllWorkByTag(SCHEDULED_WORK_TAG)"]
CheckType --> |AddFeed| KeepId["ExistingWorkPolicy.KEEP + unique requestId"]
Update --> Enqueue["enqueueUniqueWork"]
Replace --> Enqueue
CancelTag --> Enqueue
KeepId --> Enqueue
```

**Diagram sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncScheduler.kt:81-86](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L81-L86)
- [SyncScheduler.kt:110-113](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L113)
- [RssSyncWorker.kt:200-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L200-L207)

**Section sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncScheduler.kt:81-86](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L81-L86)
- [SyncScheduler.kt:110-113](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L113)
- [RssSyncWorker.kt:200-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L200-L207)

### Schedule Persistence Across App Restarts
Persistence is achieved through WorkManager’s durable scheduling plus application entry points:

- **WorkManager**: Owns periodic and one-time requests across process lifecycles.
- **BootReceiver**: Calls `SyncScheduler.reconcile()` on `ACTION_BOOT_COMPLETED`, ensuring post-boot settings are applied without stacking schedules.
- **Launch reconciliation**: `reconcileOnLaunch()` uses an `AtomicBoolean` to ensure reconciliation runs only once per process, avoiding redundant preference reads and WorkManager calls on rotation.
- **Legacy migration flag**: `isWorkScheduleReconciled` ensures broad cancellation of old unnamed work runs only once per install.

```mermaid
stateDiagram-v2
[*] --> Installed
Installed --> Reconciled : "First reconcile()"
Reconculed --> Running : "WorkManager executes"
Running --> Completed : "Success/Failure"
Completed --> Reconciled : "rearmScheduled() or settings change"
Reconciled --> Reconciled : "reconcile() converges"
```

**Diagram sources**
- [BootReceiver.kt:14-18](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L18)
- [SyncScheduler.kt:73-76](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L73-L76)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)
- [RssSyncWorker.kt:59-65](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L65)

**Section sources**
- [BootReceiver.kt:8-18](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L18)
- [SyncScheduler.kt:67-76](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L67-L76)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)
- [RssSyncWorker.kt:59-65](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L65)

### Performance Optimization Techniques
Key optimizations include:

- **Conditional requests**: `RssSyncService` seeds ETag and Last-Modified validators so unchanged documents return 304 responses without downloading full bodies.
- **Backoff strategy**: Sync requests use exponential backoff with a 10-minute base delay, preventing rapid retry storms.
- **Minimum interval enforcement**: Both `SettingsRepository` and `SyncScheduler` enforce lower bounds to avoid excessive polling.
- **One-time launch reconciliation**: `AtomicBoolean` prevents repeated reconciliation during activity rotations.
- **Independent cleanup schedule**: Cache cleanup is reconciled separately from auto-update so storage trimming continues even when background sync is disabled.
- **Deferred runs instead of retries**: Network policy deferrals return success with a deferred reason, avoiding infinite retry loops when the device is not on Wi-Fi.
- **Batch result classification**: `SyncResult` separates transient and permanent failures so WorkManager can retry only what might recover.

**Section sources**
- [RssSyncService.kt:92-105](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L92-L105)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SyncScheduler.kt:67-76](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L67-L76)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

## Dependency Analysis
The sync subsystem has clear directional dependencies:

- `SettingsFragment` depends on `SyncScheduler` and `SettingsRepository`.
- `SyncScheduler` depends on `SettingsRepository`, `WorkManager`, `RssSyncWorker`, and `CleanupWorker`.
- `RssSyncWorker` depends on `RssSyncService`, `NotificationService`, and `SyncScheduler`.
- `RssSyncService` depends on `NewsRepository`, `SettingsRepository`, and Android connectivity APIs.
- `BootReceiver` depends only on `SyncScheduler`.

```mermaid
graph LR
SettingsFragment --> SyncScheduler
SettingsFragment --> SettingsRepository
BootReceiver --> SyncScheduler
SyncScheduler --> SettingsRepository
SyncScheduler --> RssSyncWorker
SyncScheduler --> CleanupWorker
RssSyncWorker --> RssSyncService
RssSyncWorker --> NotificationService
RssSyncWorker --> SyncScheduler
RssSyncService --> NewsRepository
RssSyncService --> SettingsRepository
```

**Diagram sources**
- [SettingsFragment.kt:27-31](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L27-L31)
- [BootReceiver.kt:6-7](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L6-L7)
- [SyncScheduler.kt:17-20](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L17-L20)
- [RssSyncWorker.kt:16-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L16-L21)
- [RssSyncService.kt:8-12](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L8-L12)

**Section sources**
- [SettingsFragment.kt:27-31](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L27-L31)
- [BootReceiver.kt:6-7](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L6-L7)
- [SyncScheduler.kt:17-20](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L17-L20)
- [RssSyncWorker.kt:16-21](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L16-L21)
- [RssSyncService.kt:8-12](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L8-L12)

## Performance Considerations
- Prefer conditional HTTP requests to reduce bandwidth and parsing overhead.
- Use WorkManager’s built-in backoff and constraints rather than custom timers.
- Avoid repeated preference reads by reconciling once per process.
- Keep cleanup independent from sync to prevent storage growth when sync is disabled.
- Classify failures precisely so transient errors can retry while permanent errors stop retrying.
- Defer runs based on network policy instead of failing them repeatedly.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Multiple periodic syncs running | Legacy unnamed work or missing reconciliation | Ensure `reconcile()` is called on boot and preference changes |
| Scheduled sync fires only once | Missing re-arm after completion | Verify `rearmScheduled()` is called for `SyncTrigger.SCHEDULED` |
| Sync never runs on cellular | Wi-Fi-only setting or `UNMETERED` constraint | Disable Wi-Fi-only or connect to Wi-Fi |
| Sync retries forever | Permanent failure classified as transient | Check `FeedSyncFailure.Kind` classification in `RssSyncService` |
| Cleanup deletes unexpected articles | Preference changed after request was enqueued | Cleanup re-reads settings at runtime |
| No network check crashes on old devices | Using modern API on pre-API 23 | Use compatibility branches in `isNetworkAvailable` and `isWifiConnected` |

**Section sources**
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)
- [RssSyncWorker.kt:59-65](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L65)
- [SyncScheduler.kt:212-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L212-L223)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)

## Conclusion
NewsReader’s sync scheduling is built around a single reconciliation point that eliminates duplicate schedules, respects user preferences, and persists correctly across restarts. The trigger system cleanly separates user-initiated, periodic, scheduled, startup, and add-feed operations. Network constraints are enforced both at the WorkManager level and in the service layer, while scheduled times are approximate and resilient to device reboots. Failure classification, backoff, conditional requests, and independent cleanup together provide a robust, efficient, and maintainable background sync system.

[No sources needed since this section summarizes without analyzing specific files]