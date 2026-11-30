# Feed Management

<cite>
**Referenced Files in This Document**   
- [ManageFeedsActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt)
- [AddFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt)
- [EditFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt)
- [dialog_add_feed.xml](file://app/src/main/res/layout/dialog_add_feed.xml)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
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
This document explains the Feed Management feature: how users add, edit, and delete RSS feeds; how feed URLs are validated; how duplicate detection works; what per-feed options exist; and how the dialog-based interface persists data and triggers synchronization. It also covers supported feed formats, connection behavior, error handling, and common troubleshooting scenarios.

## Project Structure
Feed management spans UI, data, remote fetching, and background work:

- UI layer: `ManageFeedsActivity` hosts the feed list and opens dialogs.
- Dialogs: `AddFeedDialog` and `EditFeedDialog` implement user input, validation, and mutation coordination.
- Data model and persistence: `Feed`, `FeedDao`, and `NewsRepository`.
- URL policy: `FeedUrlPolicy` normalizes and validates feed addresses.
- Sync pipeline: `RssSyncWorker` enqueues WorkManager jobs; `RssSyncService` performs connectivity checks and sync logic; `RssParser` and `JsonFeedParser` parse documents.

```mermaid
graph TB
User["User"]
ManageFeeds["ManageFeedsActivity"]
AddDialog["AddFeedDialog"]
EditDialog["EditFeedDialog"]
Repo["NewsRepository"]
Dao["FeedDao"]
Worker["RssSyncWorker"]
Service["RssSyncService"]
Parser["RssParser / JsonFeedParser"]
DB[("Room Database")]
User --> ManageFeeds
ManageFeeds --> AddDialog
ManageFeeds --> EditDialog
AddDialog --> Repo
EditDialog --> Repo
Repo --> Dao
AddDialog --> Worker
Worker --> Service
Service --> Parser
Repo --> DB
Dao --> DB
```

**Diagram sources**
- [ManageFeedsActivity.kt:58-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L58-L94)
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [EditFeedDialog.kt:188-252](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L188-L252)
- [NewsRepository.kt:50-103](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L50-L103)
- [FeedDao.kt:8-107](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L8-L107)
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

**Section sources**
- [ManageFeedsActivity.kt:36-106](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L36-L106)
- [AddFeedDialog.kt:36-101](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L101)
- [EditFeedDialog.kt:32-100](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L100)

## Core Components
- **ManageFeedsActivity**: Displays all feeds, opens Add/Edit dialogs, shows toast feedback for save/update/delete, and observes WorkManager results for fetch status.
- **AddFeedDialog**: Collects feed name, display name, URL, category, and per-feed options (full-text retrieval, picture download, WiFi-only). Validates inputs, enqueues a one-time worker to persist and fetch, and reports success or errors back to the activity.
- **EditFeedDialog**: Loads an existing feed, allows editing all fields except the persisted ID, supports deletion via a confirmation dialog, and coordinates mutations through a shared ViewModel.
- **Feed**: Room entity representing a feed row with metadata such as last update time, sync attempt time, error reason, ETag, and Last-Modified.
- **FeedDao**: DAO methods for CRUD, favorite toggling, sync metadata updates, validator persistence, and failure recording.
- **NewsRepository**: Orchestrates DAO calls, transactional writes, URL normalization, duplicate detection, and feed operations.
- **FeedUrlPolicy**: Normalizes URLs, computes deduplication keys, rejects invalid/cleartext URLs, and provides safe host extraction.
- **RssSyncWorker**: Wraps sync runs into WorkManager verdicts, handles new-feed requests, and arms scheduled re-runs.
- **RssSyncService**: Checks network/WiFi constraints, iterates feeds, applies per-feed WiFi-only filtering, parses documents, and records outcomes.
- **RssParser / JsonFeedParser**: Parse RSS 2.0, Atom, RDF, and JSON Feed documents into domain models.

**Section sources**
- [ManageFeedsActivity.kt:145-195](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L145-L195)
- [AddFeedDialog.kt:175-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L175-L239)
- [EditFeedDialog.kt:124-252](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L124-L252)
- [Feed.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L61)
- [FeedDao.kt:8-107](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L8-L107)
- [NewsRepository.kt:50-103](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L50-L103)
- [FeedUrlPolicy.kt:6-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L54)
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:18-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L91)
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)

