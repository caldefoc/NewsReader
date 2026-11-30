# Service Layer

<cite>
**Referenced Files in This Document**
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [OpmlManager.kt](file://app/src/main/java/com/newsreader/service/OpmlManager.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
- [FeedParsing.kt](file://app/src/main/java/com/newsreader/service/FeedParsing.kt)
- [SyncResult.kt](file://app/src/main/java/com/newsreader/service/SyncResult.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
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
This document describes the service layer responsible for background feed synchronization, external feed parsing, OPML import/export, and notification delivery. It focuses on how RSS/Atom and JSON Feed documents are fetched, detected, parsed, normalized, persisted, and surfaced to the user through notifications. It also covers security constraints, error recovery strategies, performance characteristics, and memory management patterns used by the implementation.

The service layer is intentionally transport-independent at the parser boundary: network access is isolated in a dedicated fetcher, while parsers consume raw bytes and character sets. This separation makes it possible to test parsing logic with fixtures and keep sync behavior deterministic.

## Project Structure
The relevant service-layer code lives under `com.newsreader.service`, with supporting data models under `com.newsreader.data.model` and remote transport/policy under `com.newsreader.data.remote`. The main responsibilities are:

- Background orchestration: `RssSyncService` and `RssSyncWorker`
- Feed parsing: `RssParser`, `JsonFeedParser`, and shared normalization in `FeedParsing`
- Import/export: `OpmlManager`
- Notifications: `NotificationService`
- Transport and URL policy: `FeedFetcher` and `FeedUrlPolicy`
- Result modeling: `SyncResult` and related types

```mermaid
graph TB
Worker["RssSyncWorker"] --> SyncService["RssSyncService"]
SyncService --> Parser["RssParser"]
Parser --> JsonParser["JsonFeedParser"]
Parser --> Fetcher["FeedFetcher"]
Fetcher --> UrlPolicy["FeedUrlPolicy"]
SyncService --> Repo["NewsRepository"]
SyncService --> Notification["NotificationService"]
Opml["OpmlManager"] --> Repo
```

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:25-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L91)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [OpmlManager.kt:78-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L176)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

**Section sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:25-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L91)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [OpmlManager.kt:78-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L176)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Core Components
- **Background orchestrator**: `RssSyncService` coordinates connectivity checks, per-feed synchronization, conditional requests, transactional persistence, and failure recording.
- **WorkManager integration**: `RssSyncWorker` translates sync outcomes into WorkManager results, handles single-feed and batch runs, and arms scheduled work.
- **Feed parsing**: `RssParser` selects between XML-based feeds and JSON Feed, delegates dialect-specific parsing, and normalizes results. `JsonFeedParser` implements JSON Feed 1.0/1.1 semantics.
- **Shared normalization**: `FeedParsing` defines `ParseResult`, `FeedLimits`, `FetchValidators`, `FetchMetadata`, and value utilities such as text sanitization, URL resolution, duration parsing, and YouTube URL construction.
- **Import/export**: `OpmlManager` parses and writes OPML, enforces hard limits, deduplicates feeds, maps categories, and reports import summaries.
- **Notifications**: `NotificationService` creates channels, aggregates new articles, builds rich notifications, and respects permissions and settings.
- **Transport and policy**: `FeedFetcher` performs HTTPS-only fetching with size limits, redirects, conditional headers, retry handling, and content-type validation. `FeedUrlPolicy` validates, normalizes, and controls allowed URLs and redirects.
- **Data models**: `Article` and `Feed` define Room entities and derived display behavior.

**Section sources**
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssParser.kt:25-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L91)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L130)
- [OpmlManager.kt:55-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L176)
- [NotificationService.kt:22-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L113)
- [FeedFetcher.kt:25-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L102)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [Feed.kt:9-79](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L79)

## Architecture Overview
The background sync flow starts from WorkManager, moves through the sync service, uses the parser to detect and parse the feed, persists changes, and optionally shows a notification.

