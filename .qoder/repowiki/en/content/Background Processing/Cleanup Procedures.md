# Cleanup Procedures

<cite>
**Referenced Files in This Document**
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [SettingsFragment.kt](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [CleanupWorkerTest.kt](file://app/src/test/java/com/newsreader/work/CleanupWorkerTest.kt)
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
This document explains the automated cleanup procedures used by the application to manage local data retention and storage optimization. The central component is `CleanupWorker`, which ages out old read articles according to a user-configurable retention policy. It also documents how daily cleanup scheduling works, how manual cleanup is synchronized with automatic cleanup, and how safety measures protect unread articles, favorites, and undated content.

The cleanup system focuses on:
- Local database retention for read articles.
- A configurable number of days before read articles are eligible for deletion.
- Optional preservation of favorite articles.
- A daily scheduled cleanup job managed through WorkManager.
- A manual cleanup action that shares the same retention logic as the automatic job.

## Project Structure
The cleanup-related code spans four layers:
- UI configuration and manual trigger: `SettingsFragment`.
- Scheduling and WorkManager integration: `SyncScheduler`.
- Worker execution and retention rule application: `CleanupWorker`.
- Data access and persistence: `SettingsRepository`, `NewsRepository`, and `ArticleDao`.

```mermaid
graph TB
User["User"] --> SettingsUI["SettingsFragment<br/>Manual cleanup + preferences"]
SettingsUI --> Scheduler["SyncScheduler<br/>Daily schedule reconciliation"]
Scheduler --> WorkManager["WorkManager<br/>Periodic cleanup request"]
WorkManager --> Worker["CleanupWorker<br/>Retention policy execution"]
Worker --> Repo["NewsRepository<br/>deleteOldReadArticles()"]
Repo --> DAO["ArticleDao<br/>DELETE query"]
DAO --> Database["Local Room Database"]
```

**Diagram sources**
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

**Section sources**
- [CleanupWorker.kt:15-77](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L77)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [SettingsRepository.kt:71-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L71-L82)
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

## Core Components
- `CleanupWorker`: Executes the retention policy when triggered by WorkManager or manually. It reads current settings at runtime, computes a cutoff time, and delegates deletion to the repository.
- `SyncScheduler`: Maintains exactly one daily cleanup request while auto cleanup is enabled. It cancels the request when the setting becomes “Never.”
- `SettingsFragment`: Provides the manual “Clean cache” action and preference listeners that reconcile scheduling immediately after changes.
- `SettingsRepository`: Centralizes typed access to preferences such as auto cleanup days, cache keep days, and keep favorites.
- `NewsRepository`: Exposes `deleteOldReadArticles` so both worker and manual cleanup share the same deletion path.
- `ArticleDao`: Implements the actual SQL delete with safeguards for undated articles and favorites.

Key responsibilities:
- Retention calculation: cutoff time equals current time minus configured days.
- Eligibility rules: only read articles older than the cutoff are deleted; favorites may be preserved based on settings; undated articles are never treated as old.
- Scheduling: periodic daily cleanup runs without requiring network connectivity.
- Safety: cancellation exceptions are not retried; other exceptions retry because they indicate temporary database issues.

**Section sources**
- [CleanupWorker.kt:31-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L74)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [SettingsRepository.kt:34-35](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L34-L35)
- [SettingsRepository.kt:71-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L71-L82)
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

## Architecture Overview
The cleanup architecture separates concerns across scheduling, execution, and persistence:

```mermaid
classDiagram
class CleanupWorker {
+doWork() Result
+cleanupNow(repository, keepDays, keepFavorites, nowMillis)
<<CoroutineWorker>>
}
class SyncScheduler {
+reconcile()
-reconcileCleanup()
-cancelLegacyWorkOnce()
}
class SettingsFragment {
+cleanCache()
+onSharedPreferenceChanged(sharedPreferences, key)
}
class SettingsRepository {
+autoCleanupDays : Int?
+cacheKeepDays : Int?
+keepFavorites : Boolean
}
class NewsRepository {
+deleteOldReadArticles(cutoffTime, keepFavorites)
}
class ArticleDao {
+deleteOldReadArticles(cutoffTime, keepFavorites)
}
SettingsFragment --> SettingsRepository : "reads preferences"
SettingsFragment --> CleanupWorker : "manual cleanup"
SettingsFragment --> SyncScheduler : "reconcile on change"
SyncScheduler --> CleanupWorker : "schedules daily work"
CleanupWorker --> NewsRepository : "delegates deletion"
NewsRepository --> ArticleDao : "persists deletion"
```

**Diagram sources**
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [SettingsRepository.kt:34-35](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L34-L35)
- [SettingsRepository.kt:71-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L71-L82)
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

## Detailed Component Analysis

### CleanupWorker
`CleanupWorker` is responsible for applying the retention policy during a single run. Its main behaviors include:
- Reading the current auto cleanup setting at runtime rather than relying on the value when the request was enqueued.
- Returning success when no valid interval is configured, meaning no deletion occurs.
- Computing a cutoff time from the configured number of days.
- Delegating deletion to `NewsRepository.deleteOldReadArticles`.
- Handling cancellation and exception cases safely.

```mermaid
flowchart TD
Start(["CleanupWorker.doWork"]) --> ReadSettings["Read SettingsRepository.autoCleanupDays"]
ReadSettings --> HasInterval{"Valid keepDays?"}
HasInterval --> |No| SuccessNoop["Return success without deleting"]
HasInterval --> |Yes| ComputeCutoff["Compute cutoff = now - keepDays * 1 day"]
ComputeCutoff --> Delete["repository.deleteOldReadArticles(cutoff, keepFavorites)"]
Delete --> SuccessDelete["Return success"]
ReadSettings --> Cancelled{"CancellationException?"}
Cancelled --> |Yes| Rethrow["Rethrow cancellation"]
ReadSettings --> Error{"Other Exception?"}
Error --> |Yes| LogRetry["Log error and return retry"]
```

**Diagram sources**
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [CleanupWorker.kt:66-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L66-L74)

Important implementation details:
- The retention rule is centralized in `cleanupNow` so both automatic and manual cleanup produce identical results.
- Undated articles (`pubDate > 0`) are excluded from deletion.
- Favorites are preserved unless the user explicitly disables the keep-favorites option.
- Cancellation is rethrown to avoid unnecessary retries; other exceptions trigger retry because they likely represent temporary database lock issues.

**Section sources**
- [CleanupWorker.kt:15-77](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L77)

### Daily Cleanup Scheduling Mechanism
`SyncScheduler` ensures there is exactly one daily cleanup request while auto cleanup is enabled. Key behaviors:
- If `autoCleanupDays` is null or non-positive, it cancels the existing cleanup request.
- Otherwise, it enqueues a unique periodic WorkManager request tagged for cleanup.
- The cleanup schedule does not require network connectivity because it only deletes locally owned rows.
- Preference changes immediately reconcile the schedule, including switching auto cleanup off.

```mermaid
sequenceDiagram
participant User as "User"
participant Settings as "SettingsFragment"
participant Scheduler as "SyncScheduler"
participant WM as "WorkManager"
participant Worker as "CleanupWorker"
User->>Settings : Change "Auto Cleanup" preference
Settings->>Scheduler : reconcile()
Scheduler->>Scheduler : reconcileCleanup()
alt keepDays is invalid or Never
Scheduler->>WM : cancelUniqueWork(DAILY_WORK_NAME)
else keepDays is valid
Scheduler->>WM : enqueueUniquePeriodicWork(DAILY_WORK_NAME, tag=CLEANUP_WORK_TAG)
WM-->>Worker : execute doWork()
Worker->>Worker : cleanupNow(repository, keepDays, keepFavorites)
end
```

**Diagram sources**
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [CleanupWorker.kt:31-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L74)

**Section sources**
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SettingsFragment.kt:439-463](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L463)

### Manual Cleanup Trigger
The manual cleanup action in `SettingsFragment` mirrors the automatic cleanup behavior:
- It reads `cacheKeepDays` and `keepFavorites`.
- If auto cleanup is disabled, it informs the user and does nothing.
- It calls `CleanupWorker.cleanupNow` directly, ensuring manual and automatic cleanup retain the same set of articles.

```mermaid
sequenceDiagram
participant User as "User"
participant UI as "SettingsFragment"
participant Prefs as "SettingsRepository"
participant Worker as "CleanupWorker"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao"
User->>UI : Tap "Clean cache"
UI->>Prefs : Read cacheKeepDays, keepFavorites
alt keepDays is null
UI-->>User : Show "cleanup disabled"
else keepDays is valid
UI->>Worker : cleanupNow(repository, keepDays, keepFavorites)
Worker->>Repo : deleteOldReadArticles(cutoff, keepFavorites)
Repo->>DAO : DELETE old read articles
DAO-->>Repo : rows removed
Repo-->>Worker : done
Worker-->>UI : done
UI-->>User : Show "cache cleaned"
end
```

**Diagram sources**
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [CleanupWorker.kt:66-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L66-L74)
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

**Section sources**
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)

