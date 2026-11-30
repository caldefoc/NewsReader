# Download Scheduling

<cite>
**Referenced Files in This Document**
- [DownloadScheduler.kt](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [DownloadSchedulerTest.kt](file://app/src/test/java/com/newsreader/work/DownloadSchedulerTest.kt)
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
This document explains the download scheduling subsystem that lets users explicitly request offline copies of images and media attached to articles. The system is intentionally separate from background feed synchronization: only a direct user action enqueues downloads, so background updates do not consume mobile data for article attachments.

The core responsibilities are:
- Converting an explicit user request into a durable WorkManager task.
- Discovering downloadable links inside an article without fetching its body.
- Managing concurrent admission, byte quotas, and per-file limits.
- Streaming downloads safely under storage and network constraints.
- Integrating with app settings such as Wi-Fi-only behavior.
- Providing queue status and cancellation through persistent state.

## Project Structure
The download scheduling feature spans work orchestration, worker execution, storage accounting, persistence, preferences, and UI entry points:

```mermaid
graph TB
UI["ArticleDetailActivity<br/>User taps Download"] --> Scheduler["DownloadScheduler<br/>Enqueue API"]
Scheduler --> Store["DownloadStore<br/>Quota + State Machine"]
Scheduler --> WM["WorkManager<br/>Unique per-article work"]
WM --> Worker["DownloadWorker<br/>Network + I/O"]
Worker --> Store
Store --> DAO["DownloadDao<br/>Room persistence"]
Store --> Files["App Private Storage<br/>Completed files + scratch parts"]
Settings["SettingsRepository<br/>wifiOnly preference"] --> Scheduler
Settings --> Worker
```

**Diagram sources**
- [ArticleDetailActivity.kt:437-451](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L437-L451)
- [DownloadScheduler.kt:16-43](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L16-L43)
- [DownloadStore.kt:51-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L177)
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadDao.kt:19-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L106)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

**Section sources**
- [DownloadScheduler.kt:9-15](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L15)
- [DownloadWorker.kt:37-47](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L47)

## Core Components
| Component | Responsibility | Key Behavior |
|---|---|---|
| `DownloadScheduler` | User-facing enqueue API | Registers candidates, reopens failed rows, and enqueues one unique WorkManager request per article. |
| `DownloadWorker` | Network and file I/O | Evaluates network policy, streams bounded content, handles redirects, retries, and quota failures. |
| `DownloadStore` | Quota, admission, and state machine | Owns pending/DOWNLOADING/COMPLETE/FAILED transitions, total and per-file byte limits, and file naming. |
| `DownloadDao` | Persistent state | Stores download rows and exposes flows for completed bytes and article-specific items. |
| `SettingsRepository` | App preferences | Provides global Wi-Fi-only setting used by both scheduler and worker. |
| `ArticleDetailActivity` | UI trigger | Calls the scheduler when the user selects the download menu item. |

**Section sources**
- [DownloadScheduler.kt:16-43](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L16-L43)
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadStore.kt:51-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L177)
- [DownloadDao.kt:19-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L106)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)
- [ArticleDetailActivity.kt:437-451](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L437-L451)

## Architecture Overview
The download flow is split between a thin scheduler and a robust worker backed by a single owner of download state.

```mermaid
sequenceDiagram
participant UI as "ArticleDetailActivity"
participant Scheduler as "DownloadScheduler"
participant Store as "DownloadStore"
participant WM as "WorkManager"
participant Worker as "DownloadWorker"
participant DAO as "DownloadDao"
participant Net as "OkHttp"
participant FS as "File System"
UI->>Scheduler : "enqueueArticle(articleId)"
Scheduler->>Store : "register(article)"
Scheduler->>Store : "requeueFailed(articleId)"
Scheduler->>WM : "enqueueUniqueWork(uniqueName, APPEND, request)"
WM-->>Worker : "run when constraints allow"
Worker->>Store : "reclaimInterrupted(articleId)"
loop "Pending items"
Worker->>DAO : "nextPending(articleId)"
Worker->>Store : "admit(item)"
alt "Admission granted"
Worker->>Net : "HTTP GET with identity encoding"
Net-->>Worker : "streamed response"
Worker->>FS : "write to scratch file"
FS-->>Worker : "bytes written"
Worker->>Store : "complete(item, file, bytes)"
else "Too large or permanent error"
Worker->>Store : "fail(item.id, reason)"
end
end
Worker-->>WM : "success or retry"
```

