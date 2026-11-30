# Reader Services

<cite>
**Referenced Files in This Document**
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
- [HtmlSanitizerTest.kt](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt)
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
This document explains the article reading services that power safe, readable content rendering in the application. It focuses on two core components:

- **HTML sanitization**: A strict, reader-only policy using Jsoup to remove dangerous elements and attributes, validate URLs, prevent XSS, and bound memory growth during reference resolution.
- **Readability extraction**: An algorithm that identifies the main article body from full HTML pages, extracts plain-text title and byline, removes boilerplate, and returns only sanitized HTML for storage and rendering.

The documentation also covers how these services integrate with the UI layer, how extracted content is persisted separately from feed-provided summaries, and how large or hostile documents are handled safely.

## Project Structure
The reader pipeline spans three layers:

| Layer | Responsibility | Key Files |
|---|---|---|
| Service layer | Sanitization and readability extraction | `HtmlSanitizer.kt`, `ReadabilityExtractor.kt` |
| Data layer | Models for articles and extracted reader content | `Article.kt`, `ReaderContent.kt` |
| UI layer | WebView configuration, fallback rendering, URL validation before navigation | `ArticleDetailActivity.kt` |

```mermaid
graph TB
UI["ArticleDetailActivity<br/>WebView rendering"] --> Extractor["ReadabilityExtractor<br/>Main content extraction"]
UI --> Sanitizer["HtmlSanitizer<br/>Safe HTML output"]
Extractor --> Sanitizer
Sanitizer --> Model["ReaderContent<br/>Sanitized payload"]
Model --> DB["Room database"]
UI --> DownloadStore["DownloadStore<br/>URL validation"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)
- [DownloadStore.kt:261](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L261)

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ReadabilityExtractor.kt:1-95](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L95)
- [HtmlSanitizer.kt:1-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L115)
- [ReaderContent.kt:1-39](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L1-L39)

## Core Components

### HtmlSanitizer
`HtmlSanitizer` implements a reader-only security boundary around arbitrary HTML. Its responsibilities include:

- Enforcing maximum input size before parsing.
- Removing executable or resource-heavy tags such as scripts, styles, forms, frames, SVG, math, media, and metadata.
- Applying a strict allowlist through Jsoup’s `Safelist`.
- Validating and resolving `href` and `src` references against a controlled base URL.
- Rejecting credentials, forbidden schemes, malformed network authorities, control characters, and excessive URL expansion.
- Returning a visible fallback when content is too large rather than silently truncating it.

Key behaviors validated by tests:

- Structural formatting tags and safe attributes are preserved.
- Dangerous subtrees and event-handler attributes are removed.
- Obfuscated JavaScript, data URLs, file URLs, blob URLs, intent URLs, and credential-bearing URLs are rejected.
- Relative references use the original article URL, not any `<base>` tag inside the HTML.
- Oversized input produces a safe fallback message.
- Aggregate URL expansion is bounded so malicious inputs cannot inflate memory.
- UTF-8 encoded paths and literal percent signs are preserved without treating continuation bytes as control characters.
- Deeply nested percent escapes fail closed after bounded decoding attempts.

**Section sources**
- [HtmlSanitizer.kt:10-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L57)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)
- [HtmlSanitizerTest.kt:12-29](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L12-L29)
- [HtmlSanitizerTest.kt:31-50](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L31-L50)
- [HtmlSanitizerTest.kt:61-92](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L61-L92)
- [HtmlSanitizerTest.kt:94-127](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L94-L127)

### ReadabilityExtractor
`ReadabilityExtractor` turns a full HTML page into a small, safe reader document containing:

- A plain-text title.
- A plain-text byline.
- A sanitized HTML body containing only the most likely article content.

Its algorithm:

1. Rejects blank or oversized input.
2. Parses the full HTML with Jsoup.
3. Reads title and byline before removing boilerplate.
4. Removes global boilerplate elements such as scripts, styles, frames, forms, and metadata.
5. Selects the best content root using explicit semantic selectors first, then generic fallbacks.
6. Removes page chrome inside the selected root such as navigation, aside, footer, header, and forms.
7. Passes the candidate HTML through `HtmlSanitizer`.
8. Returns null if no readable content remains.

The extractor intentionally does not implement a complex scoring algorithm; instead, it uses ordered selector precedence and text-length comparison to pick the largest meaningful container.

**Section sources**
- [ReadabilityExtractor.kt:7-12](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L7-L12)
- [ReadabilityExtractor.kt:14-48](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L14-L48)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [ReadabilityExtractor.kt:68-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L68-L93)
- [ReadabilityExtractorTest.kt:13-38](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L13-L38)
- [ReadabilityExtractorTest.kt:40-62](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L40-L62)
- [ReadabilityExtractorTest.kt:64-82](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L64-L82)

## Architecture Overview
The reader architecture separates untrusted HTML processing from UI rendering. The UI never renders raw feed content directly unless it has already passed through sanitization.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant Parser as "RssParser"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant Repository as "NewsRepository"
participant WebView as "WebView"
User->>Activity : Open article
Activity->>Repository : Load article and feed settings
alt Full-text extraction requested
Activity->>Parser : Fetch full HTML
Parser-->>Activity : Raw page HTML
Activity->>Extractor : Extract readable document
Extractor->>Sanitizer : Sanitize candidate HTML
Sanitizer-->>Extractor : Safe HTML
Extractor-->>Activity : ReaderDocument
Activity->>Repository : Save sanitized ReaderContent
end
Activity->>Sanitizer : Sanitize final content
Sanitizer-->>Activity : Safe HTML
Activity->>WebView : Render wrapped safe HTML
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)

## Detailed Component Analysis

### HTML Sanitization Implementation Using Jsoup
The sanitizer builds a structural allowlist that includes paragraph-level structure, headings, lists, blockquotes, code blocks, tables, images, and links. It explicitly allows only safe attributes such as identifiers, titles, link destinations, image sources, list start values, and table layout attributes.

Dangerous elements are removed before the Jsoup cleaner runs. This includes script execution contexts, style sheets, form controls, frames, embedded objects, SVG, math markup, metadata, links, templates, canvas, audio/video resources, and title elements.

After cleaning, the sanitizer iterates over anchor and image references, resolves them relative to the original article URL, validates the resolved URL, and enforces an aggregate growth budget. If any reference would exceed the allowed expansion, the entire operation returns a visible fallback instead of producing truncated or partially expanded output.

```mermaid
flowchart TD
Start(["sanitize(html, articleLink)"]) --> SizeCheck["Check input length"]
SizeCheck --> TooLarge{"Too large?"}
TooLarge --> |Yes| Fallback["Return visible fallback"]
TooLarge --> |No| Parse["Parse body fragment"]
Parse --> RemoveDangerous["Remove dangerous tags"]
RemoveDangerous --> Clean["Apply Jsoup Safelist cleaner"]
Clean --> IterateRefs["Iterate href and src attributes"]
IterateRefs --> Resolve["Resolve reference against original base"]
Resolve --> ValidRef{"Valid and within budget?"}
ValidRef --> |No| StripAttr["Remove attribute"]
ValidRef --> |Yes| UpdateAttr["Update attribute"]
StripAttr --> NextRef["Next reference"]
UpdateAttr --> NextRef
NextRef --> Done{"All references processed?"}
Done --> |No| Resolve
Done --> |Yes| Output["Return sanitized HTML"]
```

**Diagram sources**
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)

**Section sources**
- [HtmlSanitizer.kt:18-28](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L18-L28)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizerTest.kt:12-29](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L12-L29)

### Security Rules for Safe Content Rendering
Security rules are enforced at multiple points:

| Rule | Implementation |
|---|---|
| No JavaScript execution | WebView JavaScript is disabled. |
| No local file access | File and content access are disabled. |
| No automatic window opening | Window-opening behavior is disabled. |
| Mixed content blocked | Mixed HTTP content is never allowed. |
| External navigation validated | All outbound URLs pass through `validatedArticleUrl`. |
| In-page resources validated | WebView resource requests are intercepted and validated. |
| Offline images replaced | Images are replaced with a placeholder while offline. |
| Only sanitized HTML rendered | The WebView receives wrapped HTML built from sanitized content. |

These rules ensure that even if malicious HTML reaches the renderer, it cannot execute scripts, access local files, open new windows, load mixed content, or bypass URL validation.

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

### XSS Prevention Measures
XSS prevention relies on both parser-level and runtime-level controls:

1. **Parser-level allowlist**: Only a small set of structural tags and safe attributes are permitted.
2. **Dangerous subtree removal**: Script, style, form, frame, object, embed, SVG, math, and related elements are removed before cleaning.
3. **Attribute filtering**: Event handlers, inline styles, ping, target, and other risky attributes are stripped.
4. **URL validation**: Only HTTP and HTTPS URLs are accepted; credentials, opaque schemes, malformed authorities, and protocol obfuscation are rejected.
5. **Base isolation**: Relative references resolve against the original article URL, ignoring any `<base>` element inside the HTML.
6. **WebView hardening**: JavaScript, file access, and unsafe window behavior are disabled.
7. **Resource interception**: Network requests from the WebView are validated before loading.

Tests cover JavaScript URIs, encoded JavaScript, data URIs, file URIs, blob URIs, intent URIs, credential-bearing hosts, malformed network authorities, and deeply nested percent escapes.

**Section sources**
- [HtmlSanitizer.kt:30-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L98)
- [HtmlSanitizerTest.kt:23-50](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L23-L50)
- [HtmlSanitizerTest.kt:102-127](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L102-L127)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)

### Readability Extraction Algorithms, Content Scoring, and Main Content Identification
The extractor uses a selector-first strategy rather than a machine-learning-based scoring model:

- Explicit article containers are checked first, including semantic HTML, common class names, and item properties.
- If none match, generic content containers are tried.
- Among matches, the element with the longest text content is preferred.
- If no meaningful container exists, the body itself is used as a last resort.
- Boilerplate removal happens twice: once globally and again inside the selected root.

This approach favors predictable, auditable behavior over probabilistic scoring. It works well for structured article pages but may return null when a page contains no readable text.

```mermaid
flowchart TD
Start(["extract(html, baseUrl)"]) --> InputCheck["Validate input size and blankness"]
InputCheck --> ParseDoc["Parse full HTML document"]
ParseDoc --> ReadMeta["Extract title and byline"]
ReadMeta --> RemoveGlobalBoilerplate["Remove global boilerplate elements"]
RemoveGlobalBoilerplate --> FindRoot["Find best content root"]
FindRoot --> RootFound{"Root found?"}
RootFound --> |No| ReturnNull["Return null"]
RootFound --> |Yes| RemoveRootBoilerplate["Remove page chrome inside root"]
RemoveRootBoilerplate --> Candidate["Take candidate HTML"]
Candidate --> CandidateEmpty{"Candidate empty?"}
CandidateEmpty --> |Yes| ReturnNull
CandidateEmpty --> |No| Sanitize["Sanitize through HtmlSanitizer"]
Sanitize --> SafeEmpty{"Safe HTML empty?"}
SafeEmpty --> |Yes| ReturnNull
SafeEmpty --> |No| ReturnDocument["Return ReaderDocument"]
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [ReadabilityExtractor.kt:87-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L87-L93)

