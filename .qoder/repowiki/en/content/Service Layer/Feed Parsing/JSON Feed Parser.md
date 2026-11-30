# JSON Feed Parser

<cite>
**Referenced Files in This Document**
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [FeedParsing.kt](file://app/src/main/java/com/newsreader/service/FeedParsing.kt)
- [FeedDateParser.kt](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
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

## Introduction
This document explains the JSON Feed 1.0/1.1 parser implementation used by the application. It covers how raw feed bytes are parsed, how schema validation is performed through Kotlin serialization, how nested objects and arrays are handled, how optional fields are mapped into `Article` objects, and how malformed or hostile input is safely rejected. It also includes examples of valid JSON Feed documents, error handling behavior, performance characteristics for large payloads, and security considerations around JSON processing and data sanitization.

## Project Structure
The JSON Feed parsing logic lives under the service layer and integrates with shared normalization utilities and domain models:

- `service/JsonFeedParser.kt`: JSON Feed envelope and item decoding, field mapping, enclosure resolution, and detection helpers.
- `service/FeedParsing.kt`: Shared parse result type, hard limits, URL normalization, text sanitization, YouTube URL construction, and article count capping.
- `service/FeedDateParser.kt`: Robust date parsing for ISO 8601 and RFC formats used by JSON Feed timestamps.
- `data/model/Article.kt`: Domain model representing a parsed article, including enclosures, external URLs, and media duration.
- `service/JsonFeedParserTest.kt`: Behavioral tests covering valid feeds, expired feeds, attachments, external URLs, malformed items, malformed documents, size caps, relative URLs, missing titles, fallback titles, and MIME/type detection.

```mermaid
graph TB
JsonFeedParser["JsonFeedParser.kt"]
FeedParsing["FeedParsing.kt"]
FeedDateParser["FeedDateParser.kt"]
ArticleModel["Article.kt"]
Tests["JsonFeedParserTest.kt"]
JsonFeedParser --> FeedParsing
JsonFeedParser --> FeedDateParser
JsonFeedParser --> ArticleModel
Tests --> JsonFeedParser
```

**Diagram sources**
- [JsonFeedParser.kt:1-226](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L226)
- [FeedParsing.kt:1-131](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L131)
- [FeedDateParser.kt:1-101](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L101)
- [Article.kt:1-62](file://app/src/main/java/com/newsreader/data/model/Article.kt#L1-L62)
- [JsonFeedParserTest.kt:1-194](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L1-L194)

**Section sources**
- [JsonFeedParser.kt:1-226](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L226)
- [FeedParsing.kt:1-131](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L131)
- [FeedDateParser.kt:1-101](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L101)
- [Article.kt:1-62](file://app/src/main/java/com/newsreader/data/model/Article.kt#L1-L62)
- [JsonFeedParserTest.kt:1-194](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L1-L194)

## Core Components
- `JsonFeedParser`: Parses JSON Feed envelopes and items, maps them to `Article`, resolves URLs, handles attachments and YouTube video IDs, and returns a normalized `ParseResult`.
- `ParseResult`: The unified output shape for all feed parsers, indicating success/failure, an optional `Feed`, and a capped list of `Article`s.
- `FeedLimits`: Hard bounds on articles per feed and character limits for titles, authors, and descriptions.
- `FeedValues`: Shared normalization utilities for safe text, absolute URL resolution, duration parsing, and YouTube watch URL generation.
- `FeedDateParser`: Date parsing supporting ISO 8601 and RFC variants, returning epoch milliseconds or null when invalid.
- `Article`: Domain entity storing title, link, content, description, author, image, publication date, GUID, enclosure details, external URL, and media duration.

Key responsibilities:
- Two-stage decoding: decode the envelope once, then each item individually so one bad entry does not invalidate the whole document.
- Lenient but safe JSON configuration: ignore unknown keys, strict syntax, and explicit null handling.
- Sanitization and bounds: strip markup from titles/authors, clamp lengths, and cap article counts.
- Safe URL handling: resolve relative URLs against the feed base and reject unsafe schemes.
- Graceful degradation: handle expired feeds, missing titles, missing links, and malformed items.

**Section sources**
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L46)
- [FeedParsing.kt:68-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L68-L130)
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)

## Architecture Overview
The JSON Feed parser follows a layered approach:

1. Input bytes are converted to UTF-8 text, with a leading BOM removed if present.
2. The envelope is decoded using kotlinx.serialization against a typed `Envelope` structure.
3. If the envelope is malformed, parsing fails immediately.
4. If the feed is marked expired, it is accepted as well-formed but yields no articles.
5. Each item is decoded independently; malformed items are dropped while siblings survive.
6. Items are mapped to `Article` with URL resolution, attachment precedence, YouTube support, and date parsing.
7. The final article list is capped at a shared limit.
8. A `ParseResult` is returned with success status, optional feed metadata, and the article list.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Parser as "JsonFeedParser"
participant Serializer as "kotlinx.serialization"
participant Normalizer as "FeedValues"
participant DateParser as "FeedDateParser"
participant Result as "ParseResult"
Caller->>Parser : parse(bytes, feedUrl, feedId, nowMillis)
Parser->>Serializer : decodeFromString(Envelope)
alt Envelope malformed
Parser-->>Caller : ParseResult.failure()
else Envelope valid
Parser->>Normalizer : sanitizedText(title, limit)
Parser->>Normalizer : absoluteUrl(feedUrl, envelope.feed_url)
alt envelope.expired == true
Parser-->>Caller : ParseResult.of(feed, [])
else Process items
loop For each item element
Parser->>Serializer : decodeFromJsonElement(Item)
alt Item malformed
Parser->>Parser : drop item
else Map to Article
Parser->>Normalizer : absoluteUrl(base, url/external_url/image)
Parser->>DateParser : parseToEpochMillis(date_published/date_modified)
Parser->>Parser : choose enclosure (item attachment > youtube > feed default)
end
end
Parser->>Result : of(feed, articles.take(MAX_ARTICLES_PER_FEED))
Parser-->>Caller : ParseResult.success
end
end
```

**Diagram sources**
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedParsing.kt:21-30](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L21-L30)
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)

## Detailed Component Analysis

### JSON Parsing Strategy
- The parser uses kotlinx.serialization with a dedicated `Json` instance configured to ignore unknown keys, enforce strict syntax, and avoid explicit nulls. This allows tolerant handling of extra fields while still rejecting malformed JSON.
- The envelope is decoded once into `Envelope`, which includes version, title, home page URL, feed URL, description, icon, favicon, expiration flag, author(s), items, and non-standard feed-level attachments.
- Items are stored as raw `JsonElement` during envelope decoding and decoded individually later. This enables per-item resilience: a single malformed item is caught and skipped without failing the entire document.

```mermaid
flowchart TD
Start(["Start parse(bytes, feedUrl, feedId, nowMillis)"]) --> DecodeEnvelope["Decode envelope with kotlinx.serialization"]
DecodeEnvelope --> EnvelopeValid{"Envelope valid?"}
EnvelopeValid --> |No| Fail["Return ParseResult.failure()"]
EnvelopeValid --> |Yes| CheckExpired{"envelope.expired == true?"}
CheckExpired --> |Yes| ReturnEmpty["Return ParseResult.of(feed, emptyList())"]
CheckExpired --> |No| IterateItems["Iterate items[] as JsonElement"]
IterateItems --> DecodeItem["decodeFromJsonElement(Item)"]
DecodeItem --> ItemValid{"Item valid?"}
ItemValid --> |No| DropItem["Drop item"]
ItemValid --> |Yes| MapArticle["Map to Article via toArticle(...)"]
MapArticle --> CollectArticles["Collect valid articles"]
CollectArticles --> CapArticles["Cap at MAX_ARTICLES_PER_FEED"]
CapArticles --> Success["Return ParseResult.success(feed, articles)"]
```

**Diagram sources**
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedParsing.kt:21-30](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L21-L30)

**Section sources**
- [JsonFeedParser.kt:21-34](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L21-L34)
- [JsonFeedParser.kt:55-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L55-L65)

### Schema Validation and Field Mapping
- Envelope fields map directly to internal structures: title, description, feed URL, author(s), and items. Unknown fields are ignored due to serializer configuration.
- Optional fields are handled gracefully:
  - Missing title results in no feed record, but articles can still be ingested.
  - Missing link and title on an item causes the item to be dropped unless there is an external URL.
  - Missing dates fall back to zero epoch milliseconds.
  - Missing attachments yield empty enclosure fields unless a YouTube ID is present.
- Nested objects:
  - `Author` supports name and URL.
  - `Attachment` supports URL, MIME type, title, size, and duration.
  - `_youtube` object supports video ID and URL.
- Arrays:
  - `items` is iterated individually.
  - `authors` and `attachments` are lists that may be empty.

```mermaid
classDiagram
class Envelope {
+String? version
+String? title
+String? home_page_url
+String? feed_url
+String? description
+String? icon
+String? favicon
+Boolean? expired
+Author? author
+Author[] authors
+JsonElement[] items
+Attachment[] attachments
}
class Author {
+String? name
+String? url
}
class Attachment {
+String? url
+String? mime_type
+String? title
+Long? size_in_bytes
+Double? duration_in_seconds
}
class Item {
+String? id
+String? url
+String? external_url
+String? title
+String? content_html
+String? content_text
+String? summary
+String? image
+String? date_published
+String? date_modified
+Author? author
+Author[] authors
+Attachment[] attachments
+YouTube? youtube
}
class YouTube {
+String? video_id
+String? url
}
Envelope --> Author : "has"
Envelope --> Attachment : "has"
Envelope --> Item : "contains"
Item --> Author : "has"
Item --> Attachment : "has"
Item --> YouTube : "has"
```

**Diagram sources**
- [JsonFeedParser.kt:152-207](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L152-L207)

**Section sources**
- [JsonFeedParser.kt:152-207](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L152-L207)

### Enclosure and Media Handling
- Enclosure selection precedence:
  1. Direct item attachment with a non-blank URL.
  2. Feed-level default attachment if no item attachment exists.
  3. YouTube watch URL derived from `_youtube.video_id`, overriding inherited defaults.
- Enclosure URL and MIME type are resolved safely:
  - Relative URLs are resolved against the feed base.
  - YouTube videos use a canonical watch URL constructed from the video ID.
- Duration is converted to milliseconds and clamped to non-negative values.

```mermaid
flowchart TD
Start(["toArticle(item, feedAuthors, feedAttachments, feedUrl, feedId)"]) --> TitleCheck["Sanitize title<br/>Drop item if no title/link/external_url"]
TitleCheck --> ResolveLinks["Resolve link and external_url"]
ResolveLinks --> ChooseEnclosure{"Choose enclosure"}
ChooseEnclosure --> DirectAttach{"Has direct attachment?"}
DirectAttach --> |Yes| UseDirect["Use direct attachment URL/MIME/duration"]
DirectAttach --> |No| HasYouTube{"Has _youtube.video_id?"}
HasYouTube --> |Yes| UseYouTube["Use YouTube watch URL<br/>Type: video/youtube"]
HasYouTube --> |No| InheritAttach{"Has feed-level attachment?"}
InheritAttach --> |Yes| UseInherited["Use inherited attachment URL/MIME/duration"]
InheritAttach --> |No| NoEnclosure["No enclosure"]
UseDirect --> BuildArticle["Build Article"]
UseYouTube --> BuildArticle
UseInherited --> BuildArticle
NoEnclosure --> BuildArticle
```

**Diagram sources**
- [JsonFeedParser.kt:67-145](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L67-L145)
- [FeedParsing.kt:122-127](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L122-L127)

**Section sources**
- [JsonFeedParser.kt:88-108](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L88-L108)
- [FeedParsing.kt:122-127](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L122-L127)

### Date Parsing and Fallbacks
- Publication and modification dates are parsed via `FeedDateParser.parseToEpochMillis`, trying ISO 8601 first and falling back to RFC formats.
- Invalid or out-of-range dates return null or zero epoch milliseconds, ensuring malformed dates do not break ingestion.

```mermaid
flowchart TD
Start(["parseToEpochMillis(dateString)"]) --> Trim["Trim and validate non-empty"]
Trim --> IsoTry["Try ISO offset datetime"]
IsoTry --> IsoSuccess{"Parsed?"}
IsoSuccess --> |Yes| ReturnIso["Return epoch millis"]
IsoSuccess --> |No| LocalTry["Try ISO local datetime as UTC"]
LocalTry --> LocalSuccess{"Parsed?"}
LocalSuccess --> |Yes| ReturnLocal["Return epoch millis"]
LocalSuccess --> |No| RfcTry["Try RFC formatters"]
RfcTry --> RfcSuccess{"Parsed?"}
RfcSuccess --> |Yes| ReturnRfc["Return epoch millis"]
RfcSuccess --> |No| ReturnNull["Return null"]
```

**Diagram sources**
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)

**Section sources**
- [JsonFeedParser.kt:123-125](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L123-L125)
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)

### Detection Helpers
- `looksLikeJsonFeed`: Detects JSON Feed by checking for a leading `{` after skipping whitespace and an optional UTF-8 BOM.
- `isJsonFeedContentType`: Accepts `application/json`, `application/feed+json`, or any `+json` suffix in the MIME type.

```mermaid
flowchart TD
Start(["looksLikeJsonFeed(bytes)"]) --> SkipBOM["Skip UTF-8 BOM if present"]
SkipBOM --> SkipWhitespace["Skip whitespace"]
SkipWhitespace --> CheckBrace{"First char is '{'?"}
CheckBrace --> |Yes| True["Return true"]
CheckBrace --> |No| False["Return false"]
```

**Diagram sources**
- [JsonFeedParser.kt:210-219](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L210-L219)

**Section sources**
- [JsonFeedParser.kt:210-225](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L210-L225)

### Examples of Valid JSON Feed Documents
The test suite references fixtures that exercise real publisher shapes:
- A healthy document with multiple items, images, summaries, and authors.
- An expired feed that should be accepted with no articles.
- Attachments and YouTube video IDs producing enclosures.
- External URLs used as both destination and fallback link.
- Malformed items dropped while siblings survive.
- A wholly malformed document failing without partial feed.
- Large item lists capped at the shared limit.
- Relative feed URLs resolved against the request URL.
- Documents without titles retaining articles but omitting feed records.
- Items without titles falling back to text content.

These behaviors are validated by the test cases in `JsonFeedParserTest`.

**Section sources**
- [JsonFeedParserTest.kt:29-192](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L29-L192)

## Dependency Analysis
The JSON Feed parser depends on shared utilities and domain models:

- `JsonFeedParser` depends on:
  - `FeedParsing.ParseResult` for unified output.
  - `FeedParsing.FeedLimits` for hard bounds.
  - `FeedParsing.FeedValues` for sanitization and URL handling.
  - `FeedDateParser` for date parsing.
  - `Article` domain model for final mapping.

```mermaid
graph LR
JsonFeedParser["JsonFeedParser.kt"]
ParseResult["ParseResult (FeedParsing.kt)"]
FeedLimits["FeedLimits (FeedParsing.kt)"]
FeedValues["FeedValues (FeedParsing.kt)"]
FeedDateParser["FeedDateParser.kt"]
Article["Article.kt"]
JsonFeedParser --> ParseResult
JsonFeedParser --> FeedLimits
JsonFeedParser --> FeedValues
JsonFeedParser --> FeedDateParser
JsonFeedParser --> Article
```

**Diagram sources**
- [JsonFeedParser.kt:1-226](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L226)
- [FeedParsing.kt:1-131](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L131)
- [FeedDateParser.kt:1-101](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L101)
- [Article.kt:1-62](file://app/src/main/java/com/newsreader/data/model/Article.kt#L1-L62)

**Section sources**
- [JsonFeedParser.kt:1-226](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L226)
- [FeedParsing.kt:1-131](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L131)
- [FeedDateParser.kt:1-101](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L101)
- [Article.kt:1-62](file://app/src/main/java/com/newsreader/data/model/Article.kt#L1-L62)

## Performance Considerations
- Two-stage decoding reduces memory pressure and improves resilience: the envelope is decoded once, and each item is decoded independently. This prevents a single malformed item from invalidating the entire document.
- Hard limits protect against runaway payloads:
  - `MAX_ARTICLES_PER_FEED = 500` caps the number of articles retained.
  - Character limits for titles, authors, and descriptions prevent excessive string storage.
- URL resolution rejects unsafe schemes (`javascript:`, `data:`) and only accepts `http`/`https`, avoiding unnecessary network operations on malicious targets.
- Date parsing avoids expensive fallback chains by attempting structured formats first and returning null for invalid inputs rather than throwing exceptions that could abort ingestion.
- YouTube URL construction validates video IDs with a regex pattern to ensure plausible identifiers before constructing canonical URLs.

Recommendations:
- Keep the two-stage decoding strategy for large feeds to maintain stability.
- Monitor feed sizes and consider streaming or pagination strategies if publishers exceed reasonable limits.
- Continue enforcing hard limits and sanitization to mitigate resource exhaustion risks.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their handling:

- Malformed JSON document:
  - Behavior: Parsing fails immediately; `ParseResult.success` is false, and no feed or articles are returned.
  - Cause: Non-object root, wrong types in envelope fields, or invalid JSON syntax.
  - Resolution: Validate the feed source and ensure it conforms to JSON Feed 1.0/1.1.

- Expired feed:
  - Behavior: Accepted as well-formed with no articles.
  - Cause: Publisher set `expired: true`.
  - Resolution: Treat as retired; do not attempt re-ingestion unless explicitly refreshed.

- Malformed item:
  - Behavior: Dropped silently; sibling items are preserved.
  - Cause: Invalid item structure or unsupported fields.
  - Resolution: Inspect individual items; rely on logs or tests to identify problematic entries.

- Missing title or link:
  - Behavior: Item may be dropped if neither title nor link/external_url exists.
  - Cause: Incomplete item data.
  - Resolution: Ensure items include at least one navigable target.

- Relative URLs:
  - Behavior: Resolved against the feed base URL; unsafe schemes are rejected.
  - Cause: Relative paths or malicious schemes.
  - Resolution: Provide correct base URLs and sanitize inputs.

- Date parsing failures:
  - Behavior: Returns null or zero epoch milliseconds.
  - Cause: Unsupported or malformed date strings.
  - Resolution: Normalize dates to ISO 8601 or supported RFC formats.

**Section sources**
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [JsonFeedParserTest.kt:113-131](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L113-L131)
- [FeedParsing.kt:80-96](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L80-L96)
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)

## Conclusion
The JSON Feed parser implements a robust, resilient strategy for parsing JSON Feed 1.0/1.1 documents. It separates envelope decoding from item decoding to maximize fault tolerance, applies strict schema validation via kotlinx.serialization, and maps fields safely into domain models. Security is addressed through text sanitization, URL scheme restrictions, and hard limits on payload size and field lengths. Performance is optimized by minimizing unnecessary work and protecting against resource exhaustion. The test suite validates critical behaviors, including malformed input handling, enclosure resolution, external URLs, and detection helpers.

[No sources needed since this section summarizes without analyzing specific files]