**Diagram sources**
- [ArticleDetailActivity.kt:437-451](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L437-L451)
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)
- [DownloadStore.kt:123-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L123-L177)
- [DownloadDao.kt:30-65](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L30-L65)

## Detailed Component Analysis

### DownloadScheduler: Enqueue Entry Point
`DownloadScheduler` is the only place that turns an explicit user request into download work. It performs three important steps before asking WorkManager to run anything:

1. Validates the article identifier and loads the article and its feed.
2. Registers downloadable candidates discovered from the article metadata and HTML.
3. Reopens previously failed rows for the same article so a second tap can retry them.
4. Enqueues a unique WorkManager request using `APPEND`, so repeated taps do not replace an active download.

The method returns the number of newly queued files, allowing the UI to show a truthful message instead of always saying “started.” Cancellation is also exposed for a specific article.

```mermaid
flowchart TD
Start(["enqueueArticle"]) --> Validate["Validate articleId and load article/feed"]
Validate --> Register["Register downloadable candidates"]
Register --> Requeue["Reopen failed rows for this article"]
Requeue --> AnyWork{"Any new or reopened rows?"}
AnyWork --> |No| ReturnZero["Return 0"]
AnyWork --> |Yes| Policy["Read global and per-feed wifiOnly"]
Policy --> Enqueue["Enqueue unique WorkManager request"]
Enqueue --> Count["Return inserted + requeued count"]
```

**Diagram sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)

Key design points:
- One unique work name per article prevents duplicate workers.
- `ExistingWorkPolicy.APPEND` makes repeated user taps safe.
- Registration and requeue happen before enqueueing, ensuring no orphan requests.
- Wi-Fi-only policy combines the global setting with a per-feed override.

**Section sources**
- [DownloadScheduler.kt:9-15](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L15)
- [DownloadScheduler.kt:18-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L42)
- [DownloadSchedulerTest.kt:67-78](file://app/src/test/java/com/newsreader/work/DownloadSchedulerTest.kt#L67-L78)

### DownloadWorker: Bounded Network and File I/O
`DownloadWorker` is responsible for the actual download lifecycle. Its main responsibilities include:

- Validating the input article identifier.
- Removing stale rows if the article was deleted before the worker ran.
- Re-evaluating Wi-Fi-only policy at runtime because the user may have changed settings after enqueue.
- Rejecting or retrying based on current network conditions.
- Reclaiming interrupted downloads left by process death.
- Processing each pending item under the store’s admission rules.
- Streaming responses into a temporary file and atomically promoting it to the final destination.
- Classifying outcomes as success, too large, permanent failure, or retryable failure.

```mermaid
flowchart TD
Enter(["doWork"]) --> CheckId["Check articleId"]
CheckId --> LoadArticle["Load article and feed"]
LoadArticle --> Deleted{"Article deleted?"}
Deleted --> |Yes| Cleanup["Remove rows and succeed"]
Deleted --> |No| WifiCheck["Evaluate wifiOnly and network policy"]
WifiCheck --> NetworkOK{"Allowed?"}
NetworkOK --> |No| Retry["Return retry"]
NetworkOK --> |Yes| Reclaim["Reclaim interrupted rows"]
Reclaim --> Loop["Loop over pending items"]
Loop --> Admit["Admit under quota"]
Admit --> Granted{"Granted?"}
Granted --> |No| NextItem["Next pending item"]
Granted --> |Yes| Fetch["Stream HTTP response"]
Fetch --> TooLarge{"Too large?"}
TooLarge --> |Yes| FailLarge["Fail with size reason"]
TooLarge --> |No| Write["Write to scratch file"]
Write --> Rename["Rename to final file"]
Rename --> Complete["Mark complete"]
Complete --> NextItem
FailLarge --> NextItem
NextItem --> Done{"More items?"}
Done --> |Yes| Loop
Done --> |No| Result["Success or retry"]
```

**Diagram sources**
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)

