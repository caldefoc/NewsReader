# Offline Content Management

<cite>
**Referenced Files in This Document**
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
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
This document explains how offline reader content is stored, cached, and retrieved in the application. It focuses on the separation between feed-provided article metadata and sanitized full-text reader content, the Room schema and DAO operations for that content, and the lifecycle from extraction to rendering and cleanup. It also covers synchronization boundaries with online feeds, storage optimization, data retention policies, and cleanup procedures.

## Project Structure
Offline reading spans UI, repository, database, and service layers:

- UI layer loads articles and decides whether to fetch and cache extracted reader text.
- Repository exposes a small reader-only API over the DAO.
- Database defines the `reader_content` table and its relationship to articles.
- Service layer extracts readable HTML and sanitizes it before persistence or rendering.
- Background worker ages out old read articles according to user preferences.

```mermaid
graph TB
UI["ArticleDetailActivity<br/>loads article and renders body"] --> Repo["NewsRepository<br/>reader-only API"]
Repo --> DAO["ReaderContentDao<br/>Room DAO"]
DAO --> DB["NewsReaderDatabase<br/>Room schema"]
UI --> Extractor["ReadabilityExtractor<br/>extracts readable HTML"]
Extractor --> Sanitizer["HtmlSanitizer<br/>allowlist + URL validation"]
UI --> Cleanup["CleanupWorker<br/>retention policy"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)

**Section sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)

## Core Components
- ReaderContent model: stores sanitized reader payload per article, including extracted title, byline, HTML, and extraction timestamp. It is intentionally separate from the feed-owned article body so routine syncs cannot overwrite reader content.
- Article model: holds feed-provided fields such as link, description, content, and media metadata. Its `content` column may be rewritten during sync; reader content must not be mixed into it.
- ReaderContentDao: provides get-by-article, upsert, and delete-by-article operations for reader-only rows.
- NewsReaderDatabase: declares entities, versioning, migrations, and exposes the reader content DAO. Migration 8→9 creates the `reader_content` table with a cascade foreign key to articles.
- NewsRepository: wraps DAO access and offers reader-only methods: get, save, and delete reader content.
- ArticleDetailActivity: orchestrates offline rendering, fallback chains, optional full-text extraction, and safe WebView loading.
- ReadabilityExtractor: parses raw page HTML, selects a readable root, strips boilerplate, and returns a sanitized document.
- HtmlSanitizer: applies an allowlist, validates and resolves URLs, and rejects unsafe or oversized payloads.
- CleanupWorker: enforces retention by deleting old read articles based on configured days and favorite protection.

**Section sources**
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsReaderDatabase.kt:98-120](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L98-L120)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)

## Architecture Overview
The offline reading pipeline separates concerns:

- Feed sync updates article metadata and summary/description but never writes reader content.
- When full-text retrieval is enabled and no body exists, the UI attempts to extract and cache reader content only if online.
- The rendered body prefers reader HTML, then falls back to feed content or description.
- All HTML shown in the WebView is sanitized through a strict allowlist and validated URL policy.
- Retention cleanup removes old read articles while honoring favorites and undated articles.

```mermaid
sequenceDiagram
participant UI as "ArticleDetailActivity"
participant Repo as "NewsRepository"
participant DAO as "ReaderContentDao"
participant DB as "NewsReaderDatabase"
participant Ext as "ReadabilityExtractor"
participant San as "HtmlSanitizer"
UI->>Repo : getReaderContent(articleId)
Repo->>DAO : getByArticleId(articleId)
DAO-->>Repo : ReaderContent?
Repo-->>UI : ReaderContent?
alt Full-text extraction needed and online
UI->>Ext : extract(fullPageHtml, baseUrl)
Ext->>San : sanitize(candidateHtml, baseUrl)
San-->>Ext : ReaderDocument
UI->>Repo : saveReaderContent(ReaderContent)
Repo->>DAO : upsert(content)
DAO->>DB : INSERT/REPLACE
DB-->>DAO : ok
DAO-->>Repo : ok
Repo-->>UI : ok
end
UI->>San : sanitize(finalBody, articleLink)
San-->>UI : safeHtml
UI-->>UI : render safeHtml in WebView
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

