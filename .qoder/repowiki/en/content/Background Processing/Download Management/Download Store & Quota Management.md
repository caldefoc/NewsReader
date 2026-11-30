# Download Store & Quota Management

<cite>
**Referenced Files in This Document**
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [10.json](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [DownloadStoreTest.kt](file://app/src/test/java/com/newsreader/data/download/DownloadStoreTest.kt)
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
This document explains the download and quota management system used to store user-requested offline images and media files. It covers how download items are tracked, how storage quotas are enforced, how state transitions are persisted, and how failed or interrupted downloads are recovered. It also documents the Room schema for download tracking, transactional guarantees provided by SQL status guards, and cleanup behavior for partial and completed files.

The system is intentionally conservative: per-file and total byte ceilings prevent a single large file or an unbounded reading list from filling device storage, while process-local synchronization and durable database rows keep concurrent and restarted work safe.

## Project Structure
The download subsystem spans data models, DAOs, persistence configuration, background workers, and unit tests:

```mermaid
graph TB
UI["Article UI / Scheduler"] --> Worker["DownloadWorker"]
Worker --> Store["DownloadStore"]
Store --> Dao["DownloadDao"]
Dao --> DB["Room Database<br/>downloads table"]
Store --> FS["App Private Storage<br/>files + scratch files"]
Cleanup["CleanupWorker"] --> Repo["NewsRepository"]
```

**Diagram sources**
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadStore.kt:51-208](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L208)
- [DownloadDao.kt:19-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L106)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [CleanupWorker.kt:26-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L49)

**Section sources**
- [DownloadStore.kt:19-56](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L56)
- [DownloadWorker.kt:37-51](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L51)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)

## Core Components
- **DownloadQuota**: Defines maximum bytes per file, maximum total bytes, and maximum downloadable links per article.
- **DownloadCandidate**: A normalized, classified link candidate before it becomes a persistent row.
- **DownloadAdmission**: Result of attempting to start one queued item: granted with a byte limit, already claimed, or rejected due to quota.
- **DownloadStore**: Central owner of download bookkeeping, including candidate discovery, file naming, byte accounting, admission control, completion, failure, retry, and cleanup.
- **DownloadItem**: Room entity representing one requested offline file, its lifecycle status, size, error message, and timestamps.
- **DownloadDao**: Room DAO exposing queries that implement atomic state transitions and usage totals.
- **DownloadWorker**: Background worker that performs bounded network I/O and delegates all state changes to `DownloadStore`.
- **CleanupWorker**: Scheduled worker that ages out old read articles; it does not manage downloads but participates in overall storage hygiene.

**Section sources**
- [DownloadStore.kt:26-56](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L26-L56)
- [DownloadItem.kt:9-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L74)
- [DownloadDao.kt:11-18](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L18)
- [DownloadWorker.kt:37-51](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L51)

## Architecture Overview
The download flow separates concerns between scheduling, admission, I/O, and persistence:

```mermaid
sequenceDiagram
participant User as "User"
participant Scheduler as "Scheduler"
participant Worker as "DownloadWorker"
participant Store as "DownloadStore"
participant Dao as "DownloadDao"
participant DB as "Room"
participant FS as "File System"
User->>Scheduler : Request offline download
Scheduler->>Worker : Enqueue unique work
Worker->>Store : reclaimInterrupted(articleId)
Store->>Dao : requeueDownloading(...)
Dao->>DB : UPDATE DOWNLOADING -> PENDING
loop For each pending item
Worker->>Store : nextPending(articleId)
Store->>Dao : SELECT PENDING
Worker->>Store : admit(item)
Store->>Dao : completedBytes()
alt Quota exceeded
Store->>Dao : markAdmissionFailed(...)
Dao->>DB : UPDATE FAILED
else Granted
Worker->>Worker : fetch(url, maxBytes)
Worker->>FS : stream into scratch file
alt Success
Worker->>Store : complete(item, file, bytes)
Store->>Dao : markComplete(...)
Dao->>DB : UPDATE COMPLETE
else Too large
Worker->>Store : fail(...)
Store->>Dao : markFailed(...)
Dao->>DB : UPDATE FAILED
else Retryable
Worker->>Store : retryLater(...)
Store->>Dao : markRetry(...)
Dao->>DB : UPDATE PENDING
end
end
end
```

