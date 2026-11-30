# Troubleshooting & FAQ

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [SettingsFragment.kt](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [SyncResultTest.kt](file://app/src/test/java/com/newsreader/service/SyncResultTest.kt)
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
This document is a practical troubleshooting and FAQ guide for NewsReader. It focuses on diagnosing feed parsing errors, sync failures, memory pressure, notification problems, and device compatibility issues. It also provides performance optimization tips, debugging techniques, log analysis methods, known limitations, and escalation procedures for complex cases.

The app supports RSS 2.0, Atom, RDF, and JSON Feed 1.1, with conditional requests, full article extraction, categories, offline reading, scheduled updates, and WorkManager-based background sync.

**Section sources**
- [README.md:5-58](file://README.md#L5-L58)

## Project Structure
At a high level, the app separates UI, background work, data access, remote transport, and parsing:

- UI layer: Activities, fragments, dialogs, and adapters.
- Background work: WorkManager workers and schedulers.
- Service layer: Sync orchestration, parsing, notifications, and OPML handling.
- Data layer: Room database, DAOs, repository, preferences, and models.
- Remote layer: OkHttp-based HTTPS transport with conditional requests and redirect/retry handling.
- Utilities: Network status, sanitization, readability extraction, and helpers.

```mermaid
graph TB
UI["UI Layer<br/>Activities, Fragments, Dialogs"] --> Work["Background Work<br/>WorkManager Workers"]
Work --> Service["Service Layer<br/>Sync, Parsing, Notifications"]
Service --> Repo["Data Repository<br/>Room + Preferences"]
Service --> Parser["Feed Parsers<br/>RSS/Atom/RDF + JSON Feed"]
Parser --> Transport["Remote Transport<br/>OkHttp + Policy"]
Repo --> DB["Local Database<br/>Room"]
```

[No sources needed since this diagram shows conceptual structure]

## Core Components
- RssSyncService: Orchestrates per-feed and batch sync, network checks, Wi-Fi policy, conditional requests, and failure recording.
- RssParser and JsonFeedParser: Parse XML feeds and JSON Feed documents, including malformed-item resilience and expired-feed handling.
- FeedFetcher: HTTPS-only transport with size limits, content-type validation, redirects, conditional headers, and bounded retry behavior.
- NewsRepository: Central data access surface for feeds, articles, categories, reader content, and transactional writes.
- NotificationService: Creates channels, enforces permissions, and posts new-article notifications.
- SettingsFragment: Preference UI, OPML import/export, cache cleanup, image cache configuration, and download removal.
- MainActivity: User-triggered refresh, offline indicator, drawer state, and sync status display.
- CleanupWorker: Scheduled deletion of old read articles based on retention settings.
- SyncScheduler: Single owner of periodic, scheduled, manual, startup, and add-feed WorkManager jobs.
- RssSyncWorker: Converts sync outcomes into WorkManager verdicts and re-arms scheduled runs.

**Section sources**
- [RssSyncService.kt:19-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L80)
- [RssParser.kt:18-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L71)
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)
- [FeedFetcher.kt:25-57](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L57)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [NotificationService.kt:22-46](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L46)
- [SettingsFragment.kt:43-75](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L43-L75)
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [CleanupWorker.kt:15-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L49)
- [SyncScheduler.kt:26-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L26-L65)
- [RssSyncWorker.kt:27-66](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L27-L66)

## Architecture Overview
The sync path connects user actions or schedules to background work, which calls the service layer, then the parser and transport, and finally persists results through the repository.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "MainActivity"
participant Scheduler as "SyncScheduler"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Parser as "RssParser / JsonFeedParser"
participant Fetcher as "FeedFetcher"
participant Repo as "NewsRepository"
participant Notify as "NotificationService"
User->>Activity : Pull-to-refresh or menu refresh
Activity->>Service : syncAllFeeds(trigger=MANUAL)
Service->>Fetcher : fetchFeed(url, etag, lastModified)
Fetcher-->>Service : FeedResponse (200/304/redirect/retry/error)
Service->>Parser : parseFeed(url, id)
Parser->>Fetcher : fetchArticle(url) when full text is needed
Parser-->>Service : Feed + Articles
Service->>Repo : upsertArticleFromFetch()
Service->>Repo : updateFeedValidators()
Service-->>Worker : SyncResult
Worker->>Notify : showSyncNotification(result)
Worker-->>Activity : Result.success/failure/retry
```

**Diagram sources**
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [NewsRepository.kt:146-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L146-L153)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [RssSyncWorker.kt:90-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L94)

## Detailed Component Analysis

### Feed Parsing Errors
Symptoms:
- “No readable feed document at this address.”
- Malformed items disappear while siblings are kept.
- Expired JSON Feeds do not insert articles but remain subscribed.

Root causes:
- Invalid URL or non-feed response.
- Content type mismatch or unsupported encoding.
- Malformed XML/JSON.
- JSON Feed marked as expired.

Resolution steps:
1. Verify the feed URL is valid and reachable over HTTPS.
2. Check whether the server returns an allowed content type.
3. Inspect logs tagged with `RssParser` and `RssSyncService`.
4. For JSON Feed, confirm the envelope is valid and items have titles or links.
5. If the feed is expired, accept that no new articles will be inserted.

```mermaid
flowchart TD
Start(["Parse Feed"]) --> Fetch["Fetch Document"]
Fetch --> ValidType{"Allowed Content Type?"}
ValidType --> |No| FailType["Fail: Content Type Error"]
ValidType --> |Yes| Dialect{"XML or JSON Feed?"}
Dialect --> |XML| XmlParse["XML Stream Parse"]
Dialect --> |JSON| JsonParse["JSON Envelope + Items"]
XmlParse --> ItemLoop["Process Each Item"]
JsonParse --> ItemLoop
ItemLoop --> Malformed{"Malformed Item?"}
Malformed --> |Yes| DropItem["Drop Item, Keep Siblings"]
Malformed --> |No| BuildArticle["Build Article"]
BuildArticle --> Done(["Return Feed + Articles"])
DropItem --> Done
FailType --> End(["Failure"])
```

**Diagram sources**
- [RssParser.kt:78-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L78-L92)
- [RssParser.kt:102-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L102-L114)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

**Section sources**
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [RssParser.kt:78-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L78-L92)
- [RssParser.kt:102-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L102-L114)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

### Sync Issues and Deferrals
Symptoms:
- Sync does not run on mobile data when Wi-Fi only is enabled.
- Periodic sync appears skipped after reboot.
- Manual refresh shows a transient error message.

Root causes:
- No network available.
- Wi-Fi-only restriction at global or per-feed level.
- Server returning 429/503 with Retry-After.
- Legacy WorkManager requests stacking before reconciliation.

Resolution steps:
1. Confirm connectivity and that the device has internet capability.
2. Disable Wi-Fi-only if you need cellular updates.
3. Wait for Retry-After or reduce update frequency.
4. Reconcile schedules by opening Settings; the scheduler cancels legacy work once.

```mermaid
flowchart TD
Start(["Start Sync"]) --> NetCheck{"Network Available?"}
NetCheck --> |No| DeferNoNet["Defer: NO_NETWORK"]
NetCheck --> |Yes| WifiOnly{"Global WiFi Only?"}
WifiOnly --> |Yes| DeferWifi["Defer: WIFI_ONLY_RESTRICTED"]
WifiOnly --> |No| LoopFeeds["Iterate Feeds"]
LoopFeeds --> PerFeedWifi{"Per-feed WiFi Only?"}
PerFeedWifi --> |Yes| SkipFeed["Skip Feed"]
PerFeedWifi --> |No| Fetch["Fetch + Parse + Persist"]
Fetch --> Outcome{"Success / Failure"}
Outcome --> Success["Record Synced"]
Outcome --> Failure["Record Failure"]
DeferNoNet --> End(["Deferred"])
DeferWifi --> End
Success --> End
Failure --> End
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

### Memory Problems and Image Cache
Symptoms:
- Slow scrolling or out-of-memory crashes.
- Images not loading after clearing downloads.
- Download storage usage remains high.

Resolution steps:
1. Adjust the Glide image cache size in Settings.
2. Use Remove Downloads to clear queued work, downloaded media, Glide disk/memory caches, and orphaned files without deleting read state.
3. Use Clean Cache to age out old read articles according to retention rules.
4. Monitor the downloads usage summary in Settings.

```mermaid
flowchart TD
Start(["Memory Pressure"]) --> CheckCache["Check Image Cache Size Setting"]
CheckCache --> Tune["Tune Glide Image Cache Size"]
Tune --> ClearDownloads["Remove Downloads"]
ClearDownloads --> ClearGlide["Clear Glide Disk + Memory Caches"]
ClearGlide --> ClearFiles["Delete Downloaded Media + Orphaned Files"]
ClearFiles --> UpdateUsage["Update Usage Summary"]
Start --> AgeRead["Clean Old Read Articles"]
AgeRead --> Retention["Apply Retention Rule"]
```

**Diagram sources**
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsFragment.kt:394-433](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L394-L433)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

**Section sources**
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsFragment.kt:394-433](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L394-L433)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

