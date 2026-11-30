# Sync Triggers

<cite>
**Referenced Files in This Document**
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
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
This document explains the sync trigger system used by NewsReader to distinguish why a feed synchronization run was requested, how that reason travels through WorkManager, and how it influences worker behavior, scheduling, and user-visible notifications.

The trigger model is centered on an enum with five values: `MANUAL`, `STARTUP`, `SCHEDULED`, `PERIODIC`, and `FEED_ADDED`. Each value represents a distinct origin for a sync request. The trigger is attached to every enqueued work request as input data, read back by the sync worker, carried into the sync result, and later consulted by notification logic.

## Project Structure
The sync trigger system spans three layers:

- **Service layer**: defines the trigger enum and carries it through sync results.
- **Work layer**: creates WorkManager requests tagged and named per trigger type.
- **Worker layer**: reads the trigger from input data, executes syncs, and re-arms scheduled runs.

```mermaid
graph TB
UI["MainActivity<br/>User actions"] --> Scheduler["SyncScheduler<br/>Creates WorkManager requests"]
Scheduler --> Worker["RssSyncWorker<br/>Executes sync runs"]
Worker --> Service["RssSyncService<br/>Fetches feeds"]
Service --> Result["SyncResult<br/>Carries trigger"]
Worker --> Notification["NotificationService<br/>Decides visibility"]
```

**Diagram sources**
- [MainActivity.kt:80-90](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L80-L90)
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L25)
- [NotificationService.kt:40-55](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L40-L55)

**Section sources**
- [SyncTrigger.kt:1-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L1-L35)
- [SyncScheduler.kt:26-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L87)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [SyncResult.kt:1-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L1-L25)

## Core Components
The core components are:

| Component | Responsibility | Trigger Role |
|---|---|---|
| `SyncTrigger` | Enumerates why a sync run was requested | Defines the trigger types and the input-data key used to pass them |
| `SyncScheduler` | Owns background scheduling and one-off sync requests | Creates WorkManager requests with the correct trigger, unique name, and tag |
| `RssSyncWorker` | Executes a single sync run via WorkManager | Reads the trigger, routes to single-feed or all-feeds sync, and re-arms daily schedules |
| `RssSyncService` | Performs actual feed fetching and persistence | Accepts the trigger so the resulting `SyncResult` records why the run happened |
| `SyncResult` | Summarizes what a sync run achieved | Carries the trigger alongside inserted articles, failures, and deferred reasons |
| `NotificationService` | Decides whether to show a sync notification | Uses the trigger to suppress notifications for interactive or first-run scenarios |

**Section sources**
- [SyncTrigger.kt:3-34](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L34)
- [SyncScheduler.kt:26-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L87)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L25)
- [NotificationService.kt:40-55](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L40-L55)

## Architecture Overview
The trigger lifecycle has four stages: creation, enqueueing, execution, and consumption.

```mermaid
sequenceDiagram
participant UI as "UI Layer"
participant Scheduler as "SyncScheduler"
participant WorkManager as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Result as "SyncResult"
participant Notification as "NotificationService"
UI->>Scheduler : "trigger(trigger)"
Scheduler->>Scheduler : "build OneTimeWorkRequest"
Scheduler->>WorkManager : "enqueueUniqueWork(name, policy, request)"
WorkManager-->>Worker : "execute doWork()"
Worker->>Worker : "read trigger from inputData"
Worker->>Service : "syncAllFeeds(context, repository, trigger)"
Service-->>Worker : "SyncResult with trigger"
Worker->>Notification : "showSyncNotification(result)"
Notification->>Notification : "check trigger for visibility"
```

**Diagram sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:203-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L203-L210)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncWorker.kt:90-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L25)
- [NotificationService.kt:40-55](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L40-L55)

## Detailed Component Analysis

### Trigger Types and Use Cases

| Trigger Type | Meaning | Typical Origin | Effect on Sync Behavior |
|---|---|---|---|
| `MANUAL` | The user explicitly asked for a refresh | Pull-to-refresh or overflow menu action | Runs immediately; currently treated as interactive and suppressed from automatic notifications |
| `STARTUP` | The app launched and should update once | First foreground launch reconciliation | Enqueued as a one-time startup request; not yet consumed differently by the worker itself |
| `SCHEDULED` | A user-selected approximate daily time fired | Daily scheduled WorkManager job | After completion, the worker re-arms the next occurrence; can produce visible notifications when new content exists |
| `PERIODIC` | The recurring background schedule fired | Periodic WorkManager job | Default fallback for missing or invalid triggers; generally quiet background behavior |
| `FEED_ADDED` | A newly added feed is being fetched for the first time | Unique add-feed work request | Ensures the initial import path carries a clear origin; currently suppressed from automatic notifications |

