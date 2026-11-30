# HTML Sanitization

<cite>
**Referenced Files in This Document**
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [HtmlSanitizerTest.kt](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [ArticleReaderSecurityDeviceTest.kt](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt)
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
This document explains the HTML sanitization system used by the NewsReader app to safely render article content from RSS feeds and extracted reader pages inside a WebView. The core goal is to prevent cross-site scripting (XSS), block dangerous resources, validate URLs, and protect offline rendering without enabling JavaScript or file access.

The system consists of:
- A strict HTML sanitizer that applies an allowlist of tags and attributes.
- A URL validation and resolution pipeline that rejects unsafe schemes, credentials, malformed authorities, and oversized inputs.
- An optional readability extractor that reduces full web pages to readable content before sanitization.
- WebView integration that disables script execution, blocks local/content/data sources, and intercepts external navigation.

## Project Structure
The relevant implementation lives under three layers:

| Layer | Responsibility | Key Files |
|---|---|---|
| Sanitization policy | Tag/attribute allowlist, URL validation, size limits | `HtmlSanitizer.kt` |
| Content extraction | Reader-mode extraction with pre-sanitization cleanup | `ReadabilityExtractor.kt` |
| Rendering and WebView security | Safe loading, resource interception, offline protection | `ArticleDetailActivity.kt` |
| Tests | Unit and device-level security verification | `HtmlSanitizerTest.kt`, `ArticleReaderSecurityDeviceTest.kt` |

```mermaid
graph TB
Feed["RSS / JSON Feed"] --> Parser["Feed Parsing Layer"]
Parser --> ArticleModel["Article Model<br/>content + link"]
ArticleModel --> Readability["ReadabilityExtractor"]
Readability --> Sanitizer["HtmlSanitizer.sanitize()"]
ArticleModel --> Sanitizer
Sanitizer --> WebView["WebView with hardened settings"]
WebView --> Browser["External Browser Intent"]
WebView --> OfflinePlaceholder["Offline Image Placeholder"]
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L65)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)

**Section sources**
- [HtmlSanitizer.kt:1-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L115)
- [ReadabilityExtractor.kt:1-95](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L95)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)

## Core Components

### HtmlSanitizer
`HtmlSanitizer` is the central security gate for rendered HTML. It performs:
- Early length checks to avoid parsing huge payloads.
- Removal of dangerous structural and executable elements.
- Jsoup `Cleaner` processing using a narrow allowlist.
- Strict URL validation and safe relative reference resolution.
- Growth budgeting to prevent massive output expansion.

Key behaviors:
- Allowed structure includes headings, paragraphs, lists, tables, images, links, code, quotes, and basic text formatting.
- Dangerous elements such as scripts, styles, forms, iframes, SVG, MathML, base/meta/link, templates, media, and canvas are removed.
- Only specific attributes are allowed: identifiers, titles, link href, image src/alt, ordered-list start, and table cell spanning/scope.
- All `<a href>` and `<img src>` values are resolved against the original article URL, not any injected `<base>` tag.
- Unsafe URLs are rejected; their attributes are removed rather than rewritten.

**Section sources**
- [HtmlSanitizer.kt:10-28](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L28)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)

### ReadabilityExtractor
`ReadabilityExtractor` prepares full-page HTML for safe reading:
- Rejects blank or oversized input.
- Extracts title and byline as plain text with bounded lengths.
- Removes page-level boilerplate before selecting a content root.
- Removes secondary boilerplate inside the selected root.
- Passes only the selected content through `HtmlSanitizer`.

This ensures that even when full-text fetching is enabled, the stored and rendered HTML is sanitized.

**Section sources**
- [ReadabilityExtractor.kt:14-21](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L14-L21)
- [ReadabilityExtractor.kt:49-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L65)

### ArticleDetailActivity WebView Integration
`ArticleDetailActivity` renders sanitized HTML and enforces runtime WebView security:
- Disables JavaScript, file access, content access, universal file access, automatic window opening, and multiple windows.
- Blocks mixed content.
- Enables Safe Browsing when supported.
- Intercepts all network requests and allows only validated HTTP(S) URLs.
- Replaces remote images with a placeholder while offline.
- Forces external navigation for main-frame links.

**Section sources**
- [ArticleDetailActivity.kt:117-157](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L157)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)

## Architecture Overview
The rendering flow combines feed data, optional reader extraction, sanitization, and WebView loading.

```mermaid
sequenceDiagram
participant Feed as "Feed Source"
participant Activity as "ArticleDetailActivity"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant WebView as "WebView"
participant Browser as "External Browser"
Feed->>Activity : Article(content, description, link)
Activity->>Activity : Choose reader HTML, summary, or description
alt Full-text reader requested
Activity->>Extractor : extract(fullPageHtml, baseUrl)
Extractor->>Sanitizer : sanitize(candidateHtml, baseUrl)
Sanitizer-->>Extractor : safeHtml
Extractor-->>Activity : ReaderDocument(safeHtml)
end
Activity->>Sanitizer : sanitize(rawContent, article.link)
Sanitizer-->>Activity : safeHtml
Activity->>WebView : loadDataWithBaseURL(validatedArticleUrl, wrappedHtml)
WebView->>WebView : shouldInterceptRequest(url)
alt Valid HTTP(S) URL
WebView-->>WebView : Allow request
else Invalid or blocked URL
WebView->>Browser : openInBrowser(url)
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ReadabilityExtractor.kt:49-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L65)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [ArticleDetailActivity.kt:146-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L170)

