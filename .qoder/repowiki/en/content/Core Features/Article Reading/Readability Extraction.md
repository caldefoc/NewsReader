# Readability Extraction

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
This document explains the readability extraction algorithm used by the application to turn a raw article page into safe, readable content. The extractor removes navigation elements, scripts, styles, ads, and other non-essential markup, then returns a sanitized HTML fragment along with plain-text title and byline metadata. It also documents how this component integrates with full-text feed retrieval and local caching so that expensive parsing is avoided when already extracted content exists.

The implementation focuses on safety, predictability, and graceful fallbacks: if no readable body can be produced, the caller falls back to summary or description fields, and finally to an explicit empty state with a link to open the original page.

## Project Structure
The readability feature lives under the reader service layer and is consumed by the article detail UI.

```mermaid
graph TB
UI["ArticleDetailActivity<br/>UI flow"] --> FEED["RssParser<br/>full-content fetch"]
UI --> EXTRACTOR["ReadabilityExtractor<br/>content selection + boilerplate removal"]
EXTRACTOR --> SANITIZER["HtmlSanitizer<br/>allowlist + URL resolution"]
UI --> DB["Repository / DAO<br/>ReaderContent cache"]
DB --> UI
```

**Diagram sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)
- [ReadabilityExtractor.kt:1-95](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L95)
- [HtmlSanitizer.kt:1-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L115)

## Core Components
- `ReadabilityExtractor`: Parses the input HTML, extracts title and byline, removes global boilerplate, selects the best article root, removes root-level chrome, and delegates final sanitization to `HtmlSanitizer`.
- `HtmlSanitizer`: Applies a strict allowlist for tags and attributes, validates and resolves URLs against the original article URL, and enforces size limits to prevent oversized rendering payloads.
- `ArticleDetailActivity`: Orchestrates full-text fetching, reads cached reader content, invokes the extractor, persists only sanitized output, and renders through a WebView with a consistent theme.

Key responsibilities:
- Input validation and size guards.
- Boilerplate removal before content selection.
- Semantic container detection with fallback to body.
- Safe HTML generation with relative URL resolution.
- Caching of sanitized reader content separate from feed content.

**Section sources**
- [ReadabilityExtractor.kt:7-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L7-L66)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)

## Architecture Overview
The end-to-end flow for reading an article is:

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant Repo as "Repository"
participant Parser as "RssParser"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant Cache as "ReaderContent Store"
User->>Activity : Open article
Activity->>Repo : Get article + feed settings
Activity->>Repo : Try ReaderContent(articleId)
alt Cached reader HTML available
Repo-->>Activity : Sanitized HTML
else No cache and full-text enabled
Activity->>Parser : Fetch full HTML by article link
Parser-->>Activity : Raw HTML
Activity->>Extractor : extract(rawHTML, article.link)
Extractor->>Sanitizer : sanitize(candidate, baseUrl)
Sanitizer-->>Extractor : Safe HTML
Extractor-->>Activity : ReaderDocument(title, byline, html)
Activity->>Repo : Save ReaderContent(sanitized)
Repo-->>Activity : Persisted
end
Activity->>Activity : Fallback chain (reader -> content -> description -> empty state)
Activity->>Activity : Render sanitized HTML in WebView
```

**Diagram sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

## Detailed Component Analysis

### ReadabilityExtractor Algorithm
`ReadabilityExtractor` performs these steps:

1. **Input validation**: Reject blank input and inputs exceeding a maximum character limit.
2. **Parse document**: Use Jsoup to build a DOM.
3. **Extract metadata first**: Title and byline are read before boilerplate removal because some metadata may live in elements removed later.
   - Title priority: Open Graph title, Twitter title, first heading, then `<title>`.
   - Byline priority: Author meta tags, author links, and common author classes.
4. **Remove global boilerplate**: Scripts, styles, frames, forms, media, and other non-article elements are removed globally.
5. **Select content root**:
   - Prefer semantic selectors such as `article`, `main`, role-based containers, and common CMS classes.
   - Choose the candidate with the most text length among matches.
   - Fall back to the document body if it contains meaningful text.
6. **Remove root-level chrome**: Navigation, aside, footer, header, and other chrome inside the selected root are removed.
7. **Candidate validation**: If the resulting inner HTML is blank, return null.
8. **Sanitize**: Delegate to `HtmlSanitizer` with the base URL; if sanitizer output is blank, return null.
9. **Return result**: A `ReaderDocument` containing plain-text title, plain-text byline, and sanitized HTML.

```mermaid
flowchart TD
Start(["extract(html, baseUrl)"]) --> Validate["Validate input size and emptiness"]
Validate --> Parse["Parse HTML with Jsoup"]
Parse --> Metadata["Extract title and byline"]
Metadata --> RemoveGlobal["Remove global boilerplate"]
RemoveGlobal --> SelectRoot["Find best content root"]
SelectRoot --> RootValid{"Root has text?"}
RootValid --> |No| ReturnNull["Return null"]
RootValid --> |Yes| RemoveChrome["Remove root chrome"]
RemoveChrome --> Candidate["Get candidate HTML"]
Candidate --> CandidateValid{"Candidate not blank?"}
CandidateValid --> |No| ReturnNull
CandidateValid --> |Yes| Sanitize["HtmlSanitizer.sanitize()"]
Sanitize --> SanitizedValid{"Safe HTML not blank?"}
SanitizedValid --> |No| ReturnNull
SanitizedValid --> |Yes| BuildDoc["Build ReaderDocument"]
BuildDoc --> End(["Return ReaderDocument"])
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [ReadabilityExtractor.kt:68-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L68-L93)

