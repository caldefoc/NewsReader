# WebView Security Configuration

<cite>
**Referenced Files in This Document**
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [ArticleDetailSecurityTest.kt](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt)
- [ArticleReaderSecurityDeviceTest.kt](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt)
- [lint-baseline.xml](file://app/lint-baseline.xml)
- [NewsReader-Release-Readiness-Analysis.md](file://NewsReader-Release-Readiness-Analysis.md)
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
This document explains how the article reader secures its WebView rendering. It covers:
- WebView security settings applied to prevent script execution, local file access, mixed content, and unsafe navigation.
- URL interception that validates external links and blocks potentially malicious resources.
- HTML sanitization used to prevent cross-site scripting (XSS).
- Safe Browsing integration for additional threat detection.
- Security implications and guidance for maintaining secure WebView configurations.

The implementation is centered around the article detail screen and a dedicated HTML sanitizer. Tests verify both unit-level behavior and real-device WebView behavior.

## Project Structure
WebView security is implemented in two main layers:
- The activity layer configures WebView settings, intercepts URLs, and controls resource loading.
- The sanitizer layer cleans untrusted HTML and validates references before they reach the WebView.

```mermaid
graph TB
Activity["ArticleDetailActivity<br/>WebView configuration and URL interception"] --> Sanitizer["HtmlSanitizer<br/>HTML sanitization and URL validation"]
Activity --> WebView["Android WebView"]
Sanitizer --> Jsoup["Jsoup Cleaner and Safelist"]
Activity --> Browser["External Browser Intent"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-157](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L157)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)

**Section sources**
- [ArticleDetailActivity.kt:117-157](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L157)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)

## Core Components
- WebView configuration: Disables JavaScript, disables file and content access, restricts window opening, sets strict mixed content policy, and enables Safe Browsing when supported.
- URL interception: All main-frame navigation is redirected to the system browser; subframe requests are allowed only if validated.
- Resource filtering: Image requests are blocked while offline with a placeholder; non-image requests are filtered through an allowlist based on sanitized article URLs.
- HTML sanitization: Dangerous tags and attributes are removed; only safe structural elements remain; all links and image sources are resolved against the original article URL and revalidated.

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)

## Architecture Overview
The reader renders article content safely by combining strict WebView defaults, explicit URL interception, and pre-render HTML sanitization.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant WebView as "WebView"
participant Client as "WebViewClient"
participant Sanitizer as "HtmlSanitizer"
participant Browser as "System Browser"
User->>Activity : Open article
Activity->>WebView : Configure security settings
Activity->>Sanitizer : Sanitize raw HTML
Sanitizer-->>Activity : Cleaned HTML
Activity->>WebView : Load cleaned HTML with base URL
WebView->>Client : Request external link
Client->>Browser : Launch external intent
Client-->>WebView : Block navigation inside reader
WebView->>Client : Request image or resource
Client->>Sanitizer : Validate URL
Sanitizer-->>Client : Allow or block
Client-->>WebView : Return response or block
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [HtmlSanitizer.kt:30-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L98)

## Detailed Component Analysis

### WebView Security Settings
The activity applies a hardened set of WebView settings:
- JavaScript disabled to prevent script execution from untrusted feed content.
- File access disabled to prevent reading local files.
- Content access disabled to prevent accessing Android content URIs.
- File access from file URLs disabled to prevent cross-origin file reads.
- Universal file access disabled to prevent arbitrary file access across origins.
- Automatic window opening disabled to prevent pop-ups.
- Multiple windows disabled to reduce attack surface.
- Mixed content mode set to never allow, blocking HTTP resources loaded over HTTPS contexts.
- Safe Browsing enabled when supported by the platform.

These settings are verified by tests asserting each flag and the mixed content policy.

```mermaid
flowchart TD
Start(["WebView Initialization"]) --> DisableJS["Disable JavaScript"]
DisableJS --> DisableFileAccess["Disable file access"]
DisableFileAccess --> DisableContentAccess["Disable content access"]
DisableContentAccess --> DisableFileFromFiles["Disable file access from file URLs"]
DisableFileFromFiles --> DisableUniversalAccess["Disable universal file access"]
DisableUniversalAccess --> DisablePopups["Disable automatic window opening"]
DisablePopups --> DisableMultipleWindows["Disable multiple windows"]
DisableMultipleWindows --> MixedContent["Set mixed content to never allow"]
MixedContent --> SafeBrowsing["Enable Safe Browsing if supported"]
SafeBrowsing --> End(["Hardened WebView ready"])
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-133](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L133)

**Section sources**
- [ArticleDetailActivity.kt:117-133](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L133)
- [ArticleDetailSecurityTest.kt:98-113](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L98-L113)
- [ArticleReaderSecurityDeviceTest.kt:313-335](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L313-L335)

### URL Interception Mechanism
The WebViewClient overrides URL loading to enforce controlled navigation:
- Main-frame navigation is always intercepted and opened in the system browser.
- Subframe navigation remains within the reader but is still subject to resource filtering.
- Both legacy string-based and modern request-based overloads are handled.

This prevents the reader from navigating away internally and ensures external links are handled outside the app’s WebView context.

```mermaid
sequenceDiagram
participant WebView as "WebView"
participant Client as "WebViewClient"
participant Browser as "System Browser"
WebView->>Client : shouldOverrideUrlLoading(url)
Client->>Browser : openInBrowser(url)
Client-->>WebView : true (navigation consumed)
WebView->>Client : shouldOverrideUrlLoading(request)
alt main frame
Client->>Browser : openInBrowser(request.url)
Client-->>WebView : true
else subframe
Client-->>WebView : true (allow subframe)
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:134-144](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L134-L144)

**Section sources**
- [ArticleDetailActivity.kt:134-144](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L134-L144)
- [ArticleDetailSecurityTest.kt:206-220](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L206-L220)
- [ArticleReaderSecurityDeviceTest.kt:150-166](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L150-L166)

### Resource Filtering Logic
Resource interception protects against unwanted network calls and local resource exposure:
- While offline, image requests return a neutral placeholder instead of attempting network access.
- Non-image requests are allowed only if the URL passes the sanitizer’s article URL validation.
- Invalid or dangerous URLs receive an empty plain-text response to avoid leaking information.

This logic ensures images render safely offline and that only validated resources load online.

```mermaid
flowchart TD
Start(["shouldInterceptRequest"]) --> OfflineCheck{"Offline and image?"}
OfflineCheck --> |Yes| Placeholder["Return offline placeholder PNG"]
OfflineCheck --> |No| Validate["Validate URL via HtmlSanitizer"]
Validate --> Allowed{"Valid article URL?"}
Allowed --> |Yes| Allow["Return null (allow normal load)"]
Allowed --> |No| Block["Return empty text/plain response"]
Placeholder --> End(["Response returned"])
Allow --> End
Block --> End
```

**Diagram sources**
- [ArticleDetailActivity.kt:146-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L170)
- [HtmlSanitizer.kt:60-76](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L76)

**Section sources**
- [ArticleDetailActivity.kt:146-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L146-L175)
- [ArticleDetailSecurityTest.kt:222-232](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L222-L232)

### HTML Sanitization and XSS Prevention
The sanitizer removes dangerous elements and attributes, allowing only a safe subset of structural HTML:
- Dangerous tags such as script, iframe, object, embed, svg, math, form, input, and others are removed.
- Only safe attributes like id, title, href, src, alt, start, colspan, rowspan, scope are retained.
- Links and image sources are resolved against the original article URL and revalidated.
- Oversized content is rejected early to prevent memory exhaustion.
- Forbidden characters and malformed URIs are rejected.

This approach prevents XSS by stripping executable content and ensuring references cannot escape the intended domain.

```mermaid
classDiagram
class HtmlSanitizer {
+sanitize(html, articleLink) String
+validatedArticleUrl(url) String?
-resolveReference(reference, base) String?
-hasForbiddenCharacters(value) Boolean
}
class JsoupCleaner {
+clean(document) Document
}
class Safelist {
+addTags(...)
+addAttributes(tag, attrs...)
}
HtmlSanitizer --> JsoupCleaner : "uses"
HtmlSanitizer --> Safelist : "uses"
```

**Diagram sources**
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)

**Section sources**
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [ArticleDetailSecurityTest.kt:115-154](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L115-L154)
- [ArticleReaderSecurityDeviceTest.kt:138-149](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L138-L149)

### Safe Browsing Integration
Safe Browsing is enabled conditionally when the platform supports it. This provides an additional layer of protection against known malicious sites and phishing resources.

Tests assert that Safe Browsing remains enabled when supported by the current WebView provider.

**Section sources**
- [ArticleDetailActivity.kt:130-132](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L130-L132)
- [ArticleReaderSecurityDeviceTest.kt:325-333](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L325-L333)

### Security Implications of Each Setting
- JavaScript disabled: Prevents execution of malicious scripts embedded in feeds.
- File access restrictions: Prevents reading sensitive local files or assets.
- Mixed content blocking: Prevents insecure HTTP resources from being loaded in HTTPS contexts.
- Safe Browsing: Adds threat intelligence-based protection for risky URLs.
- URL interception: Ensures external navigation leaves the WebView, reducing in-app exploitation risk.
- Resource filtering: Limits network access and prevents loading of dangerous or unintended resources.
- HTML sanitization: Removes executable content and enforces safe attribute sets, mitigating XSS.

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)

## Dependency Analysis
WebView security depends on:
- The activity layer for WebView lifecycle and client configuration.
- The sanitizer for content cleaning and URL validation.
- Tests for verifying security policies under simulated and real device conditions.
- Lint baselines capturing known security warnings, including JavaScript enablement concerns.

```mermaid
graph LR
A["ArticleDetailActivity.kt"] --> B["HtmlSanitizer.kt"]
C["ArticleDetailSecurityTest.kt"] --> A
D["ArticleReaderSecurityDeviceTest.kt"] --> A
E["lint-baseline.xml"] --> A
F["NewsReader-Release-Readiness-Analysis.md"] --> A
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [ArticleDetailSecurityTest.kt:98-113](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L98-L113)
- [ArticleReaderSecurityDeviceTest.kt:313-335](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L313-L335)
- [lint-baseline.xml:385-394](file://app/lint-baseline.xml#L385-L394)
- [NewsReader-Release-Readiness-Analysis.md:261-275](file://NewsReader-Release-Readiness-Analysis.md#L261-L275)

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [ArticleDetailSecurityTest.kt:98-113](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L98-L113)
- [ArticleReaderSecurityDeviceTest.kt:313-335](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L313-L335)
- [lint-baseline.xml:385-394](file://app/lint-baseline.xml#L385-L394)
- [NewsReader-Release-Readiness-Analysis.md:261-275](file://NewsReader-Release-Readiness-Analysis.md#L261-L275)

## Performance Considerations
- Sanitization runs off the main thread to avoid UI jank.
- Early size checks prevent parsing oversized HTML.
- Offline image placeholders avoid unnecessary network timeouts.
- WebView destruction stops loading and releases resources promptly.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their indicators:
- JavaScript warnings in lint: Indicates potential XSS risk if JS is enabled; review WebView settings and sanitize all user-supplied HTML.
- Mixed content errors: Occur when HTTP resources are loaded in HTTPS contexts; ensure mixed content is blocked and resources use HTTPS.
- External navigation not launching: Verify URL interception and browser availability; handle missing browser gracefully.
- Images not loading offline: Confirm offline placeholder logic and resource interception.
- Safe Browsing not enabled: Check feature support and platform version; tests assert enabling when available.

**Section sources**
- [lint-baseline.xml:385-394](file://app/lint-baseline.xml#L385-L394)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailSecurityTest.kt:248-253](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L248-L253)

## Conclusion
The article reader implements a layered WebView security model:
- Strict WebView settings disable dangerous capabilities.
- URL interception forces external navigation out of the WebView.
- Resource filtering limits network access and prevents local resource exposure.
- HTML sanitization removes executable content and validates references.
- Safe Browsing adds threat detection where supported.

Maintaining these protections requires keeping JavaScript disabled, validating all URLs, sanitizing untrusted HTML, and regularly reviewing WebView configuration against evolving platform behaviors and security best practices.

[No sources needed since this section summarizes without analyzing specific files]