Important implementation characteristics:
- Downloads run on `Dispatchers.IO`.
- Redirects are manually handled up to a maximum count.
- Transparent gzip is disabled so the byte limit counts what reaches disk.
- Temporary `.part` files are cleaned up even on interruption.
- Exponential backoff is configured for retries.
- A dedicated network policy object evaluates connectivity, roaming, and Wi-Fi-only requirements.

**Section sources**
- [DownloadWorker.kt:37-47](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L47)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L216)
- [DownloadWorker.kt:240-287](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L240-L287)
- [DownloadWorker.kt:290-331](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L290-L331)

### DownloadStore: Quota, Admission, and Storage Ownership
`DownloadStore` is the authoritative owner of download state and storage accounting. It does not perform network I/O; it owns the state machine and protects concurrent decisions with a mutex.

Key behaviors:
- Candidate discovery scans article image URLs, enclosures, and embedded `<img>` tags without downloading the article body.
- Candidates are normalized to HTTPS and de-duplicated.
- A configurable maximum number of files per article is enforced.
- Pending items are claimed atomically under a mutex.
- Total and per-file byte limits are checked both before admission and after completion.
- Completed bytes are summed only for rows marked `COMPLETE`.
- Scratch files use deterministic names tied to row identifiers so interrupted attempts do not accumulate partials.
- File deletion is restricted to the store’s own directory.

```mermaid
classDiagram
class DownloadStore {
+storageDirectory
+maxFileBytes
+observeUsageBytes()
+currentUsageBytes()
+remainingBytes()
+register(article)
+requeueFailed(articleId)
+reclaimInterrupted(articleId)
+observePlayableMedia(articleId)
+nextPending(articleId)
+admit(item)
+complete(item, file, bytes)
+fail(id, message)
+retryLater(id, message)
+removeForArticle(articleId)
+removeAll()
+fileFor(item)
+scratchFileFor(item)
+candidatesFor(article)
}
class DownloadDao {
+getByArticle(articleId)
+observeByArticle(articleId)
+getByUrl(articleId, url)
+nextPending(articleId)
+insert(item)
+markDownloading(id, now)
+markComplete(id, localPath, bytes, now)
+markAdmissionFailed(id, error, now)
+markFailed(id, error, now)
+markRetry(id, error, now)
+requeueFailed(articleId, now)
+requeueDownloading(articleId, now)
+completedBytes()
+observeCompletedBytes()
+getAll()
+countWithStatus(status)
+deleteByArticle(articleId)
+deleteAll()
+deleteById(id)
}
class DownloadItem {
+id
+articleId
+url
+kind
+mimeType
+localPath
+status
+bytes
+error
+createdAt
+updatedAt
}
DownloadStore --> DownloadDao : "persists state"
DownloadStore --> DownloadItem : "manages rows"
```

**Diagram sources**
- [DownloadStore.kt:51-375](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L375)
- [DownloadDao.kt:19-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L106)
- [DownloadItem.kt:9-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L74)

Storage constraints:
- Default per-file limit: 20 MB.
- Default total offline storage limit: 200 MB.
- Maximum files per article: 20.
- These values are intentionally small enough to prevent accidental device filling.

**Section sources**
- [DownloadStore.kt:19-30](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L30)
- [DownloadStore.kt:73-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L73-L177)
- [DownloadStore.kt:204-220](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L204-L220)
- [DownloadStore.kt:227-257](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L227-L257)
- [DownloadStore.kt:360-373](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L360-L373)