#### Content Selection Strategy
- Explicit article containers are preferred over generic ones.
- Among matched candidates, the one with the longest text is chosen.
- If no semantic container qualifies, the body is considered as a last resort.

This strategy avoids scoring algorithms based on tag weights or link density; instead, it uses selector precedence plus text-length comparison.

**Section sources**
- [ReadabilityExtractor.kt:28-47](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L28-L47)
- [ReadabilityExtractor.kt:87-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L87-L93)

#### Metadata Extraction
- Title extraction tries structured metadata first, then visible headings, then the page title.
- Byline extraction checks multiple meta and class-based selectors and returns an empty string when none match.

**Section sources**
- [ReadabilityExtractor.kt:68-85](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L68-L85)

#### Fallback Behavior
- If extraction fails at any stage, `extract` returns null.
- The UI handles null by falling back to stored reader content, then feed-provided content, then description, and finally an explicit empty state with a link to the original page.

**Section sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)

### HtmlSanitizer Policy
`HtmlSanitizer` ensures that only safe, minimal markup reaches the renderer:

- **Allowlisted tags**: Paragraphs, headings, lists, tables, emphasis, code, blockquotes, images, and links.
- **Allowed attributes**: Structural identifiers, link destinations, image sources, and table layout attributes.
- **Script and form removal**: All interactive and potentially dangerous elements are stripped.
- **URL validation and resolution**:
  - Only HTTP and HTTPS schemes are allowed.
  - Credentials are rejected.
  - Relative references are resolved against the original article URL.
  - Malformed or suspicious references are dropped.
- **Size protection**:
  - Input HTML is bounded.
  - Attribute growth during URL resolution is budgeted to avoid oversized output.
  - Oversized content returns a safe placeholder message.

```mermaid
classDiagram
class HtmlSanitizer {
+sanitize(html, articleLink) String
+validatedArticleUrl(url) String?
-resolveReference(reference, base) String?
-hasForbiddenCharacters(value) Boolean
}
class ReadabilityExtractor {
+extract(html, baseUrl) ReaderDocument?
-titleOf(document) String
-bylineOf(document) String
-contentRoot(document) Element?
}
ReadabilityExtractor --> HtmlSanitizer : "sanitizes candidate HTML"
```

**Diagram sources**
- [HtmlSanitizer.kt:10-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L115)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)

**Section sources**
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [HtmlSanitizer.kt:60-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L115)

### ArticleDetailActivity Integration
The activity coordinates three major concerns:

1. **Cache-first retrieval**: It attempts to load existing reader content for the article.
2. **Full-text fetch when needed**: If full-text retrieval is enabled for the feed and no body is present, it fetches the raw HTML.
3. **Extraction and persistence**: It runs the extractor off the main thread, persists only sanitized HTML, and displays it.

