---
kind: error_handling
name: Value-Driven Error Handling with FeedFetchException and FeedSyncOutcome
category: error_handling
scope:
    - '**'
source_files:
    - app/src/main/java/com/newsreader/data/remote/FeedResponse.kt
    - app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt
    - app/src/main/java/com/newsreader/service/SyncResult.kt
    - app/src/main/java/com/newsreader/service/RssSyncService.kt
---

## Approach

The codebase avoids throwing unchecked exceptions for normal failure paths. Instead, it uses a layered strategy:

1. **Domain exception** — `FeedFetchException` (in `data/remote/FeedResponse.kt`) is the only transport-level error type. It extends `java.io.IOException`, carries an enum `Reason` (`INVALID_URL`, `CLEARTEXT`, `REDIRECT_LIMIT`, `CONTENT_TYPE`, `TOO_LARGE`, `HTTP_STATUS`, `TIMEOUT`, `TRUNCATED`, `NETWORK`), an optional HTTP status code, and a computed `retryable` property that classifies timeouts, truncations, network errors, and 408/429/5xx responses as transient.
2. **Result types** — Per-feed outcomes are modeled as the sealed interface `FeedSyncOutcome` with two data classes: `Synced` and `Failed`. Failures carry a `FeedSyncFailure` value (feed id/name/message + `Kind.TRANSIENT | PERMANENT`).
3. **Batch result** — `SyncResult` aggregates per-feed outcomes, exposes `transientFailures`, `permanentFailures`, `hasTransientFailures`, `wasDeferred`, and a `userVisibleError` string that prioritizes permanent failures over transient ones.
4. **Defer vs. fail** — `DeferredReason` (`NO_NETWORK`, `WIFI_ONLY_RESTRICTED`) represents cases where no fetch was attempted at all; these are not failures and are never retried.

This design is explicitly motivated by comments in `SyncResult.kt`: the old `Unit` return swallowed every exception, so a run that fetched zero feeds looked successful, and WorkManager had no signal to distinguish retry from permanent failure.

## Key Files

- `app/src/main/java/com/newsreader/data/remote/FeedResponse.kt` — defines `FeedResponse`, `FeedFetchException`, and its `Reason` enum plus `retryable` logic.
- `app/src/main/java/com/newsreader/service/SyncResult.kt` — defines `SyncResult`, `FeedSyncFailure` (+ `Kind`), `DeferredReason`, and `FeedSyncOutcome`.
- `app/src/main/java/com/newsreader/service/RssSyncService.kt` — central catch-and-classify hub that converts lower-level exceptions into `FeedSyncOutcome` values.
- `app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt` — OkHttp wrapper that throws only `FeedFetchException`; IO/network errors are normalized via `safeIoFailure`.
- `app/src/main/java/com/newsreader/data/repository/NewsRepository.kt` — catches `FeedFetchException` and records feed sync metadata.

## Architecture & Conventions

### Exceptions bubble up; results flow down
`FeedFetcher.fetch()` throws `FeedFetchException` on every abnormal path (redirect limit, bad content type, oversized body, non-200/non-304 status). Lower layers do not swallow it; `RssSyncService.syncFeed()` is the boundary where it is caught and translated into `FeedSyncOutcome.Failed(FeedSyncFailure(...))`. The comment in `SyncResult.kt` states the rationale: "A failure travels back as a value rather than an exception because the batch has to keep going after it."

### Retryability is derived, not passed around
`FeedFetchException.retryable` is computed from `reason` and `statusCode` (timeouts, truncation, network, 408/429/5xx → transient). `RssSyncService.syncFeed()` maps this directly to `FeedSyncFailure.Kind.TRANSIENT` vs `PERMANENT`. Tests in `service/RssSyncServiceErrorTest.kt` verify this mapping.

### Cancellation is rethrown, not converted to failure
`syncFeed()` has an explicit `catch (cancelled: CancellationException) { throw cancelled }` before the general exception handlers. The comment explains: "a cancelled run is not a feed that failed, and reporting it as one would let WorkManager burn through retries on a job the system deliberately stopped."

### Catch-all fallback exists but is last
Each catch block in `syncFeed()` follows a specific-to-general order: `CancellationException` → `FeedFetchException` → `MalformedURLException` → `IOException` → `Exception`. The final `Exception` branch logs and marks the feed as permanently failed.

### User-visible messages are centralized
`SyncResult.userVisibleError` builds a single-line message for the main screen, preferring permanent failures first ("need user action") over transient ones ("timeout mostly fixes itself").

### No panics / no global middleware
There is no `try/catch` at Activity boundaries, no global exception handler, and no `panic`/`recover` equivalent. Errors are either propagated as exceptions (only `FeedFetchException` escapes the service layer) or returned as values (`FeedSyncOutcome`, `SyncResult`).

### Validation uses Kotlin `require`
`FeedFetcher` constructor validates timeout parameters and redirect limits with `require(...)`, which throws `IllegalArgumentException` — used for programmer errors, not runtime failures.

## Conventions Observed

- Transport-layer failures are represented exclusively by `FeedFetchException`; callers never catch raw `IOException` except in test harnesses.
- Per-feed operations return `FeedSyncOutcome` (sealed interface) instead of throwing for expected failures.
- Batch operations return `SyncResult` aggregating successes, deferred reasons, and failures — never `Unit`.
- Transient vs. permanent failure classification is encoded in `FeedSyncFailure.Kind` and drives retry behavior downstream.
- Deferred execution (no network, WiFi-only restriction) is modeled as `DeferredReason` on `SyncResult`, not as an error.
- All user-facing error text goes through `FeedFetchException`'s reason-to-message mapping or `SyncResult.userVisibleError`; raw stack traces are not surfaced to users.
- Logging uses Android `Log.e`/`Log.d` inside `RssSyncService` when converting exceptions to values; the conversion point is the single place where domain meaning is assigned.