### Notifications Not Showing
Symptoms:
- New articles do not trigger notifications.
- Permission prompt never appears.
- Channel disabled in system settings.

Resolution steps:
1. Enable notifications in the app’s Settings.
2. Grant POST_NOTIFICATIONS permission on Android 13+.
3. Ensure system notifications are enabled and the channel is not disabled.
4. Confirm the app is not deferring sync due to network restrictions.

```mermaid
flowchart TD
Start(["Show Notification"]) --> TriggerCheck{"Manual or Deferred?"}
TriggerCheck --> |Yes| Skip["Skip Notification"]
TriggerCheck --> |No| Eligible["Filter Initial Import + Unique Articles"]
Eligible --> AppEnabled{"App Notifications Enabled?"}
AppEnabled --> |No| Stop["Stop"]
AppEnabled --> |Yes| PermCheck{"POST_NOTIFICATIONS Granted?"}
PermCheck --> |No| Stop
PermCheck --> |Yes| SysEnabled{"System Notifications On?"}
SysEnabled --> |No| Stop
SysEnabled --> |Yes| ChannelEnabled{"Channel Enabled?"}
ChannelEnabled --> |No| Stop
ChannelEnabled --> |Yes| Post["Post Notification"]
```

**Diagram sources**
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

**Section sources**
- [NotificationService.kt:22-46](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L46)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [SettingsFragment.kt:84-105](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L84-L105)
- [SettingsFragment.kt:249-273](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L273)

