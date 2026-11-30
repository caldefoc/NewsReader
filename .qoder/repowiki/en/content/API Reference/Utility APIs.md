# Utility APIs

<cite>
**Referenced Files in This Document**
- [OpmlManager.kt](file://app/src/main/java/com/newsreader/service/OpmlManager.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [NetworkStatus.kt](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt)
- [OpmlManagerTest.kt](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt)
- [FeedFetcherTest.kt](file://app/src/test/java/com/newsreader/data/remote/FeedFetcherTest.kt)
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
This document provides API documentation for three utility components used by the NewsReader application:

- **OpmlManager**: OPML import and export utilities that parse XML, normalize feed URLs, enforce safety and size limits, and persist feeds and categories through a repository transaction.
- **FeedFetcher**: Network client for retrieving RSS, Atom, JSON Feed, and HTML article content with HTTPS enforcement, redirect handling, conditional requests, rate-limit backoff, and strict body-size validation.
- **NetworkStatus**: Connectivity monitor that answers whether the device currently has an active internet-capable network.

The focus is on file parsing methods, XML serialization/deserialization, HTTP request handling, network state detection, error handling, security considerations, rate limiting, and graceful degradation when offline.

## Project Structure
The relevant source files are organized by feature layer:

- `service/OpmlManager.kt` — OPML parsing, importing, and exporting.
- `data/remote/FeedFetcher.kt` — Remote feed and article fetching.
- `util/NetworkStatus.kt` — Android connectivity checks.
- Test files under `app/src/test` validate behavior such as round-tripping, URL normalization, redirects, timeouts, and truncation.

```mermaid
graph TB
subgraph "Service Layer"
OM["OpmlManager"]
end
subgraph "Data / Remote Layer"
FF["FeedFetcher"]
end
subgraph "Utility Layer"
NS["NetworkStatus"]
end
OM --> |"uses"| FF
NS --> |"used by UI and sync logic"| OM
```

**Diagram sources**
- [OpmlManager.kt:55-343](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L343)
- [FeedFetcher.kt:26-260](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L260)
- [NetworkStatus.kt:15-31](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L15-L31)

**Section sources**
- [OpmlManager.kt:1-343](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L1-L343)
- [FeedFetcher.kt:1-262](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L1-L262)
- [NetworkStatus.kt:1-32](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L1-L32)

## Core Components

### OpmlManager
OpmlManager handles OPML 2.0 documents. It exposes:

- Import from a system picker URI into the app’s repository.
- Import from already parsed OPML data.
- Parsing OPML streams into structured feed and category objects.
- Exporting current feeds and categories to an OPML stream.
- Formatting an import summary for user-facing messages.

Key responsibilities:
- Parse `<outline>` elements while tracking category ancestry.
- Normalize and validate feed URLs before insertion.
- Deduplicate feeds against existing database entries.
- Create or reuse categories based on declared paths.
- Enforce a hard cap on imported feeds and categories per document.
- Serialize safe, well-formed OPML with escaped attributes.

Public API surface:
- `importOpml(context, uri, repository)`
- `importOpml(parsed, repository)`
- `parseOpml(inputStream)`
- `writeOpml(outputStream, feeds, categories)`
- `exportOpml(context, uri, feeds, categories)`
- `formatImportSummary(result)`

Important data types:
- `OpmlFeed`: one outline carrying a feed URL and its category path.
- `OpmlCategory`: one outline representing a grouping level.
- `OpmlImport`: parsed result containing feeds, categories, and truncation flag.
- `OpmlImportResult`: outcome including imported, skipped, failed counts, failure reasons, and truncation.

Security and safety:
- Uses a hard limit (`MAX_FEEDS`) to prevent unbounded growth.
- Normalizes and validates URLs; invalid or unsafe URLs fail without leaking sensitive query values.
- Escapes all serialized attribute values to avoid malformed XML.

Error behavior:
- File I/O failures throw exceptions rather than silently reporting success.
- Invalid feed URLs produce failure records instead of inserting partial data.
- Truncation is reported so callers can inform users about dropped entries.

**Section sources**
- [OpmlManager.kt:22-53](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L22-L53)
- [OpmlManager.kt:55-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L95)
- [OpmlManager.kt:97-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L97-L176)
- [OpmlManager.kt:185-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L185-L244)
- [OpmlManager.kt:251-313](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L251-L313)
- [OpmlManager.kt:320-338](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L320-L338)

### FeedFetcher
FeedFetcher is an HTTPS-focused HTTP client for retrieving feed documents and HTML articles. It wraps OkHttp but enforces stricter application-level policies:

- HTTPS-only in production; cleartext is allowed only via a test flag.
- Redirects are handled explicitly with a bounded chain.
- Conditional requests use ETag and Last-Modified headers.
- Automatic retries are limited to specific status codes and honor `Retry-After`.
- Body sizes are strictly bounded for both feeds and articles.
- Gzip decoding is supported with explicit wire and decompressed limits.
- Cancellation cancels the underlying OkHttp call promptly.

Public API surface:
- `fetchFeed(url, etag, lastModified)`
- `fetchArticle(url)`

Response model:
- `FeedResponse` carries raw bytes, content type, ETag, Last-Modified, and a not-modified flag.

Error model:
- All errors are wrapped in `FeedFetchException`, which includes a reason, optional HTTP status code, and retryability information.

Rate limiting and backoff:
- Status codes 429 and 503 trigger at most one automatic retry.
- The wait honors `Retry-After` when present and is clamped to a maximum value.

Security:
- Clear-text HTTP is rejected unless explicitly enabled for tests.
- Redirect targets are validated using the same policy as the original URL.
- Sensitive URL parts are excluded from exception messages.

**Section sources**
- [FeedFetcher.kt:26-47](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L47)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)
- [FeedFetcher.kt:231-260](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L231-L260)

### NetworkStatus
NetworkStatus answers whether the device currently has an internet-capable connection. It does not encode user preferences such as “Wi-Fi only”; it reports actual connectivity.

Public API surface:
- `isOnline(context)`

Behavior:
- On older Android versions, uses deprecated `activeNetworkInfo`.
- On newer versions, uses `activeNetwork` and `NetworkCapabilities.NET_CAPABILITY_INTERNET`.
- Returns false if the system service is unavailable or no capable network is detected.

Use cases:
- Disabling network-dependent UI actions when offline.
- Showing offline labels or fallback states.
- Avoiding unnecessary network attempts when no internet is available.

**Section sources**
- [NetworkStatus.kt:8-14](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L14)
- [NetworkStatus.kt:15-31](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L15-L31)

## Architecture Overview
The three utilities form a small but important stack around data exchange:

- UI or background services may check `NetworkStatus` before attempting network operations.
- `OpmlManager` reads/writes OPML files and persists feeds/categories through a repository.
- `FeedFetcher` retrieves remote feed content and article HTML, returning structured responses with caching headers.

```mermaid
sequenceDiagram
participant UI as "Caller"
participant Net as "NetworkStatus"
participant OM as "OpmlManager"
participant Repo as "NewsRepository"
participant FF as "FeedFetcher"
UI->>Net : "isOnline(context)"
Net-->>UI : "online or offline"
UI->>OM : "importOpml(context, uri, repository)"
OM->>OM : "parseOpml(inputStream)"
OM->>Repo : "withTransaction(applyImport)"
Repo-->>OM : "import result"
OM-->>UI : "OpmlImportResult"
UI->>FF : "fetchFeed(url, etag, lastModified)"
FF->>FF : "validate URL and policy"
FF->>FF : "HTTP request with conditional headers"
FF-->>UI : "FeedResponse or FeedFetchException"
```

**Diagram sources**
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)
- [OpmlManager.kt:78-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L95)
- [OpmlManager.kt:185-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L185-L244)
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)

