# Core Features

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ManageFeedsActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt)
- [ManageCategoriesActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [AddFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt)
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
NewsReader is an Android RSS reader that lets users subscribe to feeds, organize them into categories, read articles safely, and keep content up to date through background synchronization. The core user workflows are:

- Add, edit, and delete feeds.
- Create and manage categories.
- Assign feeds to categories.
- Browse articles by feed, category, favorites, unread status, or all items.
- Read articles with sanitized HTML and optional full-text extraction.
- Mark articles as read/unread and favorite them.
- Trigger manual refreshes and rely on scheduled background sync.

The project’s README summarizes these capabilities and provides installation, usage, and technical background.

**Section sources**
- [README.md:5-48](file://README.md#L5-L48)
- [README.md:72-84](file://README.md#L72-L84)

## Project Structure
At a high level, the app follows a layered structure:

- UI layer: Activities, dialogs, and adapters for navigation, feed/category management, article lists, and article reading.
- Service layer: Feed parsing, full-content fetching, HTML sanitization, and synchronization orchestration.
- Data layer: Room entities, DAOs, repository access, preferences, remote transport, and download storage.
- Work layer: Scheduling and cleanup using WorkManager.

```mermaid
graph TB
MainActivity["MainActivity<br/>Navigation, list, filters"] --> ManageFeedsActivity["ManageFeedsActivity<br/>Feed CRUD"]
MainActivity --> ManageCategoriesActivity["ManageCategoriesActivity<br/>Category CRUD"]
MainActivity --> ArticleDetailActivity["ArticleDetailActivity<br/>HTML reader"]
ManageFeedsActivity --> AddFeedDialog["AddFeedDialog<br/>Add feed workflow"]
ArticleDetailActivity --> HtmlSanitizer["HtmlSanitizer<br/>Safe HTML rendering"]
ArticleDetailActivity --> RssParser["RssParser<br/>Full content fetcher"]
MainActivity --> RssSyncService["RssSyncService<br/>Background sync"]
RssSyncService --> RssParser
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [RssParser.kt:18-24](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L24)
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)

**Section sources**
- [README.md:86-104](file://README.md#L86-L104)

## Core Components
This section maps the main user-facing features to their implementation anchors.

| Feature | Primary UI Entry Point | Supporting Service/Data | User Workflow Summary |
|---|---|---|---|
| Feed management | `ManageFeedsActivity` | `AddFeedDialog`, `EditFeedDialog`, `NewsRepository` | Open Manage Feeds, add/edit/delete feeds, observe fetch results. |
| Category organization | `ManageCategoriesActivity` | `AddCategoryDialog`, `EditCategoryDialog`, `NewsRepository` | Create categories, assign feeds via Edit Feed. |
| Article list and navigation | `MainActivity` | `ArticleListViewModel`, `ArticleAdapter`, `NewsRepository` | Select All/Unread/Favorites/Categories/Feeds; search and filter. |
| Article reading | `ArticleDetailActivity` | `HtmlSanitizer`, `ReadabilityExtractor`, `RssParser`, `DownloadStore` | Open article, render sanitized HTML, optionally extract full text, download media. |
| Background synchronization | `RssSyncService` | `RssParser`, `SettingsRepository`, `WorkScheduler` | Manual pull-to-refresh, startup sync, periodic sync, per-feed WiFi-only policy. |

**Section sources**
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)

## Architecture Overview
The application uses a clear separation between presentation, business logic, data persistence, and background work.

```mermaid
sequenceDiagram
participant User as "User"
participant Main as "MainActivity"
participant Repo as "NewsRepository"
participant Sync as "RssSyncService"
participant Parser as "RssParser"
participant Remote as "FeedFetcher"
participant DB as "Room Database"
User->>Main : Pull to refresh or tap Refresh
Main->>Sync : syncAllFeeds(context, repository, MANUAL)
Sync->>Repo : getAllFeedsSync()
loop For each feed
Sync->>Parser : parseFeed(url, feedId)
Parser->>Remote : fetchFeed(url, etag, lastModified)
alt 304 Not Modified
Remote-->>Parser : notModified=true
Parser-->>Sync : no body
Sync->>Repo : updateFeedValidators(feedId, etag, lastModified)
else New or changed document
Remote-->>Parser : bytes, headers
Parser->>DB : upsert articles
Parser-->>Sync : parsed feed + articles
Sync->>Repo : updateFeedSyncMetadata(...)
end
end
Sync-->>Main : SyncResult(inserted, failures, trigger)
Main-->>User : Toast or status line
```

**Diagram sources**
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)

## Detailed Component Analysis

### Feed Management Operations
Feed management covers adding new subscriptions, editing existing ones, and deleting them. The UI surface is `ManageFeedsActivity`, which displays a list of feeds and opens dialogs for mutations. Adding a feed validates the URL, enqueues a WorkManager job, and observes its progress.

Key behaviors:
- Add feed dialog collects name, display name, URL, category, full-text retrieval preference, image download preference, and WiFi-only sync preference.
- Duplicate URLs and malformed URLs are handled before enqueueing.
- After successful save, the activity shows feedback and observes whether the initial fetch succeeded or failed.
- Editing a feed can update metadata and mark it deleted; deletion is confirmed through the edit dialog.

```mermaid
flowchart TD
Start(["Open Manage Feeds"]) --> ListFeeds["Observe feeds from repository"]
ListFeeds --> TapAdd{"Tap Add?"}
TapAdd --> |Yes| ShowDialog["Show AddFeedDialog"]
ShowDialog --> ValidateUrl["Validate and normalize URL"]
ValidateUrl --> EnqueueWork["Enqueue RssSyncWorker"]
EnqueueWork --> ObserveWork["Observe WorkInfo"]
ObserveWork --> Success{"Succeeded?"}
Success --> |Yes| ShowSaved["Show saved/fetching feedback"]
Success --> |No| ShowError["Show error feedback"]
TapAdd --> |No| TapRow{"Tap row?"}
TapRow --> |Yes| EditFeed["Open EditFeedDialog"]
EditFeed --> UpdateOrDelete["Update or delete feed"]
UpdateOrDelete --> End(["Updated list"])
ShowSaved --> End
ShowError --> End
```

**Diagram sources**
- [ManageFeedsActivity.kt:58-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L58-L94)
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)

Configuration options exposed during feed creation include:
- Retrieve full article text when the feed publishes only a summary.
- Download all pictures for offline use.
- Restrict updates to Wi-Fi.

These options map directly to fields on the `Feed` entity and influence both sync behavior and reader behavior.

**Section sources**
- [ManageFeedsActivity.kt:58-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L58-L94)
- [ManageFeedsActivity.kt:145-195](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L145-L195)
- [AddFeedDialog.kt:175-202](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L175-L202)
- [Feed.kt:24-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L60)

### Category Organization System
Categories provide grouping for feeds. Users create categories through `ManageCategoriesActivity` and assign feeds to categories through the feed edit flow. Categories appear in the drawer alongside feeds, unread counts, and special views such as uncategorized.

Important points:
- Category list is observed reactively from the repository.
- Adding or editing a category posts a result back to the managing activity.
- A feed’s `categoryId` is nullable, so feeds can be uncategorized.
- The drawer groups categories, uncategorized feeds, and categorized feeds separately.

```mermaid
classDiagram
class Category {
+long id
+string name
+int order
+string addRequestId
}
class Feed {
+long id
+string name
+string url
+string displayName
+long categoryId
+boolean isFavorite
+boolean retrieveFullText
+boolean downloadAllPictures
+boolean wifiOnly
+long lastUpdateTime
+string description
+string addRequestId
+long lastSyncAttemptTime
+string lastSyncError
+string etag
+string lastModified
+getEffectiveDisplayName() string
}
Feed --> Category : "optional category"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)

**Section sources**
- [ManageCategoriesActivity.kt:32-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L32-L63)
- [ManageCategoriesActivity.kt:83-103](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L83-L103)
- [MainActivity.kt:196-249](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L196-L249)
- [Feed.kt:9-30](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L30)

### Article Reading Interface with HTML Sanitization
The article reader renders HTML safely in a WebView. It supports:
- Displaying stored article content, description, or extracted full text.
- Sanitizing HTML to remove dangerous elements and attributes.
- Validating links and images before loading them.
- Handling external destinations declared by JSON Feed publishers.
- Offline mode with placeholder images and blocked network requests.
- Optional full-text extraction when enabled for a feed and the feed has no usable body.

```mermaid
flowchart TD
OpenArticle["Open ArticleDetailActivity"] --> LoadArticle["Observe article by ID"]
LoadArticle --> DecideContent{"Has usable content?"}
DecideContent --> |Reader HTML available| UseReader["Use stored reader HTML"]
DecideContent --> |Summary/description available| UseSummary["Use content or description"]
DecideContent --> |No content| NoBody["Render empty state with original link"]
UseReader --> Sanitize["HtmlSanitizer.sanitize(html, articleLink)"]
UseSummary --> Sanitize
NoBody --> Wrap["Wrap sanitized HTML in safe template"]
Sanitize --> Wrap
Wrap --> Render["Load into WebView"]
Render --> NetworkCheck{"Online?"}
NetworkCheck --> |No| BlockImages["Block images and show placeholder"]
NetworkCheck --> |Yes| AllowAllowed["Allow validated HTTP(S) resources"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

Security and safety measures include:
- JavaScript disabled in the WebView.
- File and content access disabled.
- Mixed content never allowed.
- External links opened in the device browser after validation.
- Only whitelisted structural HTML tags and attributes are retained.
- Relative references are resolved against the original article URL and revalidated.
- Oversized content is rejected early to prevent memory pressure.

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)

### Background Synchronization Mechanisms
Background synchronization is coordinated by `RssSyncService`. It checks connectivity and Wi-Fi restrictions, iterates over subscribed feeds, parses documents, handles conditional requests, persists articles, and records sync metadata and errors.

Key characteristics:
- Manual refresh runs inline from the Activity and returns a structured `SyncResult`.
- Per-feed Wi-Fi-only settings override global Wi-Fi-only settings.
- ETag and Last-Modified validators reduce bandwidth and server load.
- Failed feeds record attempt time and error messages without blocking other feeds.
- The main screen displays honest sync status, preferring failure information over stale timestamps.

```mermaid
sequenceDiagram
participant UI as "MainActivity"
participant Sync as "RssSyncService"
participant Settings as "SettingsRepository"
participant Repo as "NewsRepository"
participant Parser as "RssParser"
UI->>Sync : syncAllFeeds(context, repository, trigger)
Sync->>Settings : wifiOnly
Sync->>Repo : getAllFeedsSync()
loop Each feed
alt Feed is Wi-Fi only and not on Wi-Fi
Sync-->>UI : skip feed
else Attempt sync
Sync->>Parser : parseFeed(feed.url, feed.id)
Parser-->>Sync : parsed feed + articles or 304
Sync->>Repo : upsert articles and update metadata
end
end
Sync-->>UI : SyncResult
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [MainActivity.kt:435-443](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L435-L443)

## Dependency Analysis
The following diagram highlights how core components depend on each other across layers.

```mermaid
graph LR
UI_Main["MainActivity"] --> Repo["NewsRepository"]
UI_Feeds["ManageFeedsActivity"] --> Repo
UI_Cats["ManageCategoriesActivity"] --> Repo
UI_Detail["ArticleDetailActivity"] --> Repo
UI_Detail --> Sanitizer["HtmlSanitizer"]
UI_Detail --> Parser["RssParser"]
Sync["RssSyncService"] --> Parser
Sync --> Repo
Parser --> Remote["FeedFetcher"]
Repo --> DB["Room Entities<br/>Feed, Article, Category"]
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)
- [RssParser.kt:18-24](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L24)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)

Coupling observations:
- UI components depend on `NewsRepository` rather than directly on DAOs, improving cohesion and testability.
- `RssSyncService` depends on `RssParser` for parsing and on `SettingsRepository` for policy decisions.
- `ArticleDetailActivity` depends on `HtmlSanitizer` for safe rendering and on `RssParser` only for optional full-content fetching.
- `Feed` holds both presentation-related fields (`displayName`) and sync-related fields (`etag`, `lastModified`, `lastSyncError`).

Potential circular dependencies are avoided because services do not import UI classes, and UI classes do not import service internals beyond public entry points.

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [Feed.kt:9-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L60)

## Performance Considerations
- Conditional requests: ETag and Last-Modified reduce bandwidth and server load by returning 304 responses when feeds have not changed.
- Parsing isolation: XML parsing is transport-independent and runs off the main thread.
- Reader rendering: HTML sanitization and readability extraction run on background dispatchers; oversized content is rejected early.
- Image handling: Offline mode replaces images with placeholders instead of attempting network requests.
- Sync batching: Failed feeds are recorded without stopping the rest of the batch.
- UI responsiveness: LiveData/Flow-based observation keeps lists and drawers synchronized with database changes.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and where they are handled:

| Issue | Where It Appears | How It Is Handled |
|---|---|---|
| No network connectivity | `RssSyncService` | Returns a deferred result and logs that no network is available. |
| Wi-Fi-only restriction active | `RssSyncService` | Defers sync when global or per-feed Wi-Fi-only is set but the device is not on Wi-Fi. |
| Malformed or invalid feed URL | `AddFeedDialog`, `RssSyncService` | Shows field-level error or marks the feed as permanently failed. |
| Feed fetch fails | `RssSyncService` | Records attempt time and error message; does not block other feeds. |
| Article link unsafe | `ArticleDetailActivity` | Blocks opening the link and shows a warning toast. |
| No article text available | `ArticleDetailActivity` | Renders a fallback message with a link to open the original page. |
| WebView resource blocked | `ArticleDetailActivity` | Blocks non-validated resources; serves placeholder images while offline. |

Practical troubleshooting steps:
- If feeds do not update, check the main screen’s sync status line and any per-feed error shown in Manage Feeds.
- If an article appears blank, verify whether the feed only contains a summary and whether full-text retrieval is enabled for that feed.
- If images are missing offline, confirm that the device is offline and that the reader is showing the placeholder box.
- If adding a feed fails, inspect the URL normalization and duplicate URL handling in the add dialog.

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:142-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L157)
- [AddFeedDialog.kt:175-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L175-L239)
- [ArticleDetailActivity.kt:390-405](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L390-L405)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

## Conclusion
NewsReader implements a complete feed reader experience: users can manage feeds and categories, browse and search articles, read sanitized HTML safely, and rely on robust background synchronization. The architecture separates UI, parsing, sanitization, repository access, and scheduling, making the system maintainable and testable. Security is emphasized through strict URL validation, HTML sanitization, and controlled WebView configuration. Configuration options allow users to tailor sync behavior, offline downloads, and full-text extraction to their needs.

[No sources needed since this section summarizes without analyzing specific files]