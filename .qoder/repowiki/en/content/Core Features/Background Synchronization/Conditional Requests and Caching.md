# Conditional Requests and Caching

<cite>
**Referenced Files in This Document**
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [FeedResponse.kt](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [FeedConditionalRequestTest.kt](file://app/src/test/java/com/newsreader/data/remote/FeedConditionalRequestTest.kt)
- [RssSyncServiceValidatorsTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceValidatorsTest.kt)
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
This document explains how the NewsReader app implements conditional requests for feed synchronization using HTTP `ETag` and `Last-Modified` validators. The goal is to reduce bandwidth usage by asking the server whether a previously downloaded feed has changed before downloading its full content again. When the server responds with `304 Not Modified`, the app treats it as a successful, body-less update that refreshes only the stored validators while keeping existing articles and timestamps unchanged.

The implementation spans three layers:
- **Transport layer**: builds conditional headers, handles `304`, retries, redirects, and size limits.
- **Orchestration layer**: seeds each request with persisted validators, interprets `304`, and persists only validator updates on success.
- **Persistence layer**: stores `ETag` and `Last-Modified` values alongside feed metadata so future syncs can be conditional.

## Project Structure
The conditional request feature is implemented primarily in the data and service layers:

```mermaid
graph TB
subgraph "Data Layer"
FeedModel["Feed Model<br/>Stores etag / lastModified"]
FeedFetcher["FeedFetcher<br/>HTTP client + conditional headers"]
FeedResponse["FeedResponse<br/>Body + validators + notModified flag"]
end
subgraph "Service Layer"
RssSyncService["RssSyncService<br/>Seeds validators, handles 304"]
end
subgraph "Tests"
ConditionalTest["FeedConditionalRequestTest<br/>Transport contract tests"]
ValidatorsTest["RssSyncServiceValidatorsTest<br/>Orchestration contract tests"]
end
RssSyncService --> FeedFetcher
FeedFetcher --> FeedResponse
RssSyncService --> FeedModel
ConditionalTest --> FeedFetcher
ValidatorsTest --> RssSyncService
```

**Diagram sources**
- [FeedFetcher.kt:26-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L55)
- [FeedResponse.kt:6-20](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L6-L20)
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)
- [RssSyncService.kt:87-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L139)
- [FeedConditionalRequestTest.kt:38-82](file://app/src/test/java/com/newsreader/data/remote/FeedConditionalRequestTest.kt#L38-L82)
- [RssSyncServiceValidatorsTest.kt:75-132](file://app/src/test/java/com/newsreader/service/RssSyncServiceValidatorsTest.kt#L75-L132)

**Section sources**
- [FeedFetcher.kt:26-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L55)
- [FeedResponse.kt:6-20](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L6-L20)
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)
- [RssSyncService.kt:87-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L139)

## Core Components
This section summarizes the main types involved in conditional requests and caching.

| Component | Responsibility | Key Behavior |
|---|---|---|
| `Feed` | Feed entity persisted in Room | Stores `etag` and `lastModified` from the last successful fetch; these are sent back as conditional headers on subsequent requests. |
| `FeedFetcher` | HTTP transport for feeds and articles | Adds `If-None-Match` and `If-Modified-Since` when validators are present; maps `304` to a no-body success; enforces redirects, timeouts, retry behavior, and size limits. |
| `FeedResponse` | Transport result model | Carries consumed bytes, content type, returned validators, and a `notModified` flag indicating a `304`. |
| `RssSyncService` | Sync orchestration | Seeds parser requests with persisted validators, treats `304` as a validator-only update, and persists new validators only after successful full responses. |
| Tests | Contract verification | Verify first-request behavior, conditional header round-trip, `304` handling, retry-after parsing, and persistence rules. |

**Section sources**
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)
- [FeedFetcher.kt:49-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L49-L55)
- [FeedResponse.kt:6-20](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L6-L20)
- [RssSyncService.kt:94-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L94-L139)

## Architecture Overview
The conditional request flow connects persisted feed state, network transport, and sync orchestration.

```mermaid
sequenceDiagram
participant Scheduler as "Sync Scheduler"
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Server as "Feed Server"
participant Repo as "NewsRepository"
Scheduler->>Service : "syncAllFeeds()"
Service->>Repo : "get all feeds"
loop For each feed
Service->>Parser : "parseFeed(url, id)"
Note over Parser : "currentValidators seeded from Feed.etag / Feed.lastModified"
Parser->>Fetcher : "fetchFeed(url, etag?, lastModified?)"
Fetcher->>Server : "GET /feed<br/>If-None-Match?<br/>If-Modified-Since?"
alt Server returns 304
Server-->>Fetcher : "304 Not Modified<br/>ETag / Last-Modified"
Fetcher-->>Parser : "FeedResponse(notModified=true)"
Parser-->>Service : "FetchMetadata(notModified=true)"
Service->>Repo : "updateFeedValidators(id, etag, lastModified)"
Service-->>Scheduler : "Synced (no articles)"
else Server returns 200
Server-->>Fetcher : "200 OK<br/>Feed body + validators"
Fetcher-->>Parser : "FeedResponse(bytes, etag, lastModified)"
Parser-->>Service : "Parsed feed + articles"
Service->>Repo : "upsert articles + update metadata"
Service->>Repo : "updateFeedValidators(id, etag, lastModified)"
Service-->>Scheduler : "Synced (articles inserted)"
end
end
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L139)
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedResponse.kt:6-20](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L6-L20)

## Detailed Component Analysis

### FeedFetcher: Conditional Headers, 304 Handling, and Retry Logic
`FeedFetcher` is the HTTP transport responsible for building requests, sending validators, interpreting server responses, and enforcing safety constraints such as redirect limits, timeouts, and maximum document sizes.

Key behaviors:
- **Conditional headers**: If an `etag` or `lastModified` value is provided, the fetcher adds `If-None-Match` and `If-Modified-Since` headers.
- **304 Not Modified**: A `304` response is treated as a successful response with an empty body. The fetcher captures any rotated validators returned by the server.
- **Retry behavior**: Responses with status codes `429` and `503` trigger at most one automatic retry. The wait honors `Retry-After`, supporting both delta-seconds and HTTP-date formats, with bounded clamping.
- **Redirect handling**: Redirects are manually followed up to a configured limit, with URL policy validation applied to each hop.
- **Size and encoding safety**: The fetcher validates content type, supports gzip, enforces a maximum byte limit, and throws explicit exceptions for oversized or malformed responses.

```mermaid
flowchart TD
Start(["fetchFeed(url, etag?, lastModified?)"]) --> BuildRequest["Build HTTP request<br/>Add Accept headers<br/>Add If-None-Match / If-Modified-Since if present"]
BuildRequest --> SendRequest["Send request via OkHttpClient"]
SendRequest --> Response{"Response code"}
Response --> |304| Handle304["Create FeedResponse<br/>bytes = empty<br/>notModified = true<br/>Capture ETag / Last-Modified"]
Response --> |2xx| ReadBody["Validate content type<br/>Decode gzip if needed<br/>Enforce max size<br/>Return FeedResponse"]
Response --> |3xx| Redirect["Extract Location<br/>Validate next URL<br/>Follow redirect with limit"]
Response --> |429/503| Retry["Parse Retry-After<br/>Wait bounded delay<br/>Retry once"]
Response --> |Other error| ThrowError["Throw FeedFetchException"]
Handle304 --> End(["Return FeedResponse"])
ReadBody --> End
Redirect --> SendRequest
Retry --> SendRequest
ThrowError --> End
```

**Diagram sources**
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedFetcher.kt:175-219](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L219)
- [FeedFetcher.kt:231-241](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L231-L241)

**Section sources**
- [FeedFetcher.kt:49-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L49-L55)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedFetcher.kt:175-219](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L219)
- [FeedFetcher.kt:231-241](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L231-L241)

### FeedResponse and FeedFetchException: Result Semantics
`FeedResponse` represents a fully consumed, decompressed, and size-checked response. It carries:
- The response body as bytes.
- Content type.
- Returned `ETag` and `Last-Modified` validators.
- A `notModified` flag indicating a `304` response.

`FeedFetchException` provides structured failure information, including a reason enum and optional HTTP status code. It also exposes a `retryable` property used by higher layers to decide whether transient failures should be retried.

```mermaid
classDiagram
class FeedResponse {
+ByteArray bytes
+MediaType contentType
+String? etag
+String? lastModified
+Boolean notModified
+text() String
}
class FeedFetchException {
+Reason reason
+Int? statusCode
+Boolean retryable
}
class Reason {
<<enumeration>>
INVALID_URL
CLEARTEXT
REDIRECT_LIMIT
CONTENT_TYPE
TOO_LARGE
HTTP_STATUS
TIMEOUT
TRUNCATED
NETWORK
}
FeedFetchException --> Reason : "uses"
```

**Diagram sources**
- [FeedResponse.kt:6-20](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L6-L20)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)

**Section sources**
- [FeedResponse.kt:6-20](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L6-L20)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)

### Feed Entity: Validator Persistence
The `Feed` entity stores HTTP cache validators observed during the last successful fetch. These fields are intentionally nullable because servers may not return validators on every response.

Important points:
- `etag`: Sent back as `If-None-Match` to allow the server to respond with `304` when the document has not changed.
- `lastModified`: Sent back as `If-Modified-Since` as an additional conditional signal.
- Both fields are updated only after successful fetches, preserving the last known-good state during outages.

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
```

**Diagram sources**
- [Feed.kt:9-23](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L23)
- [Feed.kt:24-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L60)

**Section sources**
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)

