# Security Considerations

<cite>
**Referenced Files in This Document**
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt)
- [network_security_config.xml](file://app/src/main/res/xml/network_security_config.xml)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [HtmlSanitizerTest.kt](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt)
- [ArticleDetailSecurityTest.kt](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt)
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
This document explains the security model implemented by NewsReader for handling untrusted article content and external network resources. It focuses on:

- HTML sanitization using Jsoup to prevent cross-site scripting and unsafe resource loading.
- HTTPS-only transport enforcement for feed and full-content fetching.
- WebView hardening, including disabled JavaScript, restricted file access, mixed-content blocking, and safe browsing.
- Input validation for URLs, links, and rendered references.
- Threat mitigation strategies covering XSS prevention, content filtering, safe external link handling, privacy protection, and robust error handling.

The goal is to make these security measures understandable for both developers and reviewers while providing concrete code-level references.

## Project Structure
Security-relevant implementation is spread across a small set of focused components:

- Reader HTML sanitization lives under the reader service package.
- URL policy and fetch transport live under the remote data package.
- WebView rendering and navigation controls live in the UI layer.
- Network security configuration is declared in Android resources.
- Tests cover unit, Robolectric, and device scenarios for sanitizer behavior and WebView security.

```mermaid
graph TB
subgraph "UI Layer"
Activity["ArticleDetailActivity"]
end
subgraph "Reader Processing"
Sanitizer["HtmlSanitizer"]
Parser["RssParser"]
end
subgraph "Remote Data"
Policy["FeedUrlPolicy"]
Fetcher["FeedFetcher"]
end
subgraph "System"
WebView["WebView"]
NetConfig["network_security_config.xml"]
end
Activity --> Sanitizer
Activity --> Parser
Parser --> Fetcher
Fetcher --> Policy
Activity --> WebView
Fetcher --> NetConfig
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-156](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L156)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [FeedFetcher.kt:25-47](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L47)
- [FeedUrlPolicy.kt:6-41](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L41)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

**Section sources**
- [ArticleDetailActivity.kt:117-156](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L156)
- [HtmlSanitizer.kt:10-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L58)
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [FeedFetcher.kt:25-47](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L47)
- [FeedUrlPolicy.kt:6-41](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L41)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

## Core Components
NewsReader’s security relies on five core components:

| Component | Responsibility | Security Role |
|---|---|---|
| HtmlSanitizer | Sanitizes article HTML and validates article URLs | Prevents XSS, removes dangerous elements, restricts attributes, enforces length limits, and resolves references safely |
| FeedUrlPolicy | Normalizes, deduplicates, parses, and validates feed URLs | Rejects malformed or unsafe URLs, enforces HTTPS-only fetching at runtime, and validates redirects |
| FeedFetcher | Performs HTTP(S) requests with bounded timeouts and body sizes | Enforces HTTPS-only transport, avoids automatic redirects, and caps response size |
| ArticleDetailActivity | Renders sanitized content in WebView and controls navigation | Hardens WebView settings, intercepts unsafe requests, and opens only validated external links |
| network_security_config.xml | Declares system trust anchors and cleartext policy | Disallows cleartext traffic by default and trusts only system certificates |

**Section sources**
- [HtmlSanitizer.kt:10-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L115)
- [FeedUrlPolicy.kt:6-55](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L55)
- [FeedFetcher.kt:25-47](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L47)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

## Architecture Overview
The security architecture separates concerns between input validation, content sanitization, transport enforcement, and rendering isolation.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant Sanitizer as "HtmlSanitizer"
participant WebView as "WebView"
participant Parser as "RssParser"
participant Fetcher as "FeedFetcher"
participant Policy as "FeedUrlPolicy"
participant System as "Android Network Stack"
User->>Activity : Open article
Activity->>Activity : Configure WebView security settings
Activity->>Sanitizer : sanitize(rawContent, articleLink)
Sanitizer-->>Activity : sanitizedHtml
Activity->>WebView : loadDataWithBaseURL(sanitizedHtml, validatedBase)
WebView->>WebView : shouldInterceptRequest(url)
alt Unsafe or blocked URL
WebView-->>Activity : Block request
else Validated HTTP(S) image
WebView->>Fetcher : Load image
Fetcher->>Policy : checkFetchAllowed()
Policy-->>Fetcher : Allow or reject
Fetcher->>System : HTTPS request
System-->>Fetcher : Response
Fetcher-->>WebView : Image bytes
else External main-frame link
WebView->>Activity : openInBrowser()
Activity->>Sanitizer : validatedArticleUrl(url)
Sanitizer-->>Activity : Safe URL or null
Activity->>System : ACTION_VIEW with safe URL
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)
- [FeedUrlPolicy.kt:37-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L37-L54)

## Detailed Component Analysis

### HTML Sanitization with Jsoup
HtmlSanitizer implements a strict reader-only policy:

- Only a minimal set of structural tags is allowed.
- Dangerous tags such as script, style, form, iframe, object, embed, svg, math, base, meta, link, template, noscript, canvas, audio, video, source, track, and title are removed.
- Attributes are whitelisted; event handlers, inline styles, ping, target, srcset, and other risky attributes are stripped.
- Links and images are resolved against the original article URL, not any injected `<base>` tag.
- Absolute and relative references are validated through a dedicated URL validator that rejects credentials, invalid schemes, malformed authorities, and out-of-range ports.
- Length budgets protect against oversized HTML and reference expansion attacks.
- Deeply nested percent escapes are fail-closed with bounded decoding work.

```mermaid
flowchart TD
Start(["sanitize(html, articleLink)"]) --> SizeCheck["Check HTML length<br/>and empty input"]
SizeCheck --> Parse["Parse with Jsoup"]
Parse --> RemoveDangerous["Remove dangerous tags"]
RemoveDangerous --> Clean["Clean with Safelist"]
Clean --> IterateRefs["Iterate a[href] and img[src]"]
IterateRefs --> Resolve["Resolve reference against original base"]
Resolve --> ValidateRef{"Reference valid?"}
ValidateRef --> |No| StripAttr["Strip attribute"]
ValidateRef --> |Yes| BudgetCheck["Check expansion budget"]
BudgetCheck --> UpdateAttr["Update attribute if within budget"]
UpdateAttr --> NextRef["Next element"]
StripAttr --> NextRef
NextRef --> Done(["Return sanitized HTML"])
```

**Diagram sources**
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)

Key behaviors verified by tests include:

- Structural formatting is preserved while dangerous subtrees and attributes are removed.
- Obfuscated `javascript:` and `data:` URIs are rejected.
- Local, content, intent, blob, and credential-bearing URLs are rejected.
- Relative references use the original article base, not an injected base.
- Oversized input returns a visible fallback message rather than truncating silently.
- Aggregate reference expansion cannot exceed the configured budget.
- Malformed network authorities are rejected before resolution.
- UTF-8 encoded paths and literal percent signs are preserved where valid.

**Section sources**
- [HtmlSanitizer.kt:10-115](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L115)
- [HtmlSanitizerTest.kt:12-127](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L12-L127)

### HTTPS-Only Connection Policies
NewsReader enforces HTTPS-only transport at multiple layers:

- The Android network security configuration disables cleartext traffic by default and trusts only system certificates.
- FeedUrlPolicy recognizes HTTP during add/edit validation but requires HTTPS for actual fetching.
- FeedFetcher explicitly checks whether a URL is HTTPS before allowing the request.
- Redirects are validated through the same policy, preventing scheme downgrade or host hijacking via Location headers.
- OkHttp is configured without automatic redirect following, so each hop is inspected and validated.

```mermaid
flowchart TD
AddInput["Add/Edit Feed URL"] --> Normalize["Normalize and parse URL"]
Normalize --> RecognizeHttp["HTTP recognized for storage"]
RecognizeHttp --> FetchTime["Fetch time"]
FetchTime --> CheckHttps["checkFetchAllowed(url)"]
CheckHttps --> IsHttps{"HTTPS?"}
IsHttps --> |Yes| Proceed["Proceed with request"]
IsHttps --> |No| Reject["Throw clear-text rejection"]
Proceed --> Redirect["Handle redirect"]
Redirect --> ValidateRedirect["Validate new location"]
ValidateRedirect --> CheckHttps
```

**Diagram sources**
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)
- [FeedUrlPolicy.kt:6-41](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L41)
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)

**Section sources**
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)
- [FeedUrlPolicy.kt:6-55](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L55)
- [FeedFetcher.kt:25-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L25-L101)

### WebView Security Settings
ArticleDetailActivity configures WebView with a hardened security posture:

- JavaScript is disabled.
- File access and content access are disabled.
- Universal file access from file URLs is disabled.
- Automatic window opening is disabled.
- Multiple windows are unsupported.
- Mixed content is never allowed.
- Safe Browsing is enabled when supported.
- All navigation is intercepted; only validated HTTP(S) main-frame links may leave the reader.
- Subframe requests are blocked from navigating inside the app.
- Blocked resources return empty responses instead of loading local files, data URIs, javascript URIs, content URIs, intent URIs, blob URIs, or credential-bearing URLs.

```mermaid
classDiagram
class ArticleDetailActivity {
+configureWebView()
+shouldOverrideUrlLoading(url)
+shouldOverrideUrlLoading(request)
+shouldInterceptRequest(url)
+shouldInterceptRequest(request)
+openInBrowser(url)
}
class WebViewClient {
+shouldOverrideUrlLoading(view, url)
+shouldOverrideUrlLoading(view, request)
+shouldInterceptRequest(view, url)
+shouldInterceptRequest(view, request)
}
class HtmlSanitizer {
+validatedArticleUrl(url)
}
ArticleDetailActivity --> WebViewClient : "installs"
WebViewClient --> HtmlSanitizer : "validates URLs"
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)
- [HtmlSanitizer.kt:60-76](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L76)