**Section sources**
- [SyncTrigger.kt:3-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L3-L31)
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)
- [MainActivity.kt:80-90](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L80-L90)

### How Triggers Are Created

Triggers are created at the point where a sync request originates:

- **Manual trigger**: Used when the UI directly invokes a sync operation.
- **Startup trigger**: Enqueued during process launch reconciliation.
- **Scheduled trigger**: Created by the scheduler’s daily arm logic.
- **Periodic trigger**: Attached to the recurring background sync request.
- **Feed-added trigger**: Attached to the unique work request created when a feed is added.

```mermaid
flowchart TD
Start(["Sync Request Origin"]) --> Manual{"Is this a manual refresh?"}
Manual --> |Yes| CreateManual["Create MANUAL trigger"]
Manual --> |No| Startup{"Is this process startup?"}
Startup --> |Yes| CreateStartup["Create STARTUP trigger"]
Startup --> |No| Scheduled{"Is this a daily scheduled run?"}
Scheduled --> |Yes| CreateScheduled["Create SCHEDULED trigger"]
Scheduled --> |No| Periodic{"Is this the periodic background schedule?"}
Periodic --> |Yes| CreatePeriodic["Create PERIODIC trigger"]
Periodic --> |No| FeedAdded{"Is this a newly added feed?"}
FeedAdded --> |Yes| CreateFeedAdded["Create FEED_ADDED trigger"]
FeedAdded --> |No| Fallback["Use PERIODIC fallback"]
```

**Diagram sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:193-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L193-L210)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)
- [MainActivity.kt:80-90](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L80-L90)

**Section sources**
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:193-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L193-L210)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)
- [MainActivity.kt:80-90](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L80-L90)

### How Triggers Pass Through the Work Pipeline

Every WorkManager request carries the trigger as string input data under a shared key. The worker then converts that string back into the typed enum. If the value is missing or unrecognizable, the worker falls back to `PERIODIC` rather than failing the entire sync run.

```mermaid
flowchart TD
Enqueue["SyncScheduler.enqeueuUniqueWork"] --> InputData["Set EXTRA_SYNC_TRIGGER = trigger.name"]
InputData --> WorkManager["WorkManager stores Data"]
WorkManager --> Execute["RssSyncWorker.doWork()"]
Execute --> ReadTrigger["triggerOf(inputData)"]
ReadTrigger --> Valid{"Valid SyncTrigger?"}
Valid --> |Yes| UseTrigger["Use parsed trigger"]
Valid --> |No| Fallback["Fallback to PERIODIC"]
UseTrigger --> RunSync["Run sync with trigger"]
Fallback --> RunSync
```

**Diagram sources**
- [SyncScheduler.kt:225-226](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L225-L226)
- [SyncTrigger.kt:33-34](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L33-L34)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)

**Section sources**
- [SyncScheduler.kt:225-226](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L225-L226)
- [SyncTrigger.kt:33-34](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L33-L34)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)

### How the Sync Worker Handles Triggers

The worker performs these trigger-related responsibilities:

1. **Read the trigger** from input data using a safe parser.
2. **Route the sync** to either a single feed or all feeds.
3. **Pass the trigger** into the service call and result.
4. **Re-arm the daily scheduled run** after a `SCHEDULED` run completes.
5. **Map sync outcomes** to WorkManager retry/failure/success decisions.

```mermaid
sequenceDiagram
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Repo as "NewsRepository"
participant Service as "RssSyncService"
participant Notif as "NotificationService"
WM->>Worker : "doWork()"
Worker->>Worker : "triggerOf(inputData)"
alt "Single feed add"
Worker->>Repo : "insertFeedForAddRequest(feed)"
Worker->>Service : "syncFeed(feed, repository, context)"
else "All feeds"
Worker->>Service : "syncAllFeeds(context, repository, trigger)"
end
Service-->>Worker : "SyncResult(trigger, ...)"
Worker->>Notif : "showSyncNotification(result)"
opt "Scheduled run completed"
Worker->>WM : "rearmScheduled()"
end
```

**Diagram sources**
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncWorker.kt:68-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L68-L94)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)

**Section sources**
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)
- [RssSyncWorker.kt:68-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L68-L94)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)

### Relationship Between Triggers and Work Requests

Each trigger maps to a specific WorkManager unique name and tag. This mapping lets the scheduler replace or cancel requests without accidentally removing unrelated jobs.

