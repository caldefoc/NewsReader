# Content Rendering Pipeline

<cite>
**Referenced Files in This Document**
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [colors.xml](file://app/src/main/res/values/colors.xml)
- [colors.xml (night)](file://app/src/main/res/values-night/colors.xml)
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
This document explains how the application turns raw article content into a safe, readable, and themed article view. It covers:

- The content source priority used when rendering an article.
- How full-page HTML is extracted, reduced to readable body text, and sanitized.
- How fallback content is selected when no full article is available.
- How the final HTML is wrapped and styled for display in a WebView.
- How Material Design light and dark themes are applied consistently.
- Performance, memory management, and security considerations for large articles.

The pipeline is centered around three layers:

1. **Data layer**: feed-provided fields (`content`, `description`) and optional extracted reader content.
2. **Processing layer**: readability extraction and HTML sanitization.
3. **Presentation layer**: WebView configuration, HTML wrapping, theme integration, and resource interception.

## Project Structure
The content rendering pipeline spans UI, service, data model, repository, DAO, and resources:

```mermaid
graph TB
Activity["ArticleDetailActivity<br/>UI entry point"] --> Repository["NewsRepository<br/>data access"]
Activity --> Sanitizer["HtmlSanitizer<br/>URL and HTML policy"]
Activity --> Extractor["ReadabilityExtractor<br/>readable body extraction"]
Repository --> ArticleModel["Article<br/>feed-provided fields"]
Repository --> ReaderContentModel["ReaderContent<br/>sanitized extracted body"]
Repository --> ArticleDao["ArticleDao<br/>Room queries"]
Repository --> ReaderContentDao["ReaderContentDao<br/>reader-only table"]
Activity --> ColorsLight["values/colors.xml<br/>light theme colors"]
Activity --> ColorsNight["values-night/colors.xml<br/>dark theme colors"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:49-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L330)
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [HtmlSanitizer.kt:11-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L11-L57)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReaderContent.kt:27-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L27-L38)
- [ArticleDao.kt:11-93](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L93)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)
- [colors.xml:3-32](file://app/src/main/res/values/colors.xml#L3-L32)
- [colors.xml (night):3-29](file://app/src/main/res/values-night/colors.xml#L3-L29)

**Section sources**
- [ArticleDetailActivity.kt:49-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L330)
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)

## Core Components
The rendering pipeline is built from these core components:

| Component | Responsibility | Key Behavior |
|---|---|---|
| `ArticleDetailActivity` | Orchestrates loading, selection, sanitization, and WebView rendering | Chooses content source, wraps HTML, applies theme colors, intercepts network requests |
| `ReadabilityExtractor` | Extracts readable article body from full page HTML | Selects title, byline, and best content root; removes boilerplate |
| `HtmlSanitizer` | Validates URLs and sanitizes HTML | Applies allowlist, rejects dangerous tags, bounds size, resolves references safely |
| `Article` | Represents feed-provided article metadata and body | Holds `title`, `link`, `content`, `description`, and other feed fields |
| `ReaderContent` | Stores sanitized extracted article body | Separate from `Article.content` so sync cannot overwrite reader payload |
| `NewsRepository` | Exposes data operations | Bridges DAOs and provides reader-only storage methods |
| `ArticleDao` | Room access for articles | Queries, updates, and observes article rows |
| `ReaderContentDao` | Room access for extracted reader content | Upserts and deletes reader-only rows |
| Theme colors | Provide Material Design colors | Light and night variants drive background, text, link, and placeholder styling |

**Section sources**
- [ArticleDetailActivity.kt:49-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L330)
- [ReadabilityExtractor.kt:7-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L7-L66)
- [HtmlSanitizer.kt:11-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L11-L57)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [ArticleDao.kt:11-93](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L93)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)

## Architecture Overview
The rendering flow starts when the user opens an article. The activity observes the current article, decides which content source to use, extracts or fetches full content when needed, sanitizes the result, and loads it into a WebView with a consistent theme.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "ArticleDetailActivity"
participant Repository as "NewsRepository"
participant Parser as "RssParser"
participant Extractor as "ReadabilityExtractor"
participant Sanitizer as "HtmlSanitizer"
participant WebView as "WebView"
User->>Activity : Open article
Activity->>Repository : observeArticleById(articleId)
Repository-->>Activity : Article stream
Activity->>Activity : renderBodyIfNeeded()
Activity->>Repository : getReaderContent(articleId)
alt Full-text extraction enabled and no local body
Activity->>Parser : fetchFullContent(link)
Parser-->>Activity : full HTML
Activity->>Extractor : extract(fullHTML, link)
Extractor-->>Activity : ReaderDocument(title, byline, html)
Activity->>Repository : saveReaderContent(sanitized document)
end
Activity->>Activity : select content source
Activity->>Sanitizer : sanitize(rawContent, link)
Sanitizer-->>Activity : sanitized HTML
Activity->>Activity : wrapHtml(sanitized HTML)
Activity->>WebView : loadDataWithBaseURL(wrapped HTML)
```

**Diagram sources**
- [ArticleDetailActivity.kt:189-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L189-L330)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)

## Detailed Component Analysis

### Content Source Priority
The activity chooses content using this explicit order:

1. **Extracted reader HTML**: Used only when the feed allows full-text retrieval, the article has a link, and both `content` and `description` are empty.
2. **Feed-provided `content`**: The raw HTML stored in the article row.
3. **Feed-provided `description`**: A shorter fallback HTML fragment.
4. **Explicit empty state**: A message plus a safe link to open the original article.

```mermaid
flowchart TD
Start(["Start render"]) --> CheckReader["Check reader content"]
CheckReader --> HasReader{"Reader HTML exists?"}
HasReader --> |Yes| UseReader["Use extracted reader HTML"]
HasReader --> |No| CheckContent{"Feed content non-empty?"}
CheckContent --> |Yes| UseContent["Use feed content"]
CheckContent --> |No| CheckDescription{"Feed description non-empty?"}
CheckDescription --> |Yes| UseDescription["Use feed description"]
CheckDescription --> |No| EmptyState["Show empty state with open-original link"]
UseReader --> Sanitize["Sanitize HTML"]
UseContent --> Sanitize
UseDescription --> Sanitize
EmptyState --> Wrap["Wrap and render"]
Sanitize --> Wrap
Wrap --> End(["WebView displays article"])
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)

**Section sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)

### Readability Extraction Workflow
When full-text extraction is requested, the extractor performs these steps:

1. Reject blank or oversized input.
2. Parse the full page HTML.
3. Extract title from structured metadata, heading, or page title.
4. Extract byline from author metadata or author-related elements.
5. Remove page-level boilerplate such as scripts, styles, forms, and navigation chrome.
6. Choose the best content root using a prioritized selector list.
7. Remove remaining boilerplate inside the chosen root.
8. Pass the candidate HTML through `HtmlSanitizer`.
9. Return a `ReaderDocument` containing plain-text title, byline, and sanitized HTML.

```mermaid
flowchart TD
Entry(["extract(html, baseUrl)"]) --> ValidateInput["Validate input size"]
ValidateInput --> Parse["Parse full HTML document"]
Parse --> ExtractTitle["Extract title"]
Parse --> ExtractByline["Extract byline"]
Parse --> RemoveBoilerplate["Remove page-level boilerplate"]
RemoveBoilerplate --> FindRoot["Find best content root"]
FindRoot --> RootFound{"Root found and non-blank?"}
RootFound --> |No| ReturnNull["Return null"]
RootFound --> |Yes| CleanRoot["Remove root-level boilerplate"]
CleanRoot --> Candidate["Take candidate HTML"]
Candidate --> BlankCheck{"Candidate blank?"}
BlankCheck --> |Yes| ReturnNull
BlankCheck --> |No| Sanitize["HtmlSanitizer.sanitize(candidate, baseUrl)"]
Sanitize --> Result{"Sanitized HTML non-blank?"}
Result --> |No| ReturnNull
Result --> |Yes| BuildDocument["Build ReaderDocument"]
BuildDocument --> Exit(["Return ReaderDocument"])
```

**Diagram sources**
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)
- [ReadabilityExtractor.kt:68-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L68-L93)

**Section sources**
- [ReadabilityExtractor.kt:7-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L7-L93)

### HTML Sanitization Process
`HtmlSanitizer` is the single safety gate for all HTML displayed in the reader. Its responsibilities include:

- Size limits for rendered HTML and URLs.
- Allowlisting structural tags and attributes.
- Removing dangerous or interactive elements.
- Validating and resolving links and image sources against the original article URL.
- Rejecting credentials, malformed URIs, forbidden characters, and excessive URL growth.

```mermaid
flowchart TD
Start(["sanitize(html, articleLink)"]) --> SizeCheck["Reject if too large"]
SizeCheck --> EmptyCheck{"Empty input?"}
EmptyCheck --> |Yes| ReturnEmpty["Return empty string"]
EmptyCheck --> |No| BaseUrl["Validate article base URL"]
BaseUrl --> Parse["Parse HTML fragment"]
Parse --> StripDangerous["Remove script/style/form/input/iframe/svg/math/etc."]
StripDangerous --> Clean["Clean with structural Safelist"]
Clean --> IterateRefs["Iterate href/src references"]
IterateRefs --> Resolve["Resolve reference against base URL"]
Resolve --> ValidRef{"Reference valid?"}
ValidRef --> |No| RemoveAttr["Remove attribute"]
ValidRef --> |Yes| GrowthCheck["Check URL growth budget"]
GrowthCheck --> TooLarge{"Exceeds budget?"}
TooLarge --> |Yes| ReturnTooLarge["Return too-large warning HTML"]
TooLarge --> |No| UpdateAttr["Update attribute"]
UpdateAttr --> NextRef["Next reference"]
NextRef --> Done["Return sanitized body HTML"]
```

**Diagram sources**
- [HtmlSanitizer.kt:30-57](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L57)
- [HtmlSanitizer.kt:60-98](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L98)

#### Sanitization Rules Summary
| Rule | Behavior |
|---|---|
| Maximum rendered HTML size | Replaces oversized content with a warning paragraph |
| Maximum URL length | Rejects excessively long URLs |
| Allowed tags | Structural and presentation tags such as paragraphs, headings, lists, tables, images, and links |
| Disallowed tags | Scripts, styles, forms, media, embedded objects, SVG, math, templates, and related infrastructure tags |
| Allowed attributes | Safe identifiers, titles, link destinations, image sources, and limited table/list attributes |
| URL scheme | Only HTTP and HTTPS are accepted |
| Credentials | URLs with userinfo are rejected |
| Relative references | Resolved against the validated original article URL |
| Forbidden characters | Includes control characters, backslashes, and deeply nested percent-encoded sequences |

**Section sources**
- [HtmlSanitizer.kt:11-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L11-L113)

### HTML Wrapping and Theme Integration
After sanitization, the activity wraps the content in a minimal HTML document before loading it into the WebView. The wrapper:

- Declares viewport settings for mobile rendering.
- Injects CSS for body typography, line height, padding, background color, text color, and link color.
- Adds image constraints so images scale within the article width.
- Uses Material Design color roles resolved at runtime.
- Adapts automatically to light or dark theme because the same resource names exist in both `values/colors.xml` and `values-night/colors.xml`.

```mermaid
flowchart TD
Input["Sanitized HTML"] --> Wrap["wrapHtml()"]
Wrap --> ResolveColors["Resolve Android color resources"]
ResolveColors --> BuildStyle["Build inline CSS"]
BuildStyle --> ConstructDoc["Construct HTML document"]
ConstructDoc --> InjectContent["Inject sanitized body content"]
InjectContent --> Load["WebView.loadDataWithBaseURL()"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [colors.xml:3-32](file://app/src/main/res/values/colors.xml#L3-L32)
- [colors.xml (night):3-29](file://app/src/main/res/values-night/colors.xml#L3-L29)

#### Theme Color Mapping
| Role | Usage in Reader |
|---|---|
| `color_background` | WebView body background |
| `color_on_background` | WebView body text color |
| `color_primary` | Link color |
| `image_placeholder_background` | Offline image placeholder background |
| `image_placeholder_foreground` | Offline image placeholder border |

Because the activity reads colors through Android resource resolution, switching between light and dark themes changes the rendered article without changing the underlying HTML.

**Section sources**
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [colors.xml:3-32](file://app/src/main/res/values/colors.xml#L3-L32)
- [colors.xml (night):3-29](file://app/src/main/res/values-night/colors.xml#L3-L29)

### Data Model Relationships
The separation between feed-provided content and extracted reader content is intentional. Feed synchronization can rewrite `Article.content`, but it must not touch `ReaderContent.html`.

```mermaid
classDiagram
class Article {
+long id
+long feedId
+string title
+string link
+string description
+string content
+long pubDate
+string author
+string imageUrl
+boolean isRead
+boolean isFavorite
+string guid
+string enclosureUrl
+string enclosureType
+string externalUrl
+long mediaDurationMillis
}
class ReaderContent {
+long articleId
+string title
+string byline
+string html
+long fetchedAt
}
class NewsRepository {
+getReaderContent(articleId)
+saveReaderContent(content)
+deleteReaderContent(articleId)
}
class ArticleDao {
+observeArticleById(id)
+updateFetchedMetadata(...)
+upsertArticleFromFetch(article)
}
class ReaderContentDao {
+getByArticleId(articleId)
+upsert(content)
+deleteByArticleId(articleId)
}
NewsRepository --> ArticleDao : "uses"
NewsRepository --> ReaderContentDao : "uses"
ReaderContent --> Article : "linked by articleId"
```

**Diagram sources**
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReaderContent.kt:27-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L27-L38)
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [ArticleDao.kt:11-93](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L93)
- [ReaderContentDao.kt:13-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L13-L23)

**Section sources**
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ArticleDao.kt:115-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L115-L168)
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)

### WebView Security and Resource Handling
The WebView is configured defensively:

- JavaScript is disabled.
- File and content access are disabled.
- Mixed content is never allowed.
- New windows are blocked.
- Safe browsing is enabled when supported.
- All outbound navigation leaves the reader and opens in the system browser.
- Network requests are intercepted to block unsafe URLs and replace offline images with a placeholder.

```mermaid
flowchart TD
Request["WebView resource request"] --> IsImage{"Is image request?"}
IsImage --> |Yes| OfflineCheck{"Offline mode?"}
OfflineCheck --> |Yes| Placeholder["Return offline placeholder PNG"]
OfflineCheck --> |No| UrlCheck["Validate URL"]
IsImage --> |No| UrlCheck
UrlCheck --> Safe{"Validated URL?"}
Safe --> |Yes| Allow["Allow request"]
Safe --> |No| Block["Return empty response"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)
- [HtmlSanitizer.kt:60-76](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L60-L76)

**Section sources**
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)

## Dependency Analysis
The rendering pipeline has clear boundaries:

- `ArticleDetailActivity` depends on `NewsRepository`, `HtmlSanitizer`, `ReadabilityExtractor`, and Android WebView APIs.
- `ReadabilityExtractor` depends on Jsoup and delegates all output safety to `HtmlSanitizer`.
- `HtmlSanitizer` depends on Jsoup’s cleaner and Java URI utilities.
- `NewsRepository` depends on DAOs and optionally on a Room database handle for transactions.
- DAOs depend on Room annotations and SQL queries.
- Theme colors depend on Android resource qualifiers.

```mermaid
graph LR
Activity["ArticleDetailActivity"] --> Repo["NewsRepository"]
Activity --> Sanitizer["HtmlSanitizer"]
Activity --> Extractor["ReadabilityExtractor"]
Repo --> ArticleDao["ArticleDao"]
Repo --> ReaderContentDao["ReaderContentDao"]
Extractor --> Sanitizer
Sanitizer --> Jsoup["Jsoup"]
Activity --> Colors["Android theme colors"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:49-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L330)
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [HtmlSanitizer.kt:1-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L113)
- [ReadabilityExtractor.kt:1-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L93)

**Section sources**
- [ArticleDetailActivity.kt:49-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L330)
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [HtmlSanitizer.kt:1-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L1-L113)
- [ReadabilityExtractor.kt:1-93](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L1-L93)

## Performance Considerations
The implementation includes several performance-oriented decisions:

| Area | Optimization | Rationale |
|---|---|---|
| Input size | Hard caps on rendered HTML, extracted HTML, title, byline, and URL lengths | Prevents denial-of-service and excessive memory use |
| Parsing thread | Readability extraction runs on `Dispatchers.Default` | Keeps heavy DOM work off the main thread |
| Redundant renders | Signature-based check prevents re-rendering unchanged content | Avoids unnecessary WebView reloads |
| Offline handling | Image placeholders avoid network calls while preserving layout | Improves perceived stability and reduces bandwidth |
| Storage separation | Reader content is separate from feed content | Allows independent cleanup and avoids accidental corruption during sync |
| WebView lifecycle | WebView is stopped, detached, and destroyed in `onDestroy` | Releases native resources promptly |
| Coroutine cancellation | Lifecycle scope is cancelled before destroying the WebView | Prevents callbacks from accessing destroyed views |

Recommended best practices for large articles:

- Keep extracted HTML under the configured maximum.
- Prefer cached reader content over repeated network fetches.
- Avoid storing original unsanitized page HTML in persistent storage.
- Do not enable JavaScript in the reader WebView.
- Monitor memory pressure when rendering very large documents.
- Use the existing signature mechanism to skip redundant renders.
- Ensure the activity destroys its WebView to release native resources.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Article shows “too large” warning | Raw HTML exceeds the renderer size limit | Open the original article in a browser or reduce publisher content size |
| Images do not load offline | Offline mode replaces images with placeholders | Accept placeholder behavior or reconnect to network |
| Links open in browser instead of WebView | WebView blocks navigation outside the app | This is intentional for security; use the open-in-browser action |
| External destination notice appears | JSON Feed declared an external URL different from the article link | Treat the notice as correct; the reader does not treat it as the article itself |
| Reader content disappears after sync | Sync updated feed-owned fields, not reader content | Reader content is intentionally separated; refresh extraction if needed |
| WebView crashes on close | Callback still running after destruction | Ensure coroutines are cancelled and WebView is destroyed |
| Unsafe link toast appears | URL failed validation | Verify the original article link is a valid HTTP(S) URL without credentials |

**Section sources**
- [HtmlSanitizer.kt:10-113](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L10-L113)
- [ArticleDetailActivity.kt:117-175](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L175)
- [ArticleDetailActivity.kt:225-243](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L225-L243)
- [ArticleDetailActivity.kt:524-535](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L524-L535)
- [ArticleDetailActivity.kt:538-548](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L538-L548)

## Conclusion
The content rendering pipeline separates feed-provided content from extracted reader content, enforces strict sanitization, and renders everything through a secure WebView with Material Design theme integration. The design prioritizes safety, predictable fallback behavior, and performance:

- Reader HTML takes precedence only when explicitly requested and available.
- Feed `content` and `description` remain safe fallbacks.
- Empty states provide a controlled escape hatch to the original article.
- All displayed HTML passes through a single sanitizer that controls tags, attributes, and URLs.
- Theme colors adapt automatically to light and dark modes.
- Large articles are protected by size limits, background parsing, and careful resource management.