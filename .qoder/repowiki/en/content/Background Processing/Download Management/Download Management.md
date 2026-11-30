# Download Management

<cite>
**Referenced Files in This Document**
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [DownloadScheduler.kt](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt)
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [DownloadSchedulerTest.kt](file://app/src/test/java/com/newsreader/work/DownloadSchedulerTest.kt)
- [DownloadWorkerCancellationTest.kt](file://app/src/test/java/com/newsreader/work/DownloadWorkerCancellationTest.kt)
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
This document explains the download management subsystem used to let users explicitly keep offline copies of images and media referenced by articles. The system is request-driven: background feed synchronization does not automatically download article attachments. Instead, a user action triggers scheduling, which persists download metadata, enqueues WorkManager work, and then performs bounded network I/O under strict storage quotas.

Key responsibilities are split across:
- `DownloadScheduler`: the single entry point for turning an explicit user request into persisted rows and WorkManager work.
- `DownloadStore`: the durable owner of download state, candidate discovery, file naming, quota accounting, and cleanup.
- `DownloadWorker`: the background worker that performs safe, bounded downloads and updates state through `DownloadStore`.
- `DownloadDao` and `DownloadItem`: Room-backed persistence for download rows and their lifecycle transitions.

The design emphasizes safety against hostile or mistaken servers: downloads are streamed with explicit byte limits, redirects are constrained, content types are validated, and completed files are only counted toward storage when fully written.

## Project Structure
The download feature spans three layers:
- Work layer: `DownloadScheduler` and `DownloadWorker`.
- Data layer: `DownloadStore`, `DownloadDao`, and `DownloadItem`.
- Model layer: enums and entity definitions for download kind and status.

```mermaid
graph TB
UI["User Action<br/>Article Screen"] --> Scheduler["DownloadScheduler"]
Scheduler --> Store["DownloadStore"]
Scheduler --> WorkManager["WorkManager"]
WorkManager --> Worker["DownloadWorker"]
Worker --> Store
Store --> DAO["DownloadDao"]
DAO --> DB["Room Database<br/>downloads table"]
Worker --> Network["OkHttp Network"]
Worker --> FS["App Private Storage"]
```

**Diagram sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadStore.kt:51-69](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L69)
- [DownloadDao.kt:19-30](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L30)

**Section sources**
- [DownloadScheduler.kt:9-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L35)
- [DownloadWorker.kt:37-51](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L51)
- [DownloadStore.kt:19-50](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L50)

## Core Components
- `DownloadScheduler.enqueueArticle(context, articleId)` registers downloadable candidates, reopens previously failed items, computes Wi-Fi-only policy, and enqueues one unique WorkManager request per article using `ExistingWorkPolicy.APPEND`. It returns the number of newly queued files so the UI can report meaningful progress.
- `DownloadStore` owns:
  - Candidate discovery from article image, enclosure, and HTML links.
  - Deterministic file naming based on URL hashing and MIME type.
  - Quota enforcement via per-file and total byte ceilings.
  - State transitions between pending, downloading, complete, and failed.
  - Cleanup of owned files and scratch files.
- `DownloadWorker` performs:
  - Network policy evaluation (no network, needs Wi-Fi, roaming, allowed).
  - Safe HTTP fetching with redirect limits, content-type checks, and bounded streaming.
  - Retryable versus permanent failure classification.
  - Completion or failure reporting back to `DownloadStore`.
- `DownloadDao` exposes atomic SQL transitions guarded by status literals, ensuring late callbacks cannot overwrite newer decisions.
- `DownloadItem` defines the persisted row model, including completion size and error messages.

**Section sources**
- [DownloadScheduler.kt:18-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L42)
- [DownloadStore.kt:77-106](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L106)
- [DownloadStore.kt:130-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L177)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadDao.kt:30-84](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L30-L84)
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)

## Architecture Overview
The download flow starts from the UI but is intentionally decoupled from background sync. Scheduling persists metadata and enqueues work; execution happens later under WorkManager constraints.

