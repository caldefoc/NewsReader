# HTML Sanitizer

<cite>
**Referenced Files in This Document**
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [HtmlSanitizerTest.kt](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [DownloadStore.kt](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt)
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
This document explains the security-focused HTML sanitization system used by the reader. It is built around Jsoup’s `Cleaner` and a custom `Safelist`, and it enforces a strict whitelist of structural tags, safe attributes, and validated URLs. The goal is to render publisher-provided HTML safely while preventing script execution, event handlers, embedded content, credential leakage, and resource exhaustion attacks.

The sanitizer is used when rendering article bodies, extracting readable content from full pages, validating links opened by the user, and filtering downloadable resources.

## Project Structure
The sanitizer lives in the reader service layer and is consumed by UI, content extraction, and download logic:

```mermaid
graph TB
A["ArticleDetailActivity<br/>renders sanitized HTML"] --> B["HtmlSanitizer<br/>sanitize() + validatedArticleUrl()"]
C["ReadabilityExtractor<br/>extracts readable body"] --> B
D["DownloadStore<br/>discovers downloadable links"] --> B
E["Jsoup Cleaner + Safelist<br/>structural allowlist"] --> B
F["WebView<br/>JavaScript disabled"] --> A
```

**Diagram sources**
- [ArticleDetailActivity.kt:321-327](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L321-L327)
- [ReadabilityExtractor.kt:49-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L65)
- [DownloadStore.kt:227-263](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L227-L263)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)

**Section sources**
- [HtmlSanitizer.kt:1-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L115)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ReadabilityExtractor.kt:14-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L14-L65)
- [DownloadStore.kt:223-263](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L223-L263)

## Core Components
- **HtmlSanitizer**: Central security boundary for HTML sanitization and URL validation.
- **Jsoup Safelist**: Defines allowed structural tags and attributes.
- **Jsoup Cleaner**: Removes disallowed elements and attributes.
- **ArticleDetailActivity**: Renders sanitized HTML in a hardened WebView and validates outbound links.
- **ReadabilityExtractor**: Extracts readable content and delegates final safety to HtmlSanitizer.
- **DownloadStore**: Discovers downloadable images/media using the same trusted base URL policy.

Key responsibilities:
- Reject oversized input early.
- Strip dangerous elements before sanitization.
- Apply a minimal structural tag whitelist.
- Restrict attributes to safe presentation properties.
- Validate and resolve URLs against the original article link only.
- Prevent code injection, event handlers, embedded content, and credential leakage.

**Section sources**
- [HtmlSanitizer.kt:10-28](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L28)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)

## Architecture Overview
The sanitization flow protects both rendered content and referenced resources:

```mermaid
sequenceDiagram
participant UI as "ArticleDetailActivity"
participant Reader as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant Jsoup as "Jsoup Cleaner/Safelist"
participant WebView as "WebView"
UI->>Reader : extract(full page HTML, article link)
Reader->>Reader : remove boilerplate and select content root
Reader->>Sanitizer : sanitize(candidate HTML, article link)
Sanitizer->>Sanitizer : validate input size
Sanitizer->>Sanitizer : strip dangerous elements
Sanitizer->>Jsoup : clean with structural Safelist
Sanitizer->>Sanitizer : validate and resolve href/src
Sanitizer-->>Reader : safe HTML fragment
Reader-->>UI : ReaderDocument.sanitized html
UI->>WebView : load sanitized HTML with validated base URL
WebView->>Sanitizer : validate any external resource URL
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L65)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [ArticleDetailActivity.kt:321-327](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L321-L327)
- [ArticleDetailActivity.kt:159-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L170)

## Detailed Component Analysis

### HtmlSanitizer
HtmlSanitizer is the single gate for safe rendering and URL handling.

#### Security Model
- **Input size limit**: HTML larger than 5MB is rejected immediately with a visible fallback message instead of being truncated or parsed.
- **Dangerous subtree removal**: Before sanitization, known executable or embedding elements are removed.
- **Structural whitelist**: Only presentation and layout elements are allowed.
- **Attribute restrictions**: Only safe identifiers, titles, and explicitly permitted attributes remain.
- **URL validation**: All `href` and `src` values are validated, resolved against the original article link, and bounded.

#### Allowed Tags
The structural Safelist permits:
- Paragraphs and line breaks: `p`, `br`, `hr`
- Headings: `h1` through `h6`
- Lists: `ul`, `ol`, `li`
- Definition lists: `dl`, `dt`, `dd`
- Text emphasis and inline structure: `strong`, `b`, `em`, `i`, `u`, `s`, `sub`, `sup`
- Block content: `blockquote`, `pre`, `code`
- Tables: `table`, `caption`, `thead`, `tbody`, `tfoot`, `tr`, `th`, `td`
- Media and links: `img`, `a`

#### Attribute Restrictions
- Global safe attributes: `id`, `title`
- Link attribute: `a[href]`
- Image attributes: `img[src]`, `img[alt]`
- Ordered list: `ol[start]`
- Table cell attributes: `th[colspan, rowspan, scope]`, `td[colspan, rowspan]`

Disallowed attributes include event handlers, inline styles, ping targets, target frames, image sets, and other browser-executable or navigation-affecting properties.

#### XSS Prevention Measures
- Script execution is blocked because JavaScript is disabled in the WebView.
- Dangerous elements such as scripts, styles, forms, inputs, iframes, objects, embeds, SVG, MathML, base, meta, link, templates, noscript, canvas, audio, video, and related media elements are removed.
- Event handler attributes like `onclick` and `onerror` are stripped.
- Inline CSS is removed.
- Dangerous schemes such as `javascript:`, `data:`, `file:`, `content:`, `intent:`, and `blob:` are rejected.
- Credentials in URLs are rejected.
- Malformed network authorities are rejected before reference resolution.

#### URL Validation Rules
- Maximum URL length: 64KB.
- Only `http` and `https` schemes are accepted for article links.
- Host must be present; opaque URIs are rejected.
- User info (credentials) is rejected.
- Port must be valid and non-zero.
- Literal percent signs that do not form valid percent-encoded sequences are rejected.
- ISO control characters and backslashes are rejected after decoding.
- Deeply nested percent escapes are fail-closed with bounded work.
- Relative references are resolved against the original article link, not against `<base>` inside the HTML.

#### Malicious Input Handling
- Oversized HTML returns a short fallback message rather than parsing the hostile payload.
- Empty input returns an empty string.
- Invalid or unsafe URLs cause the corresponding `href` or `src` attribute to be removed.
- Aggregate expansion of relative references is budgeted so malicious combinations cannot inflate output beyond the 5MB ceiling.

```mermaid
flowchart TD
Start(["sanitize(html, articleLink)"]) --> CheckSize["Check HTML length <= 5MB"]
CheckSize --> |Too large| ReturnFallback["Return visible fallback message"]
CheckSize --> |Empty| ReturnEmpty["Return empty string"]
CheckSize --> Parse["Parse body fragment without base"]
Parse --> StripDangerous["Remove dangerous elements"]
StripDangerous --> Clean["Clean with structural Safelist"]
Clean --> IterateLinks["Iterate a[href] and img[src]"]
IterateLinks --> Resolve["Resolve reference against original article link"]
Resolve --> Valid{"Valid URL?"}
Valid --> |No| RemoveAttr["Remove attribute"]
Valid --> |Yes| Budget["Check expansion budget"]
Budget --> OverBudget{"Over 5MB budget?"}
OverBudget --> |Yes| ReturnFallback
OverBudget --> |No| SetAttr["Set validated attribute"]
SetAttr --> Next["Next element"]
RemoveAttr --> Next
Next --> Output["Return sanitized HTML"]
```

**Diagram sources**
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizer.kt:78-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L78-L98)

**Section sources**
- [HtmlSanitizer.kt:10-28](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L28)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizer.kt:60-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L113)

### ArticleDetailActivity Integration
The activity renders sanitized content and enforces additional runtime protections:

- WebView configuration disables JavaScript, file access, universal cross-origin access, automatic window opening, multiple windows, and mixed content.
- Safe browsing is enabled when supported.
- Outbound navigation goes through `validatedArticleUrl`; invalid links show a toast and do not open.
- Resource interception blocks non-HTTP(S) resources and serves a placeholder for images while offline.
- Sanitized HTML is wrapped with app theme colors and loaded with a validated base URL.

```mermaid
sequenceDiagram
participant Activity as "ArticleDetailActivity"
participant Sanitizer as "HtmlSanitizer"
participant WebView as "WebView"
Activity->>Sanitizer : sanitize(rawContent, article.link)
Sanitizer-->>Activity : safeHtml
Activity->>Sanitizer : validatedArticleUrl(article.link)
Sanitizer-->>Activity : safeBaseOrNull
Activity->>WebView : loadDataWithBaseURL(safeBaseOrNull, wrapHtml(safeHtml))
WebView->>Sanitizer : validatedArticleUrl(resource URL)
Sanitizer-->>WebView : allow or block
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailActivity.kt:321-327](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L321-L327)
- [ArticleDetailActivity.kt:524-535](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L535)

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailActivity.kt:321-327](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L321-L327)
- [ArticleDetailActivity.kt:395-404](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L395-L404)
- [ArticleDetailActivity.kt:524-535](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L535)