### RssSyncService: Validator Lifecycle Management
`RssSyncService` orchestrates feed synchronization and manages the validator lifecycle:

1. **Seed validators**: Before parsing, the service sets `currentValidators` on the parser using the persisted `etag` and `lastModified` from the `Feed` entity.
2. **Handle 304**: If the parser reports `notModified`, the service updates only the validator columns through `updateFeedValidators`, without rewriting article data, timestamps, or error state.
3. **Persist validators on success**: After a full successful response, the service persists the newly observed validators along with feed metadata and inserted articles.
4. **Preserve last-good state on failure**: On network or transport errors, the service does not overwrite persisted validators, ensuring previous successful state remains available for future retries.

```mermaid
sequenceDiagram
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Repo as "NewsRepository"
Service->>Parser : "set currentValidators from Feed.etag / Feed.lastModified"
Service->>Parser : "parseFeed(url, id)"
alt Parser.lastFetch.notModified == true
Parser-->>Service : "null parsedFeed, empty articles"
Service->>Repo : "updateFeedValidators(feedId, etag, lastModified)"
Service-->>Caller : "Synced (no articles)"
else Full response
Parser-->>Service : "parsedFeed + articles"
Service->>Repo : "upsert articles"
Service->>Repo : "updateFeedSyncMetadata"
Service->>Repo : "updateFeedValidators(feedId, etag, lastModified)"
Service-->>Caller : "Synced (articles inserted)"
end
```