```mermaid
sequenceDiagram
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Repo as "NewsRepository"
participant Notify as "NotificationService"
WM->>Worker : "doWork()"
Worker->>Service : "syncAllFeeds() or syncFeed()"
Service->>Service : "check network/WiFi policy"
Service->>Parser : "parseFeed(url, feedId)"
Parser->>Fetcher : "fetchFeed(url, etag, lastModified)"
Fetcher-->>Parser : "FeedResponse(bytes, contentType, validators)"
Parser->>Parser : "detect JSON vs XML"
Parser->>Repo : "upsertArticleFromFetch(...)"
Parser-->>Service : "parsedFeed + articles"
Service->>Repo : "updateFeedSyncMetadata + validators"
Service-->>Worker : "FeedSyncOutcome"
Worker->>Notify : "showSyncNotification(SyncResult)"
Worker-->>WM : "Result.success/retry/failure"
```

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Detailed Component Analysis

### RSS/Atom and JSON Feed Parsing
`RssParser` is the entry point for feed ingestion. It:
- Performs network I/O off the main thread.
- Seeds conditional request validators (`ETag`, `Last-Modified`) from the stored feed row.
- Handles HTTP 304 responses by returning no body and letting the caller update only validators.
- Detects JSON Feed either by declared MIME type or by inspecting the first non-whitespace byte.
- Delegates JSON parsing to `JsonFeedParser` and XML parsing to its own stream-based state machine.
- Normalizes items into `Article` objects using shared utilities.

```mermaid
flowchart TD
Start(["parseFeed(url, feedId)"]) --> Fetch["fetchFeed(url, etag, lastModified)"]
Fetch --> NotModified{"HTTP 304?"}
NotModified --> |Yes| ReturnEmpty["Return null feed + empty articles"]
NotModified --> |No| Detect["Detect JSON by MIME or leading brace"]
Detect --> |JSON| JsonParse["JsonFeedParser.parse(...)"]
Detect --> |XML| XmlParse["parseRssStream(...)"]
JsonParse --> Normalize["Normalize to ParseResult"]
XmlParse --> Normalize
Normalize --> End(["Pair(feed?, articles)"])
```

**Diagram sources**
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

#### Format Detection
- Declared JSON MIME types include `application/json`, `application/feed+json`, and any subtype ending with `+json`.
- If the MIME type does not declare JSON, the parser inspects the first non-whitespace byte after an optional UTF-8 BOM; a `{` indicates JSON Feed.
- Once detected, a document is parsed by exactly one reader, preventing HTML or malformed JSON from entering the XML state machine.

**Section sources**
- [RssParser.kt:78-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L78-L91)
- [JsonFeedParser.kt:210-225](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L210-L225)

#### RSS/Atom Stream Parsing Algorithm
The XML parser uses a streaming pull parser and maintains:
- Feed-level title and description.
- A current item map that accumulates fields until an `item` or `entry` ends.
- Support for common RSS/Atom fields including title, link, description, summary, author, guid, content, enclosure, media thumbnails, and durations.
- Fallbacks for Atom `<summary>` and `<updated>` when RSS equivalents are absent.
- Conversion to `Article` with sanitized text, absolute URLs, date parsing, and stable GUID generation.

```mermaid
flowchart TD
Init["Initialize parser, feedTitle, feedDescription, articles"] --> Loop{"Read next event"}
Loop --> |START_TAG| HandleTag["Match tag name<br/>title/description/link/pubdate/author/guid/content/enclosure/media..."]
HandleTag --> ItemStart{"item or entry?"}
ItemStart --> |Yes| OpenItem["Open currentItem map"]
ItemStart --> |No| KeepState["Keep feed-level state"]
Loop --> |END_TAG| CloseItem{"item or entry closed?"}
CloseItem --> |Yes| Convert["convertMapToArticle(...)"]
CloseItem --> |No| Loop
Convert --> Loop
Loop --> |END_DOCUMENT| BuildFeed["Build Feed if title present"]
BuildFeed --> Return(["feed, articles"])
```

