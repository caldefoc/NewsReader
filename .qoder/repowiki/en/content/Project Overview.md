# Project Overview

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [NewsReaderApplication.kt](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [SyncScheduler.kt](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt)
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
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
NewsReader is an Android RSS feed reader that lets users subscribe to feeds, organize them into categories, read articles locally, and keep their content up to date through background synchronization. It targets readers who want a private, offline-capable feed experience without analytics or advertising SDKs.

Key capabilities include:
- Feed management for RSS 2.0, Atom, RDF, and JSON Feed 1.1 documents.
- Categories and a navigation drawer showing feeds, categories, favorites, unread counts, and special views such as All, Unread, Favorites, and Favorite Feeds.
- Article reading with sanitized HTML, image support, external link handling, and optional full-text extraction when feeds publish only summaries.
- Background sync using WorkManager, conditional HTTP requests, per-feed Wi-Fi-only policy, and user-configurable update intervals.
- Offline reading with explicit downloads for images and media, bounded per-file and total storage quotas, and a size-capped image cache.

Target audience:
- Everyday readers who want to collect news from multiple sources and read it later.
- Power users who need categories, search, filtering, favorites, OPML import/export, and scheduled updates.
- Developers who want a clean Room-based architecture, repository pattern, WorkManager scheduling, and safe WebView rendering.

Use cases:
- Add feeds and group them by topic.
- Read articles on the go, even without internet.
- Keep a curated list of favorite articles and favorite feeds.
- Sync automatically at a chosen interval or manually when needed.

Technical highlights:
- Local persistence through Room.
- Repository abstraction over DAOs.
- WorkManager-based periodic and scheduled sync.
- Conditional requests using `ETag` and `Last-Modified`.
- Reader-mode extraction and HTML sanitization.
- Secure WebView configuration and external browser integration.

**Section sources**
- [README.md:1-160](file://README.md#L1-L160)

## Project Structure
The app follows a layered structure:
- UI layer: Activities, fragments, adapters, dialogs, and view models.
- Service layer: Feed parsing, synchronization, notifications, and reader utilities.
- Data layer: Room entities, DAOs, repository, preferences, remote transport, and download bookkeeping.
- Work layer: Scheduling and cleanup workers.

```mermaid
graph TB
UI["UI Layer<br/>Activities, ViewModels, Adapters"] --> Repo["Data Repository<br/>NewsRepository"]
Repo --> DAOs["Room DAOs<br/>Articles, Feeds, Categories"]
Repo --> DB["Room Database"]
UI --> Service["Sync & Parsing Services"]
Service --> Remote["Remote Transport<br/>FeedFetcher"]
Service --> Repo
UI --> Work["WorkManager Scheduling"]
Work --> Service
UI --> Download["Offline Downloads<br/>DownloadStore"]
Download --> Storage["App Files<br/>downloads directory"]
```

**Diagram sources**
- [NewsReaderApplication.kt:11-33](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L11-L33)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [RssSyncService.kt:19-38](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L38)
- [SyncScheduler.kt:35-39](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L35-L39)
- [DownloadStore.kt:51-56](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L56)

**Section sources**
- [README.md:86-104](file://README.md#L86-L104)
- [NewsReaderApplication.kt:11-33](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L11-L33)

## Core Components
This section summarizes the main building blocks and how they relate to the project’s features.

- Application bootstrap: Initializes the database, repository, download store, default preferences, dark mode, and notification channels.
- Main screen: Displays articles, manages filters, handles refresh, and drives the navigation drawer.
- Article detail: Renders sanitized article content, supports offline placeholders, external links, favorites, sharing, and explicit downloads.
- Repository: Centralizes data operations for categories, feeds, articles, and reader content.
- Sync service: Fetches feeds, applies conditional requests, persists articles, and reports success or failure.
- Scheduler: Owns periodic, scheduled, manual, startup, and add-feed sync work.
- Download store: Manages offline file admission, quota enforcement, completion, and cleanup.

Practical examples:
- Adding feeds: Use the main screen’s add-feed dialog; the repository validates URLs and prevents duplicates.
- Organizing categories: Create categories and assign feeds; the drawer shows category sections and unread counts.
- Reading articles offline: Enable full-text extraction per feed if needed, then explicitly download linked images or media for offline playback.

**Section sources**
- [NewsReaderApplication.kt:35-68](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L35-L68)
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [DownloadStore.kt:77-96](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L96)

## Architecture Overview
At runtime, the UI observes local data through the repository. Background sync fetches remote feeds, parses them, and writes results back to the database. The scheduler ensures sync runs periodically, at a scheduled time, or on demand. Offline reading uses a WebView configured for safety, with optional full-text extraction and explicit media downloads.

```mermaid
sequenceDiagram
participant User as "User"
participant MainActivity as "MainActivity"
participant RssSyncService as "RssSyncService"
participant NewsRepository as "NewsRepository"
participant Room as "Room Database"
participant WorkManager as "WorkManager"
User->>MainActivity : Open app
MainActivity->>WorkManager : reconcileOnLaunch()
WorkManager-->>MainActivity : Schedule periodic/scheduled sync
User->>MainActivity : Pull-to-refresh or tap refresh
MainActivity->>RssSyncService : syncAllFeeds(context, repository, MANUAL)
RssSyncService->>NewsRepository : getAllFeedsSync()
NewsRepository->>Room : Query feeds
Room-->>NewsRepository : List<Feed>
RssSyncService->>RssSyncService : Parse feed with validators
RssSyncService->>NewsRepository : upsertArticleFromFetch(...)
NewsRepository->>Room : Insert/update articles
RssSyncService-->>MainActivity : SyncResult
MainActivity-->>User : Show status or error
```

**Diagram sources**
- [MainActivity.kt:79-87](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L79-L87)
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [NewsRepository.kt:146-147](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L146-L147)

## Detailed Component Analysis

### Feed Management
Users can add, edit, and delete feeds. Each feed stores metadata such as URL, display name, category, favorite state, full-text retrieval preference, Wi-Fi-only policy, last update time, description, and HTTP validators. The repository normalizes and deduplicates feed URLs before persisting them.

```mermaid
classDiagram
class Feed {
+long id
+string name
+string url
+string displayName
+long? categoryId
+boolean isFavorite
+boolean retrieveFullText
+boolean downloadAllPictures
+boolean wifiOnly
+long lastUpdateTime
+string description
+string? addRequestId
+long lastSyncAttemptTime
+string? lastSyncError
+string? etag
+string? lastModified
+getEffectiveDisplayName() string
}
class Category {
+long id
+string name
+int order
+string? addRequestId
}
class NewsRepository {
+getAllFeeds() Flow<List<Feed>>
+insertFeed(feed) Long
+updateFeed(feed) Unit
+setFeedFavorite(id, isFavorite) Unit
+validateFeedUrl(url, excludingFeedId) String
}
NewsRepository --> Feed : "persists"
Feed --> Category : "optional category"
```

**Diagram sources**
- [Feed.kt:9-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L79)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [NewsRepository.kt:49-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L49-L92)

**Section sources**
- [Feed.kt:9-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L79)
- [NewsRepository.kt:58-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L92)

### Categories
Categories are independent entities with ordering and optional request identity. They are used to group feeds and appear as sections in the navigation drawer.

**Section sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [MainActivity.kt:180-249](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L180-L249)

### Article Reading and Detail Screen
The article list opens the detail screen, which renders sanitized HTML, handles external links safely, marks articles as read, and supports favorites, sharing, and explicit downloads. When enabled, full-text extraction is attempted for feeds that publish only summaries.

```mermaid
flowchart TD
Start(["Open Article"]) --> Observe["Observe Article Row"]
Observe --> Metadata["Apply Title, Source, Date, External Notice"]
Metadata --> DecideContent{"Reader Full Text Enabled<br/>and No Body?"}
DecideContent --> |Yes| FetchReader["Fetch Full Content<br/>Extract Reader HTML"]
DecideContent --> |No| UseStored["Use Stored Content or Description"]
FetchReader --> Sanitize["Sanitize HTML"]
UseStored --> Sanitize
Sanitize --> Render["Render WebView"]
Render --> OfflineCheck{"Device Offline?"}
OfflineCheck --> |Yes| Placeholder["Block Images<br/>Show Placeholder"]
OfflineCheck --> |No| LoadImages["Load Images Normally"]
Placeholder --> End(["Article Visible"])
LoadImages --> End
```

**Diagram sources**
- [ArticleDetailActivity.kt:189-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L204)
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)

**Section sources**
- [ArticleDetailActivity.kt:64-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L81)
- [ArticleDetailActivity.kt:189-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L330)
- [ArticleDetailActivity.kt:423-487](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L423-L487)

### Background Synchronization
Background sync is owned by the scheduler and executed by the sync service. It checks network availability, respects global and per-feed Wi-Fi-only settings, performs conditional requests, persists new articles, and records failures.

```mermaid
sequenceDiagram
participant Scheduler as "SyncScheduler"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Repo as "NewsRepository"
participant Parser as "RssParser"
participant DB as "Room Database"
Scheduler->>Worker : Enqueue periodic/scheduled/manual work
Worker->>Service : syncAllFeeds(context, repo, trigger)
Service->>Service : Check network and Wi-Fi constraints
Service->>Repo : getAllFeedsSync()
Repo->>DB : Query feeds
loop For each feed
Service->>Parser : parseFeed(url, id)
alt Not Modified (304)
Parser-->>Service : Validators only
Service->>Repo : updateFeedValidators()
else New or Changed
Parser-->>Service : Parsed feed + articles
Service->>Repo : upsertArticleFromFetch(article)
Service->>Repo : updateFeedSyncMetadata()
end
end
Service-->>Worker : SyncResult
```

**Diagram sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [NewsRepository.kt:94-102](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L102)

**Section sources**
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)

### Offline Downloads
Explicit downloads are not part of background sync. Users request them from the article detail screen. The download store discovers candidates, enforces quotas, streams files atomically, and exposes playable media for external players.

```mermaid
flowchart TD
Tap["User taps Download"] --> Register["Register downloadable links"]
Register --> Candidates["Discover images and media"]
Candidates --> Admit["Admit item under quota"]
Admit --> |Granted| Stream["Stream to scratch file"]
Admit --> |Quota Exceeded| Fail["Mark failed with quota reason"]
Stream --> Complete["Rename to final file and mark complete"]
Complete --> Play["Play downloaded media via FileProvider"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:437-451](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L437-L451)
- [DownloadStore.kt:77-96](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L96)
- [DownloadStore.kt:130-169](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L169)
- [DownloadStore.kt:494-514](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L494-L514)

**Section sources**
- [DownloadStore.kt:19-56](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L56)
- [DownloadStore.kt:77-169](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L169)
- [ArticleDetailActivity.kt:437-514](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L437-L514)

### Data Model Relationships
The core entities form a simple relational model: articles belong to feeds, and feeds optionally belong to categories.

```mermaid
erDiagram
FEEDS {
long id PK
string name
string url
string displayName
long categoryId FK
boolean isFavorite
boolean retrieveFullText
boolean downloadAllPictures
boolean wifiOnly
long lastUpdateTime
string description
string addRequestId
long lastSyncAttemptTime
string lastSyncError
string etag
string lastModified
}
ARTICLES {
long id PK
long feedId FK
string title
string link
string description
string content
long pubDate
string author
string imageUrl
boolean isRead
boolean isFavorite
string guid
string enclosureUrl
string enclosureType
string externalUrl
long mediaDurationMillis
}
CATEGORIES {
long id PK
string name
int order
string addRequestId
}
FEEDS ||--o{ ARTICLES : "has many"
CATEGORIES ||--o{ FEEDS : "groups"
```

**Diagram sources**
- [Feed.kt:9-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L79)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)

**Section sources**
- [Feed.kt:9-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L79)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)

## Dependency Analysis
The application initializes shared components once, then routes most interactions through the repository. The UI depends on the repository for live data flows, while services depend on both the repository and remote transport. The scheduler owns WorkManager lifecycle decisions.

```mermaid
graph LR
App["NewsReaderApplication"] --> Repo["NewsRepository"]
App --> DB["Room Database"]
App --> Download["DownloadStore"]
UI["MainActivity / ArticleDetailActivity"] --> Repo
UI --> Service["RssSyncService"]
UI --> Work["SyncScheduler"]
Service --> Repo
Service --> Parser["RssParser / Remote"]
Work --> Service
Repo --> DAOs["DAOs"]
```

**Diagram sources**
- [NewsReaderApplication.kt:11-33](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L11-L33)
- [MainActivity.kt:77-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L77-L110)
- [ArticleDetailActivity.kt:69-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L69-L81)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [SyncScheduler.kt:41-65](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L41-L65)

**Section sources**
- [NewsReaderApplication.kt:11-33](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L11-L33)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)

## Performance Considerations
- Conditional requests reduce bandwidth by reusing `ETag` and `Last-Modified` values.
- Room queries evaluate filters, searches, and sorting directly in SQL, avoiding expensive in-memory processing.
- Background sync batches results and records failures per feed so one unreachable feed does not block others.
- Offline downloads enforce per-file and total quotas to protect device storage.
- WebView is configured securely with JavaScript disabled and mixed content blocked.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and where to look:
- Sync fails due to no network or Wi-Fi restrictions: check connectivity logic and per-feed Wi-Fi-only settings.
- A feed repeatedly errors: inspect the feed’s last sync attempt time and error message shown in the main screen status line.
- Articles do not load images offline: verify offline mode replaces images with placeholders and that downloads were requested explicitly.
- Duplicate feed URL errors: the repository rejects normalized duplicate URLs unless explicitly excluding the current feed during edits.
- Scheduled sync not firing: confirm auto-update is enabled, the schedule has been reconciled, and the daily arm succeeded.

**Section sources**
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [MainActivity.kt:684-712](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L684-L712)
- [ArticleDetailActivity.kt:159-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L170)
- [NewsRepository.kt:78-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L78-L92)
- [SyncScheduler.kt:110-134](file://app/src/main/java/com/newsreader/work/SyncScheduler.kt#L110-L134)

## Conclusion
NewsReader combines a clear UI for managing feeds and reading articles with a robust backend built around Room, a repository, and WorkManager. Its design emphasizes privacy, offline usability, and predictable background behavior. Beginners can add feeds, create categories, and read articles immediately, while experienced developers benefit from a well-structured codebase with explicit data flows, safe rendering, and comprehensive scheduling.

[No sources needed since this section summarizes without analyzing specific files]