```mermaid
sequenceDiagram
participant UI as "UI"
participant Scheduler as "DownloadScheduler"
participant Store as "DownloadStore"
participant WM as "WorkManager"
participant Worker as "DownloadWorker"
participant DAO as "DownloadDao"
participant Net as "Network"
participant FS as "File System"
UI->>Scheduler : enqueueArticle(articleId)
Scheduler->>Store : register(article)
Scheduler->>Store : requeueFailed(articleId)
Scheduler->>WM : enqueueUniqueWork(uniqueName, APPEND, request)
WM->>Worker : doWork()
Worker->>Store : reclaimInterrupted(articleId)
loop Pending Items
Worker->>Store : nextPending(articleId)
Store-->>Worker : DownloadItem?
Worker->>Store : admit(item)
alt Granted
Worker->>Net : fetch(url)
Net-->>Worker : stream bytes
Worker->>FS : write bounded temp file
Worker->>Store : complete(item, file, bytes)
else AlreadyClaimed or QuotaExceeded
Worker->>Worker : skip item
end
end
Worker-->>WM : Result.success or Result.retry
```

**Diagram sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadStore.kt:123-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L123-L142)
- [DownloadDao.kt:30-40](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L30-L40)

## Detailed Component Analysis

### DownloadScheduler
`DownloadScheduler` is the only place that converts an explicit user request into download work. Its responsibilities include:
- Validating the article ID and loading the article and its feed.
- Registering downloadable candidates and reopening previously failed items.
- Computing whether the request should be Wi-Fi-only based on global settings and per-feed policy.
- Enqueuing one unique WorkManager request per article using `ExistingWorkPolicy.APPEND`, so repeated taps append rather than replace active work.
- Returning the count of newly queued files for truthful UI feedback.
- Providing cancellation of pending or running work for a specific article.

```mermaid
flowchart TD
Start(["enqueueArticle"]) --> Validate["Validate articleId and load article/feed"]
Validate --> Register["Register candidates and reopen failures"]
Register --> Count{"Any new or reopened items?"}
Count --> |No| ReturnZero["Return 0"]
Count --> |Yes| Policy["Compute wifiOnly from settings and feed"]
Policy --> Enqueue["Enqueue unique WorkManager request with APPEND"]
Enqueue --> ReturnCount["Return inserted + requeued"]
```

**Diagram sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)

**Section sources**
- [DownloadScheduler.kt:9-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L42)
- [DownloadSchedulerTest.kt:67-78](file://app/src/test/java/com/newsreader/work/DownloadSchedulerTest.kt#L67-L78)

### DownloadStore
`DownloadStore` is the authoritative component for download bookkeeping. It manages:
- **Quota**: per-file limit, total limit, and maximum files per article.
- **Candidate discovery**: normalizes URLs, classifies images and media, de-duplicates, and caps per-article candidates.
- **State machine**: pending → downloading → complete or failed, with retry support.
- **Concurrency control**: process-local mutex around admission and completion to prevent double-counting remaining quota.
- **Storage paths**: deterministic destination files and row-derived scratch files for partial downloads.
- **Cleanup**: removal of owned files and scratch files during deletion or full reset.

```mermaid
classDiagram
class DownloadStore {
+storageDirectory File
+maxFileBytes Long
+observeUsageBytes() Flow~Long~
+currentUsageBytes() Long
+remainingBytes() Long
+register(article) Long[]
+requeueFailed(articleId) Int
+reclaimInterrupted(articleId) Int
+observePlayableMedia(articleId) Flow~DownloadItem?~
+nextPending(articleId) DownloadItem?
+admit(item) DownloadAdmission
+complete(item, file, bytes) Boolean
+fail(id, message) void
+retryLater(id, message) void
+removeForArticle(articleId) Int
+removeAll() Int
+fileFor(item) File
+scratchFileFor(item) File
+candidatesFor(article) DownloadCandidate[]
}
class DownloadDao {
+getByArticle(articleId) DownloadItem[]
+observeByArticle(articleId) Flow~DownloadItem[]~
+getByUrl(articleId, url) DownloadItem?
+nextPending(articleId) DownloadItem?
+insert(item) Long
+markDownloading(id, now) Int
+markComplete(id, localPath, bytes, now) Int
+markAdmissionFailed(id, error, now) Int
+markFailed(id, error, now) Int
+markRetry(id, error, now) Int
+requeueFailed(articleId, now) Int
+requeueDownloading(articleId, now) Int
+completedBytes() Long
+observeCompletedBytes() Flow~Long~
+getAll() DownloadItem[]
+countWithStatus(status) Int
+deleteByArticle(articleId) void
+deleteAll() void
+deleteById(id) void
}
class DownloadItem {
+id Long
+articleId Long
+url String
+kind DownloadKind
+mimeType String
+localPath String?
+status DownloadStatus
+bytes Long
+error String?
+createdAt Long
+updatedAt Long
}
DownloadStore --> DownloadDao : "uses"
DownloadStore --> DownloadItem : "persists/manages"
```

**Diagram sources**
- [DownloadStore.kt:51-69](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L69)
- [DownloadStore.kt:77-106](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L106)
- [DownloadStore.kt:130-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L177)
- [DownloadStore.kt:204-220](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L204-L220)
- [DownloadStore.kt:227-257](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L227-L257)
- [DownloadDao.kt:19-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L106)
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)