### Retention Policy and Data Rules
The retention policy determines which articles are eligible for deletion:
- Only read articles are considered.
- Articles must have a known publication date (`pubDate > 0`).
- Articles older than the cutoff time are eligible.
- Favorite articles are preserved unless the user has disabled the keep-favorites option.

```mermaid
flowchart TD
Start(["Retention Rule"]) --> CheckRead["isRead == true?"]
CheckRead --> |No| Keep["Keep article"]
CheckRead --> |Yes| CheckDated["pubDate > 0?"]
CheckDated --> |No| Keep
CheckDated --> |Yes| CheckAge["pubDate < cutoffTime?"]
CheckAge --> |No| Keep
CheckAge --> |Yes| CheckFavorite{"keepFavorites == true AND isFavorite == true?"}
CheckFavorite --> |Yes| Keep
CheckFavorite --> |No| Delete["Delete article"]
```

**Diagram sources**
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)
- [CleanupWorker.kt:66-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L66-L74)

**Section sources**
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)
- [CleanupWorker.kt:66-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L66-L74)

### Configuration and Preferences
Configuration comes from `SettingsRepository`:
- `autoCleanupDays`: controls automatic cleanup; null means “Never.”
- `cacheKeepDays`: controls manual cleanup; null means “Disabled.”
- `keepFavorites`: preserves favorite articles during cleanup.

