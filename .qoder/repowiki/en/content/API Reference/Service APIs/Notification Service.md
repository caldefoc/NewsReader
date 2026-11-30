# Notification Service

<cite>
**Referenced Files in This Document**
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [SyncTrigger.kt](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [NewsReaderApplication.kt](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt)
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
This document provides detailed API documentation for the `NotificationService` component that handles system notifications for the NewsReader application. It explains how notification channels are created, how background sync results become user-visible notifications, and how user taps on notifications navigate to relevant articles or feed lists. It also documents permission requirements, Android integration points, lifecycle considerations, accessibility implications, styling behavior, and best practices for background task notifications.

The current implementation focuses on post-sync summary notifications rather than ongoing progress notifications with incremental progress bars. Background work is coordinated by WorkManager through `RssSyncWorker`, which calls `NotificationService.showSyncNotification` after a sync run completes.

## Project Structure
The notification-related code spans the service layer, UI navigation, and application initialization:

```mermaid
graph TB
App["NewsReaderApplication"] --> Channel["NotificationService.createNotificationChannel()"]
Worker["RssSyncWorker"] --> SyncService["RssSyncService.syncAllFeeds() / syncFeed()"]
SyncService --> Result["SyncResult"]
Worker --> Notify["NotificationService.showSyncNotification()"]
Notify --> Manager["Android NotificationManager"]
Notify --> MainActivity["MainActivity"]
Notify --> ArticleDetailActivity["ArticleDetailActivity"]
```

**Diagram sources**
- [NewsReaderApplication.kt:61-61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61-L61)
- [NotificationService.kt:27-40](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L40)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [MainActivity.kt:121-132](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L132)
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)

**Section sources**
- [NotificationService.kt:22-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L122)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [MainActivity.kt:121-132](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L132)
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)

## Core Components
- `NotificationService`: A Kotlin object responsible for creating the notification channel and posting sync result notifications.
- `RssSyncWorker`: A WorkManager worker that executes sync operations and delegates notification posting to `NotificationService`.
- `RssSyncService`: The business logic that fetches feeds, persists articles, and returns structured sync results.
- `SyncResult` and related types: Data structures describing what a sync run achieved, including inserted article IDs, failures, triggers, and per-feed outcomes.
- `MainActivity` and `ArticleDetailActivity`: UI components that handle user interaction when a notification is tapped.

Key responsibilities:
- Create and guard the Android notification channel.
- Decide whether a sync result should produce a visible notification.
- Build an inbox-style notification summarizing new articles by feed.
- Attach a pending intent that navigates to either a single article or a filtered main screen.
- Persist a monotonic notification ID sequence to avoid collisions across app runs.

**Section sources**
- [NotificationService.kt:22-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L122)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)

## Architecture Overview
The notification flow is event-driven around background sync completion:

```mermaid
sequenceDiagram
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant Notify as "NotificationService"
participant System as "Android NotificationManager"
participant Main as "MainActivity"
participant Detail as "ArticleDetailActivity"
WM->>Worker : Execute sync request
Worker->>Service : syncAllFeeds() or syncFeed()
Service->>Repo : Read feeds, persist articles
Repo-->>Service : Feed and article state
Service-->>Worker : SyncResult
Worker->>Notify : showSyncNotification(context, result)
Notify->>System : notify(id, notification)
Note over Notify,System : User taps notification
System->>Main : Launch MainActivity with feed filter
System->>Detail : Launch ArticleDetailActivity with article_id
```

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [MainActivity.kt:121-132](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L132)
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)

## Detailed Component Analysis

### NotificationService API

#### Channel Creation
`createNotificationChannel(context)` ensures the Android notification channel exists on API 26+. It:
- Checks the OS version.
- Retrieves the existing channel.
- Creates a channel with default importance if missing.
- Uses localized strings for the channel name and description.

This method is called during application startup so the channel is available before any background sync posts notifications.

**Section sources**
- [NotificationService.kt:27-40](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L40)
- [NewsReaderApplication.kt:61-61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61-L61)

#### Channel Enablement Check
`isChannelEnabled(context)` determines whether the configured channel is active. On pre-O devices it returns true; on O+ it checks that the channel exists and its importance is not disabled.

**Section sources**
- [NotificationService.kt:42-46](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L42-L46)