### Device Compatibility
Known constraints:
- Minimum SDK is API 21; modern APIs are guarded.
- Connectivity checks use legacy paths on pre-API 23 devices to avoid crashes.
- Large-width tablet layouts are not part of version 1.0.

Resolution steps:
- Avoid relying on tablet-specific layouts.
- Test on API 21–22 devices for connectivity code paths.
- Ensure cleartext HTTP is blocked unless explicitly allowed for local tests.

**Section sources**
- [RssSyncService.kt:180-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L180-L209)
- [README.md:50-58](file://README.md#L50-L58)

## Dependency Analysis
Key runtime dependencies:
- UI depends on repository flows and triggers sync via the service.
- Service depends on parsers and repository.
- Parsers depend on the remote transport.
- WorkManager workers convert service outcomes into retries or failures.
- Scheduler owns all sync-related work names and tags.

```mermaid
graph LR
MainActivity --> RssSyncService
MainActivity --> SyncScheduler
RssSyncService --> RssParser
RssSyncService --> JsonFeedParser
RssParser --> FeedFetcher
JsonFeedParser --> FeedFetcher
RssSyncService --> NewsRepository
RssSyncWorker --> RssSyncService
RssSyncWorker --> NotificationService
SyncScheduler --> RssSyncWorker
```

**Diagram sources**
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [RssSyncWorker.kt:90-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L94)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)