## Architecture Overview
The feed lifecycle is split between UI-driven mutations and background synchronization:

```mermaid
sequenceDiagram
participant U as "User"
participant M as "ManageFeedsActivity"
participant A as "AddFeedDialog"
participant R as "NewsRepository"
participant W as "RssSyncWorker"
participant S as "RssSyncService"
participant P as "RssParser / JsonFeedParser"
participant D as "Room Database"
U->>M : Tap "Add"
M->>A : Show AddFeedDialog
A->>A : Validate name, URL, options
A->>R : validateFeedUrl(url)
R-->>A : normalized URL or duplicate exception
A->>W : enqueueNewFeed(feed, requestId)
W->>R : insertFeedForAddRequest(feed)
W->>S : syncFeed(feed)
S->>P : parseFeed(url)
P-->>S : parsed feed + articles
S->>R : upsertArticleFromFetch(...)
S->>R : updateFeedSyncMetadata(...)
W-->>A : progress with feedId
A-->>M : fragment result {feedId}
M-->>U : Toast "saved, fetching"
```

**Diagram sources**
- [ManageFeedsActivity.kt:58-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L58-L94)
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [NewsRepository.kt:62-68](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L62-L68)
- [RssSyncWorker.kt:171-225](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L225)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)

## Detailed Component Analysis

### Add Feed Workflow
Users open the add dialog from the manage-feeds screen, enter required fields, optionally select a category, and configure per-feed options. The dialog validates inputs, enqueues a unique WorkManager job, and reports completion or errors.

Key behaviors:
- Required fields: feed name and URL.
- URL normalization and validation occur before persistence.
- Duplicate detection prevents adding the same normalized URL twice.
- Per-feed options include full-text retrieval, picture downloading, and WiFi-only synchronization.
- Category selection is optional; uncategorized is represented by a sentinel value.
- On success, the activity receives a fragment result containing the persisted feed ID and can observe the fetch job.

```mermaid
flowchart TD
Start(["Open AddFeedDialog"]) --> LoadCategories["Load categories"]
LoadCategories --> Input["User enters name, display name, URL, category, options"]
Input --> ValidateName{"Name blank?"}
ValidateName --> |Yes| ShowNameError["Show 'fields required' toast"]
ShowNameError --> Stop(["Stop"])
ValidateName --> |No| NormalizeUrl["Normalize URL"]
NormalizeUrl --> UrlValid{"URL valid?"}
UrlValid --> |No| ShowUrlError["Set URL field error"]
ShowUrlError --> Stop
UrlValid --> CheckDuplicate["Check duplicate URL"]
CheckDuplicate --> IsDup{"Duplicate?"}
IsDup --> |Yes| ShowDupError["Show duplicate error on URL"]
ShowDupError --> Stop
IsDup --> |No| EnqueueWork["Enqueue add-feed WorkManager job"]
EnqueueWork --> ObserveWork["Observe work progress"]
ObserveWork --> Success{"Work succeeded?"}
Success --> |Yes| CompleteSave["Complete save and return feedId"]
Success --> |No| ShowWorkError["Show error toast or URL error"]
CompleteSave --> End(["Dismiss dialog"])
ShowWorkError --> End
```

**Diagram sources**
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [NewsRepository.kt:78-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L78-L92)
- [FeedUrlPolicy.kt:8-28](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L8-L28)

**Section sources**
- [AddFeedDialog.kt:56-101](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L56-L101)
- [AddFeedDialog.kt:119-149](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L119-L149)
- [AddFeedDialog.kt:175-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L175-L239)
- [ManageFeedsActivity.kt:77-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L77-L94)

### Edit and Delete Feed Workflow
The edit dialog loads an existing feed, pre-populates controls, and allows changes to name, display name, URL, category, and per-feed options. Deletion requires a confirmation dialog. Mutations are coordinated through a shared ViewModel and reported back to the activity.

