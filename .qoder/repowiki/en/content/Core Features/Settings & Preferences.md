# Settings & Preferences

<cite>
**Referenced Files in This Document**
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [SettingsActivity.kt](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt)
- [SettingsFragment.kt](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt)
- [preferences.xml](file://app/src/main/res/xml/preferences.xml)
- [themes.xml](file://app/src/main/res/values/themes.xml)
- [colors.xml (night)](file://app/src/main/res/values-night/colors.xml)
- [NewsReaderApplication.kt](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt)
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
10. [Appendices](#appendices)

## Introduction
This document explains the Settings and Preferences system used by the application. It covers:
- The preference screen implementation using AndroidX Preference resources and a `PreferenceFragmentCompat`.
- Runtime configuration management through a typed `SettingsRepository` over `SharedPreferences`.
- Theme switching between light and dark modes.
- Persistent storage, default values, validation, and migration of legacy preferences.
- How to add new settings, migrate preference schemas, and respond to preference changes throughout the app.

The goal is to make the system understandable for both developers adding features and maintainers reviewing behavior.

## Project Structure
The Settings system spans UI, data access, and application initialization:

- **UI layer**: `SettingsActivity` hosts the preference screen; `SettingsFragment` configures preference behaviors, summaries, user interactions, and runtime effects such as theme switching and background scheduling.
- **Data layer**: `SettingsRepository` centralizes reading typed preferences with validation, defaults, and legacy migration helpers.
- **Resources**: `preferences.xml` defines the visible settings; `themes.xml` and night-specific colors define the Material 3 appearance.
- **Initialization**: `NewsReaderApplication` applies defaults, migrates legacy settings, and sets the global night mode at process start.

```mermaid
graph TB
App["NewsReaderApplication"] --> PrefsXml["preferences.xml"]
App --> Repo["SettingsRepository"]
Activity["SettingsActivity"] --> Fragment["SettingsFragment"]
Fragment --> Repo
Fragment --> Work["SyncScheduler / CleanupWorker"]
Repo --> Sp["SharedPreferences"]
Activity --> Theme["AppCompatDelegate Night Mode"]
Fragment --> Theme
Theme --> Colors["values/themes.xml<br/>values-night/colors.xml"]
```

**Diagram sources**
- [NewsReaderApplication.kt:35-68](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L68)
- [SettingsActivity.kt:14-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L47)
- [SettingsFragment.kt:59-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L247)
- [SettingsRepository.kt:11-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L140)
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)

**Section sources**
- [NewsReaderApplication.kt:35-68](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L68)
- [SettingsActivity.kt:14-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L47)
- [SettingsFragment.kt:59-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L247)
- [SettingsRepository.kt:11-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L140)
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)

## Core Components
- **SettingsRepository**: A typed wrapper around the default `SharedPreferences`. It exposes strongly typed properties, validates inputs, clamps values into safe ranges, provides default fallbacks, and includes legacy migration helpers.
- **SettingsActivity**: Hosts the preference screen and applies the persisted dark mode before creating the content view.
- **SettingsFragment**: Implements the preference UI, summary providers, user actions (time picker, OPML import/export, cache cleanup), theme switching, notification permission handling, and background schedule reconciliation when scheduling-related preferences change.
- **preferences.xml**: Declares all visible settings, categories, defaults, entries, and entry values.
- **NewsReaderApplication**: Applies default preferences once, migrates legacy settings, and sets the global night mode at startup.

Key responsibilities:
- Centralized read access to preferences via `SettingsRepository`.
- Single source of truth for defaults and validation logic.
- Immediate runtime effect for theme changes.
- Background work synchronization on relevant preference updates.

**Section sources**
- [SettingsRepository.kt:11-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L140)
- [SettingsActivity.kt:14-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L47)
- [SettingsFragment.kt:59-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L247)
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- [NewsReaderApplication.kt:35-68](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L68)

## Architecture Overview
The Settings system follows a repository pattern:
- The Settings screen writes only through the UI and preference framework.
- Consumers read through `SettingsRepository`, which normalizes, validates, and returns safe values.
- Theme switching is applied globally via `AppCompatDelegate`.
- Scheduling-related preferences trigger immediate reconciliation of background work.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "SettingsActivity"
participant Fragment as "SettingsFragment"
participant Repo as "SettingsRepository"
participant Sp as "SharedPreferences"
participant Theme as "AppCompatDelegate"
participant Scheduler as "SyncScheduler"
User->>Activity : Open Settings
Activity->>Sp : Read dark_mode
Activity->>Theme : Set night mode before onCreate
Activity->>Fragment : Attach SettingsFragment
User->>Fragment : Toggle dark_mode
Fragment->>Theme : SetDefaultNightMode()
Fragment->>Activity : Recreate()
User->>Fragment : Change update_interval/auto_update/wifi_only/scheduled time
Fragment->>Repo : Read current settings
Fragment->>Scheduler : reconcile()
Scheduler->>Sp : Update WorkManager schedules
```

**Diagram sources**
- [SettingsActivity.kt:14-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L47)
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [SettingsRepository.kt:11-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L140)

## Detailed Component Analysis

### SettingsRepository
`SettingsRepository` is the single typed interface to the default preference file. It:
- Exposes typed properties for every setting.
- Validates numeric strings and clamps them to safe bounds.
- Provides special handling for “Never” values that map to nullable days.
- Tracks whether scheduled time has been explicitly set.
- Includes legacy migration helpers to copy old values from an older preference file into the current one.

Important behaviors:
- `updateIntervalMillis`: Parses string milliseconds, enforces a minimum interval, and falls back to a default if invalid.
- `imageCacheSizeMb`: Parses megabytes and clamps within a safe range; intended to be read once at process start.
- `cacheKeepDays` and `autoCleanupDays`: Return `null` for “Never”, otherwise parse integer days.
- `scheduledTimeSet`: Distinguishes “never configured” from “scheduled for 00:00”.
- `migrateLegacy` and `migrateFrom`: Copy only absent keys and convert types appropriately.

```mermaid
classDiagram
class SettingsRepository {
+Long updateIntervalMillis
+Boolean autoUpdateEnabled
+Boolean updateOnStart
+Boolean wifiOnly
+Boolean notificationsEnabled
+Boolean darkMode
+Boolean keepFavorites
+Int imageCacheSizeMb
+Int scheduledHour
+Int scheduledMinute
+Boolean scheduledTimeSet
+Boolean isWorkScheduleReconciled
+Int? cacheKeepDays
+Int? autoCleanupDays
+markWorkScheduleReconciled()
<<companion>>
+migrateLegacy(context)
+migrateFrom(defaults, legacy)
}
```

**Diagram sources**
- [SettingsRepository.kt:11-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L140)

Validation and defaults:
- Interval floor prevents excessively frequent syncs.
- Image cache size is bounded to avoid disabling caching or reserving excessive memory.
- “Never” is represented as `null` for day-based settings.
- Migration is idempotent and type-safe.

**Section sources**
- [SettingsRepository.kt:15-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L82)
- [SettingsRepository.kt:84-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L84-L140)

### SettingsActivity
Responsibilities:
- Reads `dark_mode` from `SharedPreferences` before calling `super.onCreate()` so the activity uses the correct theme immediately.
- Sets the toolbar and attaches `SettingsFragment`.
- Handles navigation up.

Theme application:
- Uses `AppCompatDelegate.localNightMode` based on the stored preference.

**Section sources**
- [SettingsActivity.kt:14-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L47)

### SettingsFragment
Responsibilities:
- Loads `preferences.xml` and wires up preference behaviors.
- Manages notification permissions and system channel state.
- Provides custom summaries for list preferences.
- Handles theme switching and forces activity recreation.
- Opens time picker for scheduled updates.
- Triggers OPML import/export and cache cleanup.
- Reconciles background work when scheduling-related preferences change.

Key flows:
- Theme toggle: Updates `AppCompatDelegate.setDefaultNightMode` and recreates the activity.
- Notification switch: Requests permission if needed and updates UI state accordingly.
- Scheduled time: Persists hour and minute and updates the preference summary.
- Cache cleanup: Delegates to `CleanupWorker` using current settings.
- Download removal: Cancels downloads, clears Glide caches, and removes stored files.

```mermaid
flowchart TD
Start(["onCreatePreferences"]) --> LoadPrefs["Load preferences.xml"]
LoadPrefs --> Setup["Wire preference listeners"]
Setup --> ThemeToggle{"dark_mode changed?"}
ThemeToggle --> |Yes| ApplyTheme["Apply night mode<br/>Recreate activity"]
ThemeToggle --> |No| ScheduleCheck{"Scheduling key changed?"}
ScheduleCheck --> |Yes| Reconcile["SyncScheduler.reconcile()"]
ScheduleCheck --> |No| End(["Idle"])
ApplyTheme --> End
Reconcile --> End
```

**Diagram sources**
- [SettingsFragment.kt:59-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L75)
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)

**Section sources**
- [SettingsFragment.kt:59-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L247)
- [SettingsFragment.kt:249-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L362)
- [SettingsFragment.kt:364-437](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L364-L437)
- [SettingsFragment.kt:439-478](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L478)

### preferences.xml
Defines the complete user-facing settings surface:
- Display category with dark mode toggle.
- Updates category with interval, auto-update, update-on-start, scheduled time, and Wi-Fi-only options.
- Notifications category with app-level toggle and link to system settings.
- Cache category with keep-days, auto-cleanup, favorites retention, download usage, remove downloads, image cache size, and manual clean cache.
- Feeds and categories management links.
- Import/export OPML actions.

Defaults are declared directly in XML and later stamped by `PreferenceManager.setDefaultValues` during application startup.

**Section sources**
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)

### Theme System
The app uses Material 3 DayNight themes:
- `Theme.NewsReader` extends `Theme.Material3.DayNight.NoActionBar`.
- Color roles are defined in `values/colors.xml` and overridden in `values-night/colors.xml`.
- Dark mode is controlled by `AppCompatDelegate.setDefaultNightMode` at application startup and by the Settings toggle.

```mermaid
graph LR
Prefs["dark_mode preference"] --> AppInit["NewsReaderApplication.onCreate"]
Prefs --> SettingsToggle["SettingsFragment.dark_mode listener"]
AppInit --> NightMode["AppCompatDelegate.setDefaultNightMode"]
SettingsToggle --> NightMode
NightMode --> Theme["Theme.NewsReader"]
Theme --> ColorsDay["values/colors.xml"]
Theme --> ColorsNight["values-night/colors.xml"]
```

**Diagram sources**
- [NewsReaderApplication.kt:45-59](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L45-L59)
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)

**Section sources**
- [themes.xml:1-49](file://app/src/main/res/values/themes.xml#L1-L49)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)
- [NewsReaderApplication.kt:45-59](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L45-L59)
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)

## Dependency Analysis
- `SettingsActivity` depends on `SettingsFragment` and reads `SharedPreferences` for initial theme.
- `SettingsFragment` depends on `SettingsRepository` for validated settings and triggers `SyncScheduler` for scheduling changes.
- `NewsReaderApplication` initializes defaults, migrates legacy settings, and applies global night mode.
- `SettingsRepository` depends on `SharedPreferences` and provides migration helpers.

```mermaid
graph TB
Activity["SettingsActivity"] --> Fragment["SettingsFragment"]
Fragment --> Repo["SettingsRepository"]
Repo --> Sp["SharedPreferences"]
Fragment --> Scheduler["SyncScheduler"]
App["NewsReaderApplication"] --> Repo
App --> Theme["AppCompatDelegate"]
```

**Diagram sources**
- [SettingsActivity.kt:14-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L47)
- [SettingsFragment.kt:59-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L247)
- [SettingsRepository.kt:11-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L140)
- [NewsReaderApplication.kt:35-68](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L68)

**Section sources**
- [SettingsActivity.kt:14-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L47)
- [SettingsFragment.kt:59-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L247)
- [SettingsRepository.kt:11-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L140)
- [NewsReaderApplication.kt:35-68](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L68)

## Performance Considerations
- `imageCacheSizeMb` is documented as read once at process start; live resizing is not implied. Changes apply after restart.
- Background scheduling reconciliation occurs only for specific keys to avoid unnecessary WorkManager churn.
- Validation clamps values to prevent extreme configurations that could degrade performance.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and how the code handles them:
- **Preference load errors**: `SettingsFragment` catches exceptions while loading preferences and shows a toast with an error message.
- **Invalid image cache size**: The fragment validates input and shows a toast explaining allowed bounds; invalid values are rejected.
- **Notification permission missing**: The fragment checks runtime permission and guides users to system settings if needed.
- **Scheduled time not taking effect**: Only scheduling-related keys trigger reconciliation; ensure the changed key is in the scheduling set.
- **Legacy settings not migrated**: Migration runs once; verify the migration flag and that the old preference file exists.

**Section sources**
- [SettingsFragment.kt:59-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L59-L75)
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsFragment.kt:249-273](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L273)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [SettingsRepository.kt:116-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L116-L140)

## Conclusion
The Settings and Preferences system is centered around a typed repository that encapsulates validation, defaults, and migration. The UI provides a clear preference screen with immediate runtime effects for theme changes and background scheduling. Defaults are declarative in XML and applied at startup, while consumers read through `SettingsRepository` to ensure consistent, safe values. Adding new settings requires updating the repository, preference XML, and any UI wiring or background scheduling logic.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### How to Add a New Setting
Steps:
1. Define the preference in `preferences.xml` with a unique key, title, summary, and default value.
2. Add a typed property in `SettingsRepository` with validation and default fallbacks.
3. If the setting affects background work, add its key to the scheduling set in `SettingsFragment` so changes reconcile immediately.
4. If the setting affects UI appearance, handle it in `SettingsFragment` or activities as needed.
5. Add tests in `SettingsRepositoryTest` to cover defaults, validation, and edge cases.

Example references:
- Preference definition: [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- Repository property and validation: [SettingsRepository.kt:15-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L82)
- Scheduling reconciliation keys: [SettingsFragment.kt:452-463](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L452-L463)
- Test coverage patterns: [SettingsRepositoryTest.kt:43-100](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt#L43-L100)

**Section sources**
- [preferences.xml:1-152](file://app/src/main/res/xml/preferences.xml#L1-L152)
- [SettingsRepository.kt:15-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L82)
- [SettingsFragment.kt:452-463](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L452-L463)
- [SettingsRepositoryTest.kt:43-100](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt#L43-L100)

### Migrating Preference Schemas
Use the existing migration pattern:
- For legacy files: call `SettingsRepository.migrateLegacy(context)` during application startup.
- For programmatic migrations: use `SettingsRepository.migrateFrom(defaults, legacy)` to copy absent keys and convert types safely.
- Ensure migration runs only once using the internal flag.

References:
- Legacy migration entry point: [SettingsRepository.kt:116-120](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L116-L120)
- Generic migration helper: [SettingsRepository.kt:122-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L122-L140)
- Application startup integration: [NewsReaderApplication.kt:38-43](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L38-L43)
- Tests validating migration behavior: [SettingsRepositoryTest.kt:134-208](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt#L134-L208)

**Section sources**
- [SettingsRepository.kt:116-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L116-L140)
- [NewsReaderApplication.kt:38-43](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L38-L43)
- [SettingsRepositoryTest.kt:134-208](file://app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt#L134-L208)

### Responding to Preference Changes
- For scheduling-related preferences, `SettingsFragment` reconciles background work immediately.
- For theme changes, the fragment applies night mode and recreates the activity.
- For other settings, consumers should read from `SettingsRepository` where appropriate.

References:
- Scheduling keys and reconciliation: [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- Theme change handler: [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)

**Section sources**
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)