# Readability Extractor

<cite>
**Referenced Files in This Document**
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [ReadabilityExtractorTest.kt](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt)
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
This document explains the readability extraction algorithm used by the NewsReader application to turn a full HTML article page into a clean, safe, and mobile-friendly reading view. It covers how the system identifies main content, removes navigation and boilerplate, extracts title and byline information, normalizes and sanitizes the resulting HTML, and renders it for mobile display. It also documents performance safeguards, fallback behavior, and caching through persisted reader content.

The implementation is intentionally conservative: it does not implement a complex machine-learning-based scoring model. Instead, it uses semantic selectors, text-length heuristics, explicit boilerplate removal, and strict allowlist-based sanitization to produce readable output while preventing unsafe markup or oversized payloads from reaching the UI.

## Project Structure
The readability pipeline spans three main areas:

- Extraction logic: `ReadabilityExtractor` selects the article root, strips non-content elements, and returns a structured result containing title, byline, and sanitized HTML.
- Sanitization and URL handling: `HtmlSanitizer` applies a strict tag/attribute allowlist, resolves relative URLs safely, rejects dangerous inputs, and bounds output size.
- UI integration: `ArticleDetailActivity` fetches full article content, runs extraction, persists only the sanitized result, falls back to summary/description when needed, and wraps the final HTML for mobile rendering.

```mermaid
graph TB
UI["ArticleDetailActivity<br/>Fetches full content and renders"] --> EXTRACT["ReadabilityExtractor<br/>Selects article root and metadata"]
EXTRACT --> SANITIZE["HtmlSanitizer<br/>Allowlist, URL resolution, size limits"]
SANITIZE --> STORE["Persisted ReaderContent<br/>Cached sanitized HTML"]
STORE --> UI
SANITIZE --> UI
```

**Diagram sources**
- [ArticleDetailActivity.kt:285-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ReadabilityExtractor.kt:1-95](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L95)
- [HtmlSanitizer.kt:1-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L115)
- [ArticleDetailActivity.kt:285-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L371)

## Core Components
- `ReadabilityExtractor`: Parses the input HTML, reads metadata before removing boilerplate, selects the most suitable article container using ordered selectors and text length, removes page chrome inside that container, and delegates to the sanitizer.
- `HtmlSanitizer`: Applies a narrow allowlist of structural tags, validates and resolves URLs against the original article link, rejects unsafe characters and oversized values, and produces compact HTML suitable for WebView rendering.
- `ArticleDetailActivity`: Orchestrates fetching full content, running extraction on a background dispatcher, persisting only sanitized results, falling back to feed-provided content, and wrapping the final HTML with mobile-friendly styling.

Key responsibilities:
- Content selection: semantic selectors plus fallback to body.
- Metadata extraction: Open Graph, Twitter meta, heading, and author metadata.
- Boilerplate removal: scripts, styles, forms, media, navigation, and other non-article elements.
- Safety: strict tag/attribute allowlist, URL validation, character checks, and size limits.
- Mobile presentation: viewport meta, responsive image rules, theme-aware colors, and offline image placeholders.

**Section sources**
- [ReadabilityExtractor.kt:22-94](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L94)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [ArticleDetailActivity.kt:285-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L371)

## Architecture Overview
The extraction flow is a linear pipeline with clear safety boundaries:

```mermaid
sequenceDiagram
participant Activity as "ArticleDetailActivity"
participant Parser as "RssParser"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant Repository as "NewsRepository"
participant WebView as "WebView"
Activity->>Parser : Fetch full article HTML
Parser-->>Activity : Full HTML
Activity->>Extractor : extract(fullHTML, article.link)
Extractor->>Extractor : Parse, read metadata, remove boilerplate
Extractor->>Extractor : Select article root
Extractor->>Sanitizer : sanitize(candidateHTML, baseUrl)
Sanitizer-->>Extractor : Safe HTML
Extractor-->>Activity : ReaderDocument(title, byline, html)
Activity->>Repository : Save sanitized ReaderContent
Activity->>WebView : Render wrapped sanitized HTML
```