**Section sources**
- [ReadabilityExtractor.kt:28-48](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L28-L48)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [ReadabilityExtractor.kt:68-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L68-L93)
- [ReadabilityExtractorTest.kt:13-38](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L13-L38)
- [ReadabilityExtractorTest.kt:64-82](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L64-L82)

### Examples of Sanitizing Malicious HTML
The test suite demonstrates several malicious-input scenarios:

| Scenario | Expected Behavior |
|---|---|
| Script, style, form, iframe, object, embed, SVG, math, base, meta, link | Removed entirely. |
| Inline event handlers and inline styles | Attributes removed. |
| JavaScript URIs and encoded variants | Attribute removed. |
| Data, file, content, and intent URIs | Attribute removed. |
| Blob URIs | Attribute removed. |
| URLs with username/password | Attribute removed. |
| Malformed network authorities | Attribute removed. |
| Query-only and fragment-only references | Resolved safely against the original base. |
| Oversized input | Visible fallback returned. |
| Aggregate URL expansion | Bounded; oversized expansion returns fallback. |

These examples show that the sanitizer prioritizes safety over preserving potentially dangerous content.

**Section sources**
- [HtmlSanitizerTest.kt:23-50](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L23-L50)
- [HtmlSanitizerTest.kt:61-92](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L61-L92)

