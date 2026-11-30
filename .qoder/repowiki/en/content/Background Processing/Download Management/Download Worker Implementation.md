# Download Worker Implementation

<cite>
**Referenced Files in This Document**
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [DownloadScheduler.kt](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt)
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt)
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
This document explains the download worker implementation that lets users explicitly keep article media offline. The system is intentionally request-driven: background feed synchronization never downloads article bodies or attachments, and only a user action creates work requests.

The worker performs bounded I/O so hostile or misconfigured servers cannot fill device storage between quota checks. It evaluates network policy at runtime, enforces per-file and total quotas, tracks progress through a durable state machine, retries transient failures, and cleans up temporary files even when the process dies mid-download.

## Project Structure
The download feature spans four main layers:

| Layer | Responsibility | Key File |
|---|---|---|
| Work scheduling | Converts a user action into one unique WorkManager request per article | [DownloadScheduler.kt](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt) |
| Worker execution | Performs network access, validation, streaming, and outcome handling | [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt) |
| State and quota ownership | Owns rows, file names, admission limits, and status transitions | [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt) |
| Data model | Defines persisted download items, kinds, and statuses | [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt) |
| URL security | Parses, validates, deduplicates, and controls redirects for fetchable URLs | [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt) |

```mermaid
graph TB
UI["User taps to keep article"] --> Scheduler["DownloadScheduler"]
Scheduler --> Store["DownloadStore<br/>state + quota owner"]
Scheduler --> WM["WorkManager<br/>unique per-article request"]
WM --> Worker["DownloadWorker"]
Worker --> Policy["FeedUrlPolicy<br/>URL validation"]
Worker --> Network["OkHttp client"]
Worker --> Store
Store --> Files["App-private storage<br/>final + scratch files"]
```

**Diagram sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)
- [DownloadWorker.kt:48-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L48-L118)
- [DownloadStore.kt:51-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L177)
- [FeedUrlPolicy.kt:18-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L54)

**Section sources**
- [DownloadScheduler.kt:9-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L35)
- [DownloadWorker.kt:37-51](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L51)
- [DownloadStore.kt:19-50](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L50)
- [DownloadItem.kt:9-16](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L16)

## Core Components

### DownloadWorker
The worker is a coroutine-based WorkManager task that runs on an I/O dispatcher. Its responsibilities are:

- Validate the input article ID.
- Load the article and its feed.
- Evaluate Wi-Fi-only and roaming constraints at runtime.
- Reclaim interrupted downloads left by a dead process.
- Loop over pending items for the article.
- Ask the store to admit each item under quota.
- Stream the response into a bounded temporary file.
- Commit or fail the row based on the result.
- Retry transient failures up to a fixed attempt limit.

Key behaviors include:

| Behavior | Implementation detail |
|---|---|
| Input validation | Rejects invalid article IDs immediately. |
| Missing article cleanup | Removes stored download rows when the article no longer exists. |
| Network gate | Uses a dedicated policy object to decide whether to retry or proceed. |
| Process recovery | Calls `reclaimInterrupted` before fetching pending items. |
| Bounded I/O | Streams bytes with a buffer and throws a custom exception once the admitted byte limit is exceeded. |
| Temporary file safety | Writes to a row-derived scratch file and deletes it after success or failure. |
| Finalization | Renames the scratch file to the deterministic final path; falls back to copy-and-delete if rename fails. |
| Retry logic | Marks items as retryable and returns `Result.retry()` while attempts remain. |
| Backoff | Uses exponential backoff starting at 30 seconds. |
| Tagging | Adds a shared tag for potential batch operations. |

**Section sources**
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-236](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L236)
- [DownloadWorker.kt:240-287](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L240-L287)

### DownloadScheduler
The scheduler is the single entry point for turning a user request into persistent work. It:

- Validates the article ID.
- Loads the article and feed.
- Registers downloadable candidates.
- Reopens previously failed items for a deliberate retry.
- Enqueues one unique WorkManager request per article using `APPEND` policy.
- Returns the number of newly queued files so the UI can report accurately.

It also provides cancellation for a specific article’s pending or running work.