#### Sync Notification Posting
`showSyncNotification(context, result)` is the primary public API for turning a completed sync into a user-facing notification. Its decision logic includes:

- Skip manual refreshes, newly added feed initial imports, and deferred runs.
- Filter eligible feeds: exclude initial imports and invalid feed IDs.
- Deduplicate inserted article IDs across multiple synced feeds.
- Respect user settings (`notificationsEnabled`).
- Check runtime permissions on Android 13+ (`POST_NOTIFICATIONS`).
- Verify global notification enablement and channel enablement.
- Build an inbox-style notification listing feeds and counts.
- Attach a pending intent that opens either:
  - `ArticleDetailActivity` for one article.
  - `MainActivity` with a feed filter for multiple articles.
- Use a monotonic notification ID persisted in shared preferences.
- Catch `SecurityException` when posting, because permissions can be revoked between checks and the actual `notify()` call.

```mermaid
flowchart TD
Start(["showSyncNotification"]) --> CheckTrigger["Skip MANUAL, FEED_ADDED, DEFERRED"]
CheckTrigger --> Eligible["Filter eligible feeds<br/>and deduplicate article IDs"]
Eligible --> HasArticles{"Any articles?"}
HasArticles --> |No| EndSilent["Return without notification"]
HasArticles --> |Yes| CheckSettings["Check notificationsEnabled"]
CheckSettings --> PermissionCheck["Check POST_NOTIFICATIONS on TIRAMISU+"]
PermissionCheck --> GlobalCheck["Check areNotificationsEnabled()<br/>and isChannelEnabled()"]
GlobalCheck --> BuildIntent["Build PendingIntent<br/>single article or feed list"]
BuildIntent --> BuildStyle["Build InboxStyle lines per feed"]
BuildStyle --> BuildBuilder["Create NotificationCompat.Builder"]
BuildBuilder --> PostNotify["notificationManager.notify(id, notification)"]
PostNotify --> SecurityCatch{"SecurityException?"}
SecurityCatch --> |Yes| Ignore["Ignore silently"]
SecurityCatch --> |No| Done(["Done"])
```

**Diagram sources**
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

**Section sources**
- [NotificationService.kt:48-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L122)

#### Notification ID Sequence
`nextNotificationId(context)` maintains a monotonically increasing notification ID stored in a private SharedPreferences file. It wraps around safely and commits atomically.

**Section sources**
- [NotificationService.kt:115-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L115-L121)

### RssSyncWorker Integration

`RssSyncWorker` is the bridge between WorkManager and `NotificationService`:

- For a single-feed add operation, it updates worker progress with the saved feed ID.
- For a full sync, it calls `RssSyncService.syncAllFeeds`, then passes the resulting `SyncResult` to `NotificationService.showSyncNotification`.
- For a single feed sync, it posts a notification only when the feed produced inserted articles.
- It maps transient vs permanent failures to retry/failure verdicts for WorkManager.

```mermaid
classDiagram
class RssSyncWorker {
+doWork() Result
-syncOneFeed(app, feedId, trigger) Result
-syncEveryFeed(app, trigger) Result
-reportFailure(feedId, failure) Result
}
class NotificationService {
+createNotificationChannel(context) void
+showSyncNotification(context, result) void
-isChannelEnabled(context) Boolean
-nextNotificationId(context) Int?
}
class RssSyncService {
+syncAllFeeds(context, repository, trigger) SyncResult
+syncFeed(feed, repository, context) FeedSyncOutcome
}
class SyncResult {
+insertedArticleIds Long[]
+failures FeedSyncFailure[]
+feedsAttempted Int
+deferredReason DeferredReason?
+trigger SyncTrigger
+syncedFeeds FeedSyncOutcome.Synced[]
}
RssSyncWorker --> RssSyncService : "executes sync"
RssSyncWorker --> NotificationService : "posts notification"
RssSyncService --> SyncResult : "returns"
```

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [NotificationService.kt:22-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L122)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)

**Section sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

### User Interaction Handling

When a user taps a notification:

- If exactly one new article was inserted, the pending intent launches `ArticleDetailActivity` with an article ID extra.
- If multiple articles were inserted, the pending intent launches `MainActivity` with a feed ID array extra. `MainActivity.applyNotificationSource` converts this into a query source and clears filters/search.