**Section sources**
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncWorker.kt:90-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L90-L94)
- [SyncScheduler.kt:182-210](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L182-L210)

## Performance Considerations
- Conditional requests: ETag and Last-Modified reduce bandwidth and speed up sync when feeds are unchanged.
- Bounded transport: Feed and article bodies are size-capped; gzip overhead is accounted for.
- Retry policy: One automatic retry for 429/503 honors Retry-After with a maximum wait cap.
- Image cache: Glide’s disk and memory caches can be tuned and cleared from Settings.
- Offline reads: Full article text can be extracted and stored separately for offline viewing.
- Scheduled cleanup: Automatic deletion of old read articles prevents unbounded growth.

Optimization recommendations:
- Prefer feeds that publish full article content to avoid extra HTML fetches.
- Use Wi-Fi-only updates if cellular data is expensive.
- Increase image cache size cautiously on devices with ample RAM.
- Reduce update interval only when necessary; minimum periodic interval is enforced.
- Use Remove Downloads to reclaim space without losing read history.

**Section sources**
- [FeedFetcher.kt:49-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L49-L102)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)
- [FeedFetcher.kt:243-260](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L243-L260)
- [RssSyncService.kt:92-138](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L92-L138)
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

## Troubleshooting Guide

### Common Issues and Resolutions

#### Feed Parsing Fails
- Check URL validity and HTTPS availability.
- Confirm content type is allowed for feeds.
- Look for `RssParser` and `RssSyncService` logs around the failing feed.
- For JSON Feed, validate envelope and item fields.
- If the feed is expired, expect zero new articles.

**Section sources**
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [RssParser.kt:78-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L78-L92)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

#### Sync Does Not Run
- Verify network connectivity and Wi-Fi-only settings.
- Check global and per-feed Wi-Fi-only flags.
- Allow time for Retry-After backoff.
- Open Settings to reconcile WorkManager schedules.

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [SyncScheduler.kt:176-180](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L176-L180)

#### Notifications Are Missing
- Enable app notifications and grant POST_NOTIFICATIONS on Android 13+.
- Ensure system notifications and the channel are enabled.
- Confirm sync was not deferred due to network restrictions.

**Section sources**
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [SettingsFragment.kt:84-105](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L84-L105)
- [SettingsFragment.kt:249-273](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L249-L273)

#### Memory or Storage Pressure
- Tune Glide image cache size in Settings.
- Remove Downloads to clear media and caches.
- Clean Cache to age out old read articles.
- Monitor downloads usage summary.

**Section sources**
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsFragment.kt:394-433](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L394-L433)
- [SettingsFragment.kt:339-362](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L339-L362)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

#### Manual Refresh Crashes or Shows Generic Error
- The UI catches unexpected exceptions and displays a generic refresh failure message.
- Check logs tagged with `MainActivity` for stack traces.
- Validate feed URLs and network conditions.

**Section sources**
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [MainActivity.kt:635-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L635-L653)

### Debugging Techniques
- Filter logs by tags: `RssParser`, `RssSyncService`, `MainActivity`, `SettingsFragment`, `CleanupWorker`.
- Reproduce with one feed first to isolate server-side issues.
- Toggle Wi-Fi-only off temporarily to rule out transport restrictions.
- Use Settings to reconcile schedules and observe changes.
- For JSON Feed issues, test with minimal envelopes and items.