### Examples of Extracting Readable Content from Web Pages
The extractor tests demonstrate:

- Preferring an `<article>` element over surrounding navigation and footer.
- Extracting plain-text headline and author metadata.
- Removing scripts and unsafe attributes from the extracted body.
- Falling back to the body when no semantic container exists.
- Returning null when only boilerplate or whitespace remains.

This means the service can turn a full web page into a focused reader view while keeping navigation, ads, and page chrome out of the rendered body.

**Section sources**
- [ReadabilityExtractorTest.kt:13-38](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L13-L38)
- [ReadabilityExtractorTest.kt:40-62](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L40-L62)
- [ReadabilityExtractorTest.kt:64-82](file://app/src/test/java/com/newsreader/service/reader/ReadabilityExtractorTest.kt#L64-L82)

### Optimizing Content for Mobile Display
Mobile optimization is handled by the UI layer wrapping sanitized HTML in a responsive template:

- A viewport meta tag enables mobile-friendly scaling.
- Images are constrained to the container width.
- Background and text colors come from app theme roles.
- Links use the primary color.
- While offline, images receive a minimum height and placeholder styling so layout remains stable.

```mermaid
flowchart TD
Sanitized["Sanitized HTML"] --> Wrap["wrapHtml()"]
Wrap --> Viewport["Add viewport meta"]
Wrap --> Theme["Apply theme colors"]
Wrap --> ImageRules["Apply mobile-safe image rules"]
ImageRules --> Offline{"Offline?"}
Offline --> |Yes| Placeholder["Add placeholder box rules"]
Offline --> |No| Normal["Normal image sizing"]
Placeholder --> Render["Render in WebView"]
Normal --> Render
```

**Diagram sources**
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)

