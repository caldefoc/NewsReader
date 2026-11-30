# Date Parsing Utilities

<cite>
**Referenced Files in This Document**
- [FeedDateParser.kt](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt)
- [FeedDateParserTest.kt](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [RssParserTest.kt](file://app/src/androidTest/java/com/newsreader/service/RssParserTest.kt)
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
This document explains the date parsing utilities used across RSS, Atom, and JSON feed formats in the project. The central component is a dedicated date parser that converts feed date strings into epoch milliseconds. It supports:

- ISO 8601 dates with or without timezone offsets
- RFC 822 / RFC 1123-style publication dates
- Legacy timezone abbreviations such as `EST`, `PDT`, `GMT`, and `Z`
- Invalid, blank, or out-of-range dates, which are handled safely without crashing the feed sync

The output is always either a valid epoch-millisecond timestamp or a safe sentinel value when the date cannot be parsed.

## Project Structure
The date parsing logic lives under the service layer and is consumed by the feed parsers. The relevant files are:

| File | Responsibility |
|---|---|
| `FeedDateParser.kt` | Core date format detection, normalization, timezone handling, and conversion to epoch milliseconds |
| `RssParser.kt` | XML-based RSS/Atom parsing; uses `FeedDateParser` for article publication dates |
| `Article.kt` | Data model storing `pubDate` as epoch milliseconds |
| `FeedDateParserTest.kt` | Unit tests covering supported formats, invalid inputs, timezone behavior, and overflow safety |
| `RssParserTest.kt` | Integration-level tests verifying RSS date parsing through the full XML pipeline |

```mermaid
graph TB
RssParser["RssParser<br/>XML feed parsing"] --> FeedDateParser["FeedDateParser<br/>Date parsing utility"]
JsonFeedParser["JsonFeedParser<br/>JSON feed parsing"] --> FeedDateParser
ArticleModel["Article<br/>pubDate = epoch millis"] --> RssParser
Tests["Tests<br/>FeedDateParserTest, RssParserTest"] --> RssParser
Tests --> FeedDateParser
```

**Diagram sources**
- [RssParser.kt:280-308](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L308)
- [FeedDateParser.kt:13-100](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L100)
- [Article.kt:27-35](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L35)

**Section sources**
- [FeedDateParser.kt:1-100](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L1-L100)
- [RssParser.kt:186-287](file://app/src/main/java/com/newsreader/service/RssParser.kt#L186-L287)
- [Article.kt:27-35](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L35)

## Core Components
The primary entry point for date parsing is `FeedDateParser.parseToEpochMillis`. It accepts an optional string and returns either:

- A non-negative epoch-millisecond timestamp if the date can be parsed
- `null` if the input is blank, malformed, or represents an instant outside the usable millisecond range
- A fallback sentinel value (`0L`) at the caller level when no date is available

Supported behaviors include:

- **ISO 8601 offset-aware parsing**: e.g., `2024-06-15T08:30:00Z` or `2024-06-15T08:30:00+05:30`
- **ISO 8601 local parsing**: e.g., `2024-01-01T12:00:00`; interpreted deterministically as UTC
- **RFC 822 / RFC 1123 parsing**: e.g., `Mon, 01 Jan 2024 12:00:00 +0000` or `Tue, 03 Nov 2026 18:25 +0000`
- **Leading weekday tolerance**: a leading weekday token is stripped before parsing so stale or misspelled weekdays do not invalidate otherwise correct dates
- **Legacy timezone abbreviation support**: `UT`, `UTC`, `GMT`, `Z`, `EST`, `EDT`, `CST`, `CDT`, `MST`, `MDT`, `PST`, `PDT`
- **Overflow-safe conversion**: far-future or extremely large years produce `null` instead of throwing exceptions

**Section sources**
- [FeedDateParser.kt:13-43](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L13-L43)
- [FeedDateParserTest.kt:11-125](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L11-L125)

## Architecture Overview
The date parsing flow integrates into the feed parsing pipeline. For RSS/Atom feeds, the XML parser extracts raw date strings from `<pubDate>`, `<published>`, or `<updated>` elements and delegates them to `FeedDateParser`. If parsing succeeds, the result becomes the article’s `pubDate`. If it fails, the article receives a zero-value date.

```mermaid
sequenceDiagram
participant Xml as "RSS XML Stream"
participant Parser as "RssParser"
participant Model as "Article"
participant DateParser as "FeedDateParser"
Xml->>Parser : pubDate / published / updated text
Parser->>DateParser : parseToEpochMillis(dateString)
alt ISO 8601 matches
DateParser-->>Parser : epoch milliseconds
else RFC 822 / 1123 matches
DateParser-->>Parser : epoch milliseconds
else No match or invalid
DateParser-->>Parser : null
end
Parser->>Model : pubDate = parsed or 0L
```

**Diagram sources**
- [RssParser.kt:186-192](file://app/src/main/java/com/newsreader/service/RssParser.kt#L186-L192)
- [RssParser.kt:280-308](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L308)
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)

**Section sources**
- [RssParser.kt:186-192](file://app/src/main/java/com/newsreader/service/RssParser.kt#L186-L192)
- [RssParser.kt:280-308](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L308)

## Detailed Component Analysis

### FeedDateParser: Format Detection Algorithm
`FeedDateParser.parseToEpochMillis` implements a two-stage detection strategy:

1. **Trim and validate input**: blank or empty strings return `null`.
2. **Try ISO 8601 first**:
   - Attempt offset-aware ISO parsing.
   - If that fails, attempt local ISO parsing and treat it as UTC.
3. **Try RFC 822 / RFC 1123 second**:
   - Strip a leading weekday token.
   - Replace legacy timezone abbreviations with numeric offsets.
   - Try multiple RFC patterns.

```mermaid
flowchart TD
Start(["parseToEpochMillis"]) --> Trim["Trim and check empty"]
Trim --> Empty{"Empty or null?"}
Empty --> |Yes| ReturnNull["Return null"]
Empty --> |No| IsoOffset["Try ISO offset formatter"]
IsoOffset --> IsoLocal["Try ISO local formatter as UTC"]
IsoLocal --> IsoResult{"Parsed?"}
IsoResult --> |Yes| ToEpoch["Convert to epoch milliseconds"]
IsoResult --> |No| RfcNormalize["Strip leading weekday<br/>Replace legacy timezone"]
RfcNormalize --> RfcPatterns["Try RFC 822/1123 patterns"]
RfcPatterns --> RfcResult{"Parsed?"}
RfcResult --> |Yes| ToEpoch
RfcResult --> |No| ReturnNull
ToEpoch --> OverflowCheck{"Within Long range?"}
OverflowCheck --> |Yes| ReturnEpoch["Return epoch milliseconds"]
OverflowCheck --> |No| ReturnNull
```

**Diagram sources**
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)
- [FeedDateParser.kt:91-99](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L91-L99)

**Section sources**
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)
- [FeedDateParser.kt:91-99](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L91-L99)

### Timezone Handling and Normalization
Timezone handling has two layers:

1. **ISO 8601 timezones**:
   - Offset-aware ISO strings are parsed directly using the standard offset formatter.
   - Local ISO strings without an offset are treated as UTC, not the device’s default timezone.

2. **RFC-style timezones**:
   - Leading weekday tokens are removed before parsing.
   - Legacy timezone names are replaced with numeric offsets.
   - Supported legacy names include `UT`, `UTC`, `GMT`, `Z`, and North American zones such as `EST`, `EDT`, `CST`, `CDT`, `MST`, `MDT`, `PST`, `PDT`.

```mermaid
flowchart TD
Input["RFC-style date string"] --> StripWeekday["Strip leading weekday"]
StripWeekday --> FindZone["Find last space and extract zone name"]
FindZone --> ZoneKnown{"Known legacy zone?"}
ZoneKnown --> |No| KeepOriginal["Keep original suffix"]
ZoneKnown --> |Yes| MapOffset["Map to fixed ZoneOffset"]
MapOffset --> NumericOffset["Format as numeric offset"]
NumericOffset --> Rebuild["Rebuild string with numeric offset"]
KeepOriginal --> Parse["Parse with RFC formatter"]
Rebuild --> Parse
Parse --> Result["OffsetDateTime or failure"]
```

**Diagram sources**
- [FeedDateParser.kt:20-38](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L20-L38)
- [FeedDateParser.kt:59-82](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L59-L82)

**Section sources**
- [FeedDateParser.kt:20-38](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L20-L38)
- [FeedDateParser.kt:59-82](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L59-L82)

### Conversion to Epoch Milliseconds
After successful parsing, the date is converted to epoch milliseconds. There is explicit overflow protection:

- If the resulting instant cannot fit into a signed 64-bit millisecond value, the conversion returns `null`.
- This prevents extreme future dates from corrupting feed processing.

At the RSS parsing boundary, `null` is converted to `0L`, which acts as an “undated” sentinel.

```mermaid
classDiagram
class FeedDateParser {
+parseToEpochMillis(dateString) Long?
-parseIso8601(value) Long?
-parseRfc(value) Long?
-replaceLegacyZoneWithOffset(value) String
-rfcFormatter(pattern) DateTimeFormatter
}
class Instant {
+toEpochMilli() long
}
class RssParser {
+convertMapToArticle(item, feedId, feedUrl) Article?
}
class Article {
+Long pubDate
}
FeedDateParser --> Instant : "converts parsed date"
RssParser --> FeedDateParser : "uses for pubDate"
RssParser --> Article : "creates with pubDate"
```

**Diagram sources**
- [FeedDateParser.kt:40-99](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L99)
- [RssParser.kt:280-308](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L308)
- [Article.kt:27-35](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L35)

**Section sources**
- [FeedDateParser.kt:91-99](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L91-L99)
- [RssParser.kt:280-308](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L308)
- [Article.kt:27-35](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L35)

### Supported Date Formats and Examples
The following examples describe how different date strings are handled. They are based on the implementation and test cases rather than code snippets.

| Input Example | Expected Behavior | Notes |
|---|---|---|
| `Mon, 01 Jan 2024 12:00:00 +0000` | Parsed as RFC 1123 with seconds and numeric offset | Exact epoch milliseconds expected |
| `Tue, 03 Nov 2026 18:25 +0000` | Parsed as RFC 822 without seconds | Exact epoch milliseconds expected |
| `01 Jan 2024 12:00:00 +0000` | Parsed without leading weekday | Weekday stripping is tolerant |
| `Mon, 03 Nov 2026 18:25:45 +0000` where Monday is wrong | Still parsed correctly | Wrong weekday does not fail parsing |
| `Tue, 03 Nov 2026 18:25:45 -0500` | Parsed with negative offset | Offset applied correctly |
| `Tue, 03 Nov 2026 18:25:45 EST` | Parsed using historical fixed offset `-05:00` | Legacy zone mapped to numeric offset |
| `2024-06-15T08:30:00Z` | Parsed as ISO 8601 UTC | Exact epoch milliseconds expected |
| `2024-06-15T08:30:00+05:30` | Parsed as ISO 8601 with positive offset | Offset applied correctly |
| `2024-06-15T08:30:00.123Z` | Fractional seconds preserved | Millisecond precision retained |
| `2024-01-01T12:00:00` | Treated as UTC even if system timezone differs | Local ISO defaults to UTC |
| `not-a-date` | Returns `null` from parser, `0L` at RSS boundary | Undated sentinel used |
| `2024-02-30T10:15:00Z` | Returns `null` | Invalid calendar date rejected |
| Far-future year like `+999999999-06-15T08:30:00Z` | Returns `null` | Overflow-safe; avoids breaking feed sync |

**Section sources**
- [FeedDateParserTest.kt:11-125](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L11-L125)
- [RssParserTest.kt:189-218](file://app/src/androidTest/java/com/newsreader/service/RssParserTest.kt#L189-L218)

### Invalid Dates and Error Handling
Invalid dates are handled gracefully:

- Blank or whitespace-only strings return `null`.
- Malformed date strings return `null`.
- Invalid calendar dates such as February 30 return `null`.
- Unknown legacy timezone names return the original string unchanged, allowing later parsing attempts to fail safely.
- Extremely large years cause epoch conversion to return `null` instead of throwing arithmetic exceptions.

At the RSS parsing layer, `null` becomes `0L`, ensuring articles remain present even when their publication date cannot be determined.

```mermaid
flowchart TD
Input["Raw date string"] --> Validate["Trim and validate"]
Validate --> Valid{"Valid date string?"}
Valid --> |No| NullResult["Return null"]
Valid --> |Yes| Parse["Attempt ISO then RFC parsing"]
Parse --> Parsed{"Parsed successfully?"}
Parsed --> |No| NullResult
Parsed --> |Yes| Convert["Convert to epoch milliseconds"]
Convert --> Range{"Within Long range?"}
Range --> |No| NullResult
Range --> |Yes| Success["Return epoch milliseconds"]
```

**Diagram sources**
- [FeedDateParser.kt:40-69](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L40-L69)
- [FeedDateParser.kt:91-99](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L91-L99)

**Section sources**
- [FeedDateParserTest.kt:109-125](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L109-L125)
- [RssParser.kt:286-287](file://app/src/main/java/com/newsreader/service/RssParser.kt#L286-L287)

## Dependency Analysis
`FeedDateParser` depends only on Java time APIs and regular expressions. It is stateless and thread-safe because it uses immutable formatters and pure functions.

`RssParser` consumes `FeedDateParser` during article construction. The `Article` model stores `pubDate` as epoch milliseconds, which is indexed in the database for efficient sorting and filtering.

```mermaid
graph LR
JavaTime["java.time API"] --> FeedDateParser
Regex["Regular Expressions"] --> FeedDateParser
FeedDateParser --> RssParser
RssParser --> Article
```

**Diagram sources**
- [FeedDateParser.kt:3-11](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L3-L11)
- [RssParser.kt:280-308](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L308)
- [Article.kt:27-35](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L35)

**Section sources**
- [FeedDateParser.kt:3-11](file://app/src/main/java/com/newsreader/service/FeedDateParser.kt#L3-L11)
- [RssParser.kt:280-308](file://app/src/main/java/com/newsreader/service/RssParser.kt#L280-L308)
- [Article.kt:27-35](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L35)

## Performance Considerations
The current design is optimized for correctness and robustness. For bulk date parsing operations, consider the following:

1. **Reuse formatters**: Formatters are already defined as static constants inside the object, avoiding repeated creation overhead.
2. **Avoid unnecessary allocations**: The parser trims once and reuses normalized strings only within RFC parsing.
3. **Short-circuit parsing**: ISO parsing is attempted first; RFC parsing runs only when ISO fails.
4. **Bulk parsing optimization ideas**:
   - Precompute and cache common legacy timezone mappings if additional abbreviations are added.
   - Batch-parse dates in background workers to avoid blocking UI threads.
   - Avoid repeated regex compilation by keeping the leading-weekday pattern as a compiled constant, which is already done.
   - When parsing very large feeds, prefer streaming XML parsing and process items incrementally, which the existing RSS parser already does.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Date parses to `0L` in articles | Raw date string was blank, malformed, or unsupported | Check the feed source; ensure `<pubDate>`, `<published>`, or `<updated>` contains a valid ISO or RFC date |
| System timezone affects parsing unexpectedly | Using local ISO date without offset | Use offset-aware ISO dates or rely on the parser’s UTC interpretation of local ISO dates |
| Legacy timezone abbreviation ignored | Abbreviation not in the supported map | Add the abbreviation to the legacy timezone map if required |
| Feed sync fails on extreme dates | Far-future or invalid year causing overflow | Ensure publishers use reasonable years; the parser already returns `null` instead of crashing |
| Wrong weekday causes unexpected behavior | Feeds sometimes emit stale weekdays | The parser strips leading weekdays, so this should not affect parsing |

**Section sources**
- [FeedDateParserTest.kt:109-125](file://app/src/test/java/com/newsreader/service/FeedDateParserTest.kt#L109-L125)
- [RssParserTest.kt:189-218](file://app/src/androidTest/java/com/newsreader/service/RssParserTest.kt#L189-L218)

## Conclusion
The date parsing utilities provide a robust, deterministic way to convert feed date strings into epoch milliseconds. They prioritize correctness by supporting ISO 8601 and RFC 822/1123 formats, normalizing legacy timezones, tolerating decorative weekdays, and safely handling invalid or out-of-range dates. The integration with `RssParser` ensures that articles retain meaningful timestamps when possible and fall back to a safe undated sentinel otherwise. For bulk operations, the existing design is already efficient, but additional batching and caching strategies can further improve performance when processing large feeds.

[No sources needed since this section summarizes without analyzing specific files]