### Network Policy and Wi-Fi-Only Integration
Wi-Fi-only behavior is enforced at two layers:

1. **WorkManager constraint**: When creating the request, the worker uses `UNMETERED` if Wi-Fi-only is enabled, otherwise `CONNECTED`.
2. **Runtime evaluation**: The worker checks the active network, roaming status, and transport type before starting a fetch.

Global Wi-Fi-only comes from `SettingsRepository.wifiOnly`. Per-feed Wi-Fi-only can also be set during feed configuration. Both are combined so either being true means metered networks are rejected.

Roaming is refused unconditionally for user-requested downloads because a user action should not imply consent to pay roaming charges.

```mermaid
flowchart TD
Start(["Network decision"]) --> GetManager["Get ConnectivityManager"]
GetManager --> Legacy{"Legacy Android version?"}
Legacy --> |Yes| LegacyCheck["Use activeNetworkInfo"]
Legacy --> |No| ModernCheck["Use activeNetwork + capabilities"]
LegacyCheck --> Internet{"Internet available?"}
ModernCheck --> Internet
Internet --> |No| NoNetwork["NO_NETWORK"]
Internet --> |Yes| Roaming{"Roaming allowed?"}
Roaming --> |No| RoamingDecision["ROAMING"]
Roaming --> |Yes| WifiOnly{"wifiOnly enabled?"}
WifiOnly --> |Yes| Transport{"Transport is Wi-Fi?"}
Transport --> |No| NeedsWifi["NEEDS_WIFI"]
Transport --> |Yes| Allowed["ALLOWED"]
WifiOnly --> |No| Allowed
```

**Diagram sources**
- [DownloadWorker.kt:290-331](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L290-L331)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

**Section sources**
- [DownloadWorker.kt:66-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L66-L75)
- [DownloadWorker.kt:272-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L272-L284)
- [DownloadWorker.kt:290-331](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L290-L331)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

### Relationship to Android Storage Access Framework
The current download implementation stores files in the app’s private storage directory managed by `DownloadStore`. It does not use the Android Storage Access Framework for writing downloaded content. Instead, it:

- Creates deterministic file names based on URL hashes.
- Writes to a scratch file first and renames it to the final path.
- Restricts deletions to files under its own storage directory.
- Exposes playable media through `FileProvider` when launching external players.

This means the download subsystem is independent of SAF directories. If future changes introduce SAF-backed storage, `DownloadStore.fileFor` and related file operations would need to adapt while preserving the admission and quota logic.

**Section sources**
- [DownloadStore.kt:204-220](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L204-L220)
- [DownloadStore.kt:344-358](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L344-L358)
- [ArticleDetailActivity.kt:490-514](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L490-L514)

## Dependency Analysis
The following diagram shows how the components depend on each other:

```mermaid
graph LR
ArticleDetailActivity --> DownloadScheduler
DownloadScheduler --> SettingsRepository
DownloadScheduler --> DownloadStore
DownloadScheduler --> WorkManager
WorkManager --> DownloadWorker
DownloadWorker --> SettingsRepository
DownloadWorker --> DownloadStore
DownloadStore --> DownloadDao
DownloadDao --> RoomDatabase
DownloadStore --> FileSystem
```

**Diagram sources**
- [ArticleDetailActivity.kt:437-451](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L437-L451)
- [DownloadScheduler.kt:18-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L42)
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadStore.kt:51-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L177)
- [DownloadDao.kt:19-106](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L19-L106)

Coupling observations:
- `DownloadScheduler` depends on `SettingsRepository` and `DownloadStore`, but delegates all I/O to `DownloadWorker`.
- `DownloadWorker` reads settings again at runtime because WorkManager constraints are evaluated at enqueue time, not necessarily at execution time.
- `DownloadStore` is the single source of truth for admission and completion, reducing race conditions between concurrent downloads.
- `DownloadDao` provides atomic SQL transitions guarded by status checks, preventing late callbacks from overwriting newer state.

