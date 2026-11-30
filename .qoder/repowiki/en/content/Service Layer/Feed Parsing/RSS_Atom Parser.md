# RSS/Atom Parser

<cite>
**Referenced Files in This Document**
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [FeedParsing.kt](file://app/src/main/java/com/newsreader/service/FeedParsing.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [FeedDateParser.kt](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [RssParserTest.kt](file://app/src/test/java/com/newsreader/service/RssParserTest.kt)
- [RssParserTest.kt](file://app/src/androidTest/java/com/newsreader/service/RssParserTest.kt)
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
This document explains the RSS/Atom parser implementation used by the application to ingest feeds from external sources. The parser supports:
- RSS 2.0
- Atom
- RDF (through shared XML element handling)
- JSON Feed (through a separate but coordinated parser)

The design is transport-independent: network fetching and XML parsing are separated so that tests can exercise the exact same parsing logic with local fixtures. The XML path uses `XmlPullParser` with a simple state machine that maps feed-specific elements into a normalized internal model.

## Project Structure
The parser lives under the service layer and coordinates with data models, date normalization, and JSON Feed parsing:

```mermaid
graph TB
RssParser["RssParser<br/>XML + JSON routing"] --> JsonFeedParser["JsonFeedParser<br/>JSON Feed 1.x"]
RssParser --> FeedParsing["FeedParsing<br/>ParseResult, limits, utilities"]
RssParser --> FeedDateParser["FeedDateParser<br/>RFC/ISO date parsing"]
RssParser --> ArticleModel["Article<br/>data model"]
RssParser --> FeedModel["Feed<br/>data model"]
JsonFeedParser --> FeedParsing
JsonFeedParser --> FeedDateParser
JsonFeedParser --> ArticleModel
JsonFeedParser --> FeedModel
```

**Diagram sources**
- [RssParser.kt:25-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L91)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L46)
- [FeedDateParser.kt:13-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L43)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [Feed.kt:24-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L60)

**Section sources**
- [RssParser.kt:18-24](file://app/src/main/java/com/newsreader/service/RssParser.kt#L18-L24)
- [FeedParsing.kt:9-15](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L9-L15)

## Core Components
- **RssParser**: Entry point for feed ingestion. It fetches content when needed, detects whether the document is JSON or XML, and delegates to the appropriate parser. Its XML path implements an event-driven state machine over `XmlPullParser`.
- **JsonFeedParser**: Parses JSON Feed documents using kotlinx.serialization. It produces the same normalized output as the XML path.
- **FeedParsing**: Defines the shared `ParseResult`, hard bounds for memory safety, and value normalization helpers such as text sanitization, URL resolution, duration parsing, and YouTube link generation.
- **FeedDateParser**: Converts various RFC and ISO date formats into epoch milliseconds, tolerating malformed weekdays and legacy time zones.
- **Article and Feed**: Room entities representing parsed items and feed metadata.

Key responsibilities:
- Dialect detection (RSS/Atom/RDF vs JSON Feed).
- Streaming XML parsing without loading entire DOM trees.
- Safe mapping of multiple feed vocabularies into one internal structure.
- Bounded storage and safe URL/date handling.

**Section sources**
- [RssParser.kt:25-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L114)
- [JsonFeedParser.kt:19-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L19-L65)
- [FeedParsing.kt:16-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L46)
- [FeedDateParser.kt:13-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L43)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [Feed.kt:24-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L60)

## Architecture Overview
The parser follows a layered approach:

1. **Transport layer**: A fetcher retrieves bytes and HTTP metadata.
2. **Dialect router**: Decides between JSON Feed and XML based on declared content type and body inspection.
3. **Format-specific parsers**:
   - XML: `RssParser.parseRssStream` walks events from `XmlPullParser`.
   - JSON: `JsonFeedParser.parse` decodes envelope and items.
4. **Normalization layer**: Shared utilities sanitize text, resolve URLs, parse dates, and enforce size limits.
5. **Domain model layer**: Produces `Feed` and `Article` objects ready for persistence.

```mermaid
sequenceDiagram
participant Caller as "Sync caller"
participant RssParser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Router as "parseDocument"
participant XmlPath as "parseRssStream"
participant JsonPath as "JsonFeedParser"
participant Model as "Article/Feed"
Caller->>RssParser : "parseFeed(url, feedId)"
RssParser->>Fetcher : "fetchFeed(url, validators)"
Fetcher-->>RssParser : "response(bytes, contentType, status)"
RssParser->>Router : "parseDocument(bytes, charset, now, url, id, declaredJson)"
alt "JSON Feed"
Router->>JsonPath : "parse(bytes, url, id, now)"
JsonPath-->>Router : "ParseResult(feed, articles)"
else "XML"
Router->>XmlPath : "parseRssStream(inputStream, url, id, charset)"
XmlPath->>XmlPath : "XmlPullParser event loop"
XmlPath-->>Router : "Pair(Feed?, List<Article>)"
end
Router-->>RssParser : "ParseResult"
RssParser-->>Caller : "Pair(Feed?, List<Article>)"
```

**Diagram sources**
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)

## Detailed Component Analysis

### XML Parsing Strategy Using XmlPullParser
The XML parser is streaming and event-driven:
- A single `XmlPullParserFactory` creates a non-namespace-aware parser.
- The main loop reads events until `END_DOCUMENT`.
- On `START_TAG`, known elements update either the current item map or feed-level fields.
- On `END_TAG`, completed items are converted into `Article` objects.
- Feed metadata is reconstructed after the loop if a channel title exists.

Important behaviors:
- Ownership of `title` and `description` is decided by nesting rather than emptiness checks, preventing accidental promotion of item values to feed values.
- Multiple element names map to the same logical field to support RSS, Atom, and common extensions.
- Enclosures and media elements are mapped to article attachment fields.
- Malformed documents are caught and returned as a failure result instead of propagating exceptions.

```mermaid
flowchart TD
Start(["Start parseRssStream"]) --> CreateParser["Create XmlPullParser<br/>set input stream and charset"]
CreateParser --> Loop{"eventType != END_DOCUMENT?"}
Loop --> |Yes| CheckTag{"START_TAG?"}
CheckTag --> |Yes| HandleStart["Handle element:<br/>title/description/link/published/<br/>author/guid/content/enclosure/media"]
HandleStart --> NextEvent["parser.next()"]
CheckTag --> |No| CheckEnd{"END_TAG?"}
CheckEnd --> |Yes| FinalizeItem["Finalize item and convert to Article"]
FinalizeItem --> NextEvent
CheckEnd --> |No| NextEvent
NextEvent --> Loop
Loop --> |No| BuildFeed["Build Feed if title present"]
BuildFeed --> Return(["Return Pair(Feed?, List<Article>)"])
```

**Diagram sources**
- [RssParser.kt:123-271](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L271)

**Section sources**
- [RssParser.kt:123-271](file://app/src/main/java/com/newsreader/service/RssParser.kt#L123-L271)

### State Machine Architecture for Different Feed Formats
Although namespaces are disabled, the parser handles multiple feed formats by mapping several element names to the same semantic field:

| Logical Field | XML Elements Handled | Notes |
|---|---|---|
| Title | `title` | Used for both feed and item depending on nesting |
| Description | `description` | Feed-level unless inside an item |
| Summary | `summary` | Treated as item description fallback |
| Link | `link` | Supports `<link href="...">` with `rel` attributes |
| Publication Date | `pubdate`, `published`, `updated` | Normalized through `FeedDateParser` |
| Author | `author`, `dc:creator`, `name` | Atom author may wrap name |
| Identifier | `guid`, `id` | Blank GUID falls back to link or title+date |
| Content | `content`, `content:encoded` | HTML body for reading |
| Enclosure | `enclosure`, `<link rel="enclosure">` | URL and MIME type |
| Media | `media:thumbnail`, `media:content` | Image and enclosure hints |
| Item Boundary | `item`, `entry` | Marks start/end of an article |

This approach allows RSS 2.0, Atom, and many RDF variants to be processed through the same code path.

```mermaid
classDiagram
class RssParser {
+parseFeed(url, feedId)
+parseRss(bytes, charset, nowMillis)
+parseRssUtf8(bytes, nowMillis)
-parseRssStream(inputStream, url, feedId, charset)
-convertMapToArticle(item, feedId, feedUrl)
}
class ParseResult {
+success : Boolean
+feed : Feed?
+articles : Article[]
+failure()
+of(feed, articles)
}
class Feed {
+id : Long
+name : String
+url : String
+description : String
+etag : String?
+lastModified : String?
}
class Article {
+feedId : Long
+title : String
+link : String
+description : String
+content : String
+pubDate : Long
+author : String
+imageUrl : String
+guid : String
+enclosureUrl : String
+enclosureType : String
+externalUrl : String?
+mediaDurationMillis : Long
}
RssParser --> ParseResult : "produces"
ParseResult --> Feed : "contains"
ParseResult --> Article : "contains"
```

**Diagram sources**
- [RssParser.kt:25-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L25-L114)
- [FeedParsing.kt:16-32](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L16-L32)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [Feed.kt:24-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L24-L60)

**Section sources**
- [RssParser.kt:142-249](file://app/src/main/java/com/newsreader/service/RssParser.kt#L142-L249)
- [RssParser.kt:280-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L309)

### Element Mapping Logic
Element mapping is centralized in the `START_TAG` branch:
- Text fields use `nextText()` and trim whitespace.
- Attribute-based links handle `href` and `rel`, including enclosure detection.
- Fallbacks ensure robustness:
  - `summary` fills missing item descriptions.
  - `updated` fills missing publication dates.
  - `name` fills missing Atom author names.
  - `id` fills missing GUIDs.
  - `media:content` selects image or enclosure based on MIME type.

After each `item` or `entry`, the temporary map is converted into an `Article`:
- Title is sanitized and bounded.
- Links and images are resolved against the feed URL.
- Description becomes content when no explicit content is present.
- GUID fallback preserves uniqueness for sync updates.
- Duration is parsed from media metadata.

```mermaid
flowchart TD
Start(["START_TAG handler"]) --> Title["title"]
Title --> Ownership["Decide ownership by nesting"]
Ownership --> Description["description"]
Description --> Summary["summary fallback"]
Summary --> Link["link with href/rel"]
Link --> Dates["pubdate/published/updated"]
Dates --> Author["author/dc:creator/name"]
Author --> Guid["guid/id"]
Guid --> Content["content/content:encoded"]
Content --> Enclosure["enclosure/link rel=enclosure"]
Enclosure --> Media["media:thumbnail/media:content"]
Media --> ItemBoundary["item/entry boundary"]
ItemBoundary --> Convert["convertMapToArticle"]
```

**Diagram sources**
- [RssParser.kt:142-249](file://app/src/main/java/com/newsreader/service/RssParser.kt#L142-L249)
- [RssParser.kt:280-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L309)

**Section sources**
- [RssParser.kt:142-249](file://app/src/main/java/com/newsreader/service/RssParser.kt#L142-L249)
- [RssParser.kt:280-309](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L309)

### Namespace Processing and Attribute Extraction
- Namespaces are disabled (`isNamespaceAware = false`).
- Qualified names like `dc:creator`, `content:encoded`, `media:thumbnail`, and `media:content` are matched directly by their full tag names.
- Attributes are read using `getAttributeValue(null, attributeName)`, which works because namespace processing is disabled.
- This simplifies parsing at the cost of not validating strict namespace semantics; it is acceptable because the goal is resilient ingestion of real-world feeds.

Security implications:
- Disabling namespaces avoids expensive namespace resolution but means the parser trusts element names from untrusted feeds.
- All user-visible strings are sanitized through shared utilities before storage.
- URLs are validated to allow only absolute `http` or `https` targets.

**Section sources**
- [RssParser.kt:129-132](file://app/src/main/java/com/newsreader/service/RssParser.kt#L129-L132)
- [RssParser.kt:169-183](file://app/src/main/java/com/newsreader/service/RssParser.kt#L169-L183)
- [RssParser.kt:194-244](file://app/src/main/java/com/newsreader/service/RssParser.kt#L194-L244)
- [FeedParsing.kt:70-96](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L70-L96)

### Handling Various XML Structures
The parser accommodates common structural variations:
- RSS 2.0: `<rss><channel><item>...</item></channel></rss>`
- Atom: `<feed><entry>...</entry></feed>`
- RDF: Many RDF feeds reuse RSS-like structures; the shared element mapping covers typical cases.
- Mixed enclosures: Both `<enclosure>` and `<link rel="enclosure">` are supported.
- Media extensions: Thumbnails and content URIs are mapped to image or enclosure fields.
- Missing fields: Fallbacks prevent empty titles, blank GUIDs, and absent dates from breaking ingestion.

Examples covered by tests:
- Valid RSS feed with multiple items.
- Blank GUID treated as absent so distinct items remain distinct.
- Blank GUID with blank link falling back to title and date.
- Present GUID used verbatim.
- Channel versus item ownership decided by nesting.
- Channel title not stolen from the first item.

**Section sources**
- [RssParserTest.kt:47-101](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L47-L101)
- [RssParserTest.kt:109-155](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L109-L155)
- [RssParserTest.kt:118-135](file://app/src/androidTest/java/com/newsreader/service/RssParserTest.kt#L118-L135)

### JSON Feed Coordination
Although this document focuses on XML, the XML parser is part of a unified system:
- `parseDocument` chooses JSON or XML once per document.
- JSON detection considers declared content type and the first non-whitespace byte.
- JSON Feed parsing produces the same `ParseResult` shape, allowing callers to treat all dialects uniformly.

```mermaid
flowchart TD
Bytes["Feed bytes"] --> Declared["Declared content type"]
Bytes --> BodyCheck["First non-space byte"]
Declared --> Decide{"JSON?"}
BodyCheck --> Decide
Decide --> |Yes| JsonParser["JsonFeedParser.parse"]
Decide --> |No| XmlParser["RssParser.parseRss"]
JsonParser --> Result["ParseResult"]
XmlParser --> Result
```

**Diagram sources**
- [RssParser.kt:78-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L78-L91)
- [JsonFeedParser.kt:211-225](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L211-L225)

**Section sources**
- [RssParser.kt:73-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L73-L91)
- [JsonFeedParser.kt:27-65](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L27-L65)
- [JsonFeedParser.kt:211-225](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L211-L225)

## Dependency Analysis
The parser depends on:
- Android XML Pull API via `org.xmlpull.v1.XmlPullParser`.
- Jsoup for HTML-to-text sanitization.
- Kotlinx serialization for JSON Feed decoding.
- Java time APIs for date parsing.
- Application models `Article` and `Feed`.
- Shared utilities in `FeedParsing` and `FeedDateParser`.

```mermaid
graph LR
RssParser["RssParser"] --> XmlPull["XmlPullParser"]
RssParser --> FeedParsing["FeedParsing"]
RssParser --> FeedDateParser["FeedDateParser"]
RssParser --> Article["Article"]
RssParser --> Feed["Feed"]
JsonFeedParser["JsonFeedParser"] --> FeedParsing
JsonFeedParser --> FeedDateParser
JsonFeedParser --> Article
JsonFeedParser --> Feed
FeedParsing --> Jsoup["Jsoup"]
FeedDateParser --> JavaTime["java.time"]
```

**Diagram sources**
- [RssParser.kt:1-16](file://app/src/main/java/com/newsreader/service/RssParser.kt#L1-L16)
- [JsonFeedParser.kt:1-8](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L8)
- [FeedParsing.kt:1-8](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L8)
- [FeedDateParser.kt:1-11](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L11)

**Section sources**
- [RssParser.kt:1-16](file://app/src/main/java/com/newsreader/service/RssParser.kt#L1-L16)
- [JsonFeedParser.kt:1-8](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L1-L8)
- [FeedParsing.kt:1-8](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L1-L8)
- [FeedDateParser.kt:1-11](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L11)

## Performance Considerations
- **Streaming XML parsing**: `XmlPullParser` processes events sequentially, avoiding DOM construction.
- **Bounded article count**: `ParseResult.of` caps articles per feed to prevent runaway documents.
- **Bounded text fields**: Titles and authors are sanitized and truncated to fixed limits.
- **Single-pass conversion**: Items are converted immediately after their closing tag, minimizing retained state.
- **Charset handling**: Charset is derived from response headers with a UTF-8 fallback.
- **Date parsing tolerance**: Invalid or extreme dates become zero or null rather than failing the whole feed.

Optimization opportunities:
- Consider enabling namespace awareness only when required by specific feeds.
- Cache reusable formatters or regex patterns where safe.
- Profile large feeds to confirm that the 500-article cap aligns with expected publisher behavior.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Malformed XML
Symptoms:
- No feed record and no articles.
- Sync logs indicate a parsing error.

Behavior:
- Malformed documents return `ParseResult.failure()`.
- Exceptions during XML parsing are caught and converted into a failure result.

Recommended actions:
- Inspect the raw feed bytes.
- Validate XML well-formedness externally.
- Check whether the feed is actually JSON mislabeled as XML.

**Section sources**
- [RssParser.kt:108-114](file://app/src/main/java/com/newsreader/service/RssParser.kt#L108-L114)

### Blank GUID Collapsing Articles
Symptoms:
- Two different articles appear as one row.
- Sync updates overwrite previous items.

Cause:
- A blank or whitespace-only `<guid>` is treated as absent.
- The parser falls back to the link, then to title plus publication date.

Resolution:
- Ensure publishers emit stable GUIDs.
- Verify test coverage for blank GUID behavior.

**Section sources**
- [RssParser.kt:289-291](file://app/src/main/java/com/newsreader/service/RssParser.kt#L289-L291)
- [RssParserTest.kt:47-85](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L47-L85)

### Channel Description Absorbing Item Description
Symptoms:
- Feed description contains item body text.
- Article description is empty.

Cause:
- Older logic could assign the first `description` to the feed even when it belonged to an item.

Resolution:
- Ownership is now determined by nesting: item `description` is stored in the item map, not promoted to feed metadata.

**Section sources**
- [RssParserTest.kt:103-136](file://app/src/test/java/com/newsreader/service/RssParserTest.kt#L103-L136)
- [RssParser.kt:144-165](file://app/src/main/java/com/newsreader/service/RssParser.kt#L144-L165)

### Date Parsing Failures
Symptoms:
- Articles have zero publication time.
- Some feeds show undated entries.

Behavior:
- Invalid, missing, or out-of-range dates become zero or null.
- Legacy zone names and missing weekdays are tolerated.

Recommended actions:
- Normalize feed dates upstream when possible.
- Use `FeedDateParser` tests as reference for supported formats.

**Section sources**
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)
- [FeedDateParserTest.kt:11-36](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L11-L36)
- [FeedDateParserTest.kt:119-135](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L119-L135)

### Security Considerations for External XML Content
- Sanitize titles and authors to remove markup and limit length.
- Resolve URLs against the feed base and accept only absolute `http` or `https` addresses.
- Drop invalid or unsafe references rather than storing them.
- Cap article count and text sizes to prevent memory exhaustion.
- Treat malformed documents as failures instead of crashing the sync process.

**Section sources**
- [FeedParsing.kt:34-46](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L34-L46)
- [FeedParsing.kt:70-96](file://app/src/main/java/com/newsreader/service/FeedParsing.kt#L70-L96)
- [RssParser.kt:67-70](file://app/src/main/java/com/newsreader/service/RssParser.kt#L67-L70)

### Error Recovery Mechanisms
- Network errors are logged and rethrown as IO exceptions.
- Non-network parsing exceptions are logged and converted into empty results.
- Individual malformed items are dropped while preserving valid siblings.
- Expired JSON Feeds are accepted as well-formed documents with no items.

**Section sources**
- [RssParser.kt:62-70](file://app/src/main/java/com/newsreader/service/RssParser.kt#L62-L70)
- [JsonFeedParser.kt:49-53](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt#L49-L53)

## Conclusion
The RSS/Atom parser implements a pragmatic, resilient ingestion pipeline:
- It uses streaming XML parsing to handle RSS 2.0, Atom, and common RDF structures.
- It normalizes diverse feed vocabularies into a single internal model.
- It coordinates with JSON Feed parsing through a unified result type.
- It enforces memory and security boundaries through shared utilities.
- It prioritizes recovery: malformed documents fail safely, bad items are dropped, and invalid dates become zero rather than breaking ingestion.

For maintainers, the most important areas to watch are:
- Element mapping rules for new feed extensions.
- URL and text sanitization policies.
- Date format support.
- Bounds enforced by `FeedLimits`.

[No sources needed since this section summarizes without analyzing specific files]