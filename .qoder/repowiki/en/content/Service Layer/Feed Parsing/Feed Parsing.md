# Feed Parsing

<cite>
**Referenced Files in This Document**
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [FeedDateParser.kt](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt)
- [FeedParsing.kt](file://app/src/main/java/com/newsreader/service/FeedParsing.kt)
- [RssParserTest.kt](file://app/src/test/java/com/newsreader/service/RssParserTest.kt)
- [JsonFeedParserTest.kt](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt)
- [FeedDateParserTest.kt](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt)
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
This document explains NewsReader’s feed parsing system. It covers how the app reads RSS 2.0, Atom, RDF, and JSON Feed 1.1 documents; how it detects the format; how XML and JSON are parsed; how malformed or hostile content is handled; and how dates, links, media attachments, and metadata are normalized. It also includes guidance for testing different formats, recovering from bad data, optimizing performance, and addressing security and memory concerns when processing external feeds.

## Project Structure
The feed parsing logic lives under `com.newsreader.service` and is organized around a small set of focused components:

- `RssParser`: transport-independent entry point that fetches, detects, and parses XML-based feeds (RSS 2.0, Atom, RDF) and delegates JSON Feed to `JsonFeedParser`.
- `JsonFeedParser`: dedicated parser for JSON Feed 1.0/1.1 envelopes and items.
- `FeedDateParser`: shared date normalization utility.
- `FeedParsing`: shared output model, hard limits, URL sanitization, text normalization, duration parsing, and YouTube link helpers.

```mermaid
graph TB
RssParser["RssParser<br/>Fetch + detect + parse"] --> JsonFeedParser["JsonFeedParser<br/>JSON Feed 1.0/1.1"]
RssParser --> XmlStream["XML stream parser<br/>RSS 2.0 / Atom / RDF"]
JsonFeedParser --> FeedValues["FeedValues<br/>URLs, text, duration"]
XmlStream --> FeedValues
RssParser --> FeedDateParser["FeedDateParser<br/>ISO 8601 / RFC 822/1123"]
JsonFeedParser --> FeedDateParser
RssParser --> ParseResult["ParseResult<br/>success/feed/articles"]
JsonFeedParser --> ParseResult
```

**Diagram sources**
- [RssParser.kt:18-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L91)
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)
- [FeedDateParser.kt:13-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L43)
- [FeedParsing.kt:9-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L32)

**Section sources**
- [RssParser.kt:18-122](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L122)
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)
- [FeedParsing.kt:9-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L32)

## Core Components
- **Format detection**: The parser chooses JSON or XML once per document based on declared HTTP content type and a byte-level probe for a leading brace.
- **XML parsing**: A streaming XML pull parser handles RSS 2.0 `<item>` elements, Atom `<entry>` elements, and common RDF/media extensions without building a full DOM tree.
- **JSON parsing**: A two-stage decode separates envelope decoding from item decoding so one bad item does not invalidate the whole document.
- **Normalization**: Titles, authors, descriptions, URLs, durations, and YouTube links are sanitized and bounded through shared utilities.
- **Dates**: ISO 8601 and RFC 822/1123 strings are converted to epoch milliseconds with strict validation and legacy timezone support.
- **Output**: All dialects produce the same `ParseResult`, which caps articles per feed and distinguishes malformed documents from malformed items.

**Section sources**
- [RssParser.kt:73-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L73-L114)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedParsing.kt:9-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L46)
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)

## Architecture Overview
At runtime, the sync path calls `RssParser.parseFeed`, which performs conditional requests, selects a charset, and then dispatches to either JSON or XML parsing. Both parsers return `ParseResult`, which the caller uses to update the feed record and ingest articles.

```mermaid
sequenceDiagram
participant Sync as "Sync Layer"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Json as "JsonFeedParser"
participant Xml as "XML Stream Parser"
participant Date as "FeedDateParser"
participant Model as "Article/Feed"
Sync->>Parser : parseFeed(url, feedId)
Parser->>Fetcher : fetchFeed(url, etag, lastModified)
Fetcher-->>Parser : response(bytes, contentType, headers)
Parser->>Parser : detect JSON vs XML
alt JSON detected
Parser->>Json : parse(bytes, url, feedId, now)
Json->>Date : parse published/modified dates
Json-->>Parser : ParseResult(feed, articles)
else XML detected
Parser->>Xml : parseRssStream(inputStream, charset)
Xml->>Date : parse pubDate/updated
Xml-->>Parser : ParseResult(feed, articles)
end
Parser-->>Sync : Pair(feed?, articles)
```

**Diagram sources**
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)