Key behaviors:
- If the feed no longer exists, the dialog dismisses itself gracefully.
- Validation mirrors the add flow: name required, URL normalized and checked for duplicates.
- Save disables buttons while pending; cancellation clears pending operations.
- Delete shows a confirmation dialog and then executes the deletion operation.
- Results are returned via fragment result with a deleted flag.

```mermaid
sequenceDiagram
participant M as "ManageFeedsActivity"
participant E as "EditFeedDialog"
participant V as "DialogMutationViewModel"
participant R as "NewsRepository"
participant D as "Room Database"
M->>E : Open with feedId
E->>R : getFeedById(feedId)
R-->>E : Feed or null
E->>E : Populate controls and category spinner
E->>V : updateFeed(operationId, updatedFeed)
V->>R : updateFeed(feed)
R->>D : updateFeed(...)
V-->>E : completeMutation()
E-->>M : fragment result {feedId, deleted=false}
M-->>User : Toast "feed updated"
Note over E : Delete path
E->>E : showDeleteConfirmation()
E->>V : deleteFeed(operationId, feedId)
V->>R : deleteFeed(feed)
R->>D : deleteFeed(...)
V-->>E : completeMutation()
E-->>M : fragment result {feedId, deleted=true}
M-->>User : Toast "feed deleted"
```

**Diagram sources**
- [EditFeedDialog.kt:124-252](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L124-L252)
- [NewsRepository.kt:70-103](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L70-L103)
- [ManageFeedsActivity.kt:85-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L85-L94)

**Section sources**
- [EditFeedDialog.kt:53-100](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L53-L100)
- [EditFeedDialog.kt:124-186](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L124-L186)
- [EditFeedDialog.kt:188-252](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L188-L252)
- [ManageFeedsActivity.kt:85-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L85-L94)

### Feed Model and Persistence
The `Feed` entity stores user-provided and system-managed fields. Important fields for feed management include:
- `name`: primary human-readable title.
- `displayName`: optional override for display.
- `url`: normalized feed address.
- `categoryId`: optional category association.
- `retrieveFullText`, `downloadAllPictures`, `wifiOnly`: per-feed configuration flags.
- `lastUpdateTime`, `lastSyncAttemptTime`, `lastSyncError`: sync state.
- `etag`, `lastModified`: HTTP cache validators.

Persistence operations:
- Insert with conflict handling for add-request idempotency.
- Update with URL validation and duplicate exclusion for the current feed.
- Narrow favorite toggle that avoids touching sync-related columns.
- Sync metadata updates that clear previous errors on success.
- Failure recording that does not overwrite successful timestamps.
- Validator persistence for conditional requests.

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
class FeedDao {
+getAllFeeds() Flow<List<Feed>>
+insertFeed(feed) long
+updateFeed(feed) void
+deleteFeed(feed) void
+updateFeedFavorite(id, isFavorite) void
+updateSyncMetadata(id, description, time) void
+recordSyncFailure(id, time, error) void
+updateFeedValidators(id, etag, lastModified) void
}
class NewsRepository {
+getAllFeeds() Flow<List<Feed>>
+insertFeed(feed) long
+updateFeed(feed) void
+validateFeedUrl(url, excludingFeedId) string
+updateFeedSyncMetadata(id, description, time) void
+recordFeedSyncFailure(id, time, error) void
+updateFeedValidators(id, etag, lastModified) void
}
NewsRepository --> FeedDao : "uses"
FeedDao --> Feed : "persists"
```

**Diagram sources**
- [Feed.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L61)
- [FeedDao.kt:8-107](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L8-L107)
- [NewsRepository.kt:50-103](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L50-L103)

**Section sources**
- [Feed.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L61)
- [FeedDao.kt:8-107](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt#L8-L107)
- [NewsRepository.kt:50-103](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L50-L103)

### URL Validation and Duplicate Detection
Validation rules:
- Must start with `http://` or `https://`.
- No whitespace, control characters, or backslashes.
- Must parse into a valid HTTP URL without fragments.
- Cleartext (`http`) is rejected during fetch unless explicitly allowed for tests.
- Deduplication ignores trailing slashes but preserves query parameters.