## Detailed Component Analysis

### HTML Sanitization Policy
The sanitizer uses a minimal structural allowlist and removes potentially dangerous subtrees before applying Jsoup’s cleaner.

Allowed tags include:
- Text structure: `p`, `br`, `hr`, headings `h1`–`h6`, `blockquote`, `pre`, `code`.
- Lists: `ul`, `ol`, `li`, `dl`, `dt`, `dd`.
- Tables: `table`, `caption`, `thead`, `tbody`, `tfoot`, `tr`, `th`, `td`.
- Media and links: `img`, `a`.
- Inline emphasis and semantics: `strong`, `b`, `em`, `i`, `u`, `s`, `sub`, `sup`.

Allowed attributes include:
- Global: `id`, `title`.
- Link: `href`.
- Image: `src`, `alt`.
- List/table controls: `start`, `colspan`, `rowspan`, `scope`.

Disallowed or removed elements include:
- Scripting and styling: `script`, `style`.
- Forms and user input: `form`, `input`, `button`, `select`, `option`, `optgroup`, `textarea`, `fieldset`, `legend`, `datalist`, `output`.
- Embedding and plugins: `iframe`, `frame`, `frameset`, `object`, `embed`, `applet`.
- Rich markup: `svg`, `math`, `canvas`.
- Document control: `base`, `meta`, `link`, `template`, `noscript`, `audio`, `video`, `source`, `track`, `title`.

```mermaid
flowchart TD
Start(["sanitize(html, articleLink)"]) --> LengthCheck{"HTML exceeds 5 MiB?"}
LengthCheck --> |Yes| TooLarge["Return visible fallback message"]
LengthCheck --> |No| EmptyCheck{"HTML empty?"}
EmptyCheck --> |Yes| ReturnEmpty["Return empty string"]
EmptyCheck --> |No| Parse["Parse body fragment"]
Parse --> RemoveDangerous["Remove dangerous elements"]
RemoveDangerous --> Clean["Apply Cleaner with structural Safelist"]
Clean --> IterateLinks["Iterate <a href> and <img src>"]
IterateLinks --> Resolve["Resolve reference against original article URL"]
Resolve --> Valid{"Valid URL?"}
Valid --> |No| RemoveAttr["Remove attribute"]
Valid --> |Yes| BudgetCheck{"Growth exceeds remaining budget?"}
BudgetCheck --> |Yes| TooLarge
BudgetCheck --> |No| SetAttr["Set validated attribute"]
SetAttr --> NextElement["Next element"]
RemoveAttr --> NextElement
NextElement --> Output["Return sanitized HTML"]
```

