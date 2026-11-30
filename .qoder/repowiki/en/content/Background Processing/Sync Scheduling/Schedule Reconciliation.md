# Schedule Reconciliation

<cite>
**Referenced Files in This Document**
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [BootReceiver.kt](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [DownloadScheduler.kt](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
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
This document explains the schedule reconciliation mechanism that prevents duplicate work requests in the application. The central idea is simple: every decision about whether a background task exists, how often it runs, and under which unique name goes through one owner. That owner is `SyncScheduler`, and its public entry point is `reconcile()`.

The reconciliation pattern ensures:
- Only one periodic sync request exists at any time.
- One scheduled daily occurrence exists when the user has configured a clock time.
- One daily cleanup request exists when auto-cleanup is enabled.
- App restarts, preference changes, and multiple concurrent calls to `reconcile()` converge on the same schedule instead of stacking work.
- Legacy unnamed requests from older releases are cancelled exactly once.
- Atomic operations prevent race conditions during launch-time reconciliation.
- Persistence survives process death through WorkManager’s database and shared preferences.

## Project Structure
The scheduling logic lives in the `work` package, with supporting pieces in `receiver` and `data.prefs`:

```mermaid
graph TB
Boot["BootReceiver"] --> Scheduler["SyncScheduler"]
Settings["SettingsRepository"] --> Scheduler
Scheduler --> WM["WorkManager"]
Scheduler --> Cleanup["CleanupWorker"]
Download["DownloadScheduler"] --> WM
```

**Diagram sources**
- [BootReceiver.kt:14-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L19)
- [SyncScheduler.kt:35-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L65)
- [SettingsRepository.kt:11-69](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L69)
- [DownloadScheduler.kt:16-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L16-L36)
- [CleanupWorker.kt:26-53](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L53)

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [SettingsRepository.kt:7-14](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L7-L14)
- [DownloadScheduler.kt:9-15](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L15)

## Core Components
- **SyncScheduler**: The single owner of background sync scheduling. It reconciles periodic sync, scheduled daily sync, and legacy cleanup into a consistent state.
- **SettingsRepository**: A typed view over SharedPreferences used by the scheduler to read current configuration.
- **BootReceiver**: Triggers reconciliation after device boot instead of directly enqueueing work.
- **DownloadScheduler**: Owns per-article download requests using unique names; it does not manage periodic sync but participates in the broader “unique-name” policy.
- **CleanupWorker**: Represents the daily cache-cleaning work whose schedule is maintained by `SyncScheduler.reconcileCleanup()`.

Key responsibilities:
- Enforce one periodic sync request via `ExistingPeriodicWorkPolicy.UPDATE`.
- Maintain one scheduled daily occurrence via tag-based cancellation and occurrence-specific unique names.
- Keep one daily cleanup request based on the auto-cleanup preference.
- Cancel legacy unnamed requests exactly once using a persisted flag.
- Provide safe launch-time reconciliation with an atomic claim.

**Section sources**
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [SettingsRepository.kt:15-69](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L69)
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [DownloadScheduler.kt:9-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L36)
- [CleanupWorker.kt:26-53](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L53)

## Architecture Overview
At runtime, the system converges on a stable schedule through these interactions:

```mermaid
sequenceDiagram
participant Boot as "BootReceiver"
participant Scheduler as "SyncScheduler"
participant Settings as "SettingsRepository"
participant WM as "WorkManager"
participant Cleanup as "CleanupWorker"
Boot->>Scheduler : reconcile()
Scheduler->>Settings : read preferences
Scheduler->>WM : cancelAllWork() if legacy not reconciled
Scheduler->>Settings : markWorkScheduleReconciled()
Scheduler->>WM : reconcile cleanup schedule
alt Auto-update disabled
Scheduler->>WM : cancelUniqueWork(periodic)
Scheduler-->>Boot : done
else Auto-update enabled
Scheduler->>WM : enqueueUniquePeriodicWork(periodic, UPDATE)
Scheduler->>WM : cancelAllWorkByTag(scheduled)
Scheduler->>WM : enqueueUniqueWork(scheduled, KEEP) if scheduled time set
Scheduler-->>Boot : done
end
```

**Diagram sources**
- [BootReceiver.kt:14-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L19)
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [SyncScheduler.kt:103-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L103-L141)
- [SyncScheduler.kt:154-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L180)
- [SettingsRepository.kt:63-69](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L63-L69)

## Detailed Component Analysis

### SyncScheduler Reconciliation Pattern
`SyncScheduler.reconcile()` is idempotent and safe to call repeatedly. Its flow is:

1. Cancel legacy work exactly once.
2. Reconcile the daily cleanup schedule independently of auto-update.
3. If auto-update is disabled, cancel the periodic sync and return.
4. If auto-update is enabled, install or update the periodic sync request.
5. Reconcile the scheduled daily occurrence by cancelling pending occurrences and arming the next one if configured.

```mermaid
flowchart TD
Start(["reconcile()"]) --> Legacy["cancelLegacyWorkOnce()"]
Legacy --> Cleanup["reconcileCleanup()"]
Cleanup --> AutoUpdate{"autoUpdateEnabled?"}
AutoUpdate --> |No| CancelPeriodic["cancel()"]
CancelPeriodic --> End(["return"])
AutoUpdate --> |Yes| Periodic["enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, UPDATE)"]
Periodic --> Scheduled["reconcileScheduled()"]
Scheduled --> End
```

**Diagram sources**
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [SyncScheduler.kt:103-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L103-L141)
- [SyncScheduler.kt:154-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L180)

#### Conflict Resolution Rules
- **Duplicate periodic sync**: Uses `ExistingPeriodicWorkPolicy.UPDATE` with a fixed unique name. Multiple reconciles keep the same request ID and update the interval without restarting delay.
- **Duplicate scheduled occurrence**: Each occurrence uses a unique name containing its target instant. Pending occurrences are cancelled by tag before arming the next one, so changing the scheduled time cannot leave two daily runs.
- **Manual vs scheduled vs periodic triggers**: Different unique names and tags distinguish them. Manual triggers replace existing manual work; startup triggers use their own unique name; periodic work is separate from scheduled work.
- **Auto-update off**: Cancels the periodic request but leaves cleanup scheduled.
- **Auto-cleanup disabled**: Cancels the cleanup request.

**Section sources**
- [SyncScheduler.kt:56-64](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L56-L64)
- [SyncScheduler.kt:103-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L103-L141)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [SyncSchedulerTest.kt:109-123](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L109-L123)
- [SyncSchedulerTest.kt:165-187](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L165-L187)

#### App Restart Handling
`BootReceiver` no longer enqueues work directly. On boot, it creates a `SyncScheduler` and calls `reconcile()`. Because WorkManager persists schedules, this call applies settings changed while the device was off and guarantees only one periodic request exists after reboot.

```mermaid
sequenceDiagram
participant System as "Android System"
participant Boot as "BootReceiver"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
System->>Boot : ACTION_BOOT_COMPLETED
Boot->>Scheduler : reconcile()
Scheduler->>WM : reconcile schedule
WM-->>System : schedule converged
```

**Diagram sources**
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)

**Section sources**
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [SyncSchedulerTest.kt:125-130](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L125-L130)

#### Preference Change Handling
Preference changes should trigger reconciliation through `SyncScheduler.reconcile()`. The tests verify that:
- Disabling auto-update cancels the periodic schedule.
- Changing the interval updates the existing periodic request rather than stacking another.
- Setting or clearing a scheduled time adds or removes only the scheduled occurrence.
- Auto-cleanup remains independent of auto-update.

**Section sources**
- [SyncSchedulerTest.kt:132-142](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L132-L142)
- [SyncSchedulerTest.kt:144-163](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L144-L163)
- [SyncSchedulerTest.kt:165-187](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L165-L187)
- [SyncSchedulerTest.kt:403-431](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L403-L431)

#### Multiple Concurrent Calls to reconcile()
Concurrency safety comes from three layers:
- **WorkManager uniqueness**: Unique names and policies (`UPDATE`, `KEEP`, `REPLACE`) ensure duplicate calls collapse into one request.
- **Launch reconciliation claim**: `reconcileOnLaunch()` uses an `AtomicBoolean` to run reconciliation only once per process, avoiding repeated preference reads and WorkManager access on rotation.
- **Idempotent reconciliation**: Calling `reconcile()` again after a preference change is safe because it re-applies the desired state rather than blindly adding work.

```mermaid
classDiagram
class SyncScheduler {
+reconcile() void
+reconcileOnLaunch() void
-launchReconcileClaimed : AtomicBoolean
}
class AtomicBoolean {
+compareAndSet(expected, updated) boolean
}
SyncScheduler --> AtomicBoolean : "claims launch reconciliation"
```

**Diagram sources**
- [SyncScheduler.kt:67-76](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L67-L76)
- [SyncScheduler.kt:262-267](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L262-L267)

**Section sources**
- [SyncScheduler.kt:67-76](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L67-L76)
- [SyncSchedulerTest.kt:66-86](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L66-L86)

#### Legacy Work Cleanup
Releases 1 and 2 enqueued unnamed periodic requests that could not be found or cancelled reliably. The first `reconcile()` after upgrade performs a broad `cancelAllWork()` and then marks the app as reconciled. Later stages’ cleanup and download workers are protected because the broad cancellation happens before they are rescheduled.

```mermaid
flowchart TD
Start(["First reconcile()"]) --> CheckFlag{"isWorkScheduleReconciled?"}
CheckFlag --> |Yes| Normal["Continue normal reconciliation"]
CheckFlag --> |No| BroadCancel["cancelAllWork()"]
BroadCancel --> MarkFlag["markWorkScheduleReconciled()"]
MarkFlag --> Normal
Normal --> End(["Done"])
```

**Diagram sources**
- [SyncScheduler.kt:169-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L169-L180)
- [SettingsRepository.kt:63-69](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L63-L69)

**Section sources**
- [SyncScheduler.kt:169-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L169-L180)
- [SyncSchedulerTest.kt:346-375](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L346-L375)

#### Scheduled Occurrence Lifecycle
The scheduled daily sync is implemented as a one-time request. After it finishes, the worker arms the next occurrence. This avoids pretending WorkManager’s approximate daily primitive is durable across reboots.

```mermaid
sequenceDiagram
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Scheduler as "SyncScheduler"
WM->>Worker : Run scheduled occurrence
Worker->>Scheduler : rearmScheduled()
Scheduler->>WM : enqueueUniqueWork(next occurrence, KEEP)
WM-->>Worker : Success
```

**Diagram sources**
- [SyncScheduler.kt:89-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L89-L101)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [SyncSchedulerTest.kt:251-263](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L251-L263)

**Section sources**
- [SyncScheduler.kt:89-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L89-L101)
- [SyncScheduler.kt:122-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L122-L134)
- [SyncSchedulerTest.kt:189-231](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L189-L231)
- [SyncSchedulerTest.kt:251-263](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L251-L263)

#### Daily Cleanup Consistency
The cleanup schedule is reconciled before the auto-update early return. This means turning off background sync does not stop cache cleanup. When auto-cleanup is disabled or invalid, the cleanup request is cancelled.

```mermaid
flowchart TD
Start(["reconcileCleanup()"]) --> ReadDays["read autoCleanupDays"]
ReadDays --> Valid{"Valid positive days?"}
Valid --> |No| CancelCleanup["cancelUniqueWork(daily cleanup)"]
Valid --> |Yes| ScheduleCleanup["enqueueUniquePeriodicWork(daily cleanup, UPDATE)"]
CancelCleanup --> End(["done"])
ScheduleCleanup --> End
```

**Diagram sources**
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [CleanupWorker.kt:26-53](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L53)

**Section sources**
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SyncSchedulerTest.kt:377-431](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L377-L431)