## Detailed Component Analysis

### Format Detection Algorithm
NewsReader decides between JSON Feed and XML-based formats using two signals:

1. Declared HTTP content type: recognized JSON types include `application/json`, `application/feed+json`, and any `+json` suffix.
2. Byte probe: if the first non-whitespace byte after an optional UTF-8 BOM is `{`, the body is treated as JSON even if mislabelled.

Once chosen, a document is parsed by exactly one reader. This prevents HTML or JSON from being fed into the XML state machine.

```mermaid
flowchart TD
Start(["Start parseDocument"]) --> CheckType["Check declared content type"]
CheckType --> IsDeclaredJson{"Declared JSON?"}
IsDeclaredJson --> |Yes| UseJson["Use JSON Feed parser"]
IsDeclaredJson --> |No| ProbeBody["Probe first non-whitespace byte"]
ProbeBody --> LooksLikeJson{"Is '{' ?"}
LooksLikeJson --> |Yes| UseJson
LooksLikeJson --> |No| UseXml["Use XML stream parser"]
UseJson --> End(["Return ParseResult"])
UseXml --> End
```

**Diagram sources**
- [RssParser.kt:73-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L73-L91)
- [JsonFeedParser.kt:210-225](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L210-L225)

**Section sources**
- [RssParser.kt:73-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L73-L91)
- [JsonFeedParser.kt:210-225](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L210-L225)

### RSS 2.0, Atom, and RDF XML Parser
The XML parser is streaming and event-driven. It tracks the current item via a temporary map and converts it to an `Article` at the end of each `<item>` or `<entry>`. It supports:

- Common fields: title, description, link, author, guid, publication date.
- Atom compatibility: `<summary>`, `<updated>`, `<author><name>`, and `<id>`.
- Media extensions: `<enclosure>`, `<media:thumbnail>`, and `<media:content>` for images and audio/video enclosures.
- Content fallback: `<content>` or `<content:encoded>` is preferred over `<description>` for article bodies.

```mermaid
flowchart TD
Start(["START_TAG loop"]) --> Tag{"Tag name"}
Tag --> |title/description| SetField["Set field on current item or feed"]
Tag --> |link| ResolveLink["Resolve href/text and enclosure rel"]
Tag --> |pubdate/published/updated| SetDate["Set pubDate"]
Tag --> |author/dc:creator/name| SetAuthor["Set author"]
Tag --> |guid/id| SetGuid["Set guid"]
Tag --> |content/content:encoded| SetContent["Set content"]
Tag --> |enclosure/media:*| SetMedia["Set image/enclosure/duration"]
Tag --> |item/entry| NewItem["Start new item map"]
NewItem --> Continue["Continue reading"]
SetField --> Continue
ResolveLink --> Continue
SetDate --> Continue
SetAuthor --> Continue
SetGuid --> Continue
SetContent --> Continue
SetMedia --> Continue
Continue --> NextEvent["Next event"]
NextEvent --> EndTag{"END_TAG item/entry?"}
EndTag --> |Yes| Convert["convertMapToArticle()"]
Convert --> AddArticle["Add Article to list"]
AddArticle --> Continue
EndTag --> |No| Continue
```

**Diagram sources**
- [RssParser.kt:123-271](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L271)

Key behaviors validated by tests:

- Blank `<guid>` values are treated as absent so distinct items do not collapse onto one row.
- When both link and guid are blank, a synthetic identifier is created from title and publication time.
- Channel-level title and description ownership is decided by nesting, not by whether accumulated channel values are empty.
- Item descriptions are not stolen by a channel that has no description.

**Section sources**
- [RssParser.kt:123-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L309)
- [RssParserTest.kt:47-155](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L47-L155)

### JSON Feed 1.1 Parser
`JsonFeedParser` decodes the envelope once and each item independently. This design allows one malformed item to be dropped while its siblings survive. The envelope supports version, title, home page, feed URL, description, icon/favicon, expiration, author(s), and items. Some podcast publishers emit envelope-level attachments meaning “every item carries this media,” which the parser treats as a default attachment.

Important behaviors:

- Expired feeds are accepted but yield no articles.
- Title, description, and author text are sanitized and bounded.
- Link resolution prefers the item’s own URL, then falls back to `external_url`.
- Enclosure selection precedence: direct item attachment, optional `_youtube` video, then inherited feed-level attachment.
- Image selection: item image, then an image-type attachment from item or feed defaults.
- Dates: `date_published` is preferred; `date_modified` is a fallback.
- GUID: explicit id, otherwise link, otherwise a synthetic value.