```mermaid
sequenceDiagram
participant User as "User"
participant System as "Android System"
participant Notify as "NotificationService"
participant Main as "MainActivity"
participant Detail as "ArticleDetailActivity"
User->>System : Tap notification
alt Single article
System->>Detail : Intent with article_id
Detail->>Detail : Load article by id
else Multiple articles
System->>Main : Intent with EXTRA_NOTIFICATION_FEED_IDS
Main->>Main : applyNotificationSource()
Main->>Main : Set feed source and ALL filter
end
```

**Diagram sources**
- [NotificationService.kt:67-77](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L67-L77)
- [MainActivity.kt:121-132](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L132)
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)

**Section sources**
- [NotificationService.kt:67-77](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L67-L77)
- [MainActivity.kt:121-132](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L132)
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)

### Notification Lifecycle Management

Lifecycle responsibilities:

- **App startup**: `NewsReaderApplication` creates the notification channel once.
- **Background execution**: `RssSyncWorker` runs sync work under WorkManager constraints and backoff policies.
- **Post-sync**: `NotificationService.showSyncNotification` decides whether to post a notification based on trigger type, eligibility, settings, permissions, and system notification state.
- **User action**: Tapping a notification launches the appropriate activity and sets UI state accordingly.
- **Cleanup**: Notifications are auto-cancelable; there is no explicit cancellation of ongoing notifications because the current implementation does not use ongoing progress notifications.

```mermaid
stateDiagram-v2
[*] --> ChannelCreated
ChannelCreated --> BackgroundSync : "WorkManager triggers RssSyncWorker"
BackgroundSync --> SyncComplete : "RssSyncService returns SyncResult"
SyncComplete --> NotificationSkipped : "Manual, Feed Added, Deferred, No Articles, Disabled"
SyncComplete --> NotificationPosted : "Eligible and Enabled"
NotificationPosted --> UserTapped : "User taps notification"
UserTapped --> ArticleDetail : "Single article"
UserTapped --> MainActivity : "Multiple articles"
NotificationSkipped --> [*]
ArticleDetail --> [*]
MainActivity --> [*]
```

**Diagram sources**
- [NewsReaderApplication.kt:61-61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61-L61)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [MainActivity.kt:121-132](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L132)
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)

**Section sources**
- [NewsReaderApplication.kt:61-61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61-L61)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

### Permission Requirements

- **Android 13+**: Runtime permission `Manifest.permission.POST_NOTIFICATIONS` is checked before posting.
- **Global notification setting**: `NotificationManagerCompat.areNotificationsEnabled()` must return true.
- **Channel enabled**: `isChannelEnabled` verifies the channel is not disabled.
- **Permission revocation safety**: Posting catches `SecurityException` because the permission may be revoked between the guard check and the actual `notify()` call.

**Section sources**
- [NotificationService.kt:58-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L58-L62)
- [NotificationService.kt:108-112](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L108-L112)

### Accessibility Considerations

Current notification behavior:

- Uses localized strings for titles, summaries, and per-feed lines.
- Uses plural resources for counts.
- Does not currently set explicit content descriptions for notification actions because the current notification has no custom action buttons.
- Does not currently set `setOnlyAlertOnce` or explicit sound/vibration configuration beyond defaults for pre-O devices.

UI accessibility notes from related activities:

- `MainActivity` uses content descriptions for drawer rows and menu items.
- `ArticleDetailActivity` marks the article title as an accessibility heading.

These patterns are good references for future notification enhancements such as adding action buttons with clear content descriptions.

**Section sources**
- [NotificationService.kt:78-99](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L78-L99)
- [MainActivity.kt:276-284](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L276-L284)
- [ArticleDetailActivity.kt:206-213](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L206-L213)

### Notification Styling

- Small icon: app notification drawable.
- Title: localized string for new articles.
- Text: localized pluralized message about new articles.
- Style: `NotificationCompat.InboxStyle` with a summary line and one line per feed showing display name and inserted count.
- Priority: default priority.
- Auto-cancel: enabled.
- Defaults: on pre-O devices, default sound/vibration/light behavior is applied.

**Section sources**
- [NotificationService.kt:93-104](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L93-L104)

### Best Practices for Background Task Notifications

Observed best practices in this codebase:

- Do not notify for manual refreshes or initial feed imports.
- Respect user preference toggles for notifications.
- Respect Android permission model and global notification settings.
- Group and summarize results instead of spamming per-article notifications.
- Use meaningful pending intents that take users directly to relevant content.
- Avoid infinite retry loops by distinguishing transient and permanent failures at the worker level.

Areas where the current implementation differs from typical ongoing progress notifications:

- There is no ongoing notification with a visible progress bar.
- Progress updates are limited to WorkManager’s internal progress via `setProgress(workDataOf(...))`, not a user-visible ongoing notification.
- Background tasks are represented by a final summary notification rather than step-by-step progress.

**Section sources**
- [NotificationService.kt:48-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L62)
- [RssSyncWorker.kt:40-48](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L40-L48)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

## Dependency Analysis

```mermaid
graph LR
NotificationService["NotificationService"] --> SettingsRepository["SettingsRepository"]
NotificationService --> MainActivity["MainActivity"]
NotificationService --> ArticleDetailActivity["ArticleDetailActivity"]
NotificationService --> AndroidNotification["Android Notification APIs"]
RssSyncWorker["RssSyncWorker"] --> NotificationService
RssSyncWorker --> RssSyncService["RssSyncService"]
RssSyncService --> SyncResult["SyncResult"]
SyncResult --> SyncTrigger["SyncTrigger"]
```

**Diagram sources**
- [NotificationService.kt:18-20](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L18-L20)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)
- [SyncTrigger.kt:16-31](file://app/src/main/java/com/newsreader/service/SyncTrigger.kt#L16-L31)

Coupling and cohesion observations:

- `NotificationService` is cohesive around notification concerns but depends on UI classes for navigation targets.
- `RssSyncWorker` couples WorkManager lifecycle decisions with notification posting.
- `SyncResult` centralizes sync outcome data, improving clarity for both worker and notification logic.
- External dependencies include Android notification APIs, WorkManager, and app preferences.

Potential circular dependencies: none are evident in the analyzed files.

**Section sources**
- [NotificationService.kt:18-20](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L18-L20)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [SyncResult.kt:11-68](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L68)

## Performance Considerations

- Notification posting is lightweight and occurs after sync completion, avoiding blocking the main thread during network I/O.
- Deduplication of article IDs prevents duplicate lines in the notification summary.
- Using a monotonic notification ID avoids accidental overwrites and reduces collision risk.
- Skipping notifications for manual, feed-added, and deferred runs reduces unnecessary UI noise.
- WorkManager handles scheduling, retries, and device power constraints, keeping the app efficient.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Common issues and their likely causes:

- **No notification appears**:
  - Notifications disabled in settings.
  - Global notification permission denied.
  - Android 13+ runtime permission `POST_NOTIFICATIONS` not granted.
  - Notification channel disabled by user.
  - Sync result was deferred, manual, or had no eligible articles.

- **Notification posts but tapping does nothing**:
  - Pending intent flags or extras may not match expected activity behavior.
  - Activity launch mode or intent handling may need review if the app is already running.

- **Crash or silent failure on notification post**:
  - Permission revoked between check and `notify()` call.
  - Invalid notification channel or channel importance set to none.

- **Too many or too few notifications**:
  - Trigger classification may need adjustment.
  - Eligibility filtering may be too strict or too broad.

Recommended debugging steps:

1. Verify `settings.notificationsEnabled`.
2. Check `areNotificationsEnabled()` and channel existence/importance.
3. Confirm `POST_NOTIFICATIONS` permission on Android 13+.
4. Inspect `SyncResult.trigger`, `wasDeferred`, and `syncedFeeds`.
5. Validate pending intent extras and activity navigation logic.

**Section sources**
- [NotificationService.kt:48-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L62)
- [NotificationService.kt:108-112](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L108-L112)
- [RssSyncWorker.kt:135-153](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L135-L153)

## Conclusion
`NotificationService` provides a focused, safe, and user-respecting interface for displaying background sync results as system notifications. It integrates cleanly with WorkManager, respects Android permission and channel requirements, and routes user interactions to the most relevant UI. While it does not currently implement ongoing progress notifications, its design leaves room for extension: adding progress indicators, action buttons, and richer accessibility metadata would align it more closely with modern background task notification patterns.

[No sources needed since this section summarizes without analyzing specific files]