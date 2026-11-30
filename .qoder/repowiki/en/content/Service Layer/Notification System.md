# Notification System

<cite>
**Referenced Files in This Document**   
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [NewsReaderApplication.kt](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt)
- [strings.xml](file://app/src/main/res/values/strings.xml)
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
This document explains the notification system used by NewsReader to inform users about new articles fetched during background sync. It covers:
- The single notification channel and its lifecycle
- Background sync notifications for new articles
- How user interaction is handled through deep links
- Permission, settings, and Android version checks
- Current limitations around progress indicators and action buttons
- Android best practices and accessibility considerations

The implementation focuses on a concise, privacy-first design: notifications are generated locally after successful background fetches, with no push service or remote payload.

## Project Structure
The notification system spans several layers:
- Application initialization creates the notification channel
- WorkManager executes background syncs
- Sync logic returns structured results
- A dedicated service posts notifications
- The main activity handles navigation from notifications

```mermaid
graph TB
App["NewsReaderApplication<br/>Creates notification channel"] --> Channel["NotificationChannel<br/>newsreader_articles_v1"]
Worker["RssSyncWorker<br/>Background sync job"] --> Service["RssSyncService<br/>Fetch feeds"]
Service --> Result["SyncResult<br/>Structured outcome"]
Worker --> Notif["NotificationService<br/>Post notification"]
Notif --> Manager["System Notification Manager"]
Manager --> User["User taps notification"]
User --> Main["MainActivity<br/>Deep-link handling"]
```

**Diagram sources**
- [NewsReaderApplication.kt:35-61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L61)
- [NotificationService.kt:27-40](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L40)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-26](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L26)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)

**Section sources**
- [NewsReaderApplication.kt:35-61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L61)
- [NotificationService.kt:27-40](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L27-L40)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-26](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L26)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)

## Core Components
- NotificationService: Creates the notification channel, guards visibility, builds and posts the notification, and manages stable notification IDs.
- RssSyncWorker: Executes background sync jobs and decides retry/failure outcomes.
- RssSyncService: Performs feed fetching and returns structured results.
- SyncResult: Encapsulates sync outcomes, including inserted article IDs, failures, triggers, and deferred reasons.
- MainActivity: Interprets notification deep links and filters the article list accordingly.
- SettingsRepository: Provides the app-level “Enable Notifications” preference.
- NewsReaderApplication: Initializes the notification channel at process start.

Key responsibilities:
- Channel creation and validation
- Conditional posting based on trigger, settings, permissions, and system state
- Deep-linking to either a specific article or filtered article list
- Stable ID sequencing to avoid overwriting notifications

**Section sources**
- [NotificationService.kt:22-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L122)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-26](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L26)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)
- [SettingsRepository.kt:28-29](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L28-L29)
- [NewsReaderApplication.kt:61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61)

## Architecture Overview
The notification flow is driven by background work rather than manual refreshes.

```mermaid
sequenceDiagram
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant Notif as "NotificationService"
participant Sys as "NotificationManager"
participant UI as "MainActivity"
WM->>Worker : Execute background job
Worker->>Service : syncAllFeeds(trigger)
Service->>Repo : Fetch and persist articles
Repo-->>Service : Articles persisted
Service-->>Worker : SyncResult
Worker->>Notif : showSyncNotification(context, result)
Notif->>Sys : notify(id, notification)
Note over Notif,Sys : Only if eligible, enabled, and permitted
Sys-->>UI : User taps notification
UI->>UI : Apply notification source filter
```

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NotificationService.kt:48-112](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L112)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)

## Detailed Component Analysis

### NotificationChannel and Lifecycle
- Channel ID: `newsreader_articles_v1`
- Importance: default
- Description: localized via string resources
- Creation: performed once at application startup
- Validation: checks whether the channel exists and is not disabled

Lifecycle highlights:
- Channel creation is idempotent; existing channels are skipped
- On older Android versions, defaults are applied to notifications
- Channel enablement is checked before posting

Best practice alignment:
- Uses a named channel appropriate for API 26+
- Respects system notification settings and channel importance