**Section sources**
- [RssParser.kt:62-70](file://app/src/main/java/com/newsreader/service/RssParser.kt#L62-L70)
- [RssSyncService.kt:140-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L156)
- [MainActivity.kt:421-427](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L421-L427)
- [SettingsFragment.kt:67-74](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L67-L74)
- [CleanupWorker.kt:40-48](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L40-L48)

### Log Analysis Methods
- Search for “Network error” or “Error parsing feed” under `RssParser`.
- Search for “Transport error”, “Invalid feed address”, “Network error syncing feed”, and “Error syncing feed” under `RssSyncService`.
- Look for “Refresh crashed” under `MainActivity`.
- Check `SettingsFragment` logs for preference load, recreation, OPML export/import, cache cleanup, and remove downloads failures.
- Check `CleanupWorker` logs for cleanup failures.

**Section sources**
- [RssParser.kt:62-70](file://app/src/main/java/com/newsreader/service/RssParser.kt#L62-L70)
- [RssSyncService.kt:140-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L156)
- [MainActivity.kt:421-427](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L421-L427)
- [SettingsFragment.kt:67-74](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L67-L74)
- [SettingsFragment.kt:311-335](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L311-L335)
- [SettingsFragment.kt:353-359](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L353-L359)
- [SettingsFragment.kt:428-431](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L428-L431)
- [CleanupWorker.kt:40-48](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L40-L48)

### Known Limitations
- Dedicated large-width tablet layouts are not included in version 1.0.
- Cleartext HTTP is blocked; only HTTPS is allowed in production.
- Minimum supported Android version is API 21.
- Some older devices require legacy connectivity checks to avoid crashes.
- A single malformed JSON Feed item is dropped while other items are retained.
- Expired JSON Feeds are accepted but produce no new articles.

**Section sources**
- [README.md:50-58](file://README.md#L50-L58)
- [README.md:135-146](file://README.md#L135-L146)
- [RssSyncService.kt:180-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L180-L209)
- [JsonFeedParser.kt:49-53](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L49-L53)

### Escalation Procedures
If standard steps fail:
1. Collect logs from the problematic component tags.
2. Reproduce with a minimal set of feeds and disable Wi-Fi-only temporarily.
3. Export OPML to verify subscription integrity.
4. Clear downloads and image caches, then retry.
5. If the issue persists, escalate with:
   - Device model and Android version.
   - Feed URL and observed HTTP behavior.
   - Relevant log excerpts.
   - Steps already attempted.

**Section sources**
- [SettingsFragment.kt:298-317](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L298-L317)
- [SettingsFragment.kt:320-337](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L320-L337)
- [SettingsFragment.kt:394-433](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L394-L433)

## Conclusion
Most NewsReader issues fall into predictable categories: network restrictions, feed format problems, notification permissions, and storage pressure. The service and worker layers provide clear signals through structured outcomes, logs, and user-visible messages. By following the diagnostic steps, tuning performance settings, and using the provided controls, most problems can be resolved without developer intervention.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Frequently Asked Questions

Q: Why does my feed say it cannot be reached?
A: Check connectivity, Wi-Fi-only settings, and server availability. Logs under `RssSyncService` and `RssParser` indicate transport vs parse failures.

Q: Why are some JSON Feed items missing?
A: Malformed items are dropped while siblings survive. Also check whether the feed is expired.

Q: Why does sync skip on mobile data?
A: Global or per-feed Wi-Fi-only settings defer sync. Disable Wi-Fi-only or connect to Wi-Fi.

Q: Why are notifications not showing?
A: Ensure app notifications are enabled, POST_NOTIFICATIONS is granted on Android 13+, and the system channel is enabled.

Q: How do I free memory or storage?
A: Use Remove Downloads to clear media and caches, and Clean Cache to age out old read articles.

Q: What is the minimum Android version?
A: API 21. Tablet-wide layouts are not part of version 1.0.

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [JsonFeedParser.kt:49-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L49-L65)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [SettingsFragment.kt:202-229](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L202-L229)
- [SettingsFragment.kt:394-433](file://app/src/main/java/com/newsreader/ui/SettingsFragment.kt#L394-L433)
- [README.md:50-58](file://README.md#L50-L58)