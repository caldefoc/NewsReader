# Offline Content Handling

<cite>
**Referenced Files in This Document**   
- [NetworkStatus.kt](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [activity_article_detail.xml](file://app/src/main/res/layout/activity_article_detail.xml)
- [image_placeholder.xml](file://app/src/main/res/drawable/image_placeholder.xml)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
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
This document explains how the article reader handles offline content. It covers:
- How the app detects connectivity and switches between online and offline reading modes.
- How missing or unavailable images are replaced with placeholders while offline.
- How cached content is loaded, including full-text extraction, stored summaries, and user-downloaded media.
- How the UI indicates offline state and how re-rendering is triggered when network status changes.
- Error states for unavailable resources and fallback strategies when no readable body is available.

The goal is to make offline reading predictable: users should always see something meaningful, even if images cannot load or full-text extraction is not possible.

## Project Structure
Offline handling spans a small set of focused components:
- Connectivity detection utility used by the UI.
- The article detail screen that renders HTML, intercepts image requests, and updates its state on connectivity changes.
- Layout resources defining the offline banner and WebView container.
- Download model and worker for user-requested offline files.

```mermaid
graph TB
Network["NetworkStatus<br/>Connectivity check"] --> Reader["ArticleDetailActivity<br/>Reader lifecycle"]
Reader --> WebView["WebView<br/>HTML rendering"]
Reader --> Placeholder["Image placeholder logic<br/>Blocked image interception"]
Reader --> Banner["Offline banner<br/>Layout visibility"]
Reader --> Downloads["DownloadStore / DownloadWorker<br/>User-requested files"]
Reader --> Cache["Repository / Room<br/>Cached article + reader content"]
```

**Diagram sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [ArticleDetailActivity.kt:64-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L115)
- [activity_article_detail.xml:95-121](file://app/src/main/res/layout/activity_article_detail.xml#L95-L121)
- [DownloadWorker.kt:37-47](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L47)

**Section sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [ArticleDetailActivity.kt:64-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L115)
- [activity_article_detail.xml:95-121](file://app/src/main/res/layout/activity_article_detail.xml#L95-L121)

## Core Components
- Connectivity detector: A lightweight utility that answers whether the device currently has an internet-capable connection. It is used by the UI to decide whether to allow network access and whether to show the offline label.
- Article reader activity: Owns the WebView, observes the current article from the repository, decides which content to render, intercepts blocked resources, and reacts to connectivity changes.
- Offline banner: A layout element that becomes visible when the reader determines it is offline.
- Image placeholder system: While offline, image requests are intercepted and replaced with a neutral inline PNG; CSS styling reserves a visible box so layout remains stable.
- Cached content loading: The reader prefers stored full-text extraction, then falls back to stored summary or description, and finally shows an explicit empty state with a link to open the original page.
- User-requested downloads: Separate from background sync, these are explicitly saved files (images or playable media) managed through a download model and WorkManager worker.

**Section sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)
- [activity_article_detail.xml:95-121](file://app/src/main/res/layout/activity_article_detail.xml#L95-L121)
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)
- [DownloadWorker.kt:37-47](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L47)

## Architecture Overview
The offline flow centers on the article detail screen. When the activity starts, it checks connectivity and sets an internal offline flag. During `onResume`, it rechecks connectivity; if the state changed, it updates the offline label and re-renders the article body. The WebView client intercepts resource requests:
- Images are blocked while offline and replaced with a small embedded PNG.
- Non-article URLs are blocked unless they pass validation.
- Valid article resources are allowed to load normally.

```mermaid
sequenceDiagram
participant App as "ArticleDetailActivity"
participant Net as "NetworkStatus"
participant Repo as "NewsRepository"
participant Web as "WebView"
App->>Net : Check connectivity
Net-->>App : Online or offline
App->>Repo : Observe article by ID
Repo-->>App : Current article
App->>Web : Render sanitized HTML
Note over App,Web : If offline, image requests are intercepted
App->>Net : Recheck on resume
alt Connectivity changed
App->>App : Update offline flag
App->>Web : Re-render article body
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:64-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L64-L115)
- [ArticleDetailActivity.kt:189-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L204)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)

## Detailed Component Analysis

### Offline Detection Mechanism
The connectivity checker returns true only when the active network reports internet capability. On older Android versions, it falls back to legacy network info. Importantly, this utility answers connectivity, not data policy: a metered connection is still considered online.

Key behaviors:
- Returns false when no connectivity service is available.
- Uses API 23+ APIs when available; otherwise uses deprecated APIs safely.
- Is used by the reader to determine whether to block image requests and whether to show the offline banner.

```mermaid
flowchart TD
Start(["isOnline(context)"]) --> GetManager["Get ConnectivityManager"]
GetManager --> ManagerOk{"Manager available?"}
ManagerOk --> |No| ReturnFalse["Return false"]
ManagerOk --> |Yes| ApiCheck{"API >= M?"}
ApiCheck --> |No| Legacy["Use activeNetworkInfo.isConnected"]
ApiCheck --> |Yes| Modern["Get activeNetwork and capabilities"]
Legacy --> ReturnResult["Return connectivity result"]
Modern --> HasInternet{"Has INTERNET capability?"}
HasInternet --> |Yes| ReturnTrue["Return true"]
HasInternet --> |No| ReturnFalse
```

**Diagram sources**
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)

**Section sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)

### Placeholder Image System for Missing Images
While offline, any image request inside the WebView is intercepted and replaced with a small embedded PNG. This prevents accidental network access and gives users a clear visual cue that images are unavailable.

Implementation highlights:
- Image detection is based on URL path extensions such as `.png`, `.jpg`, `.jpeg`, `.gif`, `.webp`, `.bmp`, `.svg`, and `.avif`.
- The replacement response is a minimal PNG encoded in base64 and decoded lazily.
- CSS styling adds a minimum height and border around images when offline, keeping layout stable and making missing images obvious.

```mermaid
flowchart TD
Request["WebView image request"] --> Detect["Detect image URL extension"]
Detect --> Offline{"Is offline?"}
Offline --> |Yes| Replace["Return embedded placeholder PNG"]
Offline --> |No| Allow["Allow normal image load"]
Replace --> Stable["CSS reserves visible box"]
Allow --> Load["Load from network or cache"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)
- [ArticleDetailActivity.kt:550-560](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L550-L560)

Note: The vector drawable `image_placeholder.xml` defines a generic image icon asset, but the runtime offline placeholder shown in the reader is the embedded PNG returned by the WebView client.

**Section sources**
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:332-371](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L371)
- [ArticleDetailActivity.kt:550-560](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L550-L560)
- [image_placeholder.xml:1-19](file://app/src/main/res/drawable/image_placeholder.xml#L1-L19)

### Fallback Content Strategies
When rendering an article, the reader follows a clear priority chain:
1. Stored full-text extraction (reader content), if requested and available.
2. Stored article content (full text from feed).
3. Stored description.
4. Explicit empty state with a message and a link to open the original page.

Full-text extraction is attempted only when:
- The feed allows full-text retrieval.
- The article link is present.
- Both stored content and description are empty.
- The device is online at the time of rendering.

If full-text extraction succeeds, the sanitized HTML is persisted and later reused, improving offline readability.

```mermaid
flowchart TD
Start(["Render article"]) --> CheckReader["Reader content available?"]
CheckReader --> |Yes| UseReader["Use stored reader HTML"]
CheckReader --> |No| CheckContent["Stored content present?"]
CheckContent --> |Yes| UseContent["Use stored content"]
CheckContent --> |No| CheckDesc["Description present?"]
CheckDesc --> |Yes| UseDesc["Use description"]
CheckDesc --> |No| EmptyState["Show empty state with original link"]
UseReader --> Sanitize["Sanitize HTML"]
UseContent --> Sanitize
UseDesc --> Sanitize
Sanitize --> Render["Load into WebView"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)

**Section sources**
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)

### Connectivity Change Handling and Automatic Re-rendering
The reader tracks an internal offline flag. On `onResume`, it compares the current connectivity with the previous state. If they differ:
- The offline flag is updated.
- The offline banner visibility is refreshed.
- The body signature is invalidated.
- The article body is re-rendered using the new offline state.

This ensures that:
- Images switch from blocked placeholders to live loads when connectivity returns.
- Full-text extraction can be retried when the device goes online.
- The UI label accurately reflects the current connectivity.

```mermaid
sequenceDiagram
participant Activity as "ArticleDetailActivity"
participant Net as "NetworkStatus"
participant View as "UI"
participant Web as "WebView"
Activity->>Net : isOnline()
Net-->>Activity : New connectivity state
alt State changed
Activity->>View : Update offline banner
Activity->>Activity : Invalidate body signature
Activity->>Web : Re-render article body
else No change
Activity->>Activity : Keep current state
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:99-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L99-L115)
- [ArticleDetailActivity.kt:250-264](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L264)

**Section sources**
- [ArticleDetailActivity.kt:99-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L99-L115)
- [ArticleDetailActivity.kt:250-264](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L264)

### Offline Mode UI Indicators
The offline indicator is a dedicated TextView in the article detail layout. Its visibility is controlled by the offline flag:
- Visible when offline.
- Hidden when online.
- Positioned above the WebView so users immediately understand why images may be missing.

Accessibility attributes ensure the banner is announced appropriately.

```mermaid
classDiagram
class OfflineBanner {
+TextView offlineStatusText
+visibility : GONE | VISIBLE
+text : "@string/offline_banner"
+accessibilityLiveRegion : polite
}
class ArticleDetailActivity {
-offline : Boolean
+updateOfflineLabel() void
}
ArticleDetailActivity --> OfflineBanner : "controls visibility"
```

**Diagram sources**
- [activity_article_detail.xml:95-111](file://app/src/main/res/layout/activity_article_detail.xml#L95-L111)
- [ArticleDetailActivity.kt:112-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L112-L115)

**Section sources**
- [activity_article_detail.xml:95-111](file://app/src/main/res/layout/activity_article_detail.xml#L95-L111)
- [ArticleDetailActivity.kt:112-115](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L112-L115)

### Cached Content Loading
Cached content loading combines two layers:
- Repository-backed article rows provide title, description, and stored content.
- Reader content provides extracted full-text HTML when enabled and available.

The reader avoids unnecessary re-renders by computing a signature that includes article identity, content length/hash, and the offline flag. If the signature has not changed, the WebView is not rebuilt.

```mermaid
flowchart TD
Observe["Observe article from repository"] --> Metadata["Apply metadata and source/date"]
Metadata --> Signature["Compute render signature"]
Signature --> Changed{"Signature changed?"}
Changed --> |No| Skip["Skip re-render"]
Changed --> |Yes| Load["Load body with fallback chain"]
Load --> Sanitize["Sanitize HTML"]
Sanitize --> Display["Display in WebView"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:189-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L204)
- [ArticleDetailActivity.kt:250-264](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L264)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)

**Section sources**
- [ArticleDetailActivity.kt:189-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L204)
- [ArticleDetailActivity.kt:250-264](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L250-L264)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)

### Error States for Unavailable Resources
Several error paths are handled:
- Blocked non-article URLs return an empty plain-text response instead of leaving the reader unexpectedly.
- Invalid article links are rejected before opening in a browser.
- Empty articles show a friendly message with a link to open the original page.
- Download failures record a human-readable reason and terminal state rather than leaving items permanently pending.

```mermaid
flowchart TD
Resource["Resource request"] --> Validate["Validate URL"]
Validate --> |Invalid| Block["Block and return empty response"]
Validate --> |Valid| Type{"Image while offline?"}
Type --> |Yes| Placeholder["Return placeholder PNG"]
Type --> |No| Allow["Allow request"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:146-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L170)
- [ArticleDetailActivity.kt:390-405](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L390-L405)
- [DownloadWorker.kt:218-222](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L218-L222)

**Section sources**
- [ArticleDetailActivity.kt:146-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L170)
- [ArticleDetailActivity.kt:390-405](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L390-L405)
- [DownloadWorker.kt:218-222](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L218-L222)

### User Experience Considerations for Offline Reading
- Always show something: Even without images or full text, users see a banner, stable layout, and a way to open the original page.
- Make offline obvious: The banner and styled image boxes communicate that the reader is offline.
- Avoid accidental data use: Image requests are blocked while offline.
- Preserve reading state: Re-rendering only happens when necessary, reducing flicker and preserving scroll position where possible.
- Respect user policy: Downloads respect Wi-Fi-only settings and avoid roaming.

[No sources needed since this section summarizes UX guidance without analyzing specific code lines]

## Dependency Analysis
The offline handling components have clear boundaries:
- `NetworkStatus` is a pure utility used by the UI.
- `ArticleDetailActivity` depends on the repository for article data and on `NetworkStatus` for connectivity.
- `DownloadItem` and `DownloadWorker` are separate from background sync and represent user-requested offline storage.

```mermaid
graph LR
NetworkStatus["NetworkStatus"] --> ArticleDetail["ArticleDetailActivity"]
ArticleDetail --> Repository["NewsRepository"]
ArticleDetail --> WebView["WebView"]
DownloadItem["DownloadItem"] --> DownloadWorker["DownloadWorker"]
DownloadWorker --> Settings["SettingsRepository"]
```

**Diagram sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [ArticleDetailActivity.kt:49-73](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L73)
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)
- [DownloadWorker.kt:65-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L65-L75)

**Section sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [ArticleDetailActivity.kt:49-73](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L73)
- [DownloadItem.kt:35-74](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt#L35-L74)
- [DownloadWorker.kt:65-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L65-L75)

## Performance Considerations
- Avoid unnecessary WebView rebuilds by comparing a render signature that includes content length and hash.
- Block image requests while offline to prevent network overhead and keep the UI responsive.
- Stream downloads with bounded I/O to protect against large or hostile responses.
- Use lazy decoding for the embedded placeholder PNG to avoid allocating memory until needed.
- Re-check connectivity only on lifecycle transitions (`onResume`) rather than polling continuously.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:
- Images appear blank while offline: Expected behavior; images are replaced with placeholders.
- Full text does not load offline: Full-text extraction requires network; rely on stored content or description.
- Original page link is disabled: The URL failed validation; the reader blocks unsafe links.
- Download fails repeatedly: Check network policy (Wi-Fi-only, roaming), server errors, unsupported content types, or quota limits.
- Offline banner not visible: Verify the offline flag is set correctly and the banner view exists in the layout.

**Section sources**
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [ArticleDetailActivity.kt:266-329](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L329)
- [ArticleDetailActivity.kt:524-535](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L535)
- [DownloadWorker.kt:218-229](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L218-L229)

## Conclusion
The article reader implements a robust offline experience:
- Connectivity is checked at startup and on resume, triggering re-rendering when the state changes.
- Images are blocked while offline and replaced with a stable placeholder.
- Cached content is prioritized, with full-text extraction attempted only when appropriate.
- The UI clearly indicates offline mode and provides fallback actions.
- User-requested downloads are isolated from background sync and governed by strict network and storage policies.

Together, these mechanisms ensure that readers can continue consuming content reliably, even when network conditions are poor or absent.