## Detailed Component Analysis

### ReaderContent Model and Schema
- Primary key: `articleId`, linking one reader payload to one article.
- Columns:
  - `title`: extracted plain-text title (may be empty).
  - `byline`: extracted plain-text byline (may be empty).
  - `html`: sanitized HTML body used exclusively by the WebView.
  - `fetchedAt`: wall-clock timestamp when extraction completed.
- Foreign key: cascades deletion when the parent article is removed.
- Migration 8→9 creates this table and documents why it is separated from `articles.content`.

```mermaid
erDiagram
ARTICLES {
long id PK
long feedId FK
string title
string link
string description
string content
long pubDate
string author
string imageUrl
boolean isRead
boolean isFavorite
string guid
string enclosureUrl
string enclosureType
string externalUrl
long mediaDurationMillis
}
READER_CONTENT {
long articleId PK
string title
string byline
string html
long fetchedAt
}
ARTICLES ||--|| READER_CONTENT : "one-to-one via articleId"
```

**Diagram sources**
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [NewsReaderDatabase.kt:98-120](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L98-L120)

**Section sources**
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)
- [NewsReaderDatabase.kt:98-120](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L98-L120)

### DAO Operations
- Get by article ID: returns the cached reader payload if present.
- Upsert: replaces existing reader content for the same article.
- Delete by article ID: removes cached reader content independently of the article row.

```mermaid
flowchart TD
Start(["ReaderContentDao call"]) --> Op{"Operation"}
Op --> |getByArticleId| Select["SELECT * FROM reader_content WHERE articleId = ?"]
Op --> |upsert| Insert["INSERT OR REPLACE INTO reader_content"]
Op --> |deleteByArticleId| Delete["DELETE FROM reader_content WHERE articleId = ?"]
Select --> End(["Result"])
Insert --> End
Delete --> End
```

**Diagram sources**
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)

**Section sources**
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)

### Repository Integration
- Provides three reader-only methods:
  - Retrieve cached reader content by article ID.
  - Save or replace reader content.
  - Delete cached reader content by article ID.
- These methods are optional at construction time so non-reader code paths remain unaffected.

```mermaid
classDiagram
class NewsRepository {
+getReaderContent(articleId) ReaderContent?
+saveReaderContent(content) void
+deleteReaderContent(articleId) void
}
class ReaderContentDao {
+getByArticleId(articleId) ReaderContent?
+upsert(content) void
+deleteByArticleId(articleId) void
}
NewsRepository --> ReaderContentDao : "uses"
```

**Diagram sources**
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)

**Section sources**
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)

### Offline Rendering and Caching Lifecycle
The detail screen implements a clear decision flow:

1. Observe the current article and compute a render signature.
2. Determine whether full-text extraction is requested:
   - Feed allows full-text retrieval.
   - Article has a valid link.
   - Article has no feed-provided body (`content` and `description` empty).
3. If extraction is requested, first check cached reader content.
4. If no cache and online, fetch full page, extract readable HTML, sanitize, and persist only the sanitized result.
5. Render using the priority: reader HTML → feed content → description → explicit empty state.
6. Always sanitize final HTML before WebView rendering.