**Section sources**
- [DownloadScheduler.kt:18-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L42)
- [DownloadWorker.kt:66-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L66-L75)
- [DownloadStore.kt:42-50](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L42-L50)
- [DownloadDao.kt:11-18](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L11-L18)

## Performance Considerations
- **Bounded streaming**: Responses are streamed and stopped once the admitted byte limit is reached, preventing hostile or mistaken servers from filling device storage.
- **Scratch files**: Partial downloads are written to deterministic `.part` files and removed after completion or failure.
- **Mutex protection**: Admission and completion are serialized process-wide to avoid double-counting bytes.
- **Exponential backoff**: Transient network errors retry with exponential delay rather than busy-looping.
- **Small defaults**: Per-file and total download limits are conservative to protect general device usability.
- **No transparent compression**: Accept-Encoding is set to identity so byte accounting matches disk usage.
- **WorkManager deferral**: Background scheduling respects system battery optimization and network availability.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common Issues and Resolutions
| Symptom | Likely Cause | Resolution |
|---|---|---|
| Download never starts | Wi-Fi-only enabled on metered network | Disable global Wi-Fi-only or connect to Wi-Fi. |
| Download fails immediately with quota error | Total offline storage limit reached | Remove existing downloads or free space. |
| Download fails with file-too-large error | Individual file exceeds per-file limit | Reduce expected attachment size or remove other downloads. |
| Download retries repeatedly | Server returned transient HTTP codes or connection failed | Wait for server recovery or check connectivity. |
| Download appears stuck after crash | Process died while streaming | Restart the app; the worker reclaims interrupted rows. |
| Repeated taps do nothing | Unique work already exists | Existing request is appended; no duplicate worker is created. |
| No download after enabling Wi-Fi-only | Runtime network is not Wi-Fi | Ensure the active transport is Wi-Fi. |

### Monitoring Queue Status
- Use `DownloadStore.observeUsageBytes()` to observe completed bytes.
- Use `DownloadStore.remainingBytes()` to calculate remaining quota.
- Use `DownloadDao.countWithStatus(DownloadStatus.PENDING)` to monitor pending items.
- Use `DownloadDao.observeByArticle(articleId)` to track per-article download state.
- The UI can display whether a playable media file exists by observing completed media rows whose stored path points to an existing file.

**Section sources**
- [DownloadStore.kt:66-71](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L66-L71)
- [DownloadStore.kt:115-121](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L115-L121)
- [DownloadDao.kt:24-31](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L24-L31)
- [DownloadDao.kt:86-96](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt#L86-L96)

### Handling System Constraints
- **Battery optimization**: WorkManager schedules work according to system policies; the worker itself does not bypass Doze or App Standby.
- **Network restrictions**: The worker rejects roaming and non-Wi-Fi networks when Wi-Fi-only is enabled.
- **Storage safety**: Deletion is limited to the store’s canonical directory, avoiding accidental removal of unrelated files.
- **Cancellation**: Canceling unique work stops pending or running tasks for an article; stored files are removed by `DownloadStore.removeForArticle`.

**Section sources**
- [DownloadWorker.kt:290-331](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L290-L331)
- [DownloadStore.kt:179-202](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L179-L202)
- [DownloadStore.kt:344-358](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L344-L358)
- [DownloadScheduler.kt:38-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L38-L42)

## Conclusion
The download scheduling subsystem separates user intent from execution. `DownloadScheduler` converts a user action into a durable, deduplicated WorkManager request. `DownloadWorker` performs bounded network and file I/O while respecting network policy and retry semantics. `DownloadStore` is the single owner of download state, protecting quota integrity and providing a clear state machine. Together, these components optimize system resources, protect storage, and provide predictable behavior for users who explicitly request offline content.

[No sources needed since this section summarizes without analyzing specific files]