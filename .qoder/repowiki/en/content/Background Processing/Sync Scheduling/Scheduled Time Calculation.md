# Scheduled Time Calculation

<cite>
**Referenced Files in This Document**
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncSchedulerTest.kt](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt)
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
This document explains the scheduled time calculation logic that determines when daily sync tasks should run. It focuses on:
- The `nextScheduledDelayMillis` function and how it computes delay until a target clock time.
- How device timezone is handled through local calendar arithmetic.
- The approximate scheduling approach using WorkManager’s flex window and battery optimizations.
- The rearm mechanism that maintains daily schedules across app restarts and process lifetimes.
- Edge cases such as midnight crossings and already-passed targets.
- The relationship between scheduled and periodic sync modes.

## Project Structure
The scheduling logic lives in the work layer, while the worker executes the actual sync and triggers the next scheduled occurrence.

```mermaid
graph TB
Settings["Settings Repository<br/>autoUpdateEnabled, scheduledHour, scheduledMinute"] --> Scheduler["SyncScheduler"]
Scheduler --> WorkManager["WorkManager"]
WorkManager --> Periodic["Periodic Sync Request"]
WorkManager --> OneTime["One-Time Scheduled Request"]
OneTime --> Worker["RssSyncWorker"]
Worker --> Scheduler
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [RssSyncWorker.kt:36-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L36-L66)

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [RssSyncWorker.kt:27-35](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L35)

## Core Components
- `SyncScheduler`: Central owner of all background sync scheduling decisions. It reconciles periodic and scheduled requests with current settings, cancels legacy work once, and arms one-time scheduled runs at an approximate daily clock time.
- `RssSyncWorker`: Executes the sync and, when triggered by a scheduled run, calls back into `SyncScheduler.rearmScheduled()` to arm the next occurrence.
- Tests in `SyncSchedulerTest`: Validate behavior including delay rollover, rearming, uniqueness, and separation between scheduled and periodic modes.

Key responsibilities:
- Compute the delay until the next user-selected hour and minute.
- Enqueue a unique one-time request for that delay.
- Keep exactly one periodic request alive for general background sync.
- Ensure scheduled runs do not stack or interfere with periodic runs.

**Section sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [RssSyncWorker.kt:59-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L66)

## Architecture Overview
The system uses two complementary scheduling strategies:
- Periodic sync: A recurring WorkManager request with a minimum 15-minute interval floor.
- Scheduled sync: A one-time request set to fire around a specific local clock time each day.

```mermaid
sequenceDiagram
participant App as "App"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
App->>Scheduler : reconcile()
Scheduler->>WM : enqueueUniquePeriodicWork(periodicRequest())
Scheduler->>WM : cancelAllWorkByTag(SCHEDULED_WORK_TAG)
Scheduler->>Scheduler : armNextScheduled()
Scheduler->>Scheduler : nextScheduledDelayMillis(hour, minute, now)
Scheduler->>WM : enqueueUniqueWork(scheduledRequest(delay))
WM-->>Worker : execute scheduled run
Worker->>Scheduler : rearmScheduled()
Scheduler->>WM : enqueueUniqueWork(next scheduled occurrence)
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:110-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L134)
- [RssSyncWorker.kt:59-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L66)

## Detailed Component Analysis

### nextScheduledDelayMillis: Computing Delay Until Target Clock Time
`nextScheduledDelayMillis` calculates the number of milliseconds until the next occurrence of a given hour and minute in the device’s local time zone.

Algorithm overview:
1. Create a local `Calendar` instance from the current time.
2. Replace its hour, minute, second, and millisecond fields with the target values.
3. If the resulting target time is not strictly after the current time, add one day.
4. Return the difference between the adjusted target and the current time.

```mermaid
flowchart TD
Start(["Function Entry"]) --> BuildTarget["Build target time from nowMillis<br/>set HOUR_OF_DAY, MINUTE, SECOND=0, MILLISECOND=0"]
BuildTarget --> CheckPassed{"target <= nowMillis?"}
CheckPassed --> |Yes| AddDay["Add one day to target"]
CheckPassed --> |No| KeepTarget["Keep target as-is"]
AddDay --> ComputeDelay["Compute delay = target - nowMillis"]
KeepTarget --> ComputeDelay
ComputeDelay --> End(["Return delay"])
```

**Diagram sources**
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)

Important behaviors:
- Uses the device’s local time zone via `Calendar.getInstance()`.
- Rounds down to the nearest minute by zeroing seconds and milliseconds.
- Does not fire immediately if the target has already passed today; instead, it waits a full day.
- Produces an approximate delay because WorkManager applies its own flex window and defers based on battery optimization.