Duplicate detection:
- Normalizes the input URL.
- Computes a deduplication key.
- Compares against all stored feeds, skipping the current feed when editing.
- Throws a dedicated exception for duplicates, surfaced as a URL field error.

```mermaid
flowchart TD
Input["User URL"] --> Trim["Trim input"]
Trim --> Pattern{"Matches http(s):// authority pattern<br/>and contains no whitespace/control/backslash?"}
Pattern --> |No| Invalid["Throw INVALID_URL"]
Pattern --> |Yes| Parse["Parse to HttpUrl"]
Parse --> Valid{"Parsed successfully?"}
Valid --> |No| Invalid
Valid --> Normalize["Build canonical URL (no fragment)"]
Normalize --> Dedup["Compute deduplication key"]
Dedup --> Compare["Compare with stored feeds"]
Compare --> Dup{"Duplicate found?"}
Dup --> |Yes| DupErr["Throw DUPLICATE_FEED_URL"]
Dup --> |No| Return["Return normalized URL"]
```

**Diagram sources**
- [FeedUrlPolicy.kt:8-28](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L8-L28)
- [NewsRepository.kt:78-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L78-L92)

**Section sources**
- [FeedUrlPolicy.kt:8-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L8-L54)
- [NewsRepository.kt:78-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L78-L92)

### Per-Feed Configuration Options
Per-feed options are captured in the dialog and persisted in the `Feed` entity:
- **Retrieve full text**: Enables fetching article content separately.
- **Download all pictures**: Controls image downloading behavior (currently hidden in UI).
- **WiFi-only synchronization**: Skips this feed if the device is not on Wi-Fi.

These options are carried through the add-work request and respected during sync.

**Section sources**
- [dialog_add_feed.xml:82-103](file://app/src/main/res/layout/dialog_add_feed.xml#L82-L103)
- [AddFeedDialog.kt:193-201](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L193-L201)
- [RssSyncWorker.kt:171-225](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L225)
- [RssSyncService.kt:46-60](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L46-L60)

### Supported Feed Formats
The parser supports:
- RSS 2.0
- Atom
- RDF
- JSON Feed (detected by declared content type or body inspection)

Detection and parsing:
- Declared JSON content types trigger JSON parsing.
- If not declared, the first non-whitespace byte determines JSON vs XML.
- JSON Feed parsing tolerates malformed items by dropping them while preserving siblings.
- Expired JSON feeds are accepted without articles.

```mermaid
flowchart TD
Fetch["Fetch feed bytes"] --> Detect{"Declared JSON content type?"}
Detect --> |Yes| JsonParse["JsonFeedParser.parse"]
Detect --> |No| Inspect["Inspect first byte"]
Inspect --> IsJson{"First non-whitespace byte is '{'?"}
IsJson --> |Yes| JsonParse
IsJson --> |No| XmlParse["RssParser.parseRss"]
JsonParse --> Result["ParseResult(feed, articles)"]
XmlParse --> Result
```

**Diagram sources**
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

**Section sources**
- [RssParser.kt:18-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L91)
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)

### Connection Testing and Network Behavior
There is no explicit “test connection” button in the add/edit dialogs. Validation focuses on URL syntax and duplication. Actual connectivity and server reachability are tested during synchronization:
- Global WiFi-only mode can defer the entire sync run.
- Per-feed WiFi-only setting skips individual feeds when not on Wi-Fi.
- Network availability is checked before syncing.
- Errors are recorded per feed with transient vs permanent classification.