**Diagram sources**
- [ArticleDetailActivity.kt:285-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

## Detailed Component Analysis

### ReadabilityExtractor
`ReadabilityExtractor` implements a deterministic, selector-driven approach to identifying the main content area. It does not use a weighted scoring function; instead, it evaluates candidate containers by their visible text length after applying a prioritized list of selectors.

Main steps:
1. Input validation: reject blank or excessively large input.
2. Metadata extraction: read title and byline before boilerplate removal because some metadata lives in elements that will be removed later.
3. Global boilerplate removal: strip scripts, styles, forms, media, and other non-article elements.
4. Article root selection: try ordered selectors such as semantic tags and common class/id patterns; pick the match with the longest text content; fall back to body if no meaningful match exists.
5. Root-level boilerplate removal: remove navigation, aside, footer, header, and other chrome inside the selected root.
6. Sanitization: delegate to `HtmlSanitizer` with the base URL so relative resources are resolved safely.
7. Result construction: return a `ReaderDocument` with plain-text title, plain-text byline, and sanitized HTML. If any step yields empty or invalid content, return null so the caller can fall back.

```mermaid
flowchart TD
Start(["extract(html, baseUrl)"]) --> ValidateInput["Validate input size"]
ValidateInput --> |Invalid| ReturnNull["Return null"]
ValidateInput --> |Valid| ParseDoc["Parse HTML document"]
ParseDoc --> ReadMeta["Read title and byline"]
ReadMeta --> RemoveGlobalBoilerplate["Remove global boilerplate"]
RemoveGlobalBoilerplate --> SelectRoot["Select best content root"]
SelectRoot --> |No root| ReturnNull
SelectRoot --> RemoveRootBoilerplate["Remove nav/aside/footer/header etc."]
RemoveRootBoilerplate --> CandidateEmpty{"Candidate empty?"}
CandidateEmpty --> |Yes| ReturnNull
CandidateEmpty --> |No| Sanitize["HtmlSanitizer.sanitize()"]
Sanitize --> EmptySafe{"Safe HTML empty?"}
EmptySafe --> |Yes| ReturnNull
EmptySafe --> |No| BuildResult["Build ReaderDocument"]
BuildResult --> End(["Return ReaderDocument"])
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [ReadabilityExtractor.kt:68-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L68-L93)

Key behaviors validated by tests:
- Prefers semantic article containers and excludes navigation and footer content.
- Strips scripts, styles, frames, and unsafe attributes.
- Resolves relative image URLs against the article base URL.
- Falls back to body when no semantic container exists.
- Returns null when there is nothing readable.

**Section sources**
- [ReadabilityExtractor.kt:22-94](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L94)
- [ReadabilityExtractorTest.kt:13-82](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L13-L82)

### HtmlSanitizer
`HtmlSanitizer` enforces a strict reader-only policy. Its primary goals are safety, predictability, and bounded resource usage.

Core behaviors:
- Allowlist-based cleaning: only structural and presentation-safe tags like paragraphs, headings, lists, tables, images, and links are permitted. Attributes are narrowly allowed.
- Dangerous element removal: scripts, styles, forms, media, SVG, math, base, meta, link, template, noscript, canvas, audio, video, and related elements are removed.
- URL validation and resolution:
  - Only HTTP and HTTPS schemes are accepted.
  - Credentials, opaque URIs, missing hosts, invalid ports, and malformed network authorities are rejected.
  - Relative references are resolved against the original article URL, with special handling for query-only and fragment-only references.
- Size and growth limits:
  - Input HTML is bounded at render time.
  - Each expanded URL is checked against a remaining character budget to prevent uncontrolled output growth.
- Output formatting: pretty printing is disabled to keep the rendered payload compact.

```mermaid
flowchart TD
SStart(["sanitize(html, articleLink)"]) --> SizeCheck{"HTML too large?"}
SizeCheck --> |Yes| LargeFallback["Return large-content fallback"]
SizeCheck --> |No| ParseFragment["Parse body fragment"]
ParseFragment --> RemoveDangerous["Remove dangerous elements"]
RemoveDangerous --> Clean["Apply structural Safelist"]
Clean --> IterateRefs["Iterate href/src attributes"]
IterateRefs --> ResolveRef["Resolve reference safely"]
ResolveRef --> RejectRef{"Resolved valid?"}
RejectRef --> |No| RemoveAttr["Remove attribute"]
RejectRef --> |Yes| CheckGrowth{"Growth exceeds budget?"}
CheckGrowth --> |Yes| LargeFallback
CheckGrowth --> |No| UpdateAttr["Update attribute"]
UpdateAttr --> NextRef{"More refs?"}
NextRef --> |Yes| IterateRefs
NextRef --> |No| CompactOutput["Disable pretty print and return HTML"]
```

**Diagram sources**
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)

Security and normalization highlights:
- The sanitizer never exposes raw user-supplied HTML to the renderer without allowlisting.
- Base URLs are validated before being used for reference resolution.
- Forbidden characters and excessive nesting in decoded values are rejected early.
- Relative URLs are normalized to absolute, secure URLs where possible.

**Section sources**
- [HtmlSanitizer.kt:10-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L115)

### ArticleDetailActivity Integration
`ArticleDetailActivity` coordinates the end-to-end reading experience:

- Fetches full article HTML when requested and not offline.
- Runs extraction on a background dispatcher to avoid blocking the UI thread.
- Persists only the sanitized `ReaderDocument.html`, along with title and byline, so repeated reads do not re-extract or re-sanitize.
- Falls back to feed-provided content fields (`content`, then `description`) when extraction fails.
- Wraps the final HTML with a mobile-friendly template including viewport settings, responsive image rules, theme-aware colors, and offline image placeholders.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant Repo as "Repository"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
User->>Activity : Open article
Activity->>Repo : Load stored reader content
alt Stored reader content available
Repo-->>Activity : Cached sanitized HTML
else No cached reader content
Activity->>Activity : Fetch full content
Activity->>Extractor : Extract readable content
Extractor-->>Activity : ReaderDocument
Activity->>Repo : Save sanitized ReaderContent
end
Activity->>Sanitizer : Sanitize fallback content if needed
Activity->>Activity : Wrap HTML for mobile rendering
Activity-->>User : Display readable article
```

**Diagram sources**
- [ArticleDetailActivity.kt:285-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L328)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)