Tests verify that:

- WebView security settings are applied before repository results load.
- Malicious content does not execute scripts, forms, frames, objects, SVG events, or data URIs.
- Local and content resources are not rendered.
- External links open outside the reader without navigating WebView.
- Rotation preserves unread state and reader protections.
- Safe Browsing remains enabled on supported platforms.

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [ArticleDetailSecurityTest.kt:98-113](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L98-L113)
- [ArticleReaderSecurityDeviceTest.kt:138-167](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L138-L167)
- [ArticleReaderSecurityDeviceTest.kt:313-334](file://app/src/androidTest/java/com/newsreader/ui/ArticleReaderSecurityDeviceTest.kt#L313-L334)

### Input Validation Strategies
Input validation is applied consistently across user-facing and internal flows:

- Feed URLs are normalized, parsed, and checked for whitespace, control characters, backslashes, and missing explicit authority.
- Host extraction is wrapped in a safe helper that never leaks invalid input into logs.
- Redirect targets are validated before resolution, preventing lenient URL repair from bypassing policy.
- Article links are validated before being used as WebView base URLs or browser destinations.
- Reference attributes are validated after resolution, rejecting absolute and relative references that would escape the intended scope.
- Forbidden character detection handles repeated percent decoding with a bounded loop to avoid quadratic work.

```mermaid
flowchart TD
Input["User or server input"] --> FeedParse["FeedUrlPolicy.parse()"]
FeedParse --> ValidateChars["Reject whitespace, control chars, backslash"]
ValidateChars --> HttpUrl["Convert to HttpUrl"]
HttpUrl --> FetchCheck["checkFetchAllowed()"]
FetchCheck --> Redirect["redirect(from, location)"]
Redirect --> ValidateRedirect["parse() and validate again"]
ValidateRedirect --> Allowed["Allowed URL"]
Allowed --> Render["Render or fetch"]
Input --> ArticleUrl["HtmlSanitizer.validatedArticleUrl()"]
ArticleUrl --> SchemeCheck["Allow http or https"]
SchemeCheck --> AuthorityCheck["Reject credentials and malformed authority"]
AuthorityCheck --> RefResolve["resolveReference()"]
RefResolve --> FinalCheck["validatedArticleUrl()"]
```

**Diagram sources**
- [FeedUrlPolicy.kt:18-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L54)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [HtmlSanitizer.kt:100-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L100-L113)

**Section sources**
- [FeedUrlPolicy.kt:6-55](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L55)
- [HtmlSanitizer.kt:60-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L113)

### Secure Data Handling and Rendering
NewsReader separates feed-owned content from reader-rendered content:

- Existing reader content is reused when available, avoiding unnecessary re-fetching.
- Full-content extraction is performed only when enabled and no body exists.
- Extracted HTML is sanitized before persistence and rendering.
- The sanitized result is stored in a dedicated reader table, not the feed-owned content column.
- Rendering uses the validated article URL as the base, ensuring relative resources resolve safely.
- Offline mode serves a placeholder for images and avoids network requests for image resources.

```mermaid
sequenceDiagram
participant Activity as "ArticleDetailActivity"
participant Repo as "Repository"
participant Parser as "RssParser"
participant Sanitizer as "HtmlSanitizer"
participant WebView as "WebView"
Activity->>Repo : getReaderContent(articleId)
alt Cached reader content exists
Repo-->>Activity : ReaderContent.html
Activity->>Sanitizer : sanitize(readerHtml, article.link)
Sanitizer-->>Activity : sanitizedHtml
Activity->>WebView : render sanitizedHtml
else No cached content
Activity->>Repo : getFeedById(feedId)
Repo-->>Activity : Feed
alt Full text enabled and no body
Activity->>Parser : fetchFullContent(article.link)
Parser-->>Activity : rawHtml
Activity->>Sanitizer : sanitize(rawHtml, article.link)
Sanitizer-->>Activity : sanitizedHtml
Activity->>Repo : saveReaderContent(sanitized)
Activity->>WebView : render sanitizedHtml
else Use existing content or description
Activity->>Sanitizer : sanitize(content/description, article.link)
Sanitizer-->>Activity : sanitizedHtml
Activity->>WebView : render sanitizedHtml
end
end
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [RssParser.kt:311-320](file://app/src/main/java/com/newsreader/service/RssParser.kt#L311-L320)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ArticleDetailActivity.kt:266-328](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L328)
- [ArticleDetailSecurityTest.kt:139-154](file://app/src/test/java/com/newsreader/ui/ArticleDetailSecurityTest.kt#L139-L154)

## Dependency Analysis
The security dependencies form a layered chain:

- UI depends on HtmlSanitizer for safe rendering and URL validation.
- RssParser depends on FeedFetcher for transport and on FeedUrlPolicy for URL rules.
- FeedFetcher depends on FeedUrlPolicy for fetch-time enforcement.
- WebView depends on ArticleDetailActivity’s WebViewClient for navigation and resource interception.
- Android network stack enforces cleartext policy based on network_security_config.xml.

```mermaid
graph LR
Activity["ArticleDetailActivity"] --> Sanitizer["HtmlSanitizer"]
Activity --> WebView["WebView"]
Parser["RssParser"] --> Fetcher["FeedFetcher"]
Fetcher --> Policy["FeedUrlPolicy"]
Fetcher --> NetConfig["network_security_config.xml"]
WebView --> Sanitizer
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)
- [FeedUrlPolicy.kt:37-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L37-L54)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