| Trigger | Unique Name Pattern | Tag | Policy |
|---|---|---|---|
| `MANUAL` | Fixed manual name | `feed-sync-manual` | Replace existing manual request |
| `STARTUP` | Fixed startup name | `feed-sync-startup` | Replace existing startup request |
| `SCHEDULED` | Fixed scheduled name | `feed-sync-scheduled` | One-time occurrence; successor armed by worker |
| `PERIODIC` | Fixed periodic name | `feed-sync-periodic` | Recurring background job |
| `FEED_ADDED` | Prefix plus operation ID | `add_feed` | Unique per add operation |

```mermaid
classDiagram
class SyncTrigger {
+MANUAL
+PERIODIC
+SCHEDULED
+STARTUP
+FEED_ADDED
}
class SyncScheduler {
+reconcile()
+trigger(trigger)
+rearmScheduled()
-workNameFor(trigger)
-workTagFor(trigger)
}
class RssSyncWorker {
+doWork()
+createAddFeedRequest(feed, requestId)
+enqueueNewFeed(context, feed, requestId)
-triggerOf(data)
}
SyncScheduler --> SyncTrigger : "maps names/tags"
RssSyncWorker --> SyncTrigger : "reads from input data"
```

**Diagram sources**
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)
- [SyncScheduler.kt:228-242](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L228-L242)
- [SyncScheduler.kt:244-255](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L244-L255)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)

**Section sources**
- [SyncScheduler.kt:228-242](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L228-L242)
- [SyncScheduler.kt:244-255](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L244-L255)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)

### Trigger Validation and Error Handling

Trigger validation is intentionally lenient:

- If the input data lacks the trigger key, the worker assumes `PERIODIC`.
- If the stored trigger name cannot be parsed into the enum, the worker also assumes `PERIODIC`.
- This design prevents a corrupted or legacy work request from crashing the sync pipeline.
- The fallback is conservative: treating an unknown trigger as background avoids accidentally surfacing a background run as a user-initiated refresh.

Error handling around triggers is therefore less about rejecting bad input and more about preserving reliable execution. Real feed errors are handled separately through `FeedSyncFailure.Kind.TRANSIENT` versus `PERMANENT`, which determines whether WorkManager retries or stops.

```mermaid
flowchart TD
Entry(["Worker receives inputData"]) --> HasKey{"Has EXTRA_SYNC_TRIGGER?"}
HasKey --> |No| FallbackPeriodic["Use PERIODIC"]
HasKey --> |Yes| Parse["Parse string to SyncTrigger"]
Parse --> Parsed{"Parse succeeded?"}
Parsed --> |Yes| UseParsed["Use parsed trigger"]
Parsed --> |No| FallbackPeriodic
UseParsed --> Continue["Continue sync"]
FallbackPeriodic --> Continue
```

**Diagram sources**
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)

**Section sources**
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [RssSyncWorker.kt:96-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L96-L105)
- [SyncResult.kt:71-83](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L71-L83)

### Integration With the Overall Scheduling System

The scheduler owns all scheduling decisions:

- It reconciles cleanup and auto-update settings.
- It cancels legacy unnamed work once.
- It enqueues the periodic background job with `PERIODIC`.
- It arms one-time scheduled jobs with `SCHEDULED`.
- It replaces one-off manual and startup jobs with `ExistingWorkPolicy.REPLACE`.
- It uses unique names and tags to avoid stacking duplicate requests.

The worker integrates back into scheduling only for the daily scheduled run: after a `SCHEDULED` run finishes, it asks the scheduler to arm the next occurrence. This keeps the daily schedule durable across reboots even though WorkManager does not provide a built-in “daily at clock time” primitive.

