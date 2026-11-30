# Interval Management

<cite>
**Referenced Files in This Document**
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [arrays.xml](file://app/src/main/res/values/arrays.xml)
- [BootReceiverSettingsTest.kt](file://app/src/test/java/com/newsreader/receiver/BootReceiverSettingsTest.kt)
- [SyncSchedulerTest.kt](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt)
- [SettingsRepositoryTest.kt](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt)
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
This document explains how the sync scheduling system manages update intervals for background feed synchronization. It covers:

- How user-selected intervals are read and validated.
- The minimum periodic interval constraint enforced by WorkManager.
- How effective intervals are calculated before being passed to WorkManager.
- How preferences become WorkManager constraints, including battery optimization behavior.
- How interval changes are applied without disrupting existing schedules.
- Practical configuration examples and performance implications.

The goal is to make interval management understandable for both developers and users who need to reason about background sync behavior.

## Project Structure
Interval management spans three main layers:

- **User-facing configuration**: Defined as string arrays mapping readable labels to millisecond values.
- **Preference layer**: Reads stored values, applies defaults, and enforces a minimum interval.
- **Scheduling layer**: Converts preferences into WorkManager requests, clamps intervals again at the scheduler boundary, and reconciles schedules safely.

```mermaid
graph TB
User["User Preferences UI"] --> Arrays["Update Interval Options<br/>strings and values"]
Arrays --> Repo["SettingsRepository<br/>reads and clamps interval"]
Repo --> Scheduler["SyncScheduler<br/>builds WorkManager requests"]
Scheduler --> WM["WorkManager<br/>periodic and one-time work"]
WM --> OS["Android System<br/>battery optimization and network policy"]
```

**Diagram sources**
- [arrays.xml:15-33](file://app/src/main/res/values/arrays.xml#L15-L33)
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)

**Section sources**
- [arrays.xml:15-33](file://app/src/main/res/values/arrays.xml#L15-L33)
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)

## Core Components
The interval management pipeline has two primary components:

| Component | Responsibility | Key Behavior |
|---|---|---|
| `SettingsRepository` | Reads user preferences and normalizes interval values | Parses stored milliseconds, falls back to defaults, and clamps below the 15-minute floor |
| `SyncScheduler` | Owns all sync scheduling decisions | Builds periodic and scheduled WorkManager requests, enforces the WorkManager floor, and reconciles state |

Important constants and behaviors:

- Minimum periodic interval: 15 minutes.
- Default interval: 1 hour.
- Effective interval calculation: maximum of requested value and 15 minutes.
- Periodic schedule uses `ExistingPeriodicWorkPolicy.UPDATE`, so changing the interval updates the existing request rather than restarting it.

**Section sources**
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SettingsRepository.kt:98-100](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L98-L100)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)

## Architecture Overview
The interval flow from user preference to system execution is layered and defensive:

```mermaid
sequenceDiagram
participant User as "User"
participant UI as "Preferences UI"
participant Repo as "SettingsRepository"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant OS as "Android System"
User->>UI : Select update interval
UI->>Repo : Persist selected milliseconds
Repo->>Repo : Parse value<br/>Apply default if invalid<br/>Clamp below 15 minutes
Repo-->>Scheduler : Provide normalized interval
Scheduler->>Scheduler : Compute effective interval<br/>max(requested, 15 minutes)
Scheduler->>WM : Enqueue unique periodic work
WM->>OS : Apply constraints and battery policy
OS-->>WM : Schedule with flex window
WM-->>Scheduler : Request ID or updated schedule
```

**Diagram sources**
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)

## Detailed Component Analysis

### Update Interval Configuration
User-facing options are defined as paired label and value arrays. Labels describe human-readable intervals; values store milliseconds.

| Label | Milliseconds | Notes |
|---|---:|---|
| 15 minutes | 900,000 | WorkManager minimum floor |
| 30 minutes | 1,800,000 | Common balance between freshness and battery use |
| 1 hour | 3,600,000 | Default interval |
| 2 hours | 7,200,000 | Lower network activity |
| 4 hours | 14,400,000 | Battery-friendly |
| 12 hours | 43,200,000 | Low-frequency sync |
| 24 hours | 86,400,000 | Daily refresh |

These values are used by the settings UI and persisted as strings.