```mermaid
flowchart TD
A["Load article"] --> B{"Full-text extraction requested?"}
B --> |No| Fallback["Use feed content or description"]
B --> |Yes| C{"Cached reader HTML available?"}
C --> |Yes| UseCache["Use cached reader HTML"]
C --> |No| D{"Online?"}
D --> |No| Fallback
D --> |Yes| E["Fetch full page<br/>Extract readable HTML<br/>Sanitize and persist"]
E --> UseCache
UseCache --> G["Finalize body"]
Fallback --> G
G --> H["Sanitize final HTML"]
H --> I["Render in WebView"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)

**Section sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)

### Synchronization Boundaries
- Feed sync updates article metadata and may rewrite `articles.content`.
- Reader content is isolated in its own table and is never written by routine sync.
- Deleting or refreshing an article’s feed fields cannot corrupt reader content because of the separate table and cascade behavior.
- The repository’s reader-only methods are independent from article upsert logic.

**Section sources**
- [ReaderContent.kt:7-15](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L15)
- [NewsReaderDatabase.kt:98-120](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L98-L120)
- [NewsRepository.kt:146-153](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L146-L153)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)

### Data Retention and Cleanup
- CleanupWorker reads the configured auto-cleanup interval and favorite protection setting at run time.
- It computes a cutoff time and delegates deletion to the repository.
- Deletion targets read articles older than the cutoff while preserving favorites when configured.
- Undated articles are protected by the underlying DAO implementation.

```mermaid
flowchart TD
Start(["CleanupWorker.run"]) --> ReadPrefs["Read autoCleanupDays and keepFavorites"]
ReadPrefs --> HasPref{"Preference set?"}
HasPref --> |No| Exit["Exit without changes"]
HasPref --> |Yes| Compute["Compute cutoffTime = now - keepDays"]
Compute --> Delete["repository.deleteOldReadArticles(cutoffTime, keepFavorites)"]
Delete --> Exit
```

**Diagram sources**
- [CleanupWorker.kt:31-49](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L49)
- [CleanupWorker.kt:58-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L58-L74)

**Section sources**
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)

## Dependency Analysis
The following diagram shows how components depend on each other for offline content management.

```mermaid
graph LR
Activity["ArticleDetailActivity"] --> Repo["NewsRepository"]
Repo --> DAO["ReaderContentDao"]
DAO --> DB["NewsReaderDatabase"]
Activity --> Extractor["ReadabilityExtractor"]
Extractor --> Sanitizer["HtmlSanitizer"]
Activity --> Cleanup["CleanupWorker"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)

**Section sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [HtmlSanitizer.kt:30-58](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt#L30-L58)
- [CleanupWorker.kt:26-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L26-L74)

## Performance Considerations
- Separate tables reduce risk and improve clarity: feed sync can update `articles.content` without touching reader content.
- Reader content is persisted only after successful extraction and sanitization, avoiding redundant network calls when the same article is opened again.
- WebView rendering uses a sanitized fragment and avoids JavaScript and file access, reducing overhead and attack surface.
- Extraction caps input size and trims title/byline lengths to prevent excessive memory use.
- Sanitization enforces character limits and bounds URL growth to avoid unbounded payload expansion.
- CleanupWorker runs periodically to remove old read articles, keeping the local database manageable.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
- No reader content displayed:
  - Verify that full-text extraction is enabled for the feed and that the article lacks feed-provided body content.
  - Check that the device is online when extraction is attempted.
  - Confirm that extraction produced a non-empty sanitized document.
- Reader content not updated after refresh:
  - Routine sync does not overwrite reader content; re-extraction is required only when the conditions above are met.
- Images missing while offline:
  - The WebView intercepts image requests and shows placeholders when offline.
- Cleanup did not remove expected articles:
  - Ensure the auto-cleanup preference is set and that the articles are marked read and older than the configured retention period.
  - Favorites are preserved when the keep-favorites option is enabled.

**Section sources**
- [ArticleDetailActivity.kt:266-330](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L266-L330)
- [CleanupWorker.kt:31-74](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt#L31-L74)

## Conclusion
Offline content management in this project is built around a clean separation between feed-provided article data and sanitized reader content. The `reader_content` table isolates extracted HTML, ensuring that routine synchronization cannot corrupt reader payloads. The UI controls the lifecycle: it checks for cached reader content, extracts and persists sanitized HTML only when appropriate, and always renders through a strict sanitizer. Retention policies are enforced by a background worker that deletes old read articles while protecting favorites and undated items. Together, these components provide reliable offline reading, predictable caching behavior, and controlled storage growth.