**Section sources**
- [DownloadScheduler.kt:9-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L9-L35)
- [DownloadScheduler.kt:38-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L38-L42)

### DownloadStore
The store owns all download bookkeeping:

- Candidate discovery from article images, enclosures, and HTML content.
- Deduplication by normalized HTTPS URL.
- Room-backed persistence through a DAO.
- Admission control under per-file and total quotas.
- Status transitions: pending → downloading → complete or failed.
- Scratch file naming tied to row identity.
- Cleanup of owned files when removing articles or clearing downloads.
- Flow-based observation of completed bytes and playable media.

Quota defaults protect against accidental storage exhaustion:

| Quota setting | Default meaning |
|---|---|
| `maxFileBytes` | Maximum size of one downloaded file. |
| `maxTotalBytes` | Maximum combined size of completed downloads. |
| `maxFilesPerArticle` | Maximum downloadable links discovered per article. |

**Section sources**
- [DownloadStore.kt:19-30](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L19-L30)
- [DownloadStore.kt:51-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L51-L177)
- [DownloadStore.kt:222-314](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L222-L314)
- [DownloadStore.kt:344-358](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L344-L358)

### DownloadItem Model
The model defines the persisted lifecycle of one offline file:

| Field | Purpose |
|---|---|
| `id` | Primary key generated by Room. |
| `articleId` | Links the download to an article. |
| `url` | Normalized destination URL. |
| `kind` | Image or media. |
| `mimeType` | Declared MIME type used for extension selection. |
| `localPath` | Absolute path of the completed file; null until complete. |
| `status` | Pending, downloading, complete, or failed. |
| `bytes` | Completed size only; zero while pending, downloading, or failed. |
| `error` | Human-readable reason for the most recent failure. |
| `createdAt`, `updatedAt` | Timestamps managed by the store. |

**Section sources**
- [DownloadItem.kt:9-16](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L9-L16)
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)

### FeedUrlPolicy
The URL policy centralizes parsing, normalization, and fetch rules:

- Rejects malformed hosts, whitespace, control characters, and backslashes.
- Strips fragments for canonical representation.
- Prevents cleartext HTTP unless explicitly allowed for tests.
- Requires HTTPS for live fetches.
- Validates redirect targets before resolution.
- Provides safe host extraction without leaking invalid inputs.

**Section sources**
- [FeedUrlPolicy.kt:6-28](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L28)
- [FeedUrlPolicy.kt:37-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L37-L54)

## Architecture Overview
The download flow starts outside the worker and ends with either a committed file or a terminal failure state.

```mermaid
sequenceDiagram
participant User as "User"
participant Scheduler as "DownloadScheduler"
participant Store as "DownloadStore"
participant WM as "WorkManager"
participant Worker as "DownloadWorker"
participant Policy as "FeedUrlPolicy"
participant Network as "OkHttp"
participant Files as "Storage"
User->>Scheduler : "Keep article media"
Scheduler->>Store : "register(article)"
Scheduler->>Store : "requeueFailed(articleId)"
Scheduler->>WM : "enqueueUniqueWork(uniqueName, APPEND)"
WM->>Worker : "run doWork()"
Worker->>Store : "reclaimInterrupted(articleId)"
loop "Pending items"
Worker->>Store : "nextPending(articleId)"
Worker->>Store : "admit(item)"
alt "Admission granted"
Worker->>Policy : "parse + checkFetchAllowed"
Worker->>Network : "execute request"
alt "Redirect"
Worker->>Policy : "redirect(from, location)"
Worker->>Policy : "checkFetchAllowed(next, previous)"
end
Worker->>Files : "stream into scratch file"
alt "Success"
Worker->>Store : "complete(item, file, bytes)"
else "Too large"
Worker->>Store : "fail(item.id, quota error)"
else "Permanent error"
Worker->>Store : "fail(item.id, message)"
else "Retryable error"
Worker->>Store : "retryLater(item.id, message)"
end
else "Already claimed or quota exceeded"
Worker->>Worker : "skip item"
end
end
Worker-->>WM : "success or retry"
```