**Section sources**
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [RssParser.kt:39-91](file://app/src/main/java/com/newsreader/service/RssParser.kt#L39-L91)
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)
- [FeedUrlPolicy.kt:37-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L37-L54)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

## Performance Considerations
Security controls also provide performance benefits:

- HTML length limits prevent memory exhaustion from hostile articles.
- Reference expansion budgets prevent pathological URL growth.
- WebView JavaScript and file access are disabled, reducing attack surface and rendering overhead.
- FeedFetcher caps response bodies and avoids unbounded string conversions.
- Gzip handling includes wire-level bounds to prevent decompression-based overflow.
- Offline image placeholders avoid dead network waits and keep layout stable.

These characteristics are validated by tests that assert oversized content produces a visible fallback and that aggregate expansion remains bounded.

**Section sources**
- [HtmlSanitizer.kt:12-16](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L12-L16)
- [HtmlSanitizer.kt:40-53](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L40-L53)
- [FeedFetcher.kt:175-218](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L218)
- [ArticleDetailActivity.kt:159-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L159-L175)
- [HtmlSanitizerTest.kt:61-92](file://app/src/test/java/com/newsreader/service/HtmlSanitizerTest.kt#L61-L92)

## Troubleshooting Guide
Common security-related issues and their indicators:

| Symptom | Likely Cause | Recommended Action |
|---|---|---|
| Article content shows “too large” message | HTML exceeds the reader rendering limit | Verify feed size and consider trimming or relying on external page |
| Images do not load offline | Offline mode replaces images with placeholders | Confirm offline status and verify image interception logic |
| External link does not open | Original or clicked URL failed validation | Inspect scheme, authority, credentials, and port |
| WebView blocks a resource | Resource is local, content, data, javascript, intent, blob, or contains credentials | Confirm the resource is a valid HTTP(S) image or allow it through the intended flow |
| Feed sync fails with clear-text error | Non-HTTPS feed URL or redirect | Upgrade feed to HTTPS or adjust test configuration |
| Redirect changes scheme unexpectedly | Malformed Location header | Ensure redirect validation runs before resolution |
| Browser not found when opening link | No compatible ACTION_VIEW handler | Show feedback and suggest installing a browser |

Relevant validation and error-handling points:

- HtmlSanitizer returns null for invalid article URLs and strips unsafe references.
- FeedUrlPolicy throws structured exceptions for invalid URLs and clear-text fetch attempts.
- FeedFetcher throws structured exceptions for timeouts, truncated bodies, too-large responses, and invalid content types.
- RssSyncService records failures with retryable vs permanent classification.
- ArticleDetailActivity shows user-friendly messages when browser launching fails.

**Section sources**
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)
- [FeedUrlPolicy.kt:18-41](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L18-L41)
- [FeedFetcher.kt:221-225](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L221-L225)
- [RssSyncService.kt:142-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L142-L156)
- [ArticleDetailActivity.kt:524-536](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L536)

## Conclusion
NewsReader applies defense-in-depth security practices:

- Untrusted HTML is sanitized with a strict whitelist and safe reference resolution.
- Network transport is HTTPS-only, with explicit policy checks and bounded redirects.
- WebView is hardened against script execution, file access, mixed content, and unsafe navigation.
- Input validation is consistent across feed URLs, article links, and embedded references.
- Privacy is protected by avoiding credential leakage, limiting log exposure, and isolating reader content from feed-owned content.
- Error handling is structured, bounded, and user-visible where appropriate.

Together, these measures mitigate XSS, malicious resource loading, cleartext exposure, redirect abuse, and denial-of-service risks while preserving a usable reading experience.