**Diagram sources**
- [DownloadWorker.kt:77-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L77-L118)
- [DownloadStore.kt:123-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L123-L177)
- [DownloadDao.kt:30-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L30-L84)

## Detailed Component Analysis

### DownloadStore: State Machine, Admission, and File Lifecycle
`DownloadStore` owns:
- Candidate discovery from article image, enclosure, and HTML content.
- Deterministic file names derived from URL hashes and MIME types.
- Scratch file handling for interrupted downloads.
- Admission control under a process-local mutex.
- Completion checks against both per-file and total quotas.
- Cleanup of owned files when removing articles or clearing all downloads.

Key responsibilities:
- `register`: Creates pending rows for new candidates without duplicating existing `(articleId, url)` pairs.
- `requeueFailed` and `reclaimInterrupted`: Reopen terminal failures on explicit user request and reopen stalled downloads left after process death.
- `admit`: Computes remaining quota, rejects if zero, computes per-fetch byte limit, and atomically moves a row from `PENDING` to `DOWNLOADING`.
- `complete`: Validates final size against limits, deletes oversized files, updates the row only if still `DOWNLOADING`, and returns whether the transition succeeded.
- `fail` and `retryLater`: Record permanent or transient failures.
- `removeForArticle` and `removeAll`: Delete associated files and rows, including partial `.part` files.
- `observePlayableMedia`: Exposes a playable media item only when a completed media file exists on disk.

```mermaid
flowchart TD
Start([Admit Entry]) --> CheckRemaining["Compute remaining total quota"]
CheckRemaining --> Zero{"Remaining <= 0?"}
Zero --> |Yes| FailRow["Mark row FAILED with quota reason"]
Zero --> |No| ComputeLimit["limit = min(per-file cap, remaining)"]
ComputeLimit --> Claim["Try markDownloading(id)"]
Claim --> Claimed{"Rows changed?"}
Claimed --> |No| AlreadyClaimed["Return AlreadyClaimed"]
Claimed --> |Yes| Granted["Return Granted(item, limit)"]
FailRow --> End([Exit])
AlreadyClaimed --> End
Granted --> End
```

**Diagram sources**
- [DownloadStore.kt:130-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L142)
- [DownloadDao.kt:36-40](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L40)

**Section sources**
- [DownloadStore.kt:77-208](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L208)
- [DownloadStore.kt:227-314](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L227-L314)
- [DownloadStore.kt:344-358](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L344-L358)

### DownloadItem Model and Type Converters
`DownloadItem` represents one requested offline file. Its important fields include:
- `id`: Primary key.
- `articleId`: Foreign key to the owning article.
- `url`: Normalized HTTPS destination.
- `kind`: Either image or media.
- `mimeType`: Declared or inferred MIME type.
- `localPath`: Absolute path once completed; null otherwise.
- `status`: `PENDING`, `DOWNLOADING`, `COMPLETE`, or `FAILED`.
- `bytes`: Completed file size; zero until completion.
- `error`: Human-readable failure reason.
- `createdAt` / `updatedAt`: Timestamps managed through the store.

`DownloadConverters` persist `DownloadKind` and `DownloadStatus` as text values, with safe fallbacks for unknown strings.

```mermaid
classDiagram
class DownloadItem {
+long id
+long articleId
+string url
+DownloadKind kind
+string mimeType
+string localPath
+DownloadStatus status
+long bytes
+string error
+long createdAt
+long updatedAt
}
class DownloadKind {
<<enum>>
IMAGE
MEDIA
}
class DownloadStatus {
<<enum>>
PENDING
DOWNLOADING
COMPLETE
FAILED
}
class DownloadConverters {
+kindToString(value) string
+stringToKind(value) DownloadKind
+statusToString(value) string
+stringToStatus(value) DownloadStatus
}
DownloadItem --> DownloadKind : "uses"
DownloadItem --> DownloadStatus : "uses"
DownloadConverters --> DownloadKind : "converts"
DownloadConverters --> DownloadStatus : "converts"
```

**Diagram sources**
- [DownloadItem.kt:9-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L74)

**Section sources**
- [DownloadItem.kt:9-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L74)