**Diagram sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)
- [DownloadWorker.kt:53-118](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L118)
- [DownloadWorker.kt:120-199](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L199)
- [DownloadStore.kt:123-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L123-L177)
- [FeedUrlPolicy.kt:18-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L54)

## Detailed Component Analysis

### Download Lifecycle
The lifecycle moves through well-defined states rather than ad hoc flags.

```mermaid
stateDiagram-v2
[*] --> PENDING : "register() inserts row"
PENDING --> DOWNLOADING : "admit() succeeds"
DOWNLOADING --> COMPLETE : "complete(file, bytes)"
DOWNLOADING --> FAILED : "fail(message)"
DOWNLOADING --> PENDING : "retryLater(message)"
PENDING --> FAILED : "quota exceeded during admit()"
COMPLETE --> [*]
FAILED --> [*]
```

**Diagram sources**
- [DownloadStore.kt:77-99](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L77-L99)
- [DownloadStore.kt:123-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L123-L177)
- [DownloadItem.kt:12-16](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L12-L16)

#### Request Creation
A caller asks the scheduler to enqueue downloads for an article. The scheduler:

1. Validates the article ID.
2. Loads the article and feed.
3. Inserts new candidate rows and reopens failed ones.
4. Computes Wi-Fi-only policy from global settings and per-feed preference.
5. Enqueues a unique WorkManager request tagged for the article.

Example usage pattern:

- Call `enqueueArticle(context, articleId)` from the article screen.
- Use the returned count to inform the UI how many files were newly queued or requeued.
- Call `cancelArticle(context, articleId)` to stop pending or running work.

**Section sources**
- [DownloadScheduler.kt:18-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L18-L35)
- [DownloadScheduler.kt:38-42](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L38-L42)

#### Work Request Construction
The worker exposes a static factory method that builds a `OneTimeWorkRequest`:

- Input data carries the article ID.
- Network constraint uses `UNMETERED` when Wi-Fi-only is enabled, otherwise `CONNECTED`.
- Exponential backoff starts at 30 seconds.
- A shared tag identifies download work.
- Unique name prefixes the article ID so there is exactly one request per article.

**Section sources**
- [DownloadWorker.kt:267-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L267-L284)

#### Network Policy Evaluation
The worker evaluates network conditions before any download begins:

- No connectivity → retry later.
- Roaming → retry later.
- Wi-Fi-only requested but not on Wi-Fi → retry later.
- Allowed → continue.

The policy handles legacy Android versions gracefully and refuses roaming unconditionally because a user-initiated download is not consent to pay roaming charges.

**Section sources**
- [DownloadWorker.kt:66-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L66-L75)
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)

#### Quota Management
Quota enforcement happens in two places:

1. **Admission**: Before fetching, the store computes remaining total space and caps the per-file limit accordingly. If no space remains, the row is marked failed immediately.
2. **Completion**: After streaming, the store checks both the per-file cap and the total quota again. If the completed file would exceed either limit, it deletes the file and marks the row failed.

This design prevents hostile servers from filling storage between admission and completion because the stream itself is bounded.

**Section sources**
- [DownloadStore.kt:125-169](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L125-L169)
- [DownloadStore.kt:26-30](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L26-L30)

#### Progress Tracking
Progress is represented by the row’s status and timestamps:

- `PENDING`: Discovered and waiting for admission.
- `DOWNLOADING`: Claimed and currently being streamed.
- `COMPLETE`: Finalized with a local path and byte count.
- `FAILED`: Terminal failure with a human-readable reason.

Completed bytes are exposed via a flow so the UI can observe storage usage reactively.

**Section sources**
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)
- [DownloadStore.kt:66-68](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L66-L68)
- [DownloadStore.kt:115-121](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L115-L121)

#### Error Handling and Retry Logic
Errors are classified into outcomes:

| Outcome | Meaning | Result |
|---|---|---|
| `Success` | File downloaded within limits | Mark complete. |
| `TooLarge` | Response exceeds admitted or declared size | Mark failed with quota-related reason. |
| `Permanent` | Invalid URL, unsupported type, bad status, too many redirects | Mark failed permanently. |
| `Retryable` | Network timeout, server busy, connection failure, interrupted stream | Mark retryable and return `Result.retry()` while attempts remain. |