#### Quota and Admission Logic
Admission ensures that:
- If no total space remains, the item is immediately marked failed with a quota reason.
- The effective per-download limit is the smaller of the configured per-file ceiling and remaining total quota.
- Marking an item as downloading is atomic and guarded by status checks, preventing duplicate claims.
- Completion is also guarded: if concurrent downloads consume remaining budget, the completed file is deleted and the row fails.

```mermaid
flowchart TD
Start(["admit(item)"]) --> Remaining["Compute remaining total quota"]
Remaining --> Enough{"Enough space?"}
Enough --> |No| FailAdmission["Mark admission failed with quota reason"]
Enough --> |Yes| Limit["Set limit = min(per-file limit, remaining)"]
Limit --> Claim["Mark DOWNLOADING atomically"]
Claim --> Claimed{"Row updated?"}
Claimed --> |No| AlreadyClaimed["Return AlreadyClaimed"]
Claimed --> |Yes| Granted["Return Granted(item, limit)"]
```

**Diagram sources**
- [DownloadStore.kt:130-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L142)
- [DownloadDao.kt:36-40](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L40)

**Section sources**
- [DownloadStore.kt:19-30](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L30)
- [DownloadStore.kt:130-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L177)
- [DownloadDao.kt:36-65](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L36-L65)

### DownloadWorker
`DownloadWorker` handles the actual download lifecycle:
- Validates input and loads article/feed data.
- Evaluates network policy before attempting any I/O.
- Reclaims interrupted rows left by process death.
- Iterates pending items, admits them, and performs bounded streaming.
- Classifies outcomes as success, too large, permanent failure, or retryable failure.
- Uses exponential backoff and tags work for deduplication.

```mermaid
flowchart TD
Entry(["doWork"]) --> Input["Load articleId and article"]
Input --> Exists{"Article exists?"}
Exists --> |No| RemoveRows["Remove download rows and succeed"]
Exists --> |Yes| Policy["Evaluate network policy"]
Policy --> Allowed{"Allowed?"}
Allowed --> |No| RetryOrExit["Retry or exit without work"]
Allowed --> |Yes| Reclaim["Reclaim interrupted rows"]
Reclaim --> Loop{"Has pending item?"}
Loop --> |No| Success["Return success"]
Loop --> |Yes| Admit["Admit item"]
Admit --> Outcome{"Admission result"}
Outcome --> |Granted| Fetch["Fetch with bounded streaming"]
Outcome --> |AlreadyClaimed| Next["Skip and continue"]
Outcome --> |QuotaExceeded| Next
Fetch --> Result{"Fetch outcome"}
Result --> |Success| Complete["Mark complete"]
Result --> |TooLarge| Fail["Mark failed with size/quota reason"]
Result --> |Permanent| Fail
Result --> |Retryable| Retry["Mark retry or fail after max attempts"]
Complete --> Loop
Fail --> Loop
Retry --> Loop
```

