# Article Display & Rendering

<cite>
**Referenced Files in This Document**
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [activity_article_detail.xml](file://app/src/main/res/layout/activity_article_detail.xml)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [colors.xml](file://app/src/main/res/values/colors.xml)
- [colors.xml (night)](file://app/src/main/res/values-night/colors.xml)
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
This document explains the article display and rendering system used by the app’s reader screen. It covers WebView configuration, security hardening, content loading pipeline, offline mode handling, image placeholder behavior, responsive design, theme integration, accessibility features, user interactions, custom styling, error states, and performance techniques for large articles.

The reader is implemented as an Activity that hosts a WebView. Content is sourced from local feed data, optional full-text extraction, or fallback summaries. All HTML entering the WebView is sanitized, validated, and wrapped with safe, theme-aware CSS. External navigation is intentionally redirected to the system browser, while network requests are intercepted to enforce strict URL policies and offline image placeholders.

## Project Structure
The article display feature spans UI, service, resource, and test layers:

- UI layer: `ArticleDetailActivity` owns the layout, WebView lifecycle, menu actions, and rendering decisions.
- Service layer: `HtmlSanitizer` and `ReadabilityExtractor` provide secure sanitization and optional readable-body extraction.
- Resources: Layout defines the toolbar, header scroll area, offline banner, and WebView; color resources define light and dark themes including placeholder colors.
- Tests: Device tests assert WebView security settings, request interception, link handling, rotation safety, and rendered output.

```mermaid
graph TB
A["ArticleDetailActivity<br/>UI entry point"] --> B["WebView<br/>content renderer"]
A --> C["HtmlSanitizer<br/>URL + tag allowlist"]
A --> D["ReadabilityExtractor<br/>full-text extraction"]
A --> E["Repository / Database<br/>article + reader content"]
A --> F["DownloadStore<br/>playable media state"]
A --> G["NetworkStatus<br/>offline detection"]
H["Layout: activity_article_detail.xml<br/>toolbar, header, offline banner, WebView"] --> A
I["Colors: values/colors.xml<br/>values-night/colors.xml"] --> A
```

**Diagram sources**
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [activity_article_detail.xml:1-124](file://app/src/main/res/layout/activity_article_detail.xml#L1-L124)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [ReadabilityExtractor.kt:14-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L14-L66)
- [colors.xml:1-34](file://app/src/main/res/values/colors.xml#L1-L34)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)

**Section sources**
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [activity_article_detail.xml:1-124](file://app/src/main/res/layout/activity_article_detail.xml#L1-L124)

## Core Components
- ArticleDetailActivity: Orchestrates WebView setup, content loading, offline handling, menu actions, and lifecycle cleanup.
- HtmlSanitizer: Sanitizes HTML, validates URLs, resolves references safely, and enforces size limits.
- ReadabilityExtractor: Extracts readable body, title, and byline from full pages, returning only sanitized HTML.
- Layout and Theme: Constraint-based layout with Material-style overlays and theme-aware colors for background, text, links, and image placeholders.

Key responsibilities:
- WebView security: JavaScript disabled, file/content access disabled, mixed content blocked, safe browsing enabled when available.
- Content pipeline: Prefer reader HTML, then summary, then description, then explicit empty state.
- Offline mode: Show offline banner, replace images with placeholders, avoid network calls for images.
- Responsive design: Viewport meta tag, wide viewport, overview mode, and CSS max-width rules.
- Accessibility: Title marked as heading, offline status announced politely, external notice clickable.
- User interaction: Share, open in browser, download, play downloaded media, mark read/unread, favorite toggle.

**Section sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [activity_article_detail.xml:95-121](file://app/src/main/res/layout/activity_article_detail.xml#L95-L121)

## Architecture Overview
The rendering flow starts when the activity observes the current article. Depending on connectivity and feed settings, it may fetch full content, extract readability, sanitize, and wrap the HTML before loading into the WebView. Network requests are intercepted to block unsafe URLs and serve offline image placeholders.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant Repo as "NewsRepository"
participant Parser as "RssParser"
participant Reader as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant WebView as "WebView"
User->>Activity : Open article
Activity->>Repo : observeArticleById(articleId)
Repo-->>Activity : Article stream
Activity->>Activity : applyArticleMetadata()
Activity->>Activity : renderBodyIfNeeded()
alt Full-text requested and not offline
Activity->>Parser : fetchFullContent(link)
Parser-->>Activity : raw HTML
Activity->>Reader : extract(rawHTML, link)
Reader-->>Activity : ReaderDocument?
Activity->>Repo : saveReaderContent(...)
end
Activity->>Sanitizer : sanitize(content, link)
Sanitizer-->>Activity : sanitized HTML
Activity->>WebView : loadDataWithBaseURL(wrapHtml(sanitized))
Note over WebView : Intercepts requests<br/>Blocks unsafe URLs<br/>Serves offline image placeholders
```

**Diagram sources**
- [ArticleDetailActivity.kt:189-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L329)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

## Detailed Component Analysis

### WebView Configuration and Security
WebView is configured with a hardened policy:
- JavaScript disabled.
- File and content access disabled.
- Universal access from file URLs disabled.
- Mixed content never allowed.
- Safe browsing enabled when supported.
- Custom WebViewClient intercepts all URL loads:
  - Main frame navigations are opened in the system browser.
  - Subframe navigations remain within the reader but are still subject to URL validation.
  - Non-validated resources return empty responses; images are replaced with placeholders when offline.

```mermaid
flowchart TD
Start(["WebView Request"]) --> CheckMain{"Is main frame?"}
CheckMain --> |Yes| OpenBrowser["Open in system browser"]
CheckMain --> |No| ValidateUrl["Validate URL via HtmlSanitizer"]
ValidateUrl --> Valid{"Valid HTTP(S) URL?"}
Valid --> |No| BlockEmpty["Return empty response"]
Valid --> |Yes| IsImage{"Is image request?"}
IsImage --> |Yes| OfflineCheck{"Offline mode?"}
OfflineCheck --> |Yes| Placeholder["Serve offline placeholder PNG"]
OfflineCheck --> |No| Allow["Allow real image load"]
IsImage --> |No| Allow
OpenBrowser --> End(["Handled"])
BlockEmpty --> End
Placeholder --> End
Allow --> End
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)
- [HtmlSanitizer.kt:60-76](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L76)

**Section sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)
- [ArticleReaderSecurityDeviceTest.kt:313-335](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L313-L335)

### Content Loading Pipeline
The pipeline selects content in this order:
1. Reader HTML (from database or fetched full-text extraction).
2. Feed-provided content field.
3. Description field.
4. Explicit empty state with a link to the original page.

Before rendering, HTML is sanitized and wrapped with theme-aware CSS. The base URL for relative links is the validated article link.

```mermaid
flowchart TD
Entry(["renderBodyIfNeeded"]) --> Signature["Compute signature<br/>id/feed/link/content/description/offline"]
Signature --> Cached{"Signature unchanged?"}
Cached --> |Yes| Exit(["Skip reload"])
Cached --> |No| FetchFeed["Fetch feed metadata"]
FetchFeed --> ReaderRequested{"Full-text requested<br/>and no stored reader HTML?"}
ReaderRequested --> |Yes| FetchFull["RssParser.fetchFullContent(link)"]
FetchFull --> Extract["ReadabilityExtractor.extract(html, link)"]
Extract --> Persist["Save sanitized reader content"]
Persist --> UseReader["Use reader HTML"]
ReaderRequested --> |No| UseFallback["Use article.content or description"]
UseReader --> Sanitize["HtmlSanitizer.sanitize(raw, link)"]
UseFallback --> Sanitize
Sanitize --> Wrap["wrapHtml(sanitized)"]
Wrap --> Load["loadDataWithBaseURL(base, html)"]
Load --> Exit
```

**Diagram sources**
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)

### Offline Mode Handling
When offline:
- An offline banner is shown above the WebView.
- Image requests are intercepted and replaced with a neutral placeholder PNG.
- The rendering signature includes offline state, ensuring re-render when connectivity changes.
- Full-text fetching is skipped when offline.

```mermaid
stateDiagram-v2
[*] --> Online
Online --> Offline : "NetworkStatus.isOnline = false"
Offline --> Online : "Network restored"
Online --> Offline : "User opens article without connectivity"
Offline --> Online : "Resume and reconnect"
```

**Diagram sources**
- [ArticleDetailActivity.kt:99-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L99-L115)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)

**Section sources**
- [ArticleDetailActivity.kt:99-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L99-L115)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)

### Image Placeholder System
- In offline mode, every image receives a CSS box with minimum width and height, a background color, and a border color derived from theme resources.
- At request time, any image URL is intercepted and replaced with a small embedded PNG placeholder.
- This keeps layout stable and makes missing images obvious.

```mermaid
flowchart TD
ImgTag["<img src=...>"] --> Detect["isImageUrl(url)"]
Detect --> Offline{"offline == true"}
Offline --> |Yes| Placeholder["WebResourceResponse(PNG placeholder)"]
Offline --> |No| Normal["Normal image load"]
Placeholder --> Render["Stable placeholder box"]
Normal --> Render
```

**Diagram sources**
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)
- [colors.xml:28-31](file://app/src/main/res/values/colors.xml#L28-L31)
- [colors.xml (night):27-29](file://app/src/main/res/values-night/colors.xml#L27-L29)

**Section sources**
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)

### Responsive Design Implementation
- WebView uses overview mode and wide viewport.
- Wrapped HTML sets viewport meta tag to device width and scale 1.0.
- Images use max-width 100% and auto height.
- Body padding and line-height improve readability across screen sizes.

```mermaid
flowchart TD
Config["WebView settings<br/>overview + wide viewport"] --> Meta["Viewport meta<br/>width=device-width, initial-scale=1.0"]
Meta --> Css["CSS rules<br/>max-width: 100%; height: auto"]
Css --> Render["Responsive article layout"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-133](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L133)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)

**Section sources**
- [ArticleDetailActivity.kt:117-133](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L133)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)

### Theme Integration
- Background, text, and link colors are injected into the WebView’s CSS using theme color resources.
- Light and dark themes share the same color role names; night resources override values.
- Placeholder colors adapt automatically to theme.

```mermaid
classDiagram
class Colors {
+color_background
+color_on_background
+color_primary
+image_placeholder_background
+image_placeholder_foreground
}
class ArticleDetailActivity {
+cssColor(resId) String
+wrapHtml(content) String
}
Colors <.. ArticleDetailActivity : "reads theme colors"
```

**Diagram sources**
- [colors.xml:1-34](file://app/src/main/res/values/colors.xml#L1-L34)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)

**Section sources**
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [colors.xml:1-34](file://app/src/main/res/values/colors.xml#L1-L34)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)

### Accessibility Features
- Article title is marked as an accessibility heading.
- Offline status text uses a polite live region so assistive technologies announce it without interrupting.
- External destination notice is clickable and visible when applicable.

```mermaid
flowchart TD
Title["Article title TextView"] --> Heading["ViewCompat.setAccessibilityHeading(true)"]
OfflineBanner["Offline status TextView"] --> LiveRegion["android:accessibilityLiveRegion='polite'"]
ExternalNotice["External notice TextView"] --> Clickable["setOnClickListener(openInBrowser)"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:206-223](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L206-L223)
- [activity_article_detail.xml:95-111](file://app/src/main/res/layout/activity_article_detail.xml#L95-L111)

**Section sources**
- [ArticleDetailActivity.kt:206-223](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L206-L223)
- [activity_article_detail.xml:95-111](file://app/src/main/res/layout/activity_article_detail.xml#L95-L111)

### User Interaction Handling
- Share article: creates a send intent with title and link.
- Open in browser: validates URL and launches ACTION_VIEW.
- Download: enqueues article download and shows quantity feedback.
- Play downloaded media: uses FileProvider to launch an external player with scoped URI permissions.
- Mark read/unread: updates repository state.
- Favorite toggle: updates repository state and refreshes menu icon.

```mermaid
sequenceDiagram
participant User as "User"
participant Menu as "Toolbar Menu"
participant Activity as "ArticleDetailActivity"
participant Repo as "NewsRepository"
participant Downloader as "DownloadScheduler"
participant Player as "External Media Player"
User->>Menu : Tap action
alt Share
Menu->>Activity : shareArticle()
Activity-->>User : System share chooser
else Open in browser
Menu->>Activity : openInBrowser()
Activity->>Activity : validate URL
Activity-->>User : Launch browser
else Download
Menu->>Activity : enqueueArticle()
Activity->>Downloader : enqueueArticle(articleId)
Activity-->>User : Toast feedback
else Play downloaded media
Menu->>Activity : playDownloadedMedia()
Activity->>Player : Intent.ACTION_VIEW with FileProvider URI
else Mark read/unread
Menu->>Activity : updateReadStatus()
Activity->>Repo : updateReadStatus(articleId, flag)
else Favorite
Menu->>Activity : updateFavoriteStatus()
Activity->>Repo : updateFavoriteStatus(articleId, newStatus)
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:407-488](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L407-L488)
- [ArticleDetailActivity.kt:494-514](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L494-L514)
- [ArticleDetailActivity.kt:516-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L516-L536)

**Section sources**
- [ArticleDetailActivity.kt:407-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L407-L536)

### Custom Styling and Error States
- Custom styling is applied through the wrapper HTML:
  - Body font family, padding, line-height, background, and text color.
  - Link color from theme primary.
  - Image rules for responsive sizing and offline placeholder boxes.
- Error states include:
  - Explicit empty state when no reader text, summary, or description exists, with a link to open the original page.
  - Toast messages for missing media, no browser, or unsafe links.
  - Offline banner indicating limited functionality.

```mermaid
flowchart TD
Style["wrapHtml() injects CSS"] --> Body["body styles<br/>font, padding, colors"]
Style --> Links["a styles<br/>link color"]
Style --> Images["img styles<br/>responsive + offline placeholder"]
EmptyState["noArticleTextBody()"] --> Message["Localized message"]
EmptyState --> OriginalLink["Safe link to original page"]
Errors["Toast + Banner"] --> Feedback["User-visible error feedback"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)
- [ArticleDetailActivity.kt:390-405](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L390-L405)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

**Section sources**
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)
- [ArticleDetailActivity.kt:390-405](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L390-L405)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

## Dependency Analysis
The rendering system depends on:
- Repository for article and reader content streams.
- RssParser for full-text fetching.
- ReadabilityExtractor for extracting readable content.
- HtmlSanitizer for sanitization and URL validation.
- DownloadStore for playable media observation.
- NetworkStatus for offline detection.
- Layout and theme resources for UI structure and colors.

```mermaid
graph LR
Activity["ArticleDetailActivity"] --> Repo["NewsRepository"]
Activity --> Parser["RssParser"]
Activity --> Reader["ReadabilityExtractor"]
Activity --> Sanitizer["HtmlSanitizer"]
Activity --> Store["DownloadStore"]
Activity --> Net["NetworkStatus"]
Layout["activity_article_detail.xml"] --> Activity
Theme["colors.xml / values-night/colors.xml"] --> Activity
```

**Diagram sources**
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [activity_article_detail.xml:1-124](file://app/src/main/res/layout/activity_article_detail.xml#L1-L124)
- [colors.xml:1-34](file://app/src/main/res/values/colors.xml#L1-L34)
- [colors.xml (night):1-30](file://app/src/main/res/values-night/colors.xml#L1-L30)

**Section sources**
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)

## Performance Considerations
- Avoid unnecessary re-renders:
  - Signature-based check prevents reloading when article content or offline state has not changed.
- Offload heavy parsing:
  - Readability extraction runs on a default dispatcher.
  - Sanitization runs off the main thread.
- Bound input sizes:
  - HtmlSanitizer caps rendered characters and URL lengths.
  - ReadabilityExtractor caps input HTML length and title/byline lengths.
- Minimize network usage:
  - Full-text fetching occurs only when enabled and no stored reader content exists.
  - Offline mode avoids image network requests.
- Efficient memory management:
  - WebView is stopped, removed from its parent, and destroyed in onDestroy.
  - Lifecycle scope is canceled before view destruction.

Recommendations:
- Keep reader HTML cached to avoid repeated extraction.
- Monitor large images and consider lazy loading strategies if needed.
- Use the existing signature mechanism to coalesce rapid state changes.
- Ensure offline banner visibility does not cause layout thrashing.

**Section sources**
- [ArticleDetailActivity.kt:250-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L329)
- [ArticleDetailActivity.kt:538-548](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L538-L548)
- [HtmlSanitizer.kt:10-16](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L16)
- [ReadabilityExtractor.kt:24-26](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L24-L26)

## Troubleshooting Guide
Common issues and resolutions:
- WebView shows blank content:
  - Verify sanitized HTML is non-empty and not capped by MAX_RENDER_CHARACTERS.
  - Confirm base URL is valid and points to an HTTP(S) source.
- Images not loading offline:
  - Ensure offline banner is visible and placeholder CSS is applied.
  - Confirm image URL interception returns placeholder PNG.
- Links opening inside reader unexpectedly:
  - Check WebViewClient overrides; main frame navigations should open in browser.
- Unsafe content appearing:
  - Validate that HtmlSanitizer removes dangerous tags and attributes.
  - Review tests asserting malicious content is stripped.
- Crash on rotation:
  - Ensure lifecycle scope cancellation and WebView destruction occur in onDestroy.
  - Verify state restoration does not trigger duplicate renders.

Validation references:
- Security settings assertions confirm JavaScript, file access, content access, universal access, window opening, multiple windows, mixed content, and safe browsing behavior.
- Device tests assert that malicious payloads do not render and that safe content persists.

**Section sources**
- [ArticleReaderSecurityDeviceTest.kt:138-167](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L138-L167)
- [ArticleReaderSecurityDeviceTest.kt:313-335](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L313-L335)
- [ArticleDetailActivity.kt:538-548](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L538-L548)

## Conclusion
The article display and rendering system prioritizes security, reliability, and usability. WebView is hardened against script execution and unsafe resource access. Content is sanitized and validated before rendering, with robust fallbacks and explicit empty states. Offline mode provides clear visual feedback and stable image placeholders. Theme integration ensures consistent appearance across light and dark modes. Accessibility features support assistive technologies, and user interactions are handled safely with external navigation and scoped file sharing. Performance optimizations prevent unnecessary work and bound resource consumption, making the reader suitable for large articles.