**Diagram sources**
- [RssParser.kt:123-271](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L271)
- [RssParser.kt:280-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L309)

**Section sources**
- [RssParser.kt:123-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L309)

#### JSON Feed Parsing Algorithm
`JsonFeedParser`:
- Decodes the envelope once, then decodes each item individually so one malformed entry does not invalidate the entire document.
- Honors the `expired` flag by accepting the feed but ingesting no items.
- Resolves feed-level and item-level attachments, supports `_youtube` video IDs, and computes enclosure URLs and types.
- Builds titles, descriptions, images, authors, publication dates, and GUIDs using shared normalization utilities.

```mermaid
flowchart TD
DecodeEnvelope["Decode envelope"] --> EnvelopeValid{"Envelope valid?"}
EnvelopeValid --> |No| Failure["ParseResult.failure()"]
EnvelopeValid --> |Yes| Expired{"envelope.expired == true?"}
Expired --> |Yes| EmptyItems["Return feed + empty articles"]
Expired --> |No| IterateItems["Iterate items[]"]
IterateItems --> DecodeItem["Decode each item independently"]
DecodeItem --> MapItem["toArticle(...)"]
MapItem --> Collect["Collect valid Article objects"]
Collect --> Result["ParseResult.of(feed, articles)"]
```

**Diagram sources**
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [JsonFeedParser.kt:67-145](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L67-L145)

**Section sources**
- [JsonFeedParser.kt:27-145](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L145)

#### Shared Normalization and Limits
`FeedParsing` centralizes:
- `ParseResult.success` semantics: malformed documents fail; malformed items are dropped.
- Hard limits: maximum articles per feed, maximum title/author/description lengths.
- Text sanitization via Jsoup to strip markup and collapse whitespace.
- Absolute URL resolution restricted to `http` and `https`.
- Duration parsing for seconds and time formats.
- YouTube watch URL construction with basic ID validation.

**Section sources**
- [FeedParsing.kt:16-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L130)

### OPML Import and Export
`OpmlManager` provides:
- Import from a system picker URI, parsing OPML into feeds and categories.
- Transactional application of imports with deduplication, category reuse, and truncation reporting.
- Export to a system picker URI, writing a namespace-aware OPML 2.0 document.
- Import summary formatting for UI presentation.

Key behaviors:
- Hard cap of 2000 feeds per document.
- Category outlines without feeds are still created.
- Flat category schema flattens nested category paths to the innermost meaningful level.
- Invalid URLs are recorded as failures rather than aborting the whole import.

```mermaid
flowchart TD
Start(["importOpml(context, uri, repository)"]) --> OpenStream["Open InputStream from Uri"]
OpenStream --> Parse["parseOpml(inputStream)"]
Parse --> Apply["applyImport(parsed, repository)"]
Apply --> Categories["Create or reuse categories"]
Apply --> Feeds["Validate, deduplicate, insert feeds"]
Feeds --> Result["OpmlImportResult"]
Result --> Summary["formatImportSummary(result)"]
```

**Diagram sources**
- [OpmlManager.kt:78-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L95)
- [OpmlManager.kt:97-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L97-L176)
- [OpmlManager.kt:185-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L185-L244)
- [OpmlManager.kt:320-324](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L320-L324)

**Section sources**
- [OpmlManager.kt:55-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L176)
- [OpmlManager.kt:185-302](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L185-L302)
- [OpmlManager.kt:320-338](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L320-L338)

### Notification System
`NotificationService` manages:
- Channel creation and availability checks.
- Aggregation of newly inserted article IDs across synced feeds.
- Permission checks for Android Tiramisu and later.
- Rich inbox-style notifications with per-feed lines.
- Intent routing to either a specific article detail screen or the main activity with filtered feed IDs.
- Monotonic notification IDs persisted in private preferences.