**Diagram sources**
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-199](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L199)
- [DownloadWorker.kt:218-229](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L218-L229)

#### Network Policy Evaluation
The worker refuses downloads when there is no network, requires Wi-Fi, or detects roaming. This protects users from unexpected cellular or roaming charges while still allowing WorkManager to retry later.

```mermaid
flowchart TD
Start(["evaluate(wifiOnly)"]) --> Manager["Get ConnectivityManager"]
Manager --> Legacy{"Legacy API?"}
Legacy --> |Yes| LegacyCheck["Check connectivity and Wi-Fi requirement"]
Legacy --> |No| Modern["Check internet capability and roaming"]
LegacyCheck --> Decision{"Decision"}
Modern --> Decision
Decision --> Result["ALLOWED / NO_NETWORK / NEEDS_WIFI / ROAMING"]
```

**Diagram sources**
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)

**Section sources**
- [DownloadWorker.kt:37-51](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L51)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-199](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L199)
- [DownloadWorker.kt:240-287](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L240-L287)
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)

### Persistence Model
`DownloadItem` represents one requested offline file. Important fields include:
- `articleId`: link to the owning article.
- `url`, `kind`, `mimeType`: source and classification.
- `localPath`: absolute path only after successful completion.
- `status`: lifecycle state.
- `bytes`: completed size; zero until complete.
- `error`: human-readable reason for the latest failure.

```mermaid
erDiagram
DOWNLOADS {
long id PK
long articleId FK
string url
enum kind
string mimeType
string localPath
enum status
long bytes
string error
long createdAt
long updatedAt
}
ARTICLE ||--o{ DOWNLOADS : "owns"
```

**Diagram sources**
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)

**Section sources**
- [DownloadItem.kt:9-16](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L16)
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)

## Dependency Analysis
The download subsystem has clear boundaries:
- `DownloadScheduler` depends on `NewsRepository`, `SettingsRepository`, `WorkManager`, and `DownloadStore`.
- `DownloadWorker` depends on `DownloadStore`, `NewsRepository`, `SettingsRepository`, OkHttp, and Android networking APIs.
- `DownloadStore` depends on `DownloadDao`, Jsoup for HTML parsing, and app-private storage.
- `DownloadDao` depends on Room and the `downloads` table schema.

```mermaid
graph LR
Scheduler["DownloadScheduler"] --> Store["DownloadStore"]
Scheduler --> Repo["NewsRepository"]
Scheduler --> Settings["SettingsRepository"]
Scheduler --> WM["WorkManager"]
Worker["DownloadWorker"] --> Store
Worker --> Repo
Worker --> Settings
Worker --> OkHttp["OkHttp"]
Store --> DAO["DownloadDao"]
Store --> Storage["App Private Storage"]
DAO --> Room["Room"]
```

**Diagram sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadStore.kt:51-69](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L69)
- [DownloadDao.kt:19-30](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L30)

**Section sources**
- [DownloadScheduler.kt:1-44](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L1-L44)
- [DownloadWorker.kt:1-36](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L1-L36)
- [DownloadStore.kt:1-18](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L1-L18)
- [DownloadDao.kt:1-10](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L1-L10)

## Performance Considerations
- Bounded streaming: downloads are copied in fixed-size buffers and stop once the per-item limit is exceeded, preventing hostile responses from filling device storage.
- Atomic state transitions: SQL guards ensure that only one worker can claim a pending item and that late callbacks cannot overwrite newer states.
- Process-local concurrency control: `DownloadStore` uses a mutex around admission and completion to avoid double-counting quota in a single-process WorkManager setup.
- Efficient retries: transient failures mark items as pending again so WorkManager can retry with exponential backoff.
- Minimal network wakeups: WorkManager constraints and runtime policy checks reduce unnecessary network access.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common Failure Reasons
- Not enough offline storage space: indicates total quota exceeded.
- File is larger than the per-file download limit: indicates per-file quota exceeded.
- No network or needs Wi-Fi: network policy blocked the request.
- Roaming detected: request deferred to avoid roaming charges.
- Too many redirects: server redirected excessively.
- Unsupported file type: response content type was rejected.
- Empty downloaded file: server returned no usable data.