## Detailed Component Analysis

### OpmlManager: OPML Import Flow
The import flow separates concerns:

1. Open the selected document stream.
2. Parse OPML into `OpmlImport`.
3. Apply the import inside a repository transaction.
4. Return a result describing imported, skipped, failed, and truncated entries.

```mermaid
flowchart TD
Start(["Start import"]) --> Open["Open InputStream from Uri"]
Open --> Parse["Parse OPML into feeds and categories"]
Parse --> LoadState["Load existing categories and feeds"]
LoadState --> ValidateUrls["Normalize and validate each feed URL"]
ValidateUrls --> Dedupe{"Already exists?"}
Dedupe --> |Yes| Skip["Skip duplicate"]
Dedupe --> |No| Insert["Insert category and feed"]
Insert --> Count["Update imported/skipped/failed counters"]
Skip --> Count
Count --> CapCheck{"Hit MAX_FEEDS?"}
CapCheck --> |Yes| MarkTruncated["Mark truncated"]
CapCheck --> |No| Continue["Continue processing"]
MarkTruncated --> Result(["Return OpmlImportResult"])
Continue --> Result
```

**Diagram sources**
- [OpmlManager.kt:78-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L78-L95)
- [OpmlManager.kt:97-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L97-L176)
- [OpmlManager.kt:185-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L185-L244)