```mermaid
flowchart TD
Reconcile["SyncScheduler.reconcile()"] --> Cleanup["reconcileCleanup()"]
Reconcule --> AutoUpdateCheck{"autoUpdateEnabled?"}
AutoUpdateCheck --> |No| Cancel["Cancel periodic and scheduled work"]
AutoUpdateCheck --> |Yes| Periodic["Enqueue PERIODIC work"]
Periodic --> Scheduled["reconcileScheduled()"]
Scheduled --> ArmNext["Arm next SCHEDULED occurrence"]
ArmNext --> WorkerDone["Worker finishes SCHEDULED run"]
WorkerDone --> ReArm["Worker calls rearmScheduled()"]
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:98-113](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L113)
- [SyncScheduler.kt:193-201](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L193-L201)
- [RssSyncWorker.kt:59-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L64)

**Section sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:98-113](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L113)
- [SyncScheduler.kt:193-201](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L193-L201)
- [RssSyncWorker.kt:59-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L64)

### Trigger Influence on Notifications

The trigger is primarily a signal for downstream consumers. Currently, the most visible consumer is notification delivery:

- `MANUAL` and `FEED_ADDED` are treated as interactive or first-run contexts and are suppressed from automatic notifications.
- Deferred runs are also suppressed because they did not actually fetch anything.
- Other triggers, such as `PERIODIC` and `SCHEDULED`, can produce notifications when there is meaningful new content.

This separation allows future notification work to distinguish between a user watching a refresh and a background run that woke the device.

```mermaid
flowchart TD
Result["SyncResult with trigger"] --> CheckManual{"trigger == MANUAL or FEED_ADDED?"}
CheckManual --> |Yes| Suppress["Suppress automatic notification"]
CheckManual --> |No| CheckDeferred{"wasDeferred?"}
CheckDeferred --> |Yes| Suppress
CheckDeferred --> |No| Deliver["Deliver eligible notification"]
```

**Diagram sources**
- [NotificationService.kt:40-55](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L40-L55)
- [SyncResult.kt:11-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L25)

**Section sources**
- [NotificationService.kt:40-55](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L40-L55)
- [SyncResult.kt:11-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L25)

## Dependency Analysis

The dependency direction is intentionally one-way:

- The service layer owns `SyncTrigger`.
- The work layer depends on the service layer to attach triggers to requests.
- The worker depends on both the service layer and the work layer.
- The UI layer depends on the scheduler and service layer.

```mermaid
graph LR
Service["service package<br/>SyncTrigger, SyncResult, RssSyncService"] --> Work["work package<br/>SyncScheduler"]
Service --> Worker["service package<br/>RssSyncWorker"]
Work --> Worker
UI["ui package<br/>MainActivity"] --> Work
UI --> Service
Worker --> Notification["service package<br/>NotificationService"]
```

**Diagram sources**
- [SyncTrigger.kt:1-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L1-L35)
- [SyncResult.kt:1-25](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L1-L25)
- [RssSyncService.kt:1-20](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L1-L20)
- [SyncScheduler.kt:1-21](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L1-L21)
- [RssSyncWorker.kt:1-25](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L1-L25)
- [MainActivity.kt:80-90](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L80-L90)
- [NotificationService.kt:40-55](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L40-L55)

**Section sources**
- [SyncTrigger.kt:1-35](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L1-L35)
- [SyncScheduler.kt:1-21](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L1-L21)
- [RssSyncWorker.kt:1-25](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L1-L25)
- [MainActivity.kt:80-90](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L80-L90)

## Performance Considerations

- **Trigger parsing is cheap**: reading a string from WorkManager input data and falling back to `PERIODIC` is low cost and avoids crashes on malformed data.
- **Unique names prevent duplication**: each trigger maps to a stable name, reducing redundant WorkManager requests.
- **Backoff is applied consistently**: periodic, scheduled, and one-time requests use exponential backoff, protecting against repeated network storms.
- **Daily scheduling is approximate**: the scheduled trigger is designed to fire around a chosen time, not at an exact millisecond, respecting system battery optimizations.
- **Network constraints are split**: broad connectivity checks happen at the scheduler level, while Wi-Fi-only enforcement happens at the service level.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely Cause | Recommended Check |
|---|---|---|
| Background sync never fires | Auto-update disabled or interval too short | Verify `autoUpdateEnabled` and periodic interval minimum |
| Daily sync fires only once | Scheduled successor not re-armed | Confirm the worker re-arms after a `SCHEDULED` run |
| Unknown trigger causes background behavior | Missing or invalid trigger in input data | Inspect stored WorkManager request data |
| Manual refresh produces no notification | Manual trigger suppresses automatic notifications | Treat this as expected behavior for interactive runs |
| Newly added feed does not sync | Add-feed request not enqueued or network constraint failed | Check unique add-feed request and connected network |
| Retry loop on a broken URL | Feed marked as transient failure | Inspect `FeedSyncFailure.Kind` and fix the URL |

**Section sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [RssSyncWorker.kt:59-64](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L64)
- [RssSyncWorker.kt:117-129](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L117-L129)
- [RssSyncWorker.kt:171-198](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L198)
- [SyncResult.kt:71-83](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L71-L83)

## Conclusion

The sync trigger system in NewsReader is a small but important abstraction. It answers the question “why did this sync run start?” and carries that answer through WorkManager, the worker, the service, and the notification layer.

The five trigger types cover the main origins of sync activity:

- `MANUAL` for explicit user refreshes.
- `STARTUP` for first-launch updates.
- `SCHEDULED` for approximate daily runs.
- `PERIODIC` for recurring background sync.
- `FEED_ADDED` for initial fetches of newly added feeds.

The system prioritizes reliability over strict validation: unknown triggers fall back to background behavior, unique names prevent schedule duplication, and the worker re-arms daily schedules after completion. Future notification and analytics features can rely on the trigger to distinguish user-driven syncs from system-driven ones without guessing the caller’s intent.

[No sources needed since this section summarizes without analyzing specific files]