### ReadabilityExtractor Integration
ReadabilityExtractor extracts readable content from full article pages and ensures only sanitized HTML is stored or rendered:

- Rejects blank or oversized input.
- Removes boilerplate and selects the best content root.
- Strips inner chrome such as nav, aside, footer, header, and interactive elements.
- Passes the candidate HTML through HtmlSanitizer.
- Returns null if no safe non-empty fragment is produced, allowing fallback to summary or description.

```mermaid
flowchart TD
Start(["extract(html, baseUrl)"]) --> SizeCheck["Reject blank or >5MB input"]
SizeCheck --> Parse["Parse full document"]
Parse --> Metadata["Extract title and byline"]
Metadata --> Boilerplate["Remove page-level boilerplate"]
Boilerplate --> Root["Select content root"]
Root --> InnerBoilerplate["Remove inner chrome"]
InnerBoilerplate --> Candidate["Collect candidate HTML"]
Candidate --> BlankCheck{"Candidate empty?"}
BlankCheck --> |Yes| Fail["Return null"]
BlankCheck --> |No| Sanitize["Call HtmlSanitizer.sanitize"]
Sanitize --> Result{"Safe HTML empty?"}
Result --> |Yes| Fail
Result --> |No| Return["Return ReaderDocument"]
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L65)

**Section sources**
- [ReadabilityExtractor.kt:14-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L14-L65)

### DownloadStore Integration
DownloadStore discovers downloadable images and media without fetching the article body:

- Uses Jsoup to parse stored HTML fragments and extract `img[src]`.
- Resolves relative image references against the article link.
- Normalizes URLs through `validatedArticleUrl`.
- Enforces HTTPS-only downloads and rejects credentials.
- Limits per-article downloads and total storage.

```mermaid
flowchart TD
Start(["candidatesFor(article)"]) --> Base["Use article.link as base"]
Base --> Scan["Scan article.content and article.description for img[src]"]
Scan --> Normalize["Normalize each URL"]
Normalize --> HttpsOnly{"HTTPS only?"}
HttpsOnly --> |No| Drop["Drop candidate"]
HttpsOnly --> |Yes| Deduplicate["Deduplicate by URL"]
Deduplicate --> Limit["Apply max files per article"]
Limit --> Return["Return downloadable candidates"]
```

**Diagram sources**
- [DownloadStore.kt:227-263](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L227-L263)

**Section sources**
- [DownloadStore.kt:223-263](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L223-L263)

## Dependency Analysis
The sanitizer depends on Jsoup but isolates its security policy behind a small Kotlin API. Consumers should not bypass HtmlSanitizer for rendering or navigation.

```mermaid
graph LR
JSoup["Jsoup<br/>Cleaner + Safelist"] --> HS["HtmlSanitizer"]
HS --> ADA["ArticleDetailActivity"]
HS --> RE["ReadabilityExtractor"]
HS --> DS["DownloadStore"]
ADA --> WebView["WebView"]
```

**Diagram sources**
- [HtmlSanitizer.kt:3-8](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L3-L8)
- [ArticleDetailActivity.kt:36-37](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L36-L37)
- [ReadabilityExtractor.kt:3-5](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L3-L5)
- [DownloadStore.kt:8-13](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L8-L13)

**Section sources**
- [HtmlSanitizer.kt:3-8](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L3-L8)
- [ArticleDetailActivity.kt:36-37](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L36-L37)
- [ReadabilityExtractor.kt:3-5](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L3-L5)
- [DownloadStore.kt:8-13](file://app/src/main/java/com/newsreader/data/download/DownloadStore.kt#L8-L13)

## Performance Considerations
- **Early rejection**: HTML over 5MB is rejected before parsing to avoid expensive DOM construction.
- **Pre-sanitization stripping**: Dangerous elements are removed before running the Cleaner, reducing downstream work.
- **Expansion budget**: Each rewritten attribute is charged against a remaining character budget derived from the original input size, preventing aggregate expansion attacks.
- **Bounded decoding**: Forbidden-character checks decode at most eight times and fail closed on excessive nesting.
- **Pretty printing disabled**: Output is compact to reduce memory pressure.
- **WebView hardening**: JavaScript and file access are disabled, reducing attack surface during rendering.
- **Offline placeholders**: Offline images are replaced with lightweight placeholders instead of network requests.

These measures make the sanitizer suitable for untrusted publisher content while protecting memory and CPU usage.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

### Common Issues and Expected Behavior
- **HTML too large**: If the input exceeds 5MB, the result contains a visible fallback message and does not contain the original payload.
- **Empty input**: An empty string returns an empty sanitized result.
- **Unsafe links removed**: Links with dangerous schemes, malformed hosts, credentials, invalid ports, or forbidden characters have their `href` removed.
- **Relative links broken**: If the article link is invalid or missing, relative `href` and `src` values are removed.
- **Absolute safe images still work**: Absolute HTTPS image URLs can remain valid even when the base is unsafe.
- **WebView blocks resources**: Non-HTTP(S) resources are blocked; offline images are replaced with a placeholder.
- **Opening links fails**: If `validatedArticleUrl` returns null, the activity shows a toast and does not open the browser.

### Example Scenarios Covered by Tests
- Structural tags and safe attributes are preserved.
- Scripts, styles, forms, iframes, objects, embeds, SVG, MathML, base, meta, link, and related elements are removed.
- Event handlers, inline styles, ping, target, srcset, and onerror attributes are removed.
- Dangerous URL patterns including obfuscated JavaScript, data URLs, file URLs, intent URLs, blob URLs, credential-bearing URLs, malformed network authorities, invalid ports, and encoded control characters are rejected.
- Relative and absolute references use the original article link, not HTML-defined base elements.
- Aggregate reference expansion returns the fallback message when it would exceed the size budget.
- UTF-8 paths, literal percent signs, and deeply nested percent escapes are handled safely.

**Section sources**
- [HtmlSanitizerTest.kt:12-29](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L12-L29)
- [HtmlSanitizerTest.kt:31-43](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L31-L43)
- [HtmlSanitizerTest.kt:45-59](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L45-L59)
- [HtmlSanitizerTest.kt:61-92](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L61-L92)
- [HtmlSanitizerTest.kt:94-120](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L94-L120)
- [HtmlSanitizerTest.kt:122-127](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L122-L127)

## Conclusion
The HTML sanitization system applies a defense-in-depth strategy:
- A minimal structural tag whitelist.
- Strict attribute restrictions.
- Pre-sanitization removal of dangerous subtrees.
- URL validation against the original article link only.
- Hardened WebView settings.
- Size limits and expansion budgets.
- Comprehensive tests covering XSS vectors, malformed URLs, and resource exhaustion cases.

Consumers should always pass publisher HTML through HtmlSanitizer before rendering and validate all user-facing links through `validatedArticleUrl`. This keeps the reader secure while preserving the visual structure readers expect.

[No sources needed since this section summarizes without analyzing specific files]