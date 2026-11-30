# Article Reading

<cite>
**Referenced Files in This Document**
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [activity_article_detail.xml](file://app/src/main/res/layout/activity_article_detail.xml)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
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
This document explains the Article Reading feature: how articles are displayed, how unsafe HTML is sanitized, how readable content is extracted from full article pages, how images are loaded and handled offline, how external links are opened safely, and how rendering is optimized for large articles. It also covers WebView security configuration, the HTML parsing pipeline, and practical customization and troubleshooting guidance.

## Project Structure
The reading experience centers on a single activity that owns the WebView, coordinates data through a repository, and delegates HTML safety and readability extraction to dedicated reader services. The layout defines the toolbar, header metadata, an offline banner, and the WebView container.

```mermaid
graph TB
Activity["ArticleDetailActivity"]
Layout["activity_article_detail.xml"]
WebView["WebView"]
Sanitizer["HtmlSanitizer"]
Extractor["ReadabilityExtractor"]
Parser["RssParser"]
ArticleModel["Article"]
ReaderContentModel["ReaderContent"]
Activity --> Layout
Activity --> WebView
Activity --> Sanitizer
Activity --> Extractor
Activity --> Parser
Activity --> ArticleModel
Activity --> ReaderContentModel
```

**Diagram sources**
- [ArticleDetailActivity.kt:49-80](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L80)
- [activity_article_detail.xml:113-121](file://app/src/main/res/layout/activity_article_detail.xml#L113-L121)
- [HtmlSanitizer.kt:11-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L11-L58)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [RssParser.kt:311-320](file://app/src/main/java/com/newsreader/service/RssParser.kt#L311-L320)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)

**Section sources**
- [ArticleDetailActivity.kt:49-80](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L80)
- [activity_article_detail.xml:1-124](file://app/src/main/res/layout/activity_article_detail.xml#L1-L124)

## Core Components
- ArticleDetailActivity: UI controller for the reader screen. It configures WebView security, observes article data, renders sanitized HTML, handles offline behavior, manages external link navigation, and exposes menu actions such as share, favorite, mark read/unread, download, and open in browser.
- HtmlSanitizer: Strict allowlist-based sanitizer for tags and attributes, URL validation, relative reference resolution, and size limits to prevent oversized or malicious content.
- ReadabilityExtractor: Full-page readability algorithm that selects the best content root, strips boilerplate, extracts title/byline, and returns only sanitized HTML.
- RssParser: Provides full-page fetching when enabled by feed settings; its output is not directly rendered but used by the reader flow to extract readable content.
- Article and ReaderContent models: Article holds feed-provided fields including summary/description/full content and metadata; ReaderContent stores sanitized extracted HTML separately so it cannot be corrupted by feed sync.

Key responsibilities:
- Display: Title, source, date, external destination notice, offline banner, and WebView-rendered body.
- Security: JavaScript disabled, file access disabled, mixed content blocked, safe browsing enabled where supported, and all URLs validated before use.
- Offline: Detect connectivity changes, replace images with placeholders, avoid network requests while offline, and still render cached or local content.
- External links: Open only validated HTTP(S) links in the system browser; block other schemes inside WebView.
- Rendering optimization: Signature-based re-rendering, base URL handling, viewport styling, and strict size limits.

**Section sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [HtmlSanitizer.kt:11-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L11-L58)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [RssParser.kt:311-320](file://app/src/main/java/com/newsreader/service/RssParser.kt#L311-L320)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)

## Architecture Overview
The reader follows a layered flow: UI activity observes article data, chooses the best available content, sanitizes it, and renders it into a hardened WebView. When full-text retrieval is enabled and no body exists, the parser fetches the original page, the extractor produces sanitized readable HTML, and the result is persisted separately.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant Repo as "Repository"
participant Parser as "RssParser"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant WebView as "WebView"
User->>Activity : Open article
Activity->>Repo : Observe article by ID
Repo-->>Activity : Article stream
Activity->>Activity : Apply metadata<br/>Check offline state
Activity->>Activity : Decide content source<br/>Reader HTML / content / description
alt Full-text retrieval needed
Activity->>Parser : Fetch full content
Parser-->>Activity : Raw HTML
Activity->>Extractor : Extract readable document
Extractor->>Sanitizer : Sanitize candidate HTML
Sanitizer-->>Extractor : Sanitized HTML
Extractor-->>Activity : ReaderDocument
Activity->>Repo : Save sanitized ReaderContent
end
Activity->>Sanitizer : Sanitize chosen raw content
Sanitizer-->>Activity : Sanitized HTML
Activity->>WebView : Load wrapped HTML with base URL
```

**Diagram sources**
- [ArticleDetailActivity.kt:189-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L329)
- [RssParser.kt:311-320](file://app/src/main/java/com/newsreader/service/RssParser.kt#L311-L320)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

## Detailed Component Analysis

### ArticleDisplayInterface
The display interface consists of:
- Toolbar with back action and menu items.
- Header area showing title, source name, publication date, and optional external destination notice.
- Offline status banner visible when the device is offline.
- WebView rendering the sanitized article body with app theme colors and responsive image rules.

Customization points:
- Theme colors are injected into the HTML wrapper so the reader matches light/dark mode.
- Image CSS adapts to offline mode, reserving space and adding borders around placeholders.
- Accessibility heading is applied to the title view.

```mermaid
flowchart TD
Start(["Open Article"]) --> Observe["Observe Article Stream"]
Observe --> Metadata["Apply Title, Source, Date, External Notice"]
Metadata --> OfflineCheck{"Device Offline?"}
OfflineCheck --> |Yes| ShowOffline["Show Offline Banner"]
OfflineCheck --> |No| HideOffline["Hide Offline Banner"]
ShowOffline --> Render["Render Body"]
HideOffline --> Render
Render --> End(["WebView Displays Content"])
```

**Diagram sources**
- [ArticleDetailActivity.kt:64-80](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L80)
- [ArticleDetailActivity.kt:206-243](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L206-L243)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [activity_article_detail.xml:45-121](file://app/src/main/res/layout/activity_article_detail.xml#L45-L121)

**Section sources**
- [ArticleDetailActivity.kt:64-80](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L80)
- [ArticleDetailActivity.kt:206-243](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L206-L243)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [activity_article_detail.xml:1-124](file://app/src/main/res/layout/activity_article_detail.xml#L1-L124)

### HTMLSanitizationPipeline
The sanitizer enforces a strict policy:
- Maximum renderable HTML size to prevent memory pressure.
- Allowlist of structural tags and attributes.
- Removal of dangerous elements such as scripts, forms, media, frames, SVG, math, templates, and more.
- Validation of every `a[href]` and `img[src]`, including relative reference resolution against the original article URL.
- Growth budgeting to reject documents whose expanded URLs would exceed the render limit.
- URL validation rejects non-HTTP(S), malformed authorities, credentials, invalid ports, and forbidden characters after decoding.

```mermaid
flowchart TD
Input["Raw HTML + Article Link"] --> SizeCheck{"HTML Length OK?"}
SizeCheck --> |No| TooLarge["Return Safe 'Too Large' Message"]
SizeCheck --> |Yes| Parse["Parse Body Fragment"]
Parse --> StripDangerous["Remove Dangerous Tags"]
StripDangerous --> Clean["Clean With Safelist"]
Clean --> IterateLinksImages["Iterate Links and Images"]
IterateLinksImages --> Resolve["Resolve Reference Against Base URL"]
Resolve --> ValidateUrl{"Validated Article URL?"}
ValidateUrl --> |No| RemoveAttr["Remove Attribute"]
ValidateUrl --> |Yes| BudgetCheck{"Growth Within Budget?"}
BudgetCheck --> |No| TooLarge
BudgetCheck --> |Yes| SetAttr["Set Resolved Attribute"]
SetAttr --> Output["Return Sanitized HTML"]
RemoveAttr --> Output
```

**Diagram sources**
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)

Security guarantees:
- No JavaScript execution.
- No file or content access.
- Mixed content never allowed.
- Only whitelisted tags/attributes survive.
- All references resolved through a strict validator.

**Section sources**
- [HtmlSanitizer.kt:11-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L11-L58)
- [HtmlSanitizer.kt:60-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L113)

### ReadabilityExtractionAlgorithm
The extractor targets readable content from arbitrary web pages:
- Enforces maximum input size and trims title/byline lengths.
- Removes global boilerplate elements first.
- Selects the best content root using ordered selectors and text length scoring.
- Removes secondary boilerplate within the selected root.
- Returns null if no meaningful candidate remains.
- Passes the candidate through the sanitizer so only safe HTML reaches storage or rendering.

```mermaid
flowchart TD
Start(["Full Page HTML"]) --> CheckInput{"Input Valid and Under Limit?"}
CheckInput --> |No| Fail["Return Null"]
CheckInput --> |Yes| ParseDoc["Parse Document"]
ParseDoc --> ReadMeta["Extract Title and Byline"]
ReadMeta --> RemoveGlobalBoilerplate["Remove Global Boilerplate"]
RemoveGlobalBoilerplate --> FindRoot["Find Best Content Root"]
FindRoot --> HasRoot{"Root Found and Non-Empty?"}
HasRoot --> |No| Fail
HasRoot --> |Yes| RemoveRootBoilerplate["Remove Root Boilerplate"]
RemoveRootBoilerplate --> Candidate["Candidate HTML"]
Candidate --> Sanitize["Sanitize Candidate"]
Sanitize --> Result{"Sanitized HTML Non-Empty?"}
Result --> |No| Fail
Result --> |Yes| ReturnDoc["Return ReaderDocument"]
```

**Diagram sources**
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [ReadabilityExtractor.kt:68-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L68-L93)

**Section sources**
- [ReadabilityExtractor.kt:22-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L93)

### WebViewSecuritySettings
WebView is configured defensively:
- JavaScript disabled.
- File access and content access disabled.
- Cross-origin file access disabled.
- Automatic window opening disabled.
- Multiple windows disabled.
- Mixed content never allowed.
- Safe browsing enabled when supported.
- URL interception blocks non-whitelisted resources and replaces images with placeholders while offline.
- External navigation is forced through the system browser after URL validation.

```mermaid
classDiagram
class WebView {
+settings
+webViewClient
+loadDataWithBaseURL()
}
class WebSettings {
+javaScriptEnabled
+allowFileAccess
+allowContentAccess
+mixedContentMode
}
class WebViewClient {
+shouldOverrideUrlLoading()
+shouldInterceptRequest()
}
WebView --> WebSettings : "configures"
WebView --> WebViewClient : "intercepts"
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)

**Section sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)

### ImageLoadingAndCachingBehavior
Image loading behavior is controlled at the WebView layer rather than through a separate image library:
- While online, images are loaded normally if their URLs pass sanitizer validation.
- While offline, any image request is intercepted and replaced with a small embedded placeholder PNG.
- Placeholder styling reserves space and adds a border so missing images remain visible and layout-stable.
- There is no explicit Glide-based image cache in the reader; caching relies on WebView’s own resource handling and the platform’s network stack.

```mermaid
flowchart TD
ImgReq["Image Request"] --> IsImage{"Is Image URL?"}
IsImage --> |No| Allow["Allow Normal Handling"]
IsImage --> |Yes| OfflineCheck{"Offline?"}
OfflineCheck --> |Yes| Placeholder["Return Embedded Placeholder PNG"]
OfflineCheck --> |No| Validate["Validate URL"]
Validate --> |Valid| Allow
Validate --> |Invalid| Block["Block Resource"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:146-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L175)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [ArticleDetailActivity.kt:550-560](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L550-L560)

**Section sources**
- [ArticleDetailActivity.kt:146-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L175)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [ArticleDetailActivity.kt:550-560](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L550-L560)

### OfflineReadingCapabilities
Offline reading is implemented through:
- Connectivity detection during activity lifecycle.
- Re-rendering when connectivity changes.
- Blocking image network requests while offline and substituting placeholders.
- Using stored reader HTML, article content, or description without requiring network access.
- Avoiding full-content fetching while offline.

```mermaid
stateDiagram-v2
[*] --> Online
Online --> Offline : "Network Lost"
Offline --> Online : "Network Restored"
Online --> Rendering : "Load Article"
Offline --> Rendering : "Load Cached/Stored Content"
Rendering --> [*]
```

**Diagram sources**
- [ArticleDetailActivity.kt:99-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L99-L115)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)

**Section sources**
- [ArticleDetailActivity.kt:99-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L99-L115)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)

### ExternalLinkHandling
External links are handled securely:
- Any main-frame navigation attempt is redirected to the system browser.
- URLs are validated through the same strict policy used by the sanitizer.
- Invalid or unsafe URLs show a user-facing message instead of navigating.
- JSON Feed external destinations are labeled clearly and opened only via the validated URL path.

```mermaid
sequenceDiagram
participant WebView as "WebView"
participant Activity as "ArticleDetailActivity"
participant Sanitizer as "HtmlSanitizer"
participant Browser as "System Browser"
WebView->>Activity : shouldOverrideUrlLoading(url)
Activity->>Sanitizer : validatedArticleUrl(url)
Sanitizer-->>Activity : Valid URL or null
alt Valid URL
Activity->>Browser : ACTION_VIEW(valid URL)
else Invalid URL
Activity->>Activity : Show unsafe link message
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:134-155](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L134-L155)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)
- [HtmlSanitizer.kt:60-76](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L76)

**Section sources**
- [ArticleDetailActivity.kt:134-155](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L134-L155)
- [ArticleDetailActivity.kt:225-243](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L225-L243)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)
- [HtmlSanitizer.kt:60-76](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L76)