**Section sources**
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)

## Dependency Analysis
The reader services have clear boundaries:

- `ReadabilityExtractor` depends on `HtmlSanitizer` for all safe output.
- `ArticleDetailActivity` depends on both services and on repository methods for persistence.
- `DownloadStore` reuses `HtmlSanitizer.validatedArticleUrl` for URL validation outside the reader path.
- `ReaderContent` stores only sanitized HTML, separating extracted reader text from feed-provided summary/description fields.

```mermaid
graph LR
ArticleDetailActivity["ArticleDetailActivity"] --> ReadabilityExtractor["ReadabilityExtractor"]
ArticleDetailActivity --> HtmlSanitizer["HtmlSanitizer"]
ReadabilityExtractor --> HtmlSanitizer
ArticleDetailActivity --> ReaderContent["ReaderContent"]
ArticleDetailActivity --> DownloadStore["DownloadStore"]
DownloadStore --> HtmlSanitizer
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [DownloadStore.kt:261](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L261)
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)

**Section sources**
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)
- [DownloadStore.kt:261](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L261)

## Performance Considerations
The implementation includes several safeguards for large HTML documents:

| Concern | Strategy |
|---|---|
| Large input HTML | Maximum input size checks before parsing and rendering. |
| Memory growth from URL expansion | Aggregate growth budget prevents hostile expansion beyond the original input ceiling. |
| Expensive URL decoding | Forbidden-character validation limits repeated decoding iterations. |
| Heavy parsing work | Readability extraction runs on a default dispatcher off the UI thread. |
| WebView lifecycle | WebView is stopped, detached, and destroyed when the activity ends. |
| Redundant rendering | Signature-based caching avoids re-rendering unchanged content. |
| Separate storage | Extracted reader content is stored separately from feed content to avoid accidental corruption during sync. |

Important constants:

- Maximum render/input characters: approximately 5 MiB.
- Maximum URL characters: approximately 64 KiB.
- Maximum title characters: 512.
- Maximum byline characters: 256.

Memory management recommendations derived from the implementation:

- Never pass unsanitized HTML directly to WebView.
- Avoid storing original page HTML alongside sanitized reader content.
- Treat oversized input as a failure case rather than attempting partial rendering.
- Keep URL validation fast and fail-closed.
- Use separate tables for feed-provided content and extracted reader content.

**Section sources**
- [HtmlSanitizer.kt:12-16](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L12-L16)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)
- [ReadabilityExtractor.kt:24-26](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L24-L26)
- [ArticleDetailActivity.kt:250-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L328)
- [ArticleDetailActivity.kt:538-548](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L538-L548)
- [ReaderContent.kt:7-15](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L15)

## Troubleshooting Guide

### Symptom: WebView shows nothing or a fallback message
**Likely causes:**
- Input HTML exceeds the maximum render size.
- Readability extraction returned null because no readable content was found.
- Sanitized output became empty after removing dangerous content.

**What to check:**
- Verify whether full-text extraction is enabled and whether the article has empty summary/description fields.
- Confirm that the source page contains actual article text, not only scripts or boilerplate.
- Inspect whether the fallback message indicates oversized content.

**Relevant implementation paths:**
- [HtmlSanitizer.kt:12-16](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L12-L16)
- [HtmlSanitizer.kt:30-32](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L32)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [ArticleDetailActivity.kt:316-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L316-L328)

### Symptom: Links or images are missing
**Likely causes:**
- The URL failed validation.
- The base URL was invalid or contained credentials.
- The reference was relative but could not be resolved safely.
- The URL exceeded the maximum URL length.

**What to check:**
- Validate the article link using the same rules as the sanitizer.
- Ensure the base URL is absolute, uses HTTP or HTTPS, and contains no user info.
- Check whether the reference is a valid absolute URL or a safe relative path.

**Relevant implementation paths:**
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [HtmlSanitizerTest.kt:45-58](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L45-L58)
- [HtmlSanitizerTest.kt:94-100](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L94-L100)

### Symptom: Page appears unsafe or blocked
**Likely causes:**
- WebView intercepted a request with a non-HTTP(S) scheme.
- The URL contained credentials or malformed authority.
- The app attempted to navigate to an external URL that failed validation.

**What to check:**
- Confirm that outbound navigation uses `validatedArticleUrl`.
- Confirm that WebView resource interception rejects unsafe URLs.
- Review toast feedback for unsafe-link handling.

**Relevant implementation paths:**
- [ArticleDetailActivity.kt:159-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L170)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

### Symptom: Performance degrades with large articles
**Likely causes:**
- Very large HTML input triggers parsing and sanitization overhead.
- Hostile URL references cause expensive decoding or expansion.
- Repeated WebView rendering occurs due to signature changes.

**What to check:**
- Confirm input size is within bounds.
- Verify that extraction runs off the UI thread.
- Ensure the signature-based render guard is working.
- Confirm WebView destruction on activity teardown.

**Relevant implementation paths:**
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)
- [ArticleDetailActivity.kt:250-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L328)
- [ArticleDetailActivity.kt:538-548](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L538-L548)

## Conclusion
The reader services implement a layered defense for displaying third-party HTML safely:

- `ReadabilityExtractor` isolates the likely article body and reduces the page to plain-text metadata plus a candidate HTML fragment.
- `HtmlSanitizer` applies a strict allowlist, removes dangerous elements and attributes, validates URLs, and bounds memory growth.
- `ArticleDetailActivity` configures WebView securely, wraps sanitized HTML for mobile display, intercepts resources, and validates every outbound URL.
- `ReaderContent` ensures that only sanitized extracted content is persisted, keeping it separate from feed-provided summaries.

Together, these components provide secure, readable, and mobile-friendly article rendering while protecting against XSS, unsafe navigation, and resource exhaustion.