```mermaid
classDiagram
class JsonFeedParser {
+parse(bytes, feedUrl, feedId, nowMillis) ParseResult
-toArticle(item, feedAuthors, feedAttachments, feedUrl, feedId) Article?
-fallbackTitle(body) String
}
class Envelope {
+version
+title
+home_page_url
+feed_url
+description
+icon
+favicon
+expired
+author
+authors
+items
+attachments
}
class Item {
+id
+url
+external_url
+title
+content_html
+content_text
+summary
+image
+date_published
+date_modified
+author
+authors
+attachments
+youtube
}
class Attachment {
+url
+mime_type
+title
+size_in_bytes
+duration_in_seconds
}
class YouTube {
+video_id
+url
}
JsonFeedParser --> Envelope : "decodes"
JsonFeedParser --> Item : "decodes per item"
Item --> Attachment : "may contain"
Item --> YouTube : "optional"
```

**Diagram sources**
- [JsonFeedParser.kt:152-207](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L152-L207)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

**Section sources**
- [JsonFeedParser.kt:10-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L10-L65)
- [JsonFeedParser.kt:67-150](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L67-L150)
- [JsonFeedParserTest.kt:29-192](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L29-L192)

### Date Parsing Utilities
`FeedDateParser` normalizes publication dates to epoch milliseconds. It supports:

- ISO 8601 with offset (`Z` or `±HH:MM`).
- ISO local datetime interpreted deterministically as UTC.
- RFC 822/1123 with seconds or without seconds.
- Leading weekday tokens are stripped because they can be stale or misspelled.
- Legacy North American zone abbreviations such as EST, EDT, CST, CDT, MST, MDT, PST, PDT are mapped to fixed offsets.
- Out-of-range instants return null instead of throwing, keeping the rest of the feed usable.

```mermaid
flowchart TD
Start(["parseToEpochMillis(value)"]) --> Trim["Trim and validate input"]
Trim --> IsoTry["Try ISO offset formatter"]
IsoTry --> IsoLocal["Try ISO local datetime as UTC"]
IsoLocal --> RfcTry["Normalize weekday and legacy zones"]
RfcTry --> RfcFormats["Try supported RFC patterns"]
RfcFormats --> Result{"Parsed?"}
Result --> |Yes| Epoch["Convert to epoch millis safely"]
Result --> |No| Null["Return null"]
Epoch --> End(["Long?"])
Null --> End
```

**Diagram sources**
- [FeedDateParser.kt:40-99](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L99)

**Section sources**
- [FeedDateParser.kt:13-100](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L100)
- [FeedDateParserTest.kt:11-153](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L11-L153)

### Content Extraction and Metadata Handling
Shared normalization lives in `FeedValues`:

- Text sanitization strips markup, decodes entities, collapses whitespace, and clamps length.
- URL resolution accepts only absolute `http` or `https` results; relative paths are resolved against the feed base URL.
- Duration parsing supports plain seconds and `SS`, `MM:SS`, `HH:MM:SS`.
- YouTube watch URLs are generated only for plausible video IDs.

These helpers ensure untrusted feed content cannot inject markup into titles or store unsafe links.

**Section sources**
- [FeedParsing.kt:61-130](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L61-L130)

### Error Recovery and Malformed Data
The system distinguishes between malformed documents and malformed items:

- **Malformed document**: returns `ParseResult.success == false` with no feed. Examples include invalid JSON structure or completely broken XML.
- **Malformed item**: dropped individually while other items remain valid. For JSON Feed, each item is decoded separately; for XML, conversion failures are caught and skipped.

Additional recovery behavior:

- A 304 Not Modified response yields no body and no ingestion.
- Network I/O errors are propagated; general parsing exceptions are logged and converted into safe failure results.
- Expired JSON Feeds are accepted with zero articles rather than failing the feed.
- Unknown or out-of-range dates become undated entries instead of aborting the entire feed.

```mermaid
flowchart TD
Start(["Parse feed"]) --> TryParse["Try parse document"]
TryParse --> DocValid{"Document valid?"}
DocValid --> |No| FailDoc["Return ParseResult.failure()"]
DocValid --> |Yes| Items["Process items"]
Items --> ItemOk{"Item ok?"}
ItemOk --> |No| DropItem["Drop item"]
ItemOk --> |Yes| KeepItem["Keep item"]
DropItem --> MoreItems{"More items?"}
KeepItem --> MoreItems
MoreItems --> |Yes| Items
MoreItems --> |No| Success["Return success with partial or full list"]
```

**Diagram sources**
- [RssParser.kt:102-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L102-L114)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