These reasons are produced by `DownloadWorker` and stored in the `error` field of `DownloadItem`.

**Section sources**
- [DownloadWorker.kt:120-199](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L199)
- [DownloadWorker.kt:218-229](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L218-L229)
- [DownloadStore.kt:360-362](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L360-L362)

### Error Recovery
- Permanent failures can be retried by requesting the article again; `DownloadScheduler.requeueFailed` reopens failed rows.
- Interrupted downloads are recovered by `reclaimInterrupted`, which reopens rows stuck in downloading after process death.
- Retryable errors cause the worker to mark the item pending again; WorkManager retries up to the configured attempt limit.

```mermaid
flowchart TD
Failure["Download fails"] --> Type{"Failure type"}
Type --> |Permanent| UserRetry["User requests again"]
Type --> |Transient| Retry["Mark PENDING for WorkManager retry"]
Type --> |Interrupted| Reopen["Reopen DOWNLOADING rows"]
UserRetry --> Requeue["Requeue FAILED rows"]
Requeue --> Resume["Resume download"]
Reopen --> Resume
Retry --> Resume
```

**Diagram sources**
- [DownloadScheduler.kt:38-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L38-L42)
- [DownloadStore.kt:98-106](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L98-L106)
- [DownloadWorker.kt:101-110](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L101-L110)

**Section sources**
- [DownloadScheduler.kt:18-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L42)
- [DownloadStore.kt:98-106](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L98-L106)
- [DownloadWorker.kt:101-110](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L101-L110)

### Cancellation Behavior
When a worker is stopped, streaming is cancelled and no late completion or failure is recorded. Tests verify that stopping a worker throws a cancellation exception and does not call store completion or failure methods.

**Section sources**
- [DownloadWorkerCancellationTest.kt:90-110](file://app/src/test/java/com/newsreader/work/DownloadWorkerCancellationTest.kt#L90-L110)

### Storage Space Management
- Completed files contribute to `SUM(bytes)` only when status is `COMPLETE`.
- Scratch files use a predictable prefix/suffix and are cleaned up during remove operations.
- `DownloadStore.removeForArticle` deletes both owned files and scratch files associated with an article.
- `DownloadStore.removeAll` clears all rows and leftover scratch files.

**Section sources**
- [DownloadStore.kt:179-202](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L179-L202)
- [DownloadStore.kt:348-358](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L348-L358)
- [DownloadDao.kt:86-90](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L86-L90)

### Concurrent Download Limits
- There is one WorkManager request per article due to the unique name derived from the article ID.
- Within a worker, pending items are processed sequentially through `nextPending` and `admit`.
- A process-local mutex prevents concurrent admission and completion from miscounting quota.

**Section sources**
- [DownloadWorker.kt:272-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L272-L284)
- [DownloadStore.kt:51-57](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L57)
- [DownloadStore.kt:130-142](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L130-L142)

### Integration with Android Storage Access Framework
The download subsystem stores files in the app’s private storage directory managed by `DownloadStore`. It does not directly use the Android Storage Access Framework for saving downloads. SAF usage elsewhere in the application is primarily for OPML export/import, not for article media downloads.

**Section sources**
- [DownloadStore.kt:204-220](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L204-L220)
- [DownloadStore.kt:344-346](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L344-L346)

## Conclusion
The download management implementation separates concerns cleanly: scheduling persists intent and enqueues work, the store owns state and quota, and the worker performs safe, bounded I/O. This architecture protects users from excessive data usage, roaming charges, and unbounded storage growth while providing reliable recovery from transient failures and process interruptions. For UI integration, callers should use `DownloadScheduler.enqueueArticle` to create downloads, observe `DownloadStore.observeUsageBytes` and `observePlayableMedia` for progress and playback availability, and rely on `DownloadStore.removeForArticle` or `removeAll` for cleanup.

[No sources needed since this section summarizes without analyzing specific files]