```mermaid
flowchart TD
Show(["showSyncNotification(context, result)"]) --> Eligible{"Eligible feeds and articles?"}
Eligible --> |No| Exit["Return without notification"]
Eligible --> |Yes| CheckSettings["Check notificationsEnabled"]
CheckSettings --> Permissions["Check POST_NOTIFICATIONS permission and channel enabled"]
Permissions --> |Denied| Exit
Permissions --> BuildIntent["Build PendingIntent"]
BuildIntent --> BuildStyle["Build InboxStyle with counts"]
BuildStyle --> Notify["notificationManager.notify(id, notification)"]
```

**Diagram sources**
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)
- [NotificationService.kt:115-121](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L115-L121)

**Section sources**
- [NotificationService.kt:22-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L22-L113)

### Background Synchronization Orchestration
`RssSyncService`:
- Checks global connectivity and Wi-Fi-only policy before starting.
- Iterates all feeds, skipping per-feed Wi-Fi-only restrictions.
- Seeds conditional request validators and updates them after successful fetches.
- Persists articles and feed metadata inside transactions.
- Records transient versus permanent failures.

`RssSyncWorker`:
- Supports both single-feed and full-sync runs.
- Maps sync outcomes to WorkManager `Result.success`, `Result.retry`, or `Result.failure`.
- Arms the next scheduled run when triggered by the scheduler.
- Handles add-feed operations by creating a unique work request.

```mermaid
classDiagram
class RssSyncWorker {
+doWork() Result
-syncOneFeed(app, feedId, trigger) Result
-syncEveryFeed(app, trigger) Result
-reportFailure(feedId, failure) Result
}
class RssSyncService {
+syncAllFeeds(context, repository, trigger) SyncResult
+syncFeed(feed, repository, context) FeedSyncOutcome
+recordSyncFailure(repository, failure) void
-isNetworkAvailable(context) Boolean
-isWifiConnected(context) Boolean
}
class SyncResult {
+insertedArticleIds Long[]
+failures FeedSyncFailure[]
+feedsAttempted Int
+deferredReason DeferredReason?
+trigger SyncTrigger
+syncedFeeds FeedSyncOutcome.Synced[]
+hasTransientFailures Boolean
+wasDeferred Boolean
+userVisibleError String?
}
RssSyncWorker --> RssSyncService : "calls"
RssSyncService --> SyncResult : "returns"
```

**Diagram sources**
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [RssSyncService.kt:34-179](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L179)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

**Section sources**
- [RssSyncService.kt:34-179](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L179)
- [RssSyncWorker.kt:35-105](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L105)
- [SyncResult.kt:11-105](file://app/src/main/java/com/newsreader/service/SyncResult.kt#L11-L105)

### Transport and Security Policy
`FeedFetcher`:
- Uses OkHttp with explicit connect/read/call timeouts and disabled automatic redirects.
- Accepts only configured feed MIME types for feeds and HTML types for full-content fetching.
- Enforces strict size limits for both compressed and uncompressed bodies.
- Handles HTTP 304, redirects, and limited retries for 429/503 with bounded backoff.
- Produces typed `FeedFetchException` reasons for downstream classification.

`FeedUrlPolicy`:
- Normalizes and validates URLs, rejecting whitespace, control characters, backslashes, and invalid schemes.
- Restricts fetches to HTTPS except for controlled cleartext tests.
- Validates redirect targets explicitly before resolution.
- Provides safe host extraction for logging.

```mermaid
flowchart TD
Input["URL input"] --> Validate["FeedUrlPolicy.parse(input)"]
Validate --> Allowed{"HTTPS or allowed test cleartext?"}
Allowed --> |No| CleartextError["FeedFetchException.CLEARTEXT"]
Allowed --> Request["OkHttp request with Accept/Accept-Encoding/conditional headers"]
Request --> Response{"Status code"}
Response --> |304| NotModified["FeedResponse.notModified = true"]
Response --> |Redirect| Redirect["FeedUrlPolicy.redirect(from, location)"]
Response --> |Retryable| Retry["Bounded delay and retry"]
Response --> |Success| ReadBody["readDocument(limit, acceptedTypes)"]
Response --> |Other Error| HttpError["FeedFetchException.HTTP_STATUS"]
```

**Diagram sources**
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)
- [FeedUrlPolicy.kt:18-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L54)