### ContentRenderingOptimization
Rendering avoids unnecessary work:
- A signature based on article identity, feed identity, link, content and description sizes/hashes, and offline state prevents redundant WebView reloads.
- Full-text extraction is attempted only when feed settings enable it and both content and description are empty.
- Extracted HTML is persisted separately so subsequent reads do not require another network fetch.
- The WebView loads HTML with a validated base URL so relative resources resolve consistently.
- Styles ensure responsive images and consistent theme colors.

```mermaid
flowchart TD
Entry(["renderBodyIfNeeded"]) --> ComputeSig["Compute Render Signature"]
ComputeSig --> SameSig{"Signature Unchanged?"}
SameSig --> |Yes| Skip["Skip Reload"]
SameSig --> |No| ChooseSource["Choose Reader HTML / Content / Description / Empty State"]
ChooseSource --> Sanitize["Sanitize Content"]
Sanitize --> Wrap["Wrap With Theme and Viewport"]
Wrap --> Load["WebView.loadDataWithBaseURL"]
Load --> Done(["Render Complete"])
```

**Diagram sources**
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)

**Section sources**
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)

## Dependency Analysis
The reader depends on:
- Repository for observing and updating article state and saving extracted reader content.
- RssParser for fetching full article pages when enabled.
- ReadabilityExtractor for turning full pages into sanitized readable HTML.
- HtmlSanitizer for enforcing tag/attribute allowlists and URL safety.
- WebView for rendering HTML and intercepting resources.