HTTP status codes 408, 425, 429, and 5xx responses are treated as retryable. Other non-200 responses are permanent.

**Section sources**
- [DownloadWorker.kt:82-117](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L82-L117)
- [DownloadWorker.kt:218-222](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L218-L222)
- [DownloadWorker.kt:240-248](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L240-L248)

#### Resource Cleanup
Cleanup is designed around durability and idempotency:

- Downloads stream into a scratch file named after the row ID.
- On success, the scratch file is renamed to the deterministic final file.
- On failure or interruption, the scratch file is deleted.
- When an article is removed, owned final and scratch files are deleted.
- Bulk removal sweeps leftover scratch files even if their rows are gone.
- Process death recovery reopens only rows still marked downloading.

**Section sources**
- [DownloadWorker.kt:173-193](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L173-L193)
- [DownloadStore.kt:179-202](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L179-L202)
- [DownloadStore.kt:210-220](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L210-L220)

#### Bounded I/O Approach
The bounded I/O strategy protects device storage:

- The OkHttp client disables transparent redirects and gzip so the worker counts what reaches disk.
- The response body is read in chunks.
- Each chunk increments a running total.
- Once the total exceeds the admitted byte limit, a custom exception stops further writing.
- The worker converts this exception into a `TooLarge` outcome.
- The store then rejects completion and deletes the oversized file if necessary.

```mermaid
flowchart TD
Start(["Start streaming"]) --> Read["Read next buffer"]
Read --> EOF{"End of stream?"}
EOF --> |Yes| Done["Return total bytes"]
EOF --> |No| Count["Add buffer length to total"]
Count --> OverLimit{"Total > maxBytes?"}
OverLimit --> |Yes| Throw["Throw TooLargeDownload"]
OverLimit --> |No| Write["Write buffer to scratch file"]
Write --> Read
Throw --> Fail["Map to FetchOutcome.TooLarge"]
Done --> Success["Map to FetchOutcome.Success"]
```

**Diagram sources**
- [DownloadWorker.kt:201-216](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L201-L216)
- [DownloadWorker.kt:177-187](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L177-L187)
- [DownloadStore.kt:149-159](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L149-L159)

#### Security Considerations
Security is enforced at multiple points:

| Concern | Enforcement |
|---|---|
| URL format | Strict regex and OkHttp parsing reject malformed hosts, whitespace, control characters, and backslashes. |
| Cleartext transport | Fetches require HTTPS; HTTP is rejected unless explicitly allowed for tests. |
| Redirect safety | Redirect targets are parsed and validated before following; excessive redirects are rejected. |
| Content type filtering | Only image, audio, video, and a small set of application types are accepted. |
| Candidate URL safety | Candidates are normalized through the same URL validation pipeline and must be HTTPS. |
| Credentials in URLs | Credential-bearing URLs are rejected during candidate normalization. |
| Data URIs and JavaScript | These are not accepted as valid article URLs. |

**Section sources**
- [FeedUrlPolicy.kt:18-41](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L41)
- [FeedUrlPolicy.kt:43-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L43-L54)
- [DownloadWorker.kt:120-169](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L120-L169)
- [DownloadWorker.kt:224-229](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L224-L229)
- [DownloadStore.kt:259-264](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L259-L264)

## Dependency Analysis
The components have clear boundaries:

```mermaid
graph LR
Scheduler["DownloadScheduler"] --> Worker["DownloadWorker"]
Scheduler --> Store["DownloadStore"]
Worker --> Store
Worker --> Policy["FeedUrlPolicy"]
Store --> Model["DownloadItem"]
```

**Diagram sources**
- [DownloadScheduler.kt:1-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L1-L35)
- [DownloadWorker.kt:1-51](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L1-L51)
- [DownloadStore.kt:1-56](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L1-L56)
- [DownloadItem.kt:1-16](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L1-L16)
- [FeedUrlPolicy.kt:1-7](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L1-L7)

Coupling characteristics:

- `DownloadScheduler` depends on `DownloadWorker` for request construction and on `DownloadStore` for persistence.
- `DownloadWorker` depends on `DownloadStore` for state and quota decisions, and on `FeedUrlPolicy` for URL validation.
- `DownloadStore` owns the durable state and delegates low-level persistence to a DAO not shown here.
- `DownloadItem` is a pure data model consumed by both scheduler and store.

There are no circular dependencies among these core files.

**Section sources**
- [DownloadScheduler.kt:1-35](file://app/src/main/java/com/newsreader/work/DownloadScheduler.kt#L1-L35)
- [DownloadWorker.kt:1-51](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L1-L51)
- [DownloadStore.kt:1-56](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L1-L56)

## Performance Considerations
- **Streaming instead of buffering**: Responses are written directly to disk, avoiding large in-memory copies.
- **Bounded reads**: The copy loop stops once the admitted byte limit is reached.
- **Buffer size**: A 16 KiB buffer balances throughput and memory use.
- **Connection timeouts**: Connect, read, and call timeouts prevent indefinite hangs.
- **No automatic redirects**: The worker controls redirect count and policy, reducing unexpected network hops.
- **No automatic gzip**: Accept-Encoding is forced to identity so byte accounting matches disk usage.
- **Exponential backoff**: Retries avoid hammering failing servers.
- **Unique per-article work**: One request per article avoids duplicate concurrent downloads of the same article’s media.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Symptom | Likely cause | What to check |
|---|---|---|
| Download never starts | Network policy denied | Verify connectivity, roaming status, and Wi-Fi-only preference. |
| Download retries repeatedly | Transient network or server error | Check retryable outcomes and attempt count. |
| Download fails with “too large” | Response exceeds per-file or total quota | Inspect `maxFileBytes`, `maxTotalBytes`, and actual response size. |
| Download fails with “unsupported file type” | Server returned a non-media content type | Check `Content-Type` and accept header behavior. |
| Download fails with “not allowed” | URL failed validation or redirect policy | Inspect original URL, redirect target, and scheme. |
| Partial file remains after crash | Process died during streaming | Confirm scratch file cleanup or article removal. |
| Same article tapped twice does nothing | Existing row already present | The unique index prevents duplicate candidates. |
| Old failed downloads do not retry automatically | Failed rows need explicit requeue | Use the scheduler’s requeue behavior or user-triggered retry. |

Relevant test coverage includes:

- Successful pending → downloading → complete transition.
- Failure recording without counting bytes.
- Retryable failures returning to pending.
- Total quota rejection before fetching.
- Completion above the cap deleting the file and marking failure.
- Article removal cleaning owned files.
- Interrupted download recovery.
- Scratch file reuse and bulk cleanup.
- Playable media observation.
- Candidate capping and cleartext rejection.
- Rejection of credential-bearing and unsupported URLs.

**Section sources**
- [DownloadWorker.kt:70-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L70-L75)
- [DownloadWorker.kt:101-117](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L101-L117)
- [DownloadWorker.kt:167-193](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L167-L193)
- [DownloadStore.kt:125-177](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L125-L177)
- [DownloadStoreTest.kt:84-196](file://app/src/test/java/com/newsreader/data/download/DownloadStoreTest.kt#L84-L196)
- [DownloadStoreTest.kt:217-317](file://app/src/test/java/com/newsreader/data/download/DownloadStoreTest.kt#L217-L317)

## Conclusion
The download worker implementation is a carefully bounded, stateful, and secure subsystem. It separates concerns cleanly: the scheduler enqueues work, the worker performs network I/O, the store owns state and quota, and the URL policy centralizes security rules.

Its most important guarantees are:

- Downloads are user-requested and never triggered by background feed sync.
- Storage is protected by per-file and total quotas plus bounded streaming.
- Network access respects Wi-Fi-only and roaming policies.
- State transitions are durable and recoverable.
- Redirects and content types are validated.
- Temporary files are cleaned up even after process death.

For future changes, preserve these boundaries: keep admission and completion inside the store, keep network validation inside the worker and URL policy, and keep WorkManager integration inside the scheduler.

[No sources needed since this section summarizes without analyzing specific files]