Default values and parsing:
- Default auto cleanup is “never,” so automatic cleanup is off by default.
- Default cache keep days is seven days.
- Invalid or unparsable values are handled gracefully.

**Section sources**
- [SettingsRepository.kt:71-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L71-L82)
- [SettingsRepository.kt:98-103](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L98-L103)

### Cleanup Task Implementation Examples
Examples of cleanup task usage and validation are present in tests:
- Automatic cleanup removes expired read articles while preserving recent, unread, undated, and optionally favorited articles.
- Turning off keep favorites allows deletion of favorited read articles.
- When auto cleanup is set to “Never,” no deletion occurs.
- Manual and automatic cleanup retain the same set of articles.

These examples demonstrate:
- Correct cutoff computation.
- Proper handling of the keep-favorites switch.
- Safety for undated articles.
- Consistency between manual and automatic cleanup paths.

**Section sources**
- [CleanupWorkerTest.kt:56-121](file://app/src/test/java/com/newsreader/work/CleanupWorkerTest.kt#L56-L121)
- [CleanupWorkerTest.kt:136-177](file://app/src/test/java/com/newsreader/work/CleanupWorkerTest.kt#L136-L177)

## Dependency Analysis
The cleanup pipeline depends on several components:

```mermaid
graph LR
Settings["SettingsRepository"] --> Worker["CleanupWorker"]
Settings --> UI["SettingsFragment"]
UI --> Worker
UI --> Scheduler["SyncScheduler"]
Scheduler --> Worker
Worker --> Repo["NewsRepository"]
Repo --> DAO["ArticleDao"]
```

Coupling and cohesion:
- `CleanupWorker` depends on `SettingsRepository` and `NewsRepository`, keeping execution logic separate from persistence.
- `SyncScheduler` depends on WorkManager and `CleanupWorker` constants, isolating scheduling concerns.
- `SettingsFragment` coordinates UI actions and scheduling reconciliation but delegates deletion to shared logic.
- `ArticleDao` encapsulates the deletion query, making the retention rule testable and auditable.

Potential circular dependencies:
- None observed among cleanup components.
- Dependencies flow from UI and scheduler toward worker and data layer.

External integration points:
- WorkManager for background scheduling.
- Room database via DAOs.
- SharedPreferences via `SettingsRepository`.

**Diagram sources**
- [CleanupWorker.kt:31-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L74)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [SettingsRepository.kt:71-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L71-L82)
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

**Section sources**
- [CleanupWorker.kt:31-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L74)
- [SyncScheduler.kt:143-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L143-L167)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [SettingsRepository.kt:71-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L71-L82)
- [NewsRepository.kt:152-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L152-L153)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

## Performance Considerations
- Deletion is performed on an IO dispatcher to avoid blocking the main thread.
- The cleanup job is periodic and lightweight, operating only on local data.
- No network constraints are applied to cleanup, preventing cache growth on offline devices.
- Retry behavior protects against transient database locks without risking data loss.
- Centralized retention logic avoids duplicated computation and reduces risk of inconsistent behavior between manual and automatic cleanup.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common scenarios and their expected behavior:
- Auto cleanup disabled: `CleanupWorker` returns success without deleting anything.
- Manual cleanup disabled: `SettingsFragment` shows a toast indicating cleanup is disabled.
- Favorites preserved: With keep favorites enabled, favorite read articles older than the cutoff remain.
- Undated articles preserved: Articles with `pubDate == 0` are never treated as old.
- Schedule not running: Verify that auto cleanup is set to a positive number and that `SyncScheduler.reconcile()` is called after preference changes.
- Cleanup fails: Exceptions are logged and retried; cancellations are not retried.

Recommended checks:
- Confirm `auto_cleanup_days` is not “never.”
- Confirm `cache_keep_days` is set if using manual cleanup.
- Confirm `keep_favorites` matches the intended retention behavior.
- Inspect logs for cleanup failures and verify database availability.

**Section sources**
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)

## Conclusion
The cleanup system provides a safe, configurable, and consistent approach to managing local data retention. `CleanupWorker` centralizes the retention policy, `SyncScheduler` manages daily scheduling, and `SettingsFragment` exposes both configuration and manual cleanup. The design ensures that manual and automatic cleanup behave identically, protects important data like favorites and undated articles, and handles errors gracefully. By separating scheduling, execution, and persistence, the system remains maintainable, testable, and resilient to configuration changes.

[No sources needed since this section summarizes without analyzing specific files]