**Section sources**
- [RssParser.kt:39-70](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L70)
- [RssParser.kt:102-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L102-L114)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [JsonFeedParserTest.kt:113-130](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L113-L130)

## Dependency Analysis
The parsing layer depends on:

- Android XML Pull Parser for streaming XML.
- Kotlinx Serialization for JSON Feed models.
- Jsoup for safe text extraction from markup fragments.
- Java `java.time` APIs for deterministic date parsing.
- Shared models `Feed` and `Article` produced by all parsers.

```mermaid
graph LR
RssParser["RssParser"] --> XmlPull["XmlPullParser"]
RssParser --> FeedDateParser["FeedDateParser"]
RssParser --> FeedValues["FeedValues"]
JsonFeedParser["JsonFeedParser"] --> KxJson["kotlinx.serialization.Json"]
JsonFeedParser --> FeedDateParser
JsonFeedParser --> FeedValues
FeedValues --> Jsoup["Jsoup"]
FeedDateParser --> JavaTime["java.time"]
```

**Diagram sources**
- [RssParser.kt:1-17](file://app/src/main/java/com/newsreader/service/RssParser.kt#L1-L17)
- [JsonFeedParser.kt:1-8](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L8)
- [FeedParsing.kt:1-7](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L7)
- [FeedDateParser.kt:1-11](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L11)

**Section sources**
- [RssParser.kt:1-17](file://app/src/main/java/com/newsreader/service/RssParser.kt#L1-L17)
- [JsonFeedParser.kt:1-8](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L8)
- [FeedParsing.kt:1-7](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L7)
- [FeedDateParser.kt:1-11](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L11)

## Performance Considerations
- Streaming XML: The RSS/Atom/RDF parser uses `XmlPullParser` and processes events incrementally, avoiding loading the entire document into memory.
- Two-stage JSON decode: The envelope is decoded once, and each item is decoded independently. This avoids holding a fully deserialized array of items when one item is malformed.
- Article cap: `ParseResult.of` caps the number of articles per feed to a shared limit, preventing runaway lists from exhausting memory.
- Charset handling: The declared charset is used for XML decoding; JSON is decoded as UTF-8 with an optional BOM removed.
- Safe URL and text normalization: Markup stripping and URL scheme filtering avoid expensive or unsafe downstream rendering.

Recommendations:

- Prefer streaming parsers for large feeds; avoid DOM-based XML libraries.
- Keep JSON models minimal and ignore unknown keys where appropriate.
- Apply size limits early: titles, authors, descriptions, and article counts.
- Avoid unnecessary string allocations by reusing constants and trimming only when needed.
- Batch ingestion should respect the shared article cap to keep UI and database operations predictable.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

Common issues and their expected behavior:

- **Blank or missing guid**: Treated as absent; the parser falls back to link or a synthetic identifier so distinct items remain distinct.
- **Channel title vs item title**: Channel-level title is not promoted from the first item; absence of a channel title means no feed record.
- **Unrecognized date format**: Returns null; the resulting article is undated with epoch zero.
- **Expired JSON Feed**: Accepted with no articles; the feed itself is not considered failed.
- **Malformed JSON document**: Entire parse fails; no feed or articles are returned.
- **Malformed JSON item**: Only that item is dropped; sibling items are retained.
- **Malformed XML document**: Wrapped into a parse failure result so one bad feed does not blank a batch.
- **Unsafe URLs**: Non-http/https schemes and unresolvable relative paths are rejected.
- **Network errors**: Propagated from the fetch layer; general parsing exceptions are logged and converted to safe failure results.

Validation references:

- Blank guid behavior and fallback identifiers.
- Channel/item ownership rules.
- Date parsing across ISO and RFC formats, including legacy zones and out-of-range values.
- JSON Feed expired, malformed item, malformed document, and article cap behavior.

**Section sources**
- [RssParserTest.kt:47-155](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L47-L155)
- [FeedDateParserTest.kt:11-153](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L11-L153)
- [JsonFeedParserTest.kt:65-145](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt#L65-L145)
- [RssParser.kt:102-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L102-L114)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

## Conclusion
NewsReader’s feed parsing system is designed for robustness, safety, and clarity. It supports RSS 2.0, Atom, RDF, and JSON Feed 1.1 through a unified pipeline that detects format once, streams XML efficiently, decodes JSON carefully, normalizes metadata safely, and recovers gracefully from malformed content. Shared limits and validators protect against hostile or runaway feeds, while deterministic date parsing and URL handling make results predictable and secure.

[No sources needed since this section summarizes without analyzing specific files]