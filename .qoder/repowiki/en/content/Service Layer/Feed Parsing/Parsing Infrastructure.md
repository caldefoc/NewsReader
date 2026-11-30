# Parsing Infrastructure

<cite>
**Referenced Files in This Document**
- [FeedParsing.kt](file://app/src/main/java/com/newsreader/service/FeedParsing.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [FeedDateParser.kt](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt)
- [RssParserTest.kt](file://app/src/test/java/com/newsreader/service/RssParserTest.kt)
- [JsonFeedParserTest.kt](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt)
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
10. [Appendices](#appendices)

## Introduction
This document explains the shared parsing infrastructure used by both RSS/Atom and JSON Feed readers in the application. It focuses on common parsing helpers, validation functions, data transformation utilities, error handling patterns, and shared constants. The goal is to make it easy for developers to understand how feed documents are normalized into a single internal representation, how malformed input is handled safely, and how to extend or test the parsing framework.

## Project Structure
The parsing logic lives under the service package:

- Shared parsing types and utilities: `FeedParsing.kt`
- XML-based RSS/Atom parser: `RssParser.kt`
- JSON Feed parser: `JsonFeedParser.kt`
- Date normalization helper: `FeedDateParser.kt`
- Unit tests for parsers: `RssParserTest.kt`, `JsonFeedParserTest.kt`

```mermaid
graph TB
subgraph "Parsing Layer"
Rss["RssParser"]
Json["JsonFeedParser"]
Shared["FeedParsing<br/>ParseResult / FeedLimits / FeedValues"]
Dates["FeedDateParser"]
end
subgraph "Models"
FeedModel["Feed"]
ArticleModel["Article"]
end
Rss --> Shared
Json --> Shared
Rss --> Dates
Json --> Dates
Rss --> FeedModel
Rss --> ArticleModel
Json --> FeedModel
Json --> ArticleModel
```

**Diagram sources**
- [RssParser.kt:18-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L92)
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)
- [FeedParsing.kt:9-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L46)
- [FeedDateParser.kt:13-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L43)

**Section sources**
- [RssParser.kt:18-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L92)
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)
- [FeedParsing.kt:9-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L46)
- [FeedDateParser.kt:13-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L43)

## Core Components
This section summarizes the shared building blocks that both parsers rely on.

### ParseResult
`ParseResult` is the single normalized output produced by every dialect (RSS 2.0, Atom, RDF, JSON Feed). It carries:
- A success flag indicating whether the document was parsed successfully.
- An optional `Feed` object when the envelope could be decoded.
- A list of `Article` objects representing items from the feed.

Key behaviors:
- `failure()` returns a failed result with no feed.
- `of(feed, articles)` returns a successful result and caps the article list at a shared limit.

Error semantics:
- A malformed document yields failure with no feed.
- A malformed item is dropped while the rest of the document remains valid.

**Section sources**
- [FeedParsing.kt:9-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L32)

### FeedLimits
`FeedLimits` defines hard bounds shared by every dialect to prevent hostile or runaway documents from exhausting device resources:
- Maximum articles per feed.
- Maximum characters for title, author, and description after sanitization.

These limits are applied consistently across parsers so storage and UI behavior remain predictable.

**Section sources**
- [FeedParsing.kt:34-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L34-L46)

### FeedValues
`FeedValues` provides deterministic, bounded text and URL transformations used by both RSS/Atom and JSON Feed readers:
- Sanitized text: strips tags, decodes entities, collapses whitespace, and clamps length.
- Absolute URL resolution: resolves references against a base URL and only accepts safe HTTP(S) schemes.
- Duration parsing: supports seconds, `SS`, `MM:SS`, and `HH:MM:SS`.
- YouTube watch URL generation: validates video IDs and builds canonical URLs.

These helpers ensure untrusted feed content cannot inject markup or unsafe links into stored values.

**Section sources**
- [FeedParsing.kt:61-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L61-L130)

### FetchValidators and FetchMetadata
- `FetchValidators`: ETag and Last-Modified values sent on conditional requests.
- `FetchMetadata`: Observers for ETag, Last-Modified, and not-modified status after a fetch.

They bridge the sync layer and the parser without leaking transport details into domain models.

**Section sources**
- [FeedParsing.kt:48-59](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L48-L59)

## Architecture Overview
The parsing architecture separates transport, dialect-specific parsing, and normalization:

- `RssParser.parseFeed` performs network access, selects a dialect once, and delegates to either JSON or XML parsing.
- `RssParser.parseDocument` chooses JSON if declared or detected; otherwise it parses as RSS/Atom.
- `JsonFeedParser.parse` decodes the envelope and each item independently, returning a unified `ParseResult`.
- Both parsers use `FeedValues` for safe text and URL normalization and `FeedDateParser` for date conversion.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Json as "JsonFeedParser"
participant Xml as "XML Stream Parser"
participant Utils as "FeedValues / FeedDateParser"
Caller->>Parser : parseFeed(url, feedId)
Parser->>Fetcher : fetchFeed(url, etag, lastModified)
Fetcher-->>Parser : response(bytes, contentType, notModified)
alt Not modified
Parser-->>Caller : Pair(null, emptyList())
else Has body
Parser->>Parser : parseDocument(bytes, charset, nowMillis, url, id, declaredJson)
alt JSON
Parser->>Json : parse(bytes, url, id, nowMillis)
Json->>Utils : sanitizedText(), absoluteUrl(), durationMillis()
Json->>Utils : FeedDateParser.parseToEpochMillis()
Json-->>Parser : ParseResult
else XML
Parser->>Xml : parseRssStream(inputStream, url, id, charset)
Xml->>Utils : sanitizedText(), absoluteUrl(), durationMillis()
Xml->>Utils : FeedDateParser.parseToEpochMillis()
Xml-->>Parser : ParseResult
end
Parser-->>Caller : Pair(feed, articles)
end
```

**Diagram sources**
- [RssParser.kt:39-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L92)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedParsing.kt:61-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L61-L130)
- [FeedDateParser.kt:40-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L43)

## Detailed Component Analysis

### Shared Types and Utilities: FeedParsing
Responsibilities:
- Define the unified output type (`ParseResult`).
- Enforce shared resource limits (`FeedLimits`).
- Provide safe normalization helpers (`FeedValues`).
- Carry fetch metadata between sync and parser layers.

Design highlights:
- `ParseResult.of` centralizes article capping so all dialects share the same ingestion policy.
- `FeedValues.sanitizedText` uses a deterministic pipeline: parse HTML fragment, extract text, normalize whitespace, trim, and clamp.
- `FeedValues.absoluteUrl` rejects non-HTTP(S) schemes and invalid relative paths.
- `FeedValues.durationMillis` returns zero for unreadable durations rather than failing the whole document.

```mermaid
flowchart TD
Start(["Input raw value"]) --> CheckEmpty{"Is empty?"}
CheckEmpty --> |Yes| ReturnEmpty["Return empty or zero"]
CheckEmpty --> |No| Normalize["Sanitize / resolve / parse"]
Normalize --> Clamp{"Exceeds limit?"}
Clamp --> |Yes| Truncate["Truncate to limit"]
Clamp --> |No| Keep["Keep normalized value"]
Truncate --> Result["Return bounded result"]
Keep --> Result
ReturnEmpty --> End(["Function exit"])
Result --> End
```

**Diagram sources**
- [FeedParsing.kt:70-96](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L70-L96)
- [FeedParsing.kt:102-120](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L102-L120)

**Section sources**
- [FeedParsing.kt:9-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L130)

### XML-Based Parser: RssParser
Responsibilities:
- Fetch feed bytes and select a dialect once.
- Parse RSS 2.0, Atom, and RDF using a streaming XML pull parser.
- Convert XML fields into `Article` objects using shared utilities.
- Expose transport-independent parsing methods for tests.

Key implementation points:
- `parseFeed` runs on an IO dispatcher, handles cancellation separately, logs network errors, and converts unexpected exceptions into a safe fallback.
- `parseDocument` decides JSON vs XML based on declared content type and first-byte detection.
- `parseRssStream` implements a state machine over XML events, collecting channel-level and item-level fields into a map before converting to `Article`.
- `convertMapToArticle` applies shared sanitization, URL resolution, date parsing, and GUID fallback logic.

```mermaid
classDiagram
class RssParser {
+currentValidators : FetchValidators?
+lastFetch : FetchMetadata?
+parseFeed(url, feedId) Pair~Feed?, Article[]~
+parseDocument(bytes, charset, nowMillis, feedUrl, feedId, declaredJson) ParseResult
+parseRss(bytes, charset, nowMillis) ParseResult
+parseRssUtf8(bytes, nowMillis) ParseResult
-parseRssStream(inputStream, url, feedId, charset) Pair~Feed?, Article[]~
-convertMapToArticle(item, feedId, feedUrl) Article?
}
class ParseResult {
+success : Boolean
+feed : Feed?
+articles : Article[]
+failure() ParseResult
+of(feed, articles) ParseResult
}
class FeedValues {
+sanitizedText(raw, limit) String
+absoluteUrl(base, reference) String
+durationMillis(raw) Long
+youTubeWatchUrl(videoId) String
}
class FeedDateParser {
+parseToEpochMillis(dateString) Long?
}
RssParser --> ParseResult : "produces"
RssParser --> FeedValues : "uses"
RssParser --> FeedDateParser : "uses"
```

**Diagram sources**
- [RssParser.kt:25-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L114)
- [RssParser.kt:123-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L309)
- [FeedParsing.kt:16-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L32)
- [FeedParsing.kt:61-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L61-L130)
- [FeedDateParser.kt:40-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L43)

Error handling patterns:
- Network I/O errors are logged and rethrown.
- Cancellation is propagated without masking.
- Malformed XML documents return `ParseResult.failure()` instead of throwing.

**Section sources**
- [RssParser.kt:39-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L114)
- [RssParser.kt:123-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L309)

### JSON Feed Parser: JsonFeedParser
Responsibilities:
- Decode JSON Feed envelopes and items.
- Normalize titles, descriptions, authors, images, enclosures, and dates.
- Support expired feeds, external URLs, attachments, and YouTube videos.

Key implementation points:
- Uses a lenient but strict-enough JSON configuration and ignores unknown keys.
- Decodes the envelope once and each item individually so one bad item does not invalidate the entire document.
- Resolves feed URLs against the request URL and normalizes attachment-derived enclosures.
- Falls back to feed-level authors and default attachments when item-level values are absent.

```mermaid
flowchart TD
Start(["JSON bytes"]) --> StripBOM["Strip UTF-8 BOM"]
StripBOM --> DecodeEnvelope["Decode Envelope"]
DecodeEnvelope --> EnvelopeOk{"Envelope valid?"}
EnvelopeOk --> |No| Fail["Return ParseResult.failure()"]
EnvelopeOk --> |Yes| BuildFeed["Build Feed with sanitized fields"]
BuildFeed --> Expired{"Expired?"}
Expired --> |Yes| EmptyItems["Return ParseResult.of(feed, [])"]
Expired --> |No| MapItems["Map items to Articles"]
MapItems --> ItemOk{"Item decodable?"}
ItemOk --> |No| DropItem["Drop item"]
ItemOk --> |Yes| Normalize["Normalize link, image, enclosure, date, guid"]
Normalize --> Collect["Collect Article"]
DropItem --> Collect
Collect --> Cap["Cap articles at shared limit"]
Cap --> Success["Return ParseResult.success()"]
```

**Diagram sources**
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [JsonFeedParser.kt:67-145](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L67-L145)
- [FeedParsing.kt:61-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L61-L130)

**Section sources**
- [JsonFeedParser.kt:10-208](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L208)

### Date Normalization: FeedDateParser
Responsibilities:
- Parse RFC 822/1123 and ISO 8601 date strings into epoch milliseconds.
- Handle legacy timezone abbreviations deterministically.
- Treat out-of-range timestamps as undated rather than failing the feed.

Behavior summary:
- Tries ISO offset format first, then local ISO format interpreted as UTC.
- Strips decorative leading weekdays before trying RFC formatters.
- Replaces legacy zone names with numeric offsets.
- Returns null for blank or invalid inputs.

**Section sources**
- [FeedDateParser.kt:13-100](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L100)

## Dependency Analysis
The parsing components have clear boundaries:

- `RssParser` depends on:
  - `FeedFetcher` for network access.
  - `JsonFeedParser` for JSON dialect selection.
  - `FeedValues` and `FeedDateParser` for normalization.
  - `FeedLimits` for shared constraints.
- `JsonFeedParser` depends on:
  - `FeedValues` and `FeedDateParser`.
  - `FeedLimits` for shared constraints.
- Both parsers produce `ParseResult`, which is consumed by callers such as the sync service.

```mermaid
graph LR
Rss["RssParser"] --> Fetcher["FeedFetcher"]
Rss --> Json["JsonFeedParser"]
Rss --> Values["FeedValues"]
Rss --> Dates["FeedDateParser"]
Rss --> Limits["FeedLimits"]
Json --> Values
Json --> Dates
Json --> Limits
Rss --> Result["ParseResult"]
Json --> Result
```

**Diagram sources**
- [RssParser.kt:25-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L92)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L46)

**Section sources**
- [RssParser.kt:25-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L92)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L46)

## Performance Considerations
- Streaming XML parsing avoids loading entire DOM trees, reducing memory pressure for large feeds.
- JSON decoding processes the envelope once and each item independently, allowing partial results when individual items are malformed.
- Text sanitization and URL resolution are bounded by explicit character limits and scheme checks.
- Article lists are capped at a shared maximum to prevent excessive memory usage.
- Date parsing uses efficient Java time APIs and falls back gracefully for unsupported formats.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their expected behavior:

- Malformed XML document:
  - Expected: `ParseResult.failure()` with no feed.
  - Cause: Invalid XML structure or encoding problems.
  - Action: Inspect raw bytes and charset; verify network response integrity.

- Malformed JSON document:
  - Expected: `ParseResult.failure()` with no feed.
  - Cause: Invalid JSON syntax or wrong envelope shape.
  - Action: Validate JSON structure and check for UTF-8 BOM handling.

- Malformed JSON item:
  - Expected: Item is dropped; other items remain.
  - Cause: Missing required fields or incorrect types inside an item.
  - Action: Inspect the specific item payload; do not fail the entire feed.

- Blank GUID in RSS/Atom:
  - Expected: Fallback to link or title+date to keep items distinct.
  - Cause: Publisher omits `<guid>` or leaves it blank.
  - Action: Ensure downstream sync logic can handle generated GUIDs.

- Unsafe URLs:
  - Expected: Non-HTTP(S) schemes and invalid relative paths become empty strings.
  - Cause: Malicious or malformed feed links.
  - Action: Use `FeedValues.absoluteUrl`; never store raw user-provided URLs.

- Unexpected network errors:
  - Expected: Cancellation is propagated; other I/O errors are logged and rethrown.
  - Cause: Connectivity issues or server failures.
  - Action: Wrap calls appropriately and handle retry policies at the sync layer.

**Section sources**
- [RssParser.kt:39-71](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L71)
- [JsonFeedParser.kt:27-34](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L34)
- [RssParser.kt:280-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L309)

## Conclusion
The parsing infrastructure provides a robust, transport-independent foundation for reading multiple feed dialects. By centralizing normalization, validation, and limits in shared utilities, both RSS/Atom and JSON Feed parsers produce consistent, safe, and bounded outputs. Error handling ensures that malformed documents fail cleanly while malformed items are isolated. Developers extending the framework should reuse `ParseResult`, `FeedLimits`, and `FeedValues`, and follow the established patterns for dialect selection, normalization, and testing.

[No sources needed since this section summarizes without analyzing specific files]

## Appendices

### Using Parsing Utilities
- Normalize text: use `FeedValues.sanitizedText` with appropriate limits.
- Resolve URLs: use `FeedValues.absoluteUrl` with the feed’s base URL.
- Parse durations: use `FeedValues.durationMillis` for podcast-style durations.
- Generate YouTube links: use `FeedValues.youTubeWatchUrl` for validated video IDs.
- Parse dates: use `FeedDateParser.parseToEpochMillis` for RFC and ISO dates.

**Section sources**
- [FeedParsing.kt:61-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L61-L130)
- [FeedDateParser.kt:40-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L43)

### Implementing Custom Parsers
Steps to add a new dialect:
1. Produce a `ParseResult` using `ParseResult.of` or `ParseResult.failure`.
2. Apply shared limits via `FeedLimits`.
3. Normalize text and URLs through `FeedValues`.
4. Convert dates using `FeedDateParser`.
5. If integrating with `RssParser`, expose dialect detection and delegate to your parser from `parseDocument`.

**Section sources**
- [FeedParsing.kt:16-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L46)
- [RssParser.kt:78-92](file://app/src/main/java/com/newsreader/service/RssParser.kt#L78-L92)

### Testing Strategies and Mock Implementations
- Use transport-independent methods like `parseRss` or `parseRssUtf8` to avoid network calls.
- For JSON Feed tests, construct byte arrays or read fixtures from test resources.
- Assert on `ParseResult.success`, `feed`, and `articles` properties.
- Verify shared limits are enforced by feeding more items than allowed.
- Validate error cases: malformed documents, malformed items, blank GUIDs, and unsafe URLs.
- When mocking the sync path, prefer plain parser instances where possible to avoid proxy side effects.

**Section sources**
- [RssParserTest.kt:27-45](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L27-L45)
- [RssParserTest.kt:47-155](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L47-L155)
- [JsonFeedParserTest.kt:16-27](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L16-L27)
- [JsonFeedParserTest.kt:29-192](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L29-L192)