```mermaid
flowchart TD
Start(["Sync run"]) --> NetAvail{"Network available?"}
NetAvail --> |No| DeferGlobal["Defer: NO_NETWORK"]
NetAvail --> |Yes| WifiMode{"Global WiFi-only enabled?"}
WifiMode --> |Yes| NotWifi{"Device on Wi-Fi?"}
NotWifi --> |No| DeferWifi["Defer: WIFI_ONLY_RESTRICTED"]
NotWifi --> |Yes| Iterate["Iterate feeds"]
WifiMode --> |No| Iterate
Iterate --> FeedWifi{"Feed.wifiOnly?"}
FeedWifi --> |Yes| SkipFeed["Skip feed"]
FeedWifi --> |No| Fetch["Fetch and parse feed"]
Fetch --> Outcome{"Success or failure?"}
Outcome --> |Success| UpdateMeta["Update sync metadata"]
Outcome --> |Failure| RecordFail["Record failure"]
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)

**Section sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)

### Error Handling and User Feedback
- Add/Edit dialogs set URL field errors for invalid or duplicate URLs.
- Missing required names show a short toast.
- WorkManager failures surface either URL-specific errors or generic messages.
- Activity-level toasts inform users about saved/fetched/deleted states.
- Sync failures record `lastSyncError` so rows can show “save OK, fetch failed”.

**Section sources**
- [AddFeedDialog.kt:175-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L175-L239)
- [EditFeedDialog.kt:188-252](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L188-L252)
- [ManageFeedsActivity.kt:77-128](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L77-L128)
- [ManageFeedsActivity.kt:159-195](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L159-L195)

## Dependency Analysis
Feed management components have clear responsibilities and minimal coupling:

```mermaid
graph LR
ManageFeeds["ManageFeedsActivity"] --> AddDialog["AddFeedDialog"]
ManageFeeds --> EditDialog["EditFeedDialog"]
AddDialog --> Repo["NewsRepository"]
EditDialog --> Repo
Repo --> Dao["FeedDao"]
AddDialog --> Worker["RssSyncWorker"]
Worker --> Service["RssSyncService"]
Service --> Parser["RssParser / JsonFeedParser"]
Repo --> DB[("Room Database")]
```

**Diagram sources**
- [ManageFeedsActivity.kt:58-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L58-L94)
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [EditFeedDialog.kt:188-252](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L188-L252)
- [NewsRepository.kt:50-103](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L50-L103)
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)

**Section sources**
- [ManageFeedsActivity.kt:36-106](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L36-L106)
- [AddFeedDialog.kt:36-101](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L101)
- [EditFeedDialog.kt:32-100](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L100)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)

## Performance Considerations
- Use normalized URLs and deduplication keys to avoid redundant storage and queries.
- Prefer narrow DAO updates (e.g., favorite-only, sync-metadata-only) to minimize write scope.
- Conditional requests using ETag/Last-Modified reduce bandwidth and speed up repeated syncs.
- Batch sync operations should skip feeds constrained by WiFi-only settings early.
- Avoid logging sensitive URLs; use safe host extraction for diagnostics.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- **Invalid URL**: Ensure the address starts with `http://` or `https://`, has no spaces or control characters, and resolves to a valid HTTP URL.
- **Duplicate feed**: Change the URL or remove the existing feed; trailing slash differences are ignored during deduplication.
- **Clear-text fetch blocked**: Switch to HTTPS or allow cleartext only in test configurations.
- **WiFi-only restriction**: Disable global WiFi-only mode or connect to Wi-Fi; alternatively, uncheck per-feed WiFi-only.
- **No network**: Connect to the internet before syncing.
- **Malformed feed document**: The parser may drop malformed items; check publisher feed validity.
- **Expired JSON feed**: Accepted without articles; contact the publisher if updates are expected.
- **Persistent fetch failures**: Review `lastSyncError`; transient errors may retry automatically, while permanent errors require fixing the feed source or URL.

**Section sources**
- [FeedUrlPolicy.kt:18-41](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L41)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [JsonFeedParser.kt:49-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L49-L65)

## Conclusion
Feed Management combines robust input validation, reliable persistence, and resilient background synchronization. Users can add, edit, and delete feeds through intuitive dialogs, with clear feedback and safeguards against invalid or duplicate URLs. Per-feed options like WiFi-only synchronization provide granular control, while support for RSS, Atom, and JSON Feed ensures broad compatibility. Proper error handling and sync metadata tracking help users understand both save and fetch outcomes.

[No sources needed since this section summarizes without analyzing specific files]