Examples validated by tests:
- From 23:00 to 03:30 yields approximately 4 hours and 30 minutes.
- If the target time has just passed, the delay equals one full day.

**Section sources**
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [SyncSchedulerTest.kt:278-294](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L278-L294)

### Timezone Handling
The implementation relies on the device’s default time zone:
- `Calendar.getInstance()` picks up the current system time zone.
- All calculations are performed in local wall-clock time rather than UTC.
- DST transitions are implicitly handled by the calendar arithmetic; however, the test suite avoids DST-sensitive assertions by using January dates.

Implications:
- Users changing their device time zone will see the next scheduled run computed against the new local time.
- The schedule is approximate anyway due to WorkManager’s flexibility, so exact precision is not guaranteed.

**Section sources**
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [SyncSchedulerTest.kt:278-294](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L278-L294)

### Approximate Scheduling With WorkManager Flex Window
The scheduled run is intentionally approximate:
- It is implemented as a one-time request with `setInitialDelay`.
- WorkManager may defer execution based on battery optimizations and its internal flex window.
- The comment explicitly states this is “around” the chosen time, not an alarm-like guarantee.

```mermaid
flowchart TD
UserSet["User sets scheduled hour/minute"] --> Reconcile["reconcile()"]
Reconcile --> Arm["armNextScheduled()"]
Arm --> Delay["nextScheduledDelayMillis(...)"]
Delay --> Enqueue["enqueueUniqueWork(scheduledRequest(delay))"]
Enqueue --> WMFlex["WorkManager flex window + battery optimizations"]
WMFlex --> Execute["RssSyncWorker executes"]
```

**Diagram sources**
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [SyncScheduler.kt:193-201](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L193-L201)

**Section sources**
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [SyncScheduler.kt:193-201](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L193-L201)

### Rearm Mechanism for Daily Schedules Across Restarts
Because WorkManager does not provide a durable “daily at a clock time” primitive, each scheduled occurrence arms its successor:
- After a scheduled run finishes successfully, `RssSyncWorker` calls `SyncScheduler.rearmScheduled()`.
- `rearmScheduled()` checks whether auto-update is enabled and a scheduled time is set before arming.
- Each occurrence is enqueued under a unique name that includes the target instant, preventing duplicate occurrences and allowing cancellation by tag.

```mermaid
sequenceDiagram
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Scheduler as "SyncScheduler"
WM->>Worker : Run scheduled occurrence
Worker->>Scheduler : rearmScheduled()
Scheduler->>Scheduler : check autoUpdateEnabled && scheduledTimeSet
Scheduler->>Scheduler : armNextScheduled()
Scheduler->>Scheduler : nextScheduledDelayMillis(...)
Scheduler->>WM : enqueueUniqueWork("scheduled-{target-instant}")
```

**Diagram sources**
- [RssSyncWorker.kt:59-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L66)
- [SyncScheduler.kt:98-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L101)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)

Edge cases covered by tests:
- Calling `rearmScheduled()` twice for the same occurrence leaves exactly one request.
- After the last occurrence is consumed, rearming arms the next run.
- When auto-update is disabled, rearming does nothing.
- Only scheduled-triggered runs arm successors; manual runs do not.

**Section sources**
- [SyncScheduler.kt:89-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L89-L101)
- [SyncScheduler.kt:110-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L134)
- [RssSyncWorker.kt:59-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L66)
- [SyncSchedulerTest.kt:189-276](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L189-L276)

### Relationship Between Scheduled and Periodic Sync Modes
- Periodic mode: A single recurring request with a clamped minimum interval of 15 minutes. Changing the interval updates the existing request without restarting the current delay.
- Scheduled mode: A separate one-time request targeting a specific local clock time. It coexists with periodic mode and is independent of it.
- Disabling auto-update cancels the periodic request and prevents rearming scheduled runs.
- Clearing the scheduled time cancels only the scheduled request, leaving periodic mode intact.