```mermaid
sequenceDiagram
participant Activity as "ArticleDetailActivity"
participant Repo as "Repository"
participant Parser as "RssParser"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
Activity->>Repo : getReaderContent(articleId)
alt Cache hit
Repo-->>Activity : ReaderContent.html
else Cache miss and full-text enabled
Activity->>Parser : fetchFullContent(article.link)
Parser-->>Activity : raw HTML
Activity->>Extractor : extract(rawHTML, article.link)
Extractor->>Sanitizer : sanitize(...)
Sanitizer-->>Extractor : safe HTML
Extractor-->>Activity : ReaderDocument
Activity->>Repo : saveReaderContent(ReaderContent)
end
Activity->>Activity : Fallback to content/description/empty state
```

**Diagram sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)

### Examples and Edge Cases
Behavioral tests demonstrate expected outcomes:

- **Preferred article root**: When an `<article>` element exists, navigation and footer chrome are excluded from the reader body.
- **Script and unsafe attribute stripping**: Inline event handlers, JavaScript links, iframes, and style blocks are removed.
- **Relative resource resolution**: Image sources are resolved against the article base URL.
- **Fallback to body**: Without semantic containers, the extractor still returns readable content from the body.
- **Null results for unreadable pages**: Blank input, whitespace-only pages, and pages containing only non-content elements return null.

These cases confirm that the extractor does not leak page chrome, removes unsafe markup, and provides predictable fallback behavior.

**Section sources**
- [ReadabilityExtractorTest.kt:13-38](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L13-L38)
- [ReadabilityExtractorTest.kt:40-62](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L40-L62)
- [ReadabilityExtractorTest.kt:64-82](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L64-L82)

## Dependency Analysis
The readability pipeline depends on:

- **Jsoup**: Used for parsing and selecting DOM nodes.
- **HtmlSanitizer**: Provides a strict allowlist and URL policy.
- **ArticleDetailActivity**: Drives the workflow and manages caching and rendering.
- **RssParser**: Supplies raw full-page HTML when required.

```mermaid
graph LR
RssParser["RssParser"] --> ArticleDetailActivity["ArticleDetailActivity"]
ArticleDetailActivity --> ReadabilityExtractor["ReadabilityExtractor"]
ReadabilityExtractor --> HtmlSanitizer["HtmlSanitizer"]
ArticleDetailActivity --> Repository["Repository / DAO"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ArticleDetailActivity.kt:270-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L328)
- [ReadabilityExtractor.kt:1-95](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L95)
- [HtmlSanitizer.kt:1-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L115)

## Performance Considerations
- **Input size limits**: Both extraction and sanitization enforce maximum input sizes to avoid excessive memory use and long parsing times.
- **Early rejection**: Blank or oversized input is rejected before heavy processing.
- **Selector-based selection**: Content selection relies on CSS selectors and text length rather than complex scoring, keeping the algorithm simple and fast.
- **Off-main-thread execution**: Parsing and sanitization run on a background dispatcher to avoid blocking the UI.
- **Caching sanitized output**: Only sanitized HTML is persisted, reducing storage size and avoiding repeated extraction for the same article.
- **Attribute growth budgeting**: During URL resolution, the sanitizer tracks potential expansion and aborts if the output would exceed limits.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

- **Empty reader content after extraction**:
  - Cause: No semantic container found, or all remaining content was removed as boilerplate.
  - Check: Whether the page contains recognizable article structure.
  - Fallback: The UI will fall back to feed content or show an empty state with a link to the original page.

- **Scripts or inline handlers still appear**:
  - Cause: The extractor removes them, but the source HTML may have been injected after extraction.
  - Verify: That the rendered content comes from the sanitized reader HTML, not from external scripts.

- **Images not loading**:
  - Cause: Relative URLs were not resolvable or were rejected by the sanitizer.
  - Check: That the article link is valid and points to the correct base path.

- **Oversized articles**:
  - Cause: The page exceeds configured limits.
  - Result: A safe placeholder message is returned instead of rendering the full page.

- **Title or byline missing**:
  - Cause: Structured metadata or author selectors are absent.
  - Result: Title defaults to a heading or page title; byline defaults to an empty string.

**Section sources**
- [ReadabilityExtractorTest.kt:64-82](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L64-L82)
- [ArticleDetailActivity.kt:316-405](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L316-L405)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

## Conclusion
The readability extraction system combines a straightforward content-selection algorithm with strong sanitization and clear fallbacks. It prioritizes safety by never passing unsanitized HTML onward, resolves relative resources securely, and caches only the sanitized result. When extraction cannot produce readable content, the application gracefully degrades to feed-provided summaries, descriptions, or an explicit empty state with a link to the original article. This design keeps the reader experience reliable while minimizing risk and performance overhead.