**Section sources**
- [ArticleDetailActivity.kt:285-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L371)

## Dependency Analysis
The readability subsystem has a small, focused dependency graph:

- `ArticleDetailActivity` depends on both `ReadabilityExtractor` and `HtmlSanitizer`.
- `ReadabilityExtractor` depends on `HtmlSanitizer` for final safety and URL normalization.
- Tests validate extractor behavior and sanitizer behavior separately.

```mermaid
graph LR
Activity["ArticleDetailActivity"] --> Extractor["ReadabilityExtractor"]
Activity --> Sanitizer["HtmlSanitizer"]
Extractor --> Sanitizer
```

**Diagram sources**
- [ArticleDetailActivity.kt:285-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ArticleDetailActivity.kt:285-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L285-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

## Performance Considerations
The implementation includes several safeguards designed for large DOM trees and repeated extractions:

- Input size limits:
  - Extraction rejects input larger than a fixed maximum.
  - Sanitization rejects render-time input larger than a fixed maximum.
- Output growth control:
  - URL expansion is tracked against a remaining character budget; excessive growth triggers a safe fallback.
- Selector strategy:
  - Content root selection uses a short, ordered list of selectors and picks the candidate with the longest text content. This avoids expensive ranking algorithms while still favoring substantial content blocks.
- Boilerplate removal:
  - Two-pass removal reduces noise: first globally, then within the selected root.
- Background processing:
  - Extraction and sanitization run off the UI thread.
- Caching:
  - Only sanitized HTML is persisted. Subsequent reads reuse the cached result, avoiding repeated parsing, extraction, and sanitization.

Optimization opportunities:
- For extremely large pages, consider early termination during DOM traversal once a sufficiently large content block is found.
- Cache parsed Jsoup documents per URL when multiple extractions are expected, though care must be taken to avoid retaining large DOM trees in memory.
- Precompute frequently used selector matches if the same site structure appears repeatedly.
- Monitor memory usage during sanitization of very large fragments and consider streaming or chunked processing if future requirements demand it.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and how the code handles them:

- No readable content found:
  - `ReadabilityExtractor.extract` returns null when the input is blank, contains only boilerplate, or yields an empty candidate after sanitization. The activity then falls back to summary/description or shows an explicit empty state with an open-in-browser option.
- Navigation/sidebar leakage:
  - The extractor removes global boilerplate and root-level chrome. Tests assert that navigation and footer content should not appear in the extracted HTML.
- Unsafe attributes or scripts:
  - The sanitizer removes dangerous elements and allows only a narrow set of attributes. Event handlers, JavaScript URLs, and embedded media are stripped.
- Broken or unsafe URLs:
  - Relative URLs are resolved against the validated article base URL. Invalid, non-HTTP(S), credential-bearing, or malformed URLs are rejected and their attributes removed.
- Oversized content:
  - Both extraction and sanitization enforce maximum sizes. When exceeded, the sanitizer returns a safe fallback message indicating the article is too large to display.

Debugging tips:
- Verify the article’s HTML structure and whether it uses standard semantic tags like `article`, `main`, or common classes such as `.entry-content` or `.post-content`.
- Confirm that the article link passed to extraction is a valid HTTP(S) URL so relative resources can be resolved.
- Inspect the persisted `ReaderContent` to ensure only sanitized HTML is stored.
- Use the provided tests as behavioral examples for expected extraction outcomes.

**Section sources**
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [ArticleDetailActivity.kt:316-405](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L316-L405)
- [ReadabilityExtractorTest.kt:13-82](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L13-L82)

## Conclusion
The NewsReader readability extractor prioritizes safety, simplicity, and reliability over complexity. It identifies main content using semantic selectors and text-length heuristics, removes boilerplate aggressively, extracts plain-text metadata, and sanitizes the result with a strict allowlist and robust URL validation. The UI integrates this pipeline efficiently, caches sanitized output, and provides mobile-friendly rendering with responsive styling and fallback states. For large DOM trees, built-in size limits, background execution, and conservative processing help maintain responsiveness and security.

[No sources needed since this section summarizes without analyzing specific files]