**Diagram sources**
- [RssSyncService.kt:87-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L139)

**Section sources**
- [RssSyncService.kt:87-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L139)

### Test Coverage: Conditional Request Contracts
The test suite verifies the transport and orchestration contracts for conditional requests.

#### Transport Contract Tests
`FeedConditionalRequestTest` validates:
- First fetch sends no conditional headers and captures validators.
- Stored validators are sent back as `If-None-Match` and `If-Modified-Since`.
- `304` is a body-less success with rotated validators.
- `Retry-After` seconds and HTTP dates are honored.
- Exactly one automatic retry occurs for `429`/`503`.
- Non-retryable statuses do not trigger retries.
- `Retry-After` parsing rejects invalid input gracefully.

#### Orchestration Contract Tests
`RssSyncServiceValidatorsTest` validates:
- `304` updates only validator columns and ingests no articles.
- Stored validators are offered to the parser before fetching.
- Full responses store the observed validators.
- Failures leave stored validators untouched.

**Section sources**
- [FeedConditionalRequestTest.kt:38-82](file://app/src/test/java/com/newsreader/data/remote/FeedConditionalRequestTest.kt#L38-L82)
- [FeedConditionalRequestTest.kt:84-133](file://app/src/test/java/com/newsreader/data/remote/FeedConditionalRequestTest.kt#L84-L133)
- [FeedConditionalRequestTest.kt:135-152](file://app/src/test/java/com/newsreader/data/remote/FeedConditionalRequestTest.kt#L135-L152)
- [RssSyncServiceValidatorsTest.kt:75-132](file://app/src/test/java/com/newsreader/service/RssSyncServiceValidatorsTest.kt#L75-L132)
- [RssSyncServiceValidatorsTest.kt:134-147](file://app/src/test/java/com/newsreader/service/RssSyncServiceValidatorsTest.kt#L134-L147)

## Dependency Analysis
The conditional request system has clear boundaries between transport, orchestration, and persistence.

```mermaid
graph LR
FeedModel["Feed.kt"] --> RssSyncService["RssSyncService.kt"]
RssSyncService --> FeedFetcher["FeedFetcher.kt"]
FeedFetcher --> FeedResponse["FeedResponse.kt"]
FeedFetcher --> OkHttp["OkHttpClient"]
RssSyncService --> Repo["NewsRepository"]
ConditionalTest["FeedConditionalRequestTest.kt"] --> FeedFetcher
ValidatorsTest["RssSyncServiceValidatorsTest.kt"] --> RssSyncService
```

**Diagram sources**
- [Feed.kt:51-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L51-L60)
- [RssSyncService.kt:87-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L139)
- [FeedFetcher.kt:26-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L55)
- [FeedResponse.kt:6-20](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L6-L20)
- [FeedConditionalRequestTest.kt:38-82](file://app/src/test/java/com/newsreader/data/remote/FeedConditionalRequestTest.kt#L38-L82)
- [RssSyncServiceValidatorsTest.kt:75-132](file://app/src/test/java/com/newsreader/service/RssSyncServiceValidatorsTest.kt#L75-L132)

**Section sources**
- [FeedFetcher.kt:26-55](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L55)
- [RssSyncService.kt:87-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L139)

## Performance Considerations
Conditional requests improve performance and bandwidth efficiency by avoiding unnecessary full downloads:

- **Bandwidth reduction**: When a feed has not changed, the server responds with `304`, allowing the app to skip downloading the full document.
- **Validator rotation**: Servers may rotate `ETag` values even on `304`; the app captures and persists these rotated validators to maintain correct conditional requests.
- **Retry bounds**: Automatic retries for `429` and `503` are limited to one attempt, preventing excessive network pressure while honoring server guidance through `Retry-After`.
- **Size limits**: Maximum feed and article sizes prevent memory exhaustion and slow downloads.
- **Gzip support**: Compressed responses are decoded explicitly, improving throughput while still enforcing size limits.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | Recommended Action |
|---|---|---|
| Feed never becomes fresh | Server always returns `304` but rotates validators incorrectly | Check server-side `ETag` generation; verify rotated validators are persisted. |
| Full feed downloads repeatedly | No `ETag` or `Last-Modified` returned by server | Treat as fallback; ensure validators are only persisted on successful responses. |
| Sync fails with transient errors | Network timeout, truncated response, or temporary server error | Use `retryable` classification; rely on bounded retry logic and `Retry-After`. |
| Excessive retries | Misconfigured retry behavior or hostile server | Confirm exactly one automatic retry for `429`/`503`; validate `Retry-After` parsing. |
| Articles not updated after `304` | Expected behavior | `304` means no new content; only validators should be updated. |

**Section sources**
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedFetcher.kt:231-241](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L231-L241)
- [FeedResponse.kt:22-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L22-L44)
- [RssSyncService.kt:100-139](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L100-L139)

## Conclusion
The NewsReader app implements a robust conditional request strategy centered on `ETag` and `Last-Modified` validators. The transport layer ensures safe HTTP behavior, the orchestration layer manages validator lifecycle and `304` semantics, and the persistence layer preserves last-good state across failures. Tests validate both transport and orchestration contracts, providing confidence that bandwidth optimization works correctly while maintaining resilience against unreliable servers and networks.

[No sources needed since this section summarizes without analyzing specific files]