**Section sources**
- [NotificationService.kt:23-46](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L23-L46)
- [NewsReaderApplication.kt:61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61)
- [strings.xml:187-189](file://app/src/main/res/values/strings.xml#L187-L189)

### Background Sync Notification Posting
Eligibility rules:
- Manual refresh and feed-added triggers do not post notifications
- Deferred runs (no network or Wi-Fi-only restriction) do not post
- Only non-initial-imported feeds with valid IDs are considered
- Duplicate article IDs are deduplicated across multiple sync attempts
- App-level notifications must be enabled
- Android 13+ requires runtime permission `POST_NOTIFICATIONS`
- System-wide notifications must be enabled
- Channel must exist and not be disabled

Notification content:
- Title and summary use pluralized strings
- Inbox-style lines summarize per-feed counts
- Small icon is provided
- Auto-cancel behavior is enabled
- Priority is default

Navigation behavior:
- Single article: deep link opens ArticleDetailActivity with the article ID
- Multiple articles: deep link opens MainActivity with an array of feed IDs
- Intent data includes a unique URI containing the notification sequence ID and a random UUID

Stable IDs:
- Notification IDs are sequenced using shared preferences to avoid collisions and overwrites

Error handling:
- SecurityException during notify is caught because permissions can be revoked between guard and delivery

**Section sources**
- [NotificationService.kt:48-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L122)
- [strings.xml:187-193](file://app/src/main/res/values/strings.xml#L187-L193)

### User Interaction Handling
When the user taps the notification:
- If one article was added, the app navigates directly to that article
- If multiple articles were added, the app filters the article list by the affected feed(s)
- Existing search and filters are cleared so the user sees the relevant content immediately

Implementation notes:
- MainActivity reads the extra feed IDs from the intent
- It sets the query source to either a single feed or a set of feeds
- It resets the filter to all articles and clears the search query

Accessibility note:
- The current notification does not include explicit content descriptions beyond standard notification text
- For improved TalkBack support, consider adding descriptive content when building notifications

**Section sources**
- [NotificationService.kt:67-77](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L67-L77)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)

### Progress Indicators and Action Buttons
Current status:
- No in-app progress indicator is shown for background sync via notifications
- No action buttons are attached to the notification
- The notification is informational only

Recommendations aligned with Android best practices:
- Use a progress notification for long-running syncs where appropriate
- Add action buttons such as “Open articles” or “View details”
- Group related notifications and use a group summary for batch updates
- Ensure actions are accessible and have clear labels

[No sources needed since this section provides general guidance]

### Creating Different Notification Types
The codebase currently implements one notification type:
- New articles summary after background sync

To extend it safely:
- Define additional channels for different purposes (for example, silent vs. audible)
- Keep each channel’s purpose narrow and user-controllable
- Map triggers to appropriate channels and behaviors
- Avoid mixing unrelated information into a single notification

[No sources needed since this section provides general guidance]

### Managing Notification Lifecycle
Key lifecycle points:
- Channel creation happens once at application startup
- Notifications are posted only under strict eligibility conditions
- Notification IDs are sequenced to prevent accidental overwrites
- Permissions may be revoked after the guard check; the notify call catches SecurityException

Operational guidance:
- Always re-check permissions before posting
- Respect both app-level and system-level notification toggles
- Avoid notifying for manual refreshes to prevent user confusion
- Use stable IDs when updating the same logical notification

**Section sources**
- [NewsReaderApplication.kt:61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61)
- [NotificationService.kt:48-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L122)

## Dependency Analysis
The notification system depends on several components:

```mermaid
classDiagram
class NotificationService {
+createNotificationChannel(context)
+showSyncNotification(context, result)
-nextNotificationId(context) Int?
}
class RssSyncWorker {
+doWork() Result
-syncOneFeed(app, feedId, trigger) Result
-syncEveryFeed(app, trigger) Result
}
class RssSyncService {
+syncAllFeeds(context, repository, trigger) SyncResult
+syncFeed(feed, repository, context) FeedSyncOutcome
}
class SyncResult {
+insertedArticleIds Long[]
+failures FeedSyncFailure[]
+feedsAttempted Int
+trigger SyncTrigger
+syncedFeeds FeedSyncOutcome.Synced[]
}
class MainActivity {
+applyNotificationSource(intent) Boolean
}
class SettingsRepository {
+notificationsEnabled Boolean
}
class NewsReaderApplication {
+onCreate() void
}
RssSyncWorker --> RssSyncService : "uses"
RssSyncWorker --> NotificationService : "posts notification"
NotificationService --> SettingsRepository : "reads preference"
NotificationService --> MainActivity : "deep links"
NewsReaderApplication --> NotificationService : "creates channel"
```

**Diagram sources**
- [NotificationService.kt:22-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L122)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-26](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L26)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)
- [SettingsRepository.kt:28-29](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L28-L29)
- [NewsReaderApplication.kt:61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61)

**Section sources**
- [NotificationService.kt:22-122](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L122)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncResult.kt:11-26](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L26)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)
- [SettingsRepository.kt:28-29](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L28-L29)
- [NewsReaderApplication.kt:61](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L61)

## Performance Considerations
- Deduplication: Article IDs are deduplicated across multiple sync attempts to avoid redundant notification lines
- Eligibility filtering: Early returns prevent unnecessary work when triggers, settings, or permissions disallow notifications
- Stable IDs: Sequential IDs reduce the risk of notification overwrites and improve consistency
- Minimal payload: Notifications carry lightweight summaries rather than full article content

Optimization opportunities:
- Batch similar notifications when many feeds update together
- Reuse PendingIntent instances where safe to reduce memory pressure
- Defer heavy operations off the notification thread

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:

- Notifications not appearing on Android 13+:
  - Ensure `POST_NOTIFICATIONS` permission is granted
  - Verify system notifications are enabled
  - Confirm the channel is not disabled

- Notifications suppressed even when enabled:
  - Check that the run was not manual or feed-added
  - Confirm the run was not deferred due to connectivity or Wi-Fi-only policy
  - Verify the app-level “Enable Notifications” setting is true

- Wrong screen opens after tapping:
  - Single-article notifications open the article detail
  - Multi-article notifications open the main list filtered by feed IDs
  - Ensure MainActivity receives the correct extras

- Channel-related errors:
  - Confirm the channel is created at application startup
  - Validate that the channel is not disabled in system settings

Permission and settings references:
- Android 13+ permission check
- System notification availability check
- Channel existence and importance check
- App-level notifications preference

**Section sources**
- [NotificationService.kt:58-62](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L58-L62)
- [NotificationService.kt:108-112](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L108-L112)
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)
- [SettingsRepository.kt:28-29](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L28-L29)

## Conclusion
NewsReader’s notification system is intentionally minimal and reliable:
- One focused channel for new articles
- Background-triggered notifications only
- Clear deep-link navigation
- Strong guards for permissions, settings, and system state

Future improvements should prioritize:
- Progress indicators for longer syncs
- Action buttons for common tasks
- Grouped notifications for batch updates
- Enhanced accessibility labels for screen readers

These changes would align the implementation more closely with modern Android notification best practices while preserving the app’s privacy-first approach.

[No sources needed since this section summarizes without analyzing specific files]