#### OPML Parsing Details
- Namespace-aware XML parsing avoids namespace-related attribute lookup issues.
- Category ancestry is tracked using an open-outline stack.
- Outlines with `xmlUrl` are treated as feeds; outlines without `xmlUrl` and with a name are treated as categories.
- Blank `xmlUrl` on container outlines is treated as absent, preserving hierarchy.
- Duplicate category paths are deduplicated during parsing.
- A feed cap prevents unbounded memory growth.

#### OPML Writing Details
- Uses `XmlSerializer` to escape attribute values safely.
- Writes OPML 2.0 with head metadata and body outlines.
- Groups feeds by category ID; uncategorized feeds are written directly under body.
- Empty categories are preserved as empty outline groups.

#### Import Validation and Deduplication
- Feed URLs are normalized and checked through the URL policy.
- Existing feeds are loaded and deduplicated using a canonical key.
- Invalid URLs are recorded as failures without leaking sensitive query parameters.
- Categories are created or reused by name; flat schema flattens nested category names.

**Section sources**
- [OpmlManager.kt:185-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L185-L244)
- [OpmlManager.kt:251-313](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L251-L313)
- [OpmlManager.kt:97-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L97-L176)

### FeedFetcher: HTTP Request Handling
FeedFetcher implements a controlled fetch loop:

1. Parse and normalize the input URL.
2. Check fetch policy (HTTPS-only in production).
3. Build an OkHttp request with accepted MIME types and conditional headers.
4. Handle redirects explicitly up to a configured limit.
5. Handle retryable status codes with bounded backoff.
6. Read and validate the response body within strict size limits.
7. Return `FeedResponse` or throw `FeedFetchException`.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Fetcher as "FeedFetcher"
participant Policy as "FeedUrlPolicy"
participant Client as "OkHttpClient"
participant Server as "Remote Server"
Caller->>Fetcher : "fetchFeed(url, etag, lastModified)"
Fetcher->>Policy : "parse and checkFetchAllowed"
Policy-->>Fetcher : "validated HttpUrl"
Fetcher->>Client : "newCall(request)"
Client->>Server : "HTTP request"
Server-->>Client : "response"
alt "304 Not Modified"
Client-->>Fetcher : "not modified"
Fetcher-->>Caller : "FeedResponse(notModified = true)"
else "Redirect"
Client-->>Fetcher : "Location header"
Fetcher->>Policy : "redirect(url, location)"
Policy-->>Fetcher : "next url"
Fetcher->>Client : "retry request"
else "Retry status"
Client-->>Fetcher : "429 or 503"
Fetcher->>Fetcher : "bounded Retry-After wait"
Fetcher->>Client : "retry once"
else "Success"
Client-->>Fetcher : "document body"
Fetcher->>Fetcher : "validate type and size"
Fetcher-->>Caller : "FeedResponse(bytes, contentType, headers)"
end
```

**Diagram sources**
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)

#### Error Classification
- `INVALID_URL`: malformed or disallowed URL.
- `CLEARTEXT`: HTTP in production.
- `REDIRECT_LIMIT`: too many redirects.
- `CONTENT_TYPE`: unsupported or missing content type.
- `TOO_LARGE`: body exceeds feed or article limits.
- `TRUNCATED`: interrupted or malformed body; usually retryable.
- `TIMEOUT`: read or call timeout; usually retryable.
- `NETWORK`: connection or TLS failure.
- `HTTP_STATUS`: non-successful HTTP status.

**Section sources**
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)

### NetworkStatus: Connectivity Monitoring
NetworkStatus provides a simple boolean answer about internet availability.

```mermaid
flowchart TD
Start(["isOnline(context)"]) --> GetManager["Get ConnectivityManager"]
GetManager --> HasManager{"Manager available?"}
HasManager --> |No| Offline["Return false"]
HasManager --> |Yes| CheckApi["Check Android version"]
CheckApi --> Legacy{"API < M?"}
Legacy --> |Yes| LegacyCheck["Use activeNetworkInfo.isConnected"]
Legacy --> |No| ModernCheck["Use activeNetwork + capabilities"]
LegacyCheck --> InternetCap{"Has INTERNET capability?"}
ModernCheck --> InternetCap
InternetCap --> |Yes| Online["Return true"]
InternetCap --> |No| Offline
```

**Diagram sources**
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)

**Section sources**
- [NetworkStatus.kt:8-31](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L31)

## Dependency Analysis
The main dependencies are:

- `OpmlManager` depends on:
  - Android `Context` and `Uri` for file access.
  - Repository for categories and feeds.
  - URL policy for normalization and validation.
  - XML parser and serializer for OPML.
- `FeedFetcher` depends on:
  - OkHttp for networking.
  - URL policy for parsing, normalization, and fetch policy.
  - Exception model for typed errors.
- `NetworkStatus` depends on:
  - Android `ConnectivityManager` and `NetworkCapabilities`.

```mermaid
graph LR
OM["OpmlManager"] --> Repo["NewsRepository"]
OM --> UrlPolicy["FeedUrlPolicy"]
OM --> Xml["XML Parser/Serializer"]
FF["FeedFetcher"] --> OkHttp["OkHttpClient"]
FF --> UrlPolicy
FF --> Exception["FeedFetchException"]
NS["NetworkStatus"] --> AndroidNet["Android Connectivity APIs"]
```

**Diagram sources**
- [OpmlManager.kt:3-20](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L3-L20)
- [OpmlManager.kt:55-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L95)
- [FeedFetcher.kt:3-23](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L3-L23)
- [FeedFetcher.kt:26-47](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L47)
- [NetworkStatus.kt:3-6](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L3-L6)

**Section sources**
- [OpmlManager.kt:1-343](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L1-L343)
- [FeedFetcher.kt:1-262](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L1-L262)
- [NetworkStatus.kt:1-32](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L1-L32)

## Performance Considerations
- **OPML parsing**: Streaming XML parsing avoids loading entire DOM trees. A hard cap prevents excessive memory usage.
- **OPML writing**: Streaming serializer writes directly to the output stream.
- **Database transactions**: Import applies changes atomically, reducing inconsistent state.
- **Network limits**: Feed and article bodies are bounded to prevent memory exhaustion.
- **Gzip handling**: Wire and decompressed sizes are checked to avoid oversized payloads.
- **Timeouts**: Connect, read, and call timeouts protect against slow or hanging servers.
- **Cancellation**: Coroutines cancellation cancels the underlying OkHttp call promptly.
- **Retries**: Automatic retries are limited to reduce server load and avoid runaway loops.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### OPML Import Issues
Common symptoms and causes:
- **Zero imports, many failures**: Likely invalid feed URLs or disallowed schemes.
- **Skipped entries**: Duplicate URLs after normalization.
- **Truncated import**: Document exceeded `MAX_FEEDS`.
- **Missing categories**: Category names were blank or flattened due to schema constraints.

Recommended checks:
- Inspect `OpmlImportResult.failures` for human-readable reasons.
- Verify that exported OPML round-trips correctly.
- Confirm that category paths match expected grouping.

**Section sources**
- [OpmlManager.kt:97-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L97-L176)
- [OpmlManager.kt:320-324](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L320-L324)
- [OpmlManagerTest.kt:497-508](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L497-L508)

### Feed Fetch Errors
Common symptoms and causes:
- **HTTPS error in production**: Cleartext HTTP is blocked.
- **Too large**: Response exceeds feed or article limits.
- **Content type error**: Unsupported MIME type.
- **Timeout**: Slow server or throttled response.
- **Not modified**: Conditional request returned 304.
- **Redirect loop**: Too many redirects or invalid redirect target.

Recommended checks:
- Use `FeedFetchException.reason` to classify errors.
- For retryable errors, implement backoff respecting `Retry-After`.
- Preserve ETag and Last-Modified for conditional requests.
- Avoid logging full URLs or response bodies that may contain secrets.

**Section sources**
- [FeedFetcher.kt:54-102](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L102)
- [FeedFetcher.kt:175-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L225)
- [FeedFetcherTest.kt:62-68](file://app/src/test/java/com/newsreader/data/remote/FeedFetcherTest.kt#L62-L68)
- [FeedFetcherTest.kt:135-145](file://app/src/test/java/com/newsreader/data/remote/FeedFetcherTest.kt#L135-L145)
- [FeedFetcherTest.kt:236-246](file://app/src/test/java/com/newsreader/data/remote/FeedFetcherTest.kt#L236-L246)

### Offline Behavior
Symptoms:
- Network calls fail even though Wi-Fi is connected.
- UI shows online incorrectly.

Recommended checks:
- Use `NetworkStatus.isOnline` before initiating network work.
- Remember that this checks connectivity, not data-plan policy.
- Gracefully degrade UI and disable image/article downloads when offline.

**Section sources**
- [NetworkStatus.kt:8-31](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L31)

## Conclusion
These three utilities provide a focused foundation for OPML interoperability, secure and bounded network retrieval, and basic connectivity awareness:

- **OpmlManager** ensures safe, deterministic, and capped OPML import/export with clear failure reporting.
- **FeedFetcher** enforces HTTPS, validates content types and sizes, handles redirects and rate-limited responses, and surfaces typed errors.
- **NetworkStatus** offers a simple connectivity check suitable for UI decisions and offline degradation.

When integrating these APIs, always handle errors explicitly, respect rate limits and timeouts, sanitize user-provided URLs, and degrade gracefully when offline.