**Diagram sources**
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)

**Section sources**
- [HtmlSanitizer.kt:18-28](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L18-L28)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizerTest.kt:12-29](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L12-L29)

### URL Validation Process
The URL validator enforces a reader-only policy:
- Only `http` and `https` schemes are accepted.
- Credentials in the authority are rejected.
- Malformed or missing hosts are rejected.
- Invalid ports are rejected.
- Protocol-relative references are checked before URI resolution.
- Fragment-only and query-only references are handled carefully to avoid misinterpretation.
- Percent-encoded UTF-8 paths are preserved; literal percent signs are not treated as form decoding artifacts.
- Deeply nested percent escapes fail closed after a bounded number of iterations.

```mermaid
flowchart TD
Input(["validatedArticleUrl(url)"]) --> NullOrLong{"Null, empty, or over 64 KiB?"}
NullOrLong --> |Yes| Reject["Return null"]
NullOrLong --> |No| ForbiddenChars{"Contains forbidden characters?"}
ForbiddenChars --> |Yes| Reject
ForbiddenChars --> |No| ParseUri["Parse URI"]
ParseUri --> Scheme{"Scheme is http or https?"}
Scheme --> |No| Reject
Scheme --> Authority{"Opaque, missing host, userinfo present, invalid port?"}
Authority --> |Yes| Reject
Authority --> |No| Normalize["Normalize scheme and return"]
```

**Diagram sources**
- [HtmlSanitizer.kt:60-75](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L75)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)

**Section sources**
- [HtmlSanitizer.kt:60-75](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L75)
- [HtmlSanitizer.kt:78-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L78-L98)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)
- [HtmlSanitizerTest.kt:31-43](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L31-L43)
- [HtmlSanitizerTest.kt:52-59](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L52-L59)
- [HtmlSanitizerTest.kt:94-100](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L94-L100)
- [HtmlSanitizerTest.kt:102-107](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L102-L107)
- [HtmlSanitizerTest.kt:109-120](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L109-L120)
- [HtmlSanitizerTest.kt:122-127](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L122-L127)

### Script Removal Mechanisms
Scripts and related attack surfaces are removed at two levels:

1. **Pre-clean removal**: Dangerous elements are explicitly removed from the parsed document before Jsoup’s cleaner runs. This prevents embedded event handlers, frames, plugins, and rich markup from surviving.
2. **Cleaner allowlist**: Even if some markup survives initial removal, the structural `Safelist` does not permit scripting-related tags or event attributes.

Tests verify that:
- Scripts, styles, forms, buttons, iframes, objects, embeds, SVG, MathML, base/meta/link, and template nodes are removed.
- Event attributes like `onclick` and `onerror` are stripped.
- Inline `style` and other disallowed attributes are removed.
- Obfuscated `javascript:` URIs are rejected.

**Section sources**
- [HtmlSanitizer.kt:35-39](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L35-L39)
- [HtmlSanitizerTest.kt:23-29](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L23-L29)
- [ArticleReaderSecurityDeviceTest.kt:98-113](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L98-L113)

### Security Policies for External Resources
External resource handling is enforced both during sanitization and at WebView load time.

| Resource Type | Policy |
|---|---|
| `<a href>` | Resolved against the original article URL; only valid HTTP(S) URLs survive. |
| `<img src>` | Same URL validation as links; offline images are replaced with a placeholder. |
| Main-frame navigation | Forced to open in the external browser. |
| Subresource requests | Intercepted; only validated HTTP(S) URLs are allowed. |
| Local files, content providers, data URIs, javascript URIs, intent URIs | Blocked. |
| Mixed content | Disabled globally. |
| JavaScript execution | Disabled. |
| File and content access | Disabled. |
| Safe Browsing | Enabled when supported. |