```mermaid
graph LR
Activity["ArticleDetailActivity"] --> Repo["Repository"]
Activity --> Parser["RssParser"]
Activity --> Extractor["ReadabilityExtractor"]
Activity --> Sanitizer["HtmlSanitizer"]
Activity --> WebView["WebView"]
Extractor --> Sanitizer
Parser --> Repo
```

**Diagram sources**
- [ArticleDetailActivity.kt:189-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L329)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [RssParser.kt:311-320](file://app/src/main/java/com/newsreader/service/RssParser.kt#L311-L320)

**Section sources**
- [ArticleDetailActivity.kt:189-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L329)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [RssParser.kt:311-320](file://app/src/main/java/com/newsreader/service/RssParser.kt#L311-L320)

## PerformanceConsiderations
- HTML size limits: Both the sanitizer and extractor enforce maximum input/render sizes to protect memory and reduce parsing time.
- Signature-based reloads: Avoids expensive WebView reflows unless article content or offline state changes.
- Separate reader table: Extracted HTML is isolated from feed content so routine sync operations do not invalidate cached reader text.
- Minimal WebView permissions: Disabling JavaScript, file access, and mixed content reduces attack surface and processing overhead.
- Offline image placeholders: Prevents network stalls and keeps layout stable when images cannot load.
- Full-text fetch gating: Full-page fetching occurs only when explicitly enabled and necessary.

[No sources needed since this section provides general guidance]

## TroubleshootingGuide
Common issues and resolutions:
- WebView shows blank or truncated content:
  - Check whether the article exceeded the sanitizer’s render character limit.
  - Verify that the content fallback chain did not fall back to an empty state.
  - Confirm that the base URL is valid and that relative image paths were resolved.
- Images not loading:
  - If offline, images are intentionally replaced with placeholders.
  - If online, verify that image URLs pass sanitizer validation and are HTTP(S).
- External links not opening:
  - Ensure the URL passes the strict validator; non-HTTP(S) or malformed URLs are blocked.
  - Confirm that a system browser is installed to handle the intent.
- Full-text extraction not appearing:
  - Full-text retrieval requires feed settings to enable it, a valid article link, and empty content/description.
  - Extraction must succeed and produce non-empty sanitized HTML.
- Memory or performance problems with large articles:
  - Expect the sanitizer to return a safe “too large” message for oversized documents.
  - Prefer opening the original page in the browser for extremely large content.

**Section sources**
- [HtmlSanitizer.kt:11-16](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L11-L16)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

## Conclusion
The Article Reading feature combines a secure WebView, strict HTML sanitization, a robust readability extraction pipeline, and careful offline handling to deliver a safe and usable reading experience. Its architecture isolates risky operations, validates all external references, and optimizes rendering to minimize unnecessary work. For customization, developers can adjust theme injection, image styling, and menu behaviors, while troubleshooting should focus on URL validation, size limits, offline image behavior, and full-text extraction conditions.

[No sources needed since this section summarizes without analyzing specific files]