### DownloadDao: Atomic State Transitions and Usage Totals
`DownloadDao` exposes:
- Queries to find pending items by article.
- Insertion with conflict ignore for duplicate `(articleId, url)`.
- Status transitions guarded by current status:
  - `markDownloading`: Only from `PENDING`.
  - `markComplete`: Only from `DOWNLOADING`.
  - `markAdmissionFailed`: Only from `PENDING`.
  - `markFailed`: Only from `DOWNLOADING`.
  - `markRetry`: Only from `DOWNLOADING`.
- Recovery operations:
  - `requeueFailed`: Reopen permanently failed rows for an article.
  - `requeueDownloading`: Reopen stalled rows left in `DOWNLOADING`.
- Usage metrics:
  - `completedBytes`: Sum of `bytes` for `COMPLETE` rows.
  - `observeCompletedBytes`: Reactive usage flow.
- Cleanup helpers:
  - `deleteByArticle`, `deleteAll`, `deleteById`.

These SQL guards are essential: they prevent late callbacks or concurrent retries from overwriting newer decisions such as removal followed by a fresh request.

**Section sources**
- [DownloadDao.kt:11-18](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L18)
- [DownloadDao.kt:21-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L21-L106)

### NewsReaderDatabase and Room Schema
`NewsReaderDatabase` registers `DownloadItem` as an entity and provides `downloadDao()`. The migration from version 9 to 10 creates the `downloads` table and indexes:
- Unique index on `(articleId, url)`.
- Index on `articleId`.
- Index on `status`.

The foreign key cascades deletion so removing an article also removes its download requests.

```mermaid
erDiagram
ARTICLES {
integer id PK
integer feedId FK
text title
text link
text description
text content
integer pubDate
text author
text imageUrl
boolean isRead
boolean isFavorite
text guid
text enclosureUrl
text enclosureType
text externalUrl
integer mediaDurationMillis
}
DOWNLOADS {
integer id PK
integer articleId FK
text url
text kind
text mimeType
text localPath
text status
integer bytes
text error
integer createdAt
integer updatedAt
}
ARTICLES ||--o{ DOWNLOADS : "owns"
```

**Diagram sources**
- [NewsReaderDatabase.kt:122-160](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L122-L160)
- [10.json:423-543](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L423-L543)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsReaderDatabase.kt:122-160](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L122-L160)
- [10.json:423-543](file://app/schemas/com.newsreader.data.database.NewsReaderDatabase/10.json#L423-L543)

### DownloadWorker: Bounded I/O and Network Policy
`DownloadWorker` enqueues one-time work per article and:
- Reclaims interrupted downloads before processing pending items.
- Evaluates network policy: no network, Wi-Fi-only requirement, roaming refusal, or allowed.
- Loops through pending items, calling `store.admit` for each.
- Streams responses into a scratch file with a hard byte ceiling.
- Renames the scratch file to the final destination on success.
- Maps outcomes to store methods:
  - Success → `complete`.
  - Too large → `fail` with either file-too-large or quota-exceeded reason.
  - Permanent error → `fail`.
  - Retryable error → `retryLater`, up to a maximum attempt count.

Network safety includes:
- No transparent gzip so byte limits count actual disk usage.
- Redirect validation through `FeedUrlPolicy`.
- Acceptable content-type filtering.
- Explicit timeouts and cancellation hooks.

```mermaid
flowchart TD
WStart([Worker Start]) --> Reclaim["Reclaim interrupted rows"]
Reclaim --> Loop{"Has pending item?"}
Loop --> |No| WEnd([Success])
Loop --> |Yes| Admit["Call store.admit"]
Admit --> Decision{"Admission result"}
Decision --> |QuotaExceeded| NextItem["Skip and continue"]
Decision --> |AlreadyClaimed| NextItem
Decision --> |Granted| Fetch["Stream response into scratch file"]
Fetch --> Outcome{"Outcome"}
Outcome --> |Success| Complete["store.complete"]
Outcome --> |TooLarge| FailLarge["store.fail with quota/file-size reason"]
Outcome --> |Permanent| FailPerm["store.fail"]
Outcome --> |Retryable| Retry["store.retryLater"]
Complete --> Loop
FailLarge --> Loop
FailPerm --> Loop
Retry --> Loop
```

**Diagram sources**
- [DownloadWorker.kt:77-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L77-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)

**Section sources**
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)
- [DownloadWorker.kt:297-331](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L331)

