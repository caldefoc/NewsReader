# Settings & Configuration

<cite>
**Referenced Files in This Document**
- [SettingsActivity.kt](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt)
- [SettingsFragment.kt](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [preferences.xml](file://app/src/main/res/xml/preferences.xml)
- [arrays.xml](file://app/src/main/res/values/arrays.xml)
- [strings.xml](file://app/src/main/res/values/strings.xml)
- [colors.xml (night)](file://app/src/main/res/values-night/colors.xml)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [OpmlManager.kt](file://app/src/main/java/com/newsreader/service/OpmlManager.kt)
- [backup_rules.xml](file://app/src/main/res/xml/backup_rules.xml)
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
This document explains NewsReader’s settings and configuration system. It covers the AndroidX Preference-based UI, the typed `SettingsRepository` that centralizes preference access, runtime behavior updates such as sync scheduling and notification display, theme switching, OPML import/export, cache and download management, and backup-related persistence. The goal is to help developers understand how user preferences flow from the settings screen into background work, data operations, and UI state.

## Project Structure
The settings feature spans three main layers:

- **UI layer**: `SettingsActivity` hosts the settings screen and applies the dark/light theme before the layout is inflated. `SettingsFragment` defines the preference UI, handles user interactions, validates inputs, and triggers app-wide changes.
- **Configuration layer**: `SettingsRepository` provides a single typed view over the default shared preferences file. Consumers read through it rather than opening SharedPreferences directly.
- **Behavior layer**: Background workers and services react to preference changes. `SyncScheduler` reconciles WorkManager jobs; `NotificationService` creates channels and shows notifications; `OpmlManager` handles OPML import/export.

```mermaid
graph TB
Activity["SettingsActivity"] --> Fragment["SettingsFragment"]
Fragment --> Repository["SettingsRepository"]
Fragment --> Scheduler["SyncScheduler"]
Fragment --> Notification["NotificationService"]
Fragment --> Opml["OpmlManager"]
Repository --> Prefs["SharedPreferences"]
Scheduler --> Work["WorkManager"]
Notification --> SystemNotif["Android Notifications"]
```

**Diagram sources**
- [SettingsActivity.kt:10-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L10-L47)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsRepository.kt:11-14](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L14)
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [NotificationService.kt:22-40](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L40)
- [OpmlManager.kt:55-84](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L84)

**Section sources**
- [SettingsActivity.kt:10-53](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L10-L53)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsRepository.kt:11-14](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L14)

## Core Components

### SettingsActivity
`SettingsActivity` is the entry point for the settings screen. Its responsibilities are:

- Read the persisted dark mode value before calling `super.onCreate`.
- Apply `AppCompatDelegate` night mode so the activity inflates with the correct theme.
- Inflate the settings layout and attach a toolbar.
- Replace the container with `SettingsFragment`.

This early theme application is important because changing the theme after inflation would require an activity recreation anyway.

**Section sources**
- [SettingsActivity.kt:14-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L35)
- [SettingsActivity.kt:37-47](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L37-L47)

### SettingsFragment
`SettingsFragment` is the core of the settings UI. It implements `SharedPreferences.OnSharedPreferenceChangeListener` and uses AndroidX Preference components defined in `preferences.xml`.

Key responsibilities:

- Load the preference resource and initialize listeners.
- Manage notification permission and channel state.
- Handle theme switching by updating `AppCompatDelegate` and recreating the activity.
- Provide a time picker for scheduled updates.
- Launch OPML import/export flows using activity result contracts.
- Validate numeric input for image cache size.
- Trigger cache cleanup and download removal.
- Reconcile background sync when scheduling-related preferences change.

```mermaid
classDiagram
class SettingsFragment {
+onCreatePreferences(savedInstanceState, rootKey)
+onResume()
+onPause()
+onSharedPreferenceChanged(sharedPreferences, key)
-setupPreferences()
-refreshNotificationState()
-showTimePicker()
-importOpml()
-exportOpml()
-exportOpmlTo(uri)
-importOpmlFrom(uri)
-cleanCache()
-updateDownloadUsage()
-confirmRemoveDownloads()
-performRemoveDownloads()
}
```

**Diagram sources**
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsFragment.kt:84-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L84-L247)
- [SettingsFragment.kt:249-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L445)

**Section sources**
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsFragment.kt:77-82](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L77-L82)
- [SettingsFragment.kt:84-247](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L84-L247)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)

### SettingsRepository
`SettingsRepository` is the single typed interface to the default preference file. It encapsulates keys, defaults, validation bounds, and migration helpers.

Important behaviors:

- Exposes typed getters for update interval, auto-update, WiFi-only mode, notifications, dark mode, favorites preservation, scheduled time, and cache policies.
- Normalizes values, such as enforcing minimum intervals and clamping image cache size between configured bounds.
- Represents “Never” for cache cleanup as `null`, distinguishing disabled cleanup from a numeric retention period.
- Provides legacy migration utilities for older builds that used a different preference file or stored the update interval as a number instead of a string.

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
+migrateLegacy(context)
+migrateFrom(defaults, legacy)
}
```

**Diagram sources**
- [SettingsRepository.kt:11-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L82)
- [SettingsRepository.kt:84-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L84-L140)

**Section sources**
- [SettingsRepository.kt:11-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L82)
- [SettingsRepository.kt:84-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L84-L140)

### Preferences XML and Arrays
`preferences.xml` defines the full settings UI using `PreferenceCategory`, `SwitchPreferenceCompat`, `ListPreference`, and `EditTextPreference`. `arrays.xml` defines the human-readable entries and stored values for update intervals and cache retention options.

Categories include:

- Display: dark mode toggle.
- Updates: update interval, update on start, auto update, scheduled update time, WiFi only.
- Notifications: enable notifications and open Android notification settings.
- Cache: keep read items, auto cleanup, keep favorites, downloads usage, remove downloads, image cache size, clean cache now.
- Feeds: manage feeds.
- Categories: manage categories.
- Import/Export: import OPML and export OPML.

**Section sources**
- [preferences.xml:4-12](file://app/src/main/res/xml/preferences.xml#L4-L12)
- [preferences.xml:14-46](file://app/src/main/res/xml/preferences.xml#L14-L46)
- [preferences.xml:48-61](file://app/src/main/res/xml/preferences.xml#L48-L61)
- [preferences.xml:63-113](file://app/src/main/res/xml/preferences.xml#L63-L113)
- [preferences.xml:115-149](file://app/src/main/res/xml/preferences.xml#L115-L149)
- [arrays.xml:15-33](file://app/src/main/res/values/arrays.xml#L15-L33)
- [arrays.xml:35-51](file://app/src/main/res/values/arrays.xml#L35-L51)

## Architecture Overview
The settings architecture follows a clear separation between UI, configuration, and side effects:

1. User interacts with `SettingsFragment`.
2. `SettingsFragment` writes or reads preferences through `SettingsRepository`.
3. Scheduling-related changes call `SyncScheduler.reconcile()` to align WorkManager jobs.
4. Notification-related changes update UI state and rely on `NotificationService` for channel and permission checks.
5. OPML actions delegate to `OpmlManager`, which reads/writes XML and persists feeds/categories through the repository.

```mermaid
sequenceDiagram
participant User as "User"
participant Fragment as "SettingsFragment"
participant Repo as "SettingsRepository"
participant Scheduler as "SyncScheduler"
participant Notif as "NotificationService"
participant Opml as "OpmlManager"
User->>Fragment : Change scheduling preference
Fragment->>Repo : Read current settings
Fragment->>Scheduler : reconcile()
Scheduler-->>Fragment : Schedule updated
User->>Fragment : Toggle notifications
Fragment->>Repo : Read notificationsEnabled
Fragment->>Notif : Check channel and permissions
Notif-->>Fragment : Enabled state
Fragment-->>User : Updated summary
User->>Fragment : Export OPML
Fragment->>Opml : exportOpml(context, uri, feeds, categories)
Opml-->>Fragment : Success or failure
Fragment-->>User : Toast feedback
```

**Diagram sources**
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [SettingsFragment.kt:253-273](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L253-L273)
- [SettingsFragment.kt:303-317](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L303-L317)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [NotificationService.kt:42-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L42-L62)
- [OpmlManager.kt:332-337](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L332-L337)

## Detailed Component Analysis

### Theme Switching (Dark/Light Mode)
Theme switching is implemented in two places:

- `SettingsActivity` reads the persisted dark mode flag before creating the content view and sets `AppCompatDelegate.localNightMode`.
- `SettingsFragment` listens to the dark mode switch, immediately applies the new night mode, and recreates the activity so all screens reflect the change.

The dark theme resources are provided through the `values-night` resource directory, including colors for surfaces, outlines, and preference headers.

```mermaid
flowchart TD
Start(["User toggles Dark Mode"]) --> UpdatePref["Write dark_mode preference"]
UpdatePref --> ApplyTheme["Apply AppCompatDelegate night mode"]
ApplyTheme --> Recreate["Recreate activity"]
Recreate --> ActivityOnCreate["SettingsActivity onCreate"]
ActivityOnCreate --> ReadPref["Read dark_mode from SharedPreferences"]
ReadPref --> SetNight["Set localNightMode"]
SetNight --> End(["UI refreshed with selected theme"])
```

**Diagram sources**
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)
- [SettingsActivity.kt:14-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L35)
- [colors.xml (night):1-29](file://app/src/main/res/values-night/colors.xml#L1-L29)

**Section sources**
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)
- [SettingsActivity.kt:14-35](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt#L14-L35)
- [colors.xml (night):1-29](file://app/src/main/res/values-night/colors.xml#L1-L29)

### Notification Channel Configuration
Notifications are controlled by multiple conditions:

- App-level setting: `notifications_enabled`.
- Android permission: `POST_NOTIFICATIONS` on Android 13+.
- System notification setting: whether notifications are globally enabled.
- Channel status: whether the app’s notification channel exists and is not disabled.

`SettingsFragment.refreshNotificationState()` computes the effective state and updates the switch’s checked state and summary accordingly. `NotificationService.createNotificationChannel()` creates the channel on API 26+, and `isChannelEnabled()` reports its current importance.

```mermaid
flowchart TD
Start(["Open Settings"]) --> CheckPerm["Check POST_NOTIFICATIONS permission"]
CheckPerm --> CheckSystem["Check system notifications enabled"]
CheckSystem --> CheckChannel["Check notification channel enabled"]
CheckChannel --> CheckApp["Read notifications_enabled"]
CheckApp --> Compute["Compute effective state"]
Compute --> UpdateUI["Update switch and summary"]
```

**Diagram sources**
- [SettingsFragment.kt:249-273](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L273)
- [NotificationService.kt:27-46](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L46)
- [strings.xml:183-193](file://app/src/main/res/values/strings.xml#L183-L193)

**Section sources**
- [SettingsFragment.kt:249-273](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L273)
- [NotificationService.kt:27-46](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L46)
- [strings.xml:183-193](file://app/src/main/res/values/strings.xml#L183-L193)

### OPML Import/Export Settings
OPML import and export are exposed as non-persistent preferences that launch workflows:

- **Import**: opens a document picker, parses the OPML stream, and applies feeds and categories through `OpmlManager.importOpml`.
- **Export**: opens a create-document picker, then exports current feeds and categories through `OpmlManager.exportOpml`.

`OpmlManager` enforces a hard cap on imported feeds and categories, deduplicates feed URLs, preserves category structure where possible, and returns a structured result summarizing imported, skipped, failed, and truncated entries.

```mermaid
sequenceDiagram
participant User as "User"
participant Fragment as "SettingsFragment"
participant Picker as "Document Picker"
participant Opml as "OpmlManager"
participant Repo as "NewsRepository"
User->>Fragment : Tap Import OPML
Fragment->>Picker : Open document
Picker-->>Fragment : Return URI
Fragment->>Opml : importOpml(context, uri, repository)
Opml->>Repo : Insert categories and feeds
Repo-->>Opml : Transaction result
Opml-->>Fragment : Import result
Fragment-->>User : Show formatted summary
User->>Fragment : Tap Export OPML
Fragment->>Picker : Create document
Picker-->>Fragment : Return URI
Fragment->>Opml : exportOpml(context, uri, feeds, categories)
Opml-->>Fragment : File written
Fragment-->>User : Show exported toast
```

**Diagram sources**
- [SettingsFragment.kt:184-200](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L184-L200)
- [SettingsFragment.kt:303-337](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L303-L337)
- [OpmlManager.kt:78-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L95)
- [OpmlManager.kt:332-337](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L332-L337)

**Section sources**
- [SettingsFragment.kt:184-200](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L184-L200)
- [SettingsFragment.kt:303-337](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L303-L337)
- [OpmlManager.kt:55-84](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L84)
- [OpmlManager.kt:97-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L97-L176)
- [OpmlManager.kt:320-337](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L320-L337)

### Sync Preferences and Background Scheduling
Sync preferences include auto-update, update interval, WiFi-only mode, update-on-start, and scheduled update time. `SettingsFragment` registers a shared preference change listener for scheduling keys and calls `SyncScheduler.reconcile()`.

`SyncScheduler` is the single owner of background sync scheduling. It:

- Cancels legacy unnamed WorkManager requests once.
- Reconciles cleanup independently of auto-update.
- Creates or cancels periodic sync work based on `auto_update` and `update_interval`.
- Arms approximate daily scheduled runs based on `scheduled_hour` and `scheduled_minute`.
- Applies network constraints based on `wifi_only`.

```mermaid
flowchart TD
PrefChange["Scheduling preference changed"] --> Reconcile["SyncScheduler.reconcile()"]
Reconcile --> Cleanup["Reconcile cleanup schedule"]
Reconcile --> AutoUpdate{"Auto update enabled?"}
AutoUpdate --> |No| CancelPeriodic["Cancel periodic sync"]
AutoUpdate --> |Yes| EnqueuePeriodic["Enqueue periodic sync"]
EnqueuePeriodic --> Scheduled["Reconcile scheduled run"]
CancelPeriodic --> End(["Schedule consistent with settings"])
Scheduled --> End
```

**Diagram sources**
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)

**Section sources**
- [SettingsFragment.kt:452-463](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L452-L463)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)
- [SyncScheduler.kt:26-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L39)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:154-167](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L154-L167)
- [SyncScheduler.kt:219-223](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L219-L223)

### Validation Rules and Dynamic UI Updates
Validation and dynamic summaries are handled explicitly in `SettingsFragment`:

- **Image cache size**: accepts only integers within `MIN_IMAGE_CACHE_MB` and `MAX_IMAGE_CACHE_MB`; invalid values show a toast and reject the change.
- **List preferences**: custom `SummaryProvider` implementations avoid null summaries and fall back to a localized “Not set” message.
- **Scheduled time**: stores hour and minute separately and formats the summary using a localized format string.
- **Downloads usage**: reads completed download storage usage asynchronously and updates the preference summary.

```mermaid
flowchart TD
Input["User enters image cache size"] --> Parse["Parse string to integer"]
Parse --> Valid{"Value within allowed range?"}
Valid --> |No| Reject["Show invalid-range toast<br/>Reject change"]
Valid --> |Yes| Accept["Persist value<br/>Update summary"]
```

**Diagram sources**
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsRepository.kt:41-47](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L41-L47)
- [strings.xml:247-248](file://app/src/main/res/values/strings.xml#L247-L248)

**Section sources**
- [SettingsFragment.kt:107-151](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L107-L151)
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsFragment.kt:275-289](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L275-L289)
- [SettingsFragment.kt:364-382](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L364-L382)
- [SettingsRepository.kt:41-47](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L41-L47)
- [strings.xml:247-248](file://app/src/main/res/values/strings.xml#L247-L248)

### Data Persistence and Runtime Configuration Updates
`SettingsRepository` centralizes persistence. Most settings are simple booleans, integers, or strings backed by SharedPreferences. Some values have derived semantics:

- `updateIntervalMillis` coerces the stored value to at least the minimum interval.
- `imageCacheSizeMb` clamps the value to safe bounds.
- `cacheKeepDays` and `autoCleanupDays` return `null` for “Never”.
- `scheduledTimeSet` detects whether the user has actually configured a scheduled time.
- `isWorkScheduleReconciled` prevents repeated broad cancellation of WorkManager jobs.

Runtime updates occur when:

- Scheduling preferences change → `SyncScheduler.reconcile()`.
- Theme changes → `AppCompatDelegate.setDefaultNightMode()` and activity recreation.
- Notification settings change → UI state refresh and permission/channel checks.
- OPML import/export → repository transactions and file I/O.

**Section sources**
- [SettingsRepository.kt:15-82](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L15-L82)
- [SettingsFragment.kt:153-176](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L153-L176)
- [SettingsFragment.kt:439-445](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L439-L445)

### Preference Migration Strategies
Migration is handled by `SettingsRepository.migrateLegacy` and `SettingsRepository.migrateFrom`. The migration:

- Runs only once per install via a `legacy_settings_migrated` flag.
- Copies values from the legacy `settings` SharedPreferences into the default preference file.
- Skips keys already present in the destination.
- Converts the update interval from a numeric type to the string representation expected by `ListPreference`.
- Migrates known boolean keys safely.

This protects against crashes caused by mismatched types and ensures old user choices survive app upgrades.

**Section sources**
- [SettingsRepository.kt:112-140](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L112-L140)
- [arrays.xml:3-14](file://app/src/main/res/values/arrays.xml#L3-L14)

### Backup and Restore Functionality
Backup rules declare which files should be included in Android full backup and device transfer:

- Room database files, including WAL and journal sidecars.
- Default shared preferences file.
- Notification sequence preferences.
- Legacy-style settings preferences file.

Including WAL/journal files is important because Room runs in WAL mode; restoring without them can lose recent writes.

**Section sources**
- [backup_rules.xml:1-11](file://app/src/main/res/xml/backup_rules.xml#L1-L11)

## Dependency Analysis
The settings subsystem depends on several Android and app components:

- `SettingsFragment` depends on AndroidX Preference APIs, WorkManager, Glide, and app services.
- `SettingsRepository` depends only on Android SharedPreferences and PreferenceManager.
- `SyncScheduler` depends on WorkManager and `SettingsRepository`.
- `RssSyncService` reads `wifiOnly` from `SettingsRepository` and enforces network constraints.
- `NotificationService` reads `notificationsEnabled` and integrates with Android notification APIs.
- `OpmlManager` depends on XML parsing and the repository for feed/category persistence.

```mermaid
graph LR
Fragment["SettingsFragment"] --> Repo["SettingsRepository"]
Fragment --> Scheduler["SyncScheduler"]
Fragment --> Notif["NotificationService"]
Fragment --> Opml["OpmlManager"]
Repo --> Prefs["SharedPreferences"]
Scheduler --> Work["WorkManager"]
Service["RssSyncService"] --> Repo
Notif --> System["Android Notifications"]
```

**Diagram sources**
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsRepository.kt:11-14](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L14)
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)
- [NotificationService.kt:48-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L62)

**Section sources**
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [SettingsRepository.kt:11-14](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L11-L14)
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [RssSyncService.kt:34-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L51)
- [NotificationService.kt:48-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L62)

## Performance Considerations
- **Theme changes**: Recreating the activity forces a full UI rebuild. This is intentional to ensure consistent theming but should not be triggered frequently.
- **Background scheduling**: `SyncScheduler.reconcile()` avoids stacking duplicate WorkManager jobs by using unique names and tags.
- **Network checks**: `RssSyncService` performs network availability and Wi-Fi checks before fetching, preventing unnecessary work on metered networks when restricted.
- **Cache cleanup**: Manual cache cleaning reuses the same logic as the scheduled cleanup worker, ensuring consistency between manual and automatic operations.
- **Image cache size**: Changes apply on process restart because Glide’s disk cache cannot be resized live.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Notifications Do Not Appear
Check these conditions in order:

1. Is `notifications_enabled` true in settings?
2. Has the app been granted `POST_NOTIFICATIONS` on Android 13+?
3. Are notifications enabled globally in Android settings?
4. Is the app’s notification channel enabled and not set to `IMPORTANCE_NONE`?

If any condition fails, `SettingsFragment.refreshNotificationState()` will show a localized reason in the preference summary.

**Section sources**
- [SettingsFragment.kt:249-273](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L273)
- [NotificationService.kt:42-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L42-L62)
- [strings.xml:183-193](file://app/src/main/res/values/strings.xml#L183-L193)

### Scheduled Updates Do Not Run
Verify:

- Auto update is enabled.
- Update interval is valid and above the minimum enforced by `SyncScheduler`.
- A scheduled time has been configured.
- Network constraints allow the job to run.

`SettingsFragment` reconciles the schedule whenever scheduling-related preferences change.

**Section sources**
- [SettingsFragment.kt:452-463](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L452-L463)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [SyncScheduler.kt:257-270](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L257-L270)

### OPML Import Fails
Common causes:

- Selected file cannot be opened.
- Invalid feed URL.
- Feed already exists and is skipped.
- Document exceeds the maximum number of feeds or categories.

Use the formatted import summary returned by `OpmlManager.formatImportSummary` to diagnose failures.

**Section sources**
- [SettingsFragment.kt:320-337](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L320-L337)
- [OpmlManager.kt:78-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L95)
- [OpmlManager.kt:320-324](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L320-L324)

### Image Cache Size Is Rejected
The value must be a whole number between the configured minimum and maximum. If invalid, the preference change is rejected and a toast explains the allowed range.

**Section sources**
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsRepository.kt:41-47](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L41-L47)
- [strings.xml:247-248](file://app/src/main/res/values/strings.xml#L247-L248)

## Conclusion
NewsReader’s settings system combines a declarative AndroidX Preference UI with a centralized typed repository and explicit runtime reconciliation. This design keeps preference reading consistent, makes validation predictable, and ensures background behavior stays aligned with user choices. Theme switching, notification configuration, OPML import/export, cache policies, and sync scheduling are all wired through clear boundaries, making the system maintainable and testable.

[No sources needed since this section summarizes without analyzing specific files]