#### Atomic Operations and Race Prevention
- **Process-wide launch claim**: `launchReconcileClaimed` is an `AtomicBoolean` ensuring `reconcileOnLaunch()` runs only once per process.
- **WorkManager-level uniqueness**: Unique names and policies prevent duplicate work even if multiple callers invoke scheduling concurrently.
- **Tag-based cancellation for scheduled occurrences**: Allows each occurrence to have its own unique name while still being cancellable as a group.

**Section sources**
- [SyncScheduler.kt:67-76](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L67-L76)
- [SyncScheduler.kt:103-141](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L103-L141)
- [SyncScheduler.kt:262-267](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L262-L267)

#### Persistence Across Process Death
- **WorkManager persistence**: Schedules survive process death through WorkManager’s internal storage. Reconciling on boot and after preference changes keeps the persisted state aligned with current settings.
- **Shared preferences persistence**: The reconciliation flag and user preferences survive process death, allowing the app to know whether legacy cleanup has already run and what schedule to apply.

**Section sources**
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [SettingsRepository.kt:63-69](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L63-L69)
- [SyncSchedulerTest.kt:125-130](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L125-L130)

## Dependency Analysis
The reconciliation mechanism depends on WorkManager for scheduling, SharedPreferences for configuration and migration flags, and several worker classes for actual work execution.