```mermaid
graph LR
AutoUpdate["Auto Update Enabled?"] --> |No| CancelPeriodic["Cancel Periodic Work"]
AutoUpdate --> |Yes| Periodic["Enqueue Unique Periodic Work"]
AutoUpdate --> |Yes| MaybeScheduled["If Scheduled Time Set"]
MaybeScheduled --> Schedule["Arm Next Scheduled Occurrence"]
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:110-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L134)

**Section sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)
- [SyncSchedulerTest.kt:165-187](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L165-L187)
- [SyncSchedulerTest.kt:144-163](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L144-L163)

### Edge Cases and Scenarios

#### Midnight Crossings
When the target time is earlier in the day than the current time, the delay rolls over to the next day. For example, setting the target to 03:30 when it is currently 23:00 results in a delay of roughly 4 hours and 30 minutes.

**Section sources**
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [SyncSchedulerTest.kt:278-294](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L278-L294)

#### Already-Passed Target Today
If the target time has already passed today, the scheduler waits a full day rather than firing immediately. This avoids accidental immediate rescheduling.

**Section sources**
- [SyncScheduler.kt:272-290](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L272-L290)
- [SyncSchedulerTest.kt:278-294](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L278-L294)

#### Duplicate Rearming
Calling `rearmScheduled()` multiple times for the same target instant collapses to a single request due to the occurrence-specific unique name.

**Section sources**
- [SyncScheduler.kt:118-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L118-L134)
- [SyncSchedulerTest.kt:205-216](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L205-L216)

#### Manual Runs Do Not Arm Scheduled Occurrences
Only runs triggered by `SyncTrigger.SCHEDULED` arm the next scheduled occurrence. Manual triggers remain one-off and do not affect the daily schedule.

**Section sources**
- [RssSyncWorker.kt:59-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L66)
- [SyncSchedulerTest.kt:265-276](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L265-L276)

## Dependency Analysis
The scheduling components have clear boundaries:
- `SyncScheduler` depends on `SettingsRepository` for configuration and `WorkManager` for scheduling.
- `RssSyncWorker` depends on `SyncScheduler` only for rearming scheduled runs.
- Tests validate both the scheduler and worker integration.

```mermaid
classDiagram
class SyncScheduler {
+reconcile()
+reconcileOnLaunch()
+trigger(trigger)
+rearmScheduled()
-reconcileScheduled()
-armNextScheduled()
-periodicRequest()
-scheduledRequest(delayMillis)
-oneTimeRequest(trigger)
-networkConstraints()
-inputData(trigger)
-workNameFor(trigger)
-workTagFor(trigger)
+nextScheduledDelayMillis(hour, minute, nowMillis)
}
class RssSyncWorker {
+doWork()
-syncOneFeed(app, feedId, trigger)
-syncEveryFeed(app, trigger)
-reportFailure(feedId, failure)
+triggerOf(data)
+verdictFor(result)
}
class SettingsRepository
class WorkManager
SyncScheduler --> SettingsRepository : "reads preferences"
SyncScheduler --> WorkManager : "enqueues/cancels work"
RssSyncWorker --> SyncScheduler : "rearms scheduled run"
```

**Diagram sources**
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)

**Section sources**
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [RssSyncWorker.kt:35-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L66)

## Performance Considerations
- Minimum periodic interval floor: WorkManager rejects intervals below 15 minutes; the scheduler clamps requested intervals to avoid dropping the schedule.
- Backoff policy: Both periodic and scheduled requests use exponential backoff with a base delay to handle transient failures gracefully.
- Network constraints: Requests require either connected network or unmetered network depending on user preference, reducing unnecessary wakeups on metered connections.
- Launch reconciliation claim: Prevents repeated reconciliation on activity rotation, avoiding redundant WorkManager calls.

**Section sources**
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)
- [SyncScheduler.kt:67-76](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L67-L76)

## Troubleshooting Guide
Common issues and their causes:
- No scheduled runs after reboot: Ensure `rearmScheduled()` is called after a scheduled run completes. Without this, the one-time scheduled run fires once and never again.
- Multiple scheduled runs stacking: Verify that the unique name includes the target instant and that `rearmScheduled()` is idempotent for the same occurrence.
- Scheduled runs not firing: Check whether auto-update is enabled and whether a scheduled time is set; `rearmScheduled()` does nothing otherwise.
- Periodic schedule lost: Confirm that the effective periodic interval is at least 15 minutes; sub-minimum intervals are clamped to prevent WorkManager from rejecting the request.

Diagnostic tips:
- Inspect live scheduled work by tag to confirm existence.
- Compare periodic and scheduled work IDs to ensure they are distinct.
- Use tests as reference for expected behavior around midnight rollover and rearming.

**Section sources**
- [RssSyncWorker.kt:59-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L59-L66)
- [SyncScheduler.kt:98-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L98-L101)
- [SyncScheduler.kt:110-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L134)
- [SyncSchedulerTest.kt:189-276](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L189-L276)

## Conclusion
The scheduled time calculation in NewsReader is designed for robustness and simplicity:
- `nextScheduledDelayMillis` computes delays against local wall-clock time, rounding to the minute and rolling over to the next day when needed.
- WorkManager provides approximate scheduling with flex windows and battery-aware deferral.
- The rearm mechanism ensures daily schedules persist across app restarts by having each scheduled run arm its successor.
- Scheduled and periodic modes coexist independently, with clear separation of concerns and strong test coverage for edge cases like midnight crossings and duplicate arming.