### CleanupWorker: Article Retention vs Downloads
`CleanupWorker` handles read-article retention based on settings. It does not directly manage downloads, but it participates in overall storage hygiene by deleting old read articles. Download-related cleanup is handled by `DownloadStore.removeForArticle` and `removeAll`, which delete both rows and owned files.

**Section sources**
- [CleanupWorker.kt:15-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L15-L49)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

## Dependency Analysis
The download subsystem has clear boundaries:

```mermaid
graph LR
DownloadStore["DownloadStore"] --> DownloadDao["DownloadDao"]
DownloadStore --> DownloadItem["DownloadItem"]
DownloadWorker["DownloadWorker"] --> DownloadStore
NewsReaderDatabase["NewsReaderDatabase"] --> DownloadDao
NewsReaderDatabase --> DownloadItem
DownloadStoreTest["DownloadStoreTest"] --> DownloadStore
DownloadStoreTest --> DownloadDao
```

**Diagram sources**
- [DownloadStore.kt:3-17](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L3-L17)
- [DownloadWorker.kt:15-19](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L15-L19)
- [NewsReaderDatabase.kt:10-19](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L10-L19)
- [DownloadStoreTest.kt:3-8](file://app/src/test/java/com/newsreader/data/download/DownloadStoreTest.kt#L3-L8)

**Section sources**
- [DownloadStore.kt:3-17](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L3-L17)
- [DownloadWorker.kt:15-19](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L15-L19)
- [NewsReaderDatabase.kt:10-19](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L10-L19)

## Performance Considerations
- **Bounded streaming**: The worker streams responses into a scratch file and stops writing once the admitted byte limit is reached, preventing hostile or mistaken servers from filling storage.
- **Atomic state transitions**: SQL status guards ensure only valid transitions occur, avoiding inconsistent states even under retries or late callbacks.
- **Process-local concurrency control**: `DownloadStore.admit` and `complete` use a coroutine mutex to serialize admission and completion within the app process.
- **Durable record**: The database remains the authoritative source of truth; process death recovery relies on requeuing stalled rows.
- **Indexing**: The `downloads` table uses indexes on `articleId`, `url`, and `status` to support efficient queries for pending items, deduplication, and usage totals.
- **Scratch file reuse**: Interrupted downloads reuse a deterministic scratch file name tied to the row, preventing accumulation of partial files.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common Issues and Resolutions
- **Downloads never start**:
  - Check network policy: roaming is refused, and Wi-Fi-only mode blocks cellular.
  - Verify the worker was enqueued with the correct constraints.
  - Ensure the article still exists; if deleted, the worker removes its download rows.

- **Admission fails immediately**:
  - Total quota may be full. Check `currentUsageBytes()` and `remainingBytes()`.
  - Per-file limit may be smaller than remaining total; the worker’s admitted byte limit reflects this.

- **Files appear too large**:
  - If the final size exceeds the per-file cap, `complete` deletes the file and marks the row failed with a file-too-large reason.
  - If the total quota would be exceeded, the row is marked failed with a quota-exceeded reason.

- **Interrupted downloads do not resume**:
  - The worker calls `reclaimInterrupted` at startup to reopen rows stuck in `DOWNLOADING`.
  - After reclamation, the same scratch file is reused by the retried row.

- **Partial `.part` files remain**:
  - Removing an article deletes its scratch files.
  - Bulk removal sweeps leftover scratch files even when their rows are gone.

- **Persistent failures**:
  - Use `requeueFailed` to reopen permanently failed rows when the user explicitly retries.
  - Temporary network errors use `retryLater`, allowing WorkManager backoff.

**Section sources**
- [DownloadStore.kt:130-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L177)
- [DownloadStore.kt:179-201](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L179-L201)
- [DownloadWorker.kt:77-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L77-L118)
- [DownloadWorker.kt:173-193](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L173-L193)

## Conclusion
The download and quota management system combines a strict state machine, bounded I/O, and durable persistence to safely store user-requested offline content. `DownloadStore` centralizes admission control and file lifecycle management, while `DownloadDao` enforces atomic transitions through SQL guards. `DownloadWorker` performs safe, rate-aware network operations and defers all state decisions to the store. The Room schema and migrations provide a stable foundation for download tracking, and cleanup procedures protect against orphaned files and stale state. Together, these components ensure fair resource allocation, resilience against interruptions, and predictable behavior under concurrent and restarted work.

[No sources needed since this section summarizes without analyzing specific files]