```mermaid
graph LR
Settings["SettingsRepository"] --> Scheduler["SyncScheduler"]
Boot["BootReceiver"] --> Scheduler
Scheduler --> WM["WorkManager"]
Scheduler --> Rss["RssSyncWorker"]
Scheduler --> Cleanup["CleanupWorker"]
Download["DownloadScheduler"] --> WM
```

**Diagram sources**
- [SyncScheduler.kt:35-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L65)
- [SettingsRepository.kt:11-69](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L69)
- [BootReceiver.kt:14-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L14-L19)
- [DownloadScheduler.kt:16-36](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L16-L36)

Coupling and cohesion observations:
- `SyncScheduler` is cohesive around scheduling decisions and delegates execution to WorkManager and workers.
- `SettingsRepository` centralizes preference access, reducing coupling between UI, receivers, and schedulers.
- `BootReceiver` is decoupled from scheduling details by calling `SyncScheduler.reconcile()` instead of managing WorkManager directly.
- `DownloadScheduler` follows the same uniqueness principle but owns a different lifecycle (per-article downloads).

**Section sources**
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [SettingsRepository.kt:7-14](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L7-L14)
- [BootReceiver.kt:8-19](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt#L8-L19)
- [DownloadScheduler.kt:9-15](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L15)

## Performance Considerations
- **Avoid redundant WorkManager calls**: `reconcileOnLaunch()` claims once per process to avoid repeated preference reads and WorkManager access on rotation.
- **Use UPDATE for intervals**: Updating the periodic request preserves the existing delay rather than restarting it.
- **Tag-based cancellation for scheduled occurrences**: Cancelling by tag allows replacing pending occurrences efficiently without needing to track every unique name.
- **Minimum periodic interval floor**: Prevents WorkManager from rejecting very small intervals, which would drop the schedule entirely.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and how the code addresses them:

- **Multiple periodic sync requests after reboot**: Ensure all scheduling goes through `SyncScheduler.reconcile()`. Directly enqueueing unnamed work bypasses uniqueness and can stack.
- **Scheduled time not recurring**: Verify the worker calls `rearmScheduled()` after a scheduled run finishes. Without re-arming, the one-time scheduled request fires once and stops.
- **Cleanup stopped when auto-update is off**: This is intentional. Cleanup is reconciled before the auto-update early return so cache trimming continues independently.
- **Legacy requests still present after upgrade**: The first `reconcile()` cancels all work and sets the reconciliation flag. If the flag is missing, the app treats itself as upgraded and cleans up legacy requests.
- **Duplicate manual refreshes**: Manual triggers use `ExistingWorkPolicy.REPLACE` with a unique name per trigger type, so repeated manual requests collapse into one.

**Section sources**
- [SyncScheduler.kt:42-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L42-L65)
- [SyncScheduler.kt:78-87](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L78-L87)
- [SyncScheduler.kt:89-101](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L89-L101)
- [SyncScheduler.kt:169-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L169-L180)
- [SyncSchedulerTest.kt:296-307](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L296-L307)
- [SyncSchedulerTest.kt:346-375](file://app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt#L346-L375)

## Conclusion
The schedule reconciliation mechanism centers on `SyncScheduler.reconcile()` as the single source of truth for background work. By combining WorkManager’s unique names and policies, tag-based cancellation, atomic launch claims, and persistent flags, the system guarantees:
- Exactly one periodic sync request.
- Exactly one scheduled daily occurrence when configured.
- Exactly one daily cleanup request when enabled.
- Safe handling of app restarts, preference changes, and concurrent calls.
- Clean migration away from legacy unnamed requests.
- Consistent behavior across lifecycle events and process death.

This design turns scheduling from a fragile collection of ad-hoc enqueue calls into a predictable, testable, and maintainable reconciliation loop.