**Section sources**
- [FeedFetcher.kt:25-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L102)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)

## Dependency Analysis
The service layer has clear boundaries:
- Workers depend on services.
- Services depend on parsers and repositories.
- Parsers depend on shared normalization and transport.
- Transport depends on URL policy.
- Notifications depend on settings and system services.

```mermaid
graph LR
Worker["RssSyncWorker"] --> Service["RssSyncService"]
Service --> Parser["RssParser"]
Parser --> Json["JsonFeedParser"]
Parser --> Fetcher["FeedFetcher"]
Fetcher --> Policy["FeedUrlPolicy"]
Service --> Repo["NewsRepository"]
Service --> Notify["NotificationService"]
Opml["OpmlManager"] --> Repo
```

**Diagram sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:25-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L91)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [OpmlManager.kt:78-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L176)

**Section sources**
- [RssSyncWorker.kt:35-94](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L94)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:25-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L91)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [OpmlManager.kt:78-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L176)

## Performance Considerations
- Streaming XML parsing avoids loading entire DOM trees into memory.
- JSON Feed decoding processes items individually to isolate malformed entries.
- Network payloads are capped at 2 MB for feeds and 5 MB for full articles, with additional gzip overhead allowance.
- Conditional requests reduce bandwidth and CPU usage by leveraging ETags and Last-Modified.
- Batch sync continues processing other feeds even when one fails, avoiding cascading cancellation.
- OPML import/export caps document size and category creation to prevent unbounded table growth.
- Notifications aggregate article IDs and avoid redundant notifications for manual or initial-import triggers.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

- No network available:
  - The sync returns a deferred result instead of failing immediately.
  - Check device connectivity and Wi-Fi-only settings.

- Wi-Fi-only restriction:
  - Sync defers when not on Wi-Fi and Wi-Fi-only mode is enabled globally or per feed.

- Invalid or disallowed URL:
  - URLs must pass strict validation and be HTTPS for production fetches.
  - Redirect targets are validated before resolution.

- Content type mismatch:
  - Feed fetcher rejects unexpected MIME types.
  - Ensure the server returns recognized feed or HTML types.

- Oversized response:
  - Responses exceeding configured limits throw a too-large exception.
  - Compressed bodies are checked against wire limits.

- Malformed feed document:
  - XML parsing failures return a failed parse result without blanking batches.
  - JSON Feed envelope errors return failure; individual item errors are skipped.

- Permanent vs transient failures:
  - Transient failures (e.g., timeouts, temporary server errors) cause retry.
  - Permanent failures (e.g., invalid URLs, malformed documents) stop retries.

- Notification not shown:
  - Notifications require user permission on newer Android versions and an enabled channel.
  - Manual syncs and initial imports suppress notifications by design.

**Section sources**
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssParser.kt:39-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L114)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)
- [FeedUrlPolicy.kt:18-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L54)
- [NotificationService.kt:48-113](file://app/src/main/java/com/newsreader/service/NotificationService.kt#L48-L113)

## Conclusion
The service layer cleanly separates concerns between background orchestration, feed parsing, transport, import/export, and notifications. It emphasizes safety through strict URL policies, content-size limits, format detection, and bounded resource consumption. Error handling distinguishes transient and permanent failures to guide WorkManager retries and user-visible messaging. The design supports multiple feed formats, resilient parsing, and predictable synchronization behavior suitable for both manual and automated background runs.

[No sources needed since this section summarizes without analyzing specific files]