```mermaid
sequenceDiagram
participant WebView as "WebView"
participant Client as "WebViewClient"
participant Validator as "HtmlSanitizer.validatedArticleUrl"
participant Browser as "External Browser"
WebView->>Client : shouldInterceptRequest(url)
Client->>Validator : validatedArticleUrl(url)
alt Valid HTTP(S) URL
Validator-->>Client : non-null
Client-->>WebView : Allow request
else Invalid or blocked URL
Validator-->>Client : null
Client-->>WebView : Block request
Note over WebView : Offline images receive placeholder
end
WebView->>Client : shouldOverrideUrlLoading(main frame)
Client->>Browser : openInBrowser(url)
```

**Diagram sources**
- [ArticleDetailActivity.kt:146-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L170)
- [ArticleDetailActivity.kt:134-144](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L134-L144)
- [HtmlSanitizer.kt:60-75](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L75)

**Section sources**
- [ArticleDetailActivity.kt:117-157](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L157)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleReaderSecurityDeviceTest.kt:138-167](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L138-L167)

### Examples of Malicious Input Handling
The tests cover representative malicious inputs:

| Attack Vector | Expected Behavior |
|---|---|
| `javascript:` and encoded variants | Attribute removed; no navigation or script execution. |
| `data:` URIs | Blocked; no inline payload rendered. |
| `file:///` and `content://` URIs | Blocked; local and provider resources cannot be loaded. |
| `intent://` URIs | Blocked; no activity launch from untrusted content. |
| `blob:` URIs | Blocked. |
| URLs with credentials | Rejected; user info is not allowed in reader links. |
| Protocol-relative paths with bad authorities | Rejected before URI resolution. |
| Malformed network authorities | Rejected. |
| Deeply nested percent escapes | Fail closed after bounded work. |
| Injected `<base>` tag | Ignored; relative references use the original article URL. |
| Event handler attributes | Removed. |
| Embedded SVG/MathML/script/style/form elements | Removed. |

**Section sources**
- [HtmlSanitizerTest.kt:31-43](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L31-L43)
- [HtmlSanitizerTest.kt:45-50](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L45-L50)
- [HtmlSanitizerTest.kt:102-107](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L102-L107)
- [HtmlSanitizerTest.kt:116-120](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L116-L120)
- [ArticleReaderSecurityDeviceTest.kt:98-113](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L98-L113)

### Allowed and Disallowed Tags and Attributes
| Category | Allowed | Disallowed or Removed |
|---|---|---|
| Text structure | `p`, `br`, `hr`, `h1`–`h6`, `blockquote`, `pre`, `code` | `script`, `style`, `noscript`, `template` |
| Lists | `ul`, `ol`, `li`, `dl`, `dt`, `dd` | None beyond list-specific attributes |
| Tables | `table`, `caption`, `thead`, `tbody`, `tfoot`, `tr`, `th`, `td` | Non-table layout abuse via disallowed attributes |
| Media | `img` | `audio`, `video`, `source`, `track`, `canvas` |
| Links | `a` | `base`, `link` |
| Inline formatting | `strong`, `b`, `em`, `i`, `u`, `s`, `sub`, `sup` | Event attributes, inline `style` |
| Rich markup | None | `svg`, `math`, `object`, `embed`, `applet` |
| Forms | None | `form`, `input`, `button`, `select`, `option`, `optgroup`, `textarea`, `fieldset`, `legend`, `datalist`, `output` |
| Metadata | None | `meta`, `title` |

**Section sources**
- [HtmlSanitizer.kt:18-28](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L18-L28)
- [HtmlSanitizerTest.kt:12-29](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L12-L29)

## Dependency Analysis
The components have clear responsibilities and limited coupling:

```mermaid
graph LR
Readability["ReadabilityExtractor"] --> Sanitizer["HtmlSanitizer"]
Activity["ArticleDetailActivity"] --> Sanitizer
Activity --> Readability
Activity --> WebView["WebView"]
Sanitizer --> Jsoup["Jsoup Cleaner/Safelist"]
Activity --> BrowserIntent["Android Browser Intent"]
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-65](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L65)
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

Coupling notes:
- `ReadabilityExtractor` depends only on `HtmlSanitizer` for final safety.
- `ArticleDetailActivity` depends on both `HtmlSanitizer` and `ReadabilityExtractor`, but delegates URL validation and sanitization to `HtmlSanitizer`.
- WebView security is enforced at the UI layer, complementing sanitization.

**Section sources**
- [ReadabilityExtractor.kt:1-95](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L95)
- [ArticleDetailActivity.kt:35-37](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L35-L37)
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)

## Performance Considerations
The sanitizer and renderer apply several safeguards for large HTML documents:

| Concern | Implementation |
|---|---|
| Large article bodies | `sanitize()` returns a visible fallback when input exceeds 5 MiB. |
| Aggregate URL expansion | Expansion growth is budgeted against the original input size; excessive growth returns the fallback. |
| Oversized base URLs | Base URLs longer than 64 KiB are rejected. |
| Oversized references | Individual references longer than 64 KiB are rejected. |
| Decoding attacks | Forbidden-character detection bounds repeated decoding iterations. |
| WebView rendering | JavaScript is disabled; mixed content is blocked; offline images are replaced with lightweight placeholders. |
| Reader extraction | Full-page extraction also rejects oversized input and stores only sanitized HTML. |

Recommendations:
- Keep feed-provided HTML reasonably sized; extremely large articles should be opened in a browser.
- Avoid relying on relative URL expansion for very long base URLs.
- Monitor memory usage when rendering many articles in quick succession.
- Prefer cached, sanitized reader content when available to reduce repeated parsing.

**Section sources**
- [HtmlSanitizer.kt:12-16](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L12-L16)
- [HtmlSanitizer.kt:40-53](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L40-L53)
- [HtmlSanitizer.kt:60-75](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L75)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)
- [ReadabilityExtractor.kt:24-26](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L24-L26)
- [ArticleDetailActivity.kt:117-133](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L133)

## Troubleshooting Guide

### Symptoms and Likely Causes
| Symptom | Likely Cause | Resolution |
|---|---|---|
| Images show a gray placeholder | Device is offline or image URL was blocked | Check connectivity; verify URL passes `validatedArticleUrl`; confirm it is HTTP(S). |
| Links do not navigate | URL failed validation or is being intercepted | Validate the URL; ensure no credentials or unsafe scheme; check WebView client behavior. |
| Article shows “too large” message | HTML exceeded 5 MiB or expanded too much | Open in browser; reduce source size; avoid extreme relative URL expansion. |
| Script or style appears | Sanitizer allowlist or pre-cleanup path changed | Review allowed tags/attributes and dangerous-element removal. |
| WebView crashes or behaves insecurely | WebView settings were altered | Restore hardened settings: no JS, no file/content access, mixed content disabled. |
| External navigation opens inside WebView | Main-frame override logic changed | Ensure main-frame navigation is forced to the external browser. |

### Debugging Steps
1. Inspect whether `HtmlSanitizer.validatedArticleUrl(url)` returns null for the problematic URL.
2. Confirm that the article’s base link is a valid HTTP(S) URL without credentials.
3. Check whether the input HTML exceeds the 5 MiB limit.
4. Verify that WebView settings match the hardened configuration.
5. Use the device test expectations as a reference for blocked schemes and allowed behavior.

**Section sources**
- [HtmlSanitizerTest.kt:61-67](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L61-L67)
- [HtmlSanitizerTest.kt:69-92](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L69-L92)
- [ArticleReaderSecurityDeviceTest.kt:313-335](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L313-L335)

## Conclusion
The NewsReader HTML sanitization system provides layered protection:
- A strict tag and attribute allowlist prevents most XSS vectors.
- Dangerous elements are removed before cleaning.
- URL validation rejects unsafe schemes, credentials, malformed authorities, and oversized inputs.
- Relative references are resolved against the original article URL, ignoring injected `<base>` tags.
- WebView security disables JavaScript and local access, blocks untrusted resources, and forces external navigation for main-frame links.
- Offline rendering is protected by replacing remote images with placeholders and validating every resource request.

Together, these mechanisms ensure that untrusted RSS and reader content can be displayed safely while preserving readability and performance.