**Section sources**
- [arrays.xml:15-33](file://app/src/main/res/values/arrays.xml#L15-L33)
- [SettingsRepositoryTest.kt:276-285](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt#L276-L285)

### Preference Validation and Normalization
`SettingsRepository.updateIntervalMillis` performs three steps:

1. Read the stored string value.
2. Parse it as milliseconds.
3. Clamp the result to at least 15 minutes; fall back to the default 1-hour value when parsing fails.

This means that even if a malformed or very small value is stored, the repository returns a safe interval.

```mermaid
flowchart TD
Start(["Read stored interval"]) --> Parse["Parse string to milliseconds"]
Parse --> Valid{"Valid number?"}
Valid --> |No| UseDefault["Use default 1 hour"]
Valid --> |Yes| CheckFloor{"Below 15 minutes?"}
CheckFloor --> |Yes| Clamp["Clamp to 15 minutes"]
CheckFloor --> |No| KeepValue["Keep requested value"]
Clamp --> Return["Return normalized interval"]
KeepValue --> Return
UseDefault --> Return
```

**Diagram sources**
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SettingsRepository.kt:98-100](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L98-L100)

**Section sources**
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SettingsRepositoryTest.kt:102-114](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt#L102-L114)

### Effective Interval Calculation and WorkManager Enforcement
Even though the repository already clamps intervals, the scheduler also computes an effective interval using `effectivePeriodicIntervalMillis`. This is a second safety boundary because WorkManager itself rejects periodic intervals below 15 minutes. If such a value were passed directly, WorkManager would drop the schedule entirely.

Key rules:

- Minimum periodic interval: 15 minutes.
- Effective interval: `max(requested, 15 minutes)`.
- Legal intervals pass through unchanged.
- Sub-floor values are raised to 15 minutes.

```mermaid
flowchart TD
Input["Requested interval"] --> FloorCheck{"At least 15 minutes?"}
FloorCheck --> |Yes| PassThrough["Pass through unchanged"]
FloorCheck --> |No| ClampToFloor["Clamp to 15 minutes"]
PassThrough --> Output["Effective interval"]
ClampToFloor --> Output
```

**Diagram sources**
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SyncSchedulerTest.kt:144-163](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L144-L163)

**Section sources**
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SyncSchedulerTest.kt:144-163](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L144-L163)

### Translating Preferences into WorkManager Constraints
The scheduler builds a periodic `PeriodicWorkRequest` with:

- Interval derived from `settings.updateIntervalMillis`.
- Network constraints based on `wifiOnly`.
- Exponential backoff with a 10-minute base delay.
- Tags for lifecycle and debugging.

Network constraint behavior:

- If Wi-Fi only is enabled: required network type is unmetered.
- Otherwise: required network type is connected.

This distinction matters because “unmetered” includes Wi-Fi and unmetered cellular/Ethernet, not just Wi-Fi. Per-feed Wi-Fi policy is enforced later in the sync service, but the scheduler prevents background runs on metered connections when the user chooses Wi-Fi only.

```mermaid
classDiagram
class SyncScheduler {
+reconcile()
+trigger(trigger)
+rearmScheduled()
-periodicRequest()
-networkConstraints()
+effectivePeriodicIntervalMillis(requested) Long
}
class SettingsRepository {
+updateIntervalMillis : Long
+autoUpdateEnabled : Boolean
+wifiOnly : Boolean
}
class WorkManager {
+enqueueUniquePeriodicWork(name, policy, request)
+cancelUniqueWork(name)
+cancelAllWorkByTag(tag)
}
SyncScheduler --> SettingsRepository : "reads preferences"
SyncScheduler --> WorkManager : "enqueues and cancels work"
```

**Diagram sources**
- [SyncScheduler.kt:182-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L223)
- [SettingsRepository.kt:15-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L26)

**Section sources**
- [SyncScheduler.kt:182-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L223)
- [SettingsRepository.kt:15-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L26)

### Applying Interval Changes Without Disrupting Existing Schedules
When the user changes the update interval, `reconcile()` does not cancel and recreate the periodic request. Instead, it uses `ExistingPeriodicWorkPolicy.UPDATE`. This means:

- The same unique work name is preserved.
- The interval is updated in place.
- The system’s current waiting period continues rather than restarting from zero.
- Tests verify that repeated reconciles leave exactly one live periodic request.

```mermaid
sequenceDiagram
participant User as "User"
participant Repo as "SettingsRepository"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
User->>Repo : Change update interval
Repo-->>Scheduler : New normalized interval
Scheduler->>WM : enqueueUniquePeriodicWork(UPDATE)
WM-->>Scheduler : Existing schedule updated
Note over Scheduler,WM : No restart of current wait time
```

**Diagram sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncSchedulerTest.kt:109-123](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L109-L123)

**Section sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncSchedulerTest.kt:109-123](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L109-L123)

### Boot-Time Scheduling and Interval Persistence
On boot, the app reconciles its schedule. Tests confirm:

- When auto-update is disabled, no periodic work is scheduled.
- When auto-update is enabled, the interval stored in preferences is applied.
- A sub-floor interval is clamped to 15 minutes.
- Legacy broad cancellation runs only once after upgrade.

This ensures that device reboots do not stack multiple periodic fetchers and that the user’s chosen interval survives reboot.

**Section sources**
- [BootReceiverSettingsTest.kt:77-115](file://app/src/test/java/com/newsreader/receiver/BootReceiverSettingsTest.kt#L77-L115)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

## Dependency Analysis
The interval management dependencies are intentionally shallow and testable:

- `SyncScheduler` depends on `SettingsRepository` for preferences.
- `SyncScheduler` depends on `WorkManager` for scheduling.
- `SettingsRepository` depends on Android `SharedPreferences`.
- Resource arrays define user-facing interval choices.

```mermaid
graph LR
Arrays["arrays.xml"] --> Repo["SettingsRepository.kt"]
Repo --> Scheduler["SyncScheduler.kt"]
Scheduler --> WM["WorkManager"]
```

**Diagram sources**
- [arrays.xml:15-33](file://app/src/main/res/values/arrays.xml#L15-L33)
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)

**Section sources**
- [arrays.xml:15-33](file://app/src/main/res/values/arrays.xml#L15-L33)
- [SettingsRepository.kt:15-17](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L17)
- [SyncScheduler.kt:182-191](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L191)

## Performance Considerations
Different intervals have different trade-offs:

| Interval Category | Examples | Network Impact | Battery Impact | Freshness Impact |
|---|---|---|---|---|
| Minimum floor | 15 minutes | Highest frequency among supported options | Higher wakeups and CPU usage | Most responsive background updates |
| Moderate | 30 minutes, 1 hour | Balanced | Reasonable | Good for most users |
| Low frequency | 4 hours, 12 hours | Reduced network calls | Lower battery drain | Delayed background updates |
| Very low frequency | 24 hours | Minimal background network use | Lowest background battery impact | Updates only once per day |

Recommendations:

- Prefer longer intervals on devices with limited battery life or restricted background execution.
- Use Wi-Fi-only mode to avoid metered-cellular costs and reduce unnecessary mobile data usage.
- Avoid extremely short intervals unless the user explicitly needs near-real-time feed updates.
- Remember that WorkManager applies its own flex window and defers to battery optimizations, so even configured intervals are approximate.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Symptom: Background sync never runs
Possible causes:

- Auto-update is disabled.
- Stored interval is malformed and fell back to default.
- Network constraints prevent execution (e.g., Wi-Fi-only while only cellular is available).
- Device battery optimization is restricting background work.

Checks:

- Confirm `autoUpdateEnabled` is true.
- Verify the stored interval parses correctly and is at least 15 minutes.
- Check whether Wi-Fi-only mode is enabled.
- Inspect WorkManager logs for rejected or deferred work.

**Section sources**
- [SettingsRepository.kt:15-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L26)
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)

### Symptom: Changing the interval restarts the wait timer
Likely cause:

- The schedule was replaced instead of updated.

Resolution:

- Ensure interval reconciliation uses `ExistingPeriodicWorkPolicy.UPDATE`.
- Do not cancel and re-enqueue the periodic work manually.

**Section sources**
- [SyncScheduler.kt:56-62](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L62)
- [SyncSchedulerTest.kt:109-123](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L109-L123)

### Symptom: Sub-15-minute interval disappears
Cause:

- WorkManager rejects periodic intervals below 15 minutes.
- The scheduler clamps the effective interval to 15 minutes.

Resolution:

- Accept that 15 minutes is the minimum periodic interval.
- Validate that the repository clamps values below the floor.

**Section sources**
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)
- [SettingsRepositoryTest.kt:102-107](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt#L102-L107)

### Symptom: Scheduled daily run does not repeat
Cause:

- The scheduled run is a one-time request.
- It must be re-armed after each successful run.

Resolution:

- Call the re-arm method after a scheduled run completes.
- Ensure auto-update is enabled and a scheduled time is set.

**Section sources**
- [SyncScheduler.kt:89-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L89-L101)
- [SyncSchedulerTest.kt:189-263](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L189-L263)

## Conclusion
Interval management in the sync scheduling system is designed around safety, predictability, and battery efficiency:

- User preferences are parsed, defaulted, and clamped at the repository layer.
- The scheduler enforces WorkManager’s 15-minute minimum through effective interval calculation.
- Interval changes update existing schedules without restarting the current wait.
- Network constraints respect Wi-Fi-only preferences and avoid metered networks when configured.
- Battery optimization remains under system control; WorkManager schedules approximate execution windows rather than precise alarms.

For most users, 15 minutes to 1 hour balances freshness and battery use. For power-conscious deployments, longer intervals and Wi-Fi-only mode reduce resource consumption while still keeping feeds reasonably up to date.

[No sources needed since this section summarizes without analyzing specific files]