# Reader Content API

<cite>
**Referenced Files in This Document**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [NewsRepositoryTest.kt](file://app/src/test/java/com/newsreader/data/repository/NewsRepositoryTest.kt)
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
This document describes the reader-only content API exposed by `NewsRepository`. It focuses on three methods:

- `getReaderContent(articleId)`
- `saveReaderContent(content)`
- `deleteReaderContent(articleId)`

These methods manage extracted, sanitized article text that is separate from feed-owned article metadata and summary fields. The design intentionally keeps reader-specific content isolated so that normal feed synchronization cannot overwrite or corrupt user-facing reading material.

The repository accepts an optional `ReaderContentDao` dependency. When present, it performs real database operations; when absent, the methods are inert. This pattern allows DAO-focused tests to compile and run without a full database setup while the application always supplies the real DAO.

## Project Structure
The reader content feature spans four main layers:

| Layer | Responsibility | Relevant Files |
|---|---|---|
| UI | Decides whether to request full-text extraction and renders stored reader HTML | [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt) |
| Repository | Public API for categories, feeds, articles, and reader content | [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt) |
| Data Access Object | Room persistence for reader content | [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt) |
| Model | Entity representing extracted reader content | [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt) |
| Extraction Service | Parses and sanitizes raw page HTML into safe reader output | [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt) |
| Feed Article Model | Feed-owned article data, distinct from reader content | [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt) |

```mermaid
graph TB
UI["ArticleDetailActivity<br/>Decides when to fetch and render reader content"] --> Repo["NewsRepository<br/>Reader content API"]
Repo --> Dao["ReaderContentDao<br/>Room DAO"]
Repo --> Model["ReaderContent<br/>Extracted reader entity"]
Repo --> ArticleModel["Article<br/>Feed-owned article model"]
UI --> Extractor["ReadabilityExtractor<br/>HTML parsing and sanitization"]
Model --> |"Foreign key"| ArticleModel
```

**Diagram sources**
- [ArticleDetailActivity.kt:270-320](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L320)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)

**Section sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ArticleDetailActivity.kt:270-320](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L320)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)

## Core Components

### NewsRepository Reader Content Methods

| Method | Signature | Parameters | Return Type | Behavior |
|---|---|---|---|---|
| Get reader content | `suspend fun getReaderContent(articleId: Long): ReaderContent?` | `articleId`: ID of the article whose reader content should be loaded | Nullable `ReaderContent` | Delegates to `ReaderContentDao.getByArticleId`. Returns `null` if no row exists or if the DAO is not injected. |
| Save reader content | `suspend fun saveReaderContent(content: ReaderContent): Unit` | `content`: Complete `ReaderContent` entity including `articleId`, title, byline, sanitized HTML, and timestamp | `Unit` | Delegates to `ReaderContentDao.upsert`. Uses `REPLACE` conflict strategy, so repeated saves overwrite previous reader content for the same article. |
| Delete reader content | `suspend fun deleteReaderContent(articleId: Long): Unit` | `articleId`: ID of the article whose reader content should be removed | `Unit` | Delegates to `ReaderContentDao.deleteByArticleId`. Removes only the reader content row; the parent article remains intact. |

All three methods are suspend functions because they access Room-backed storage. They are intentionally thin wrappers around `ReaderContentDao`, keeping repository logic simple and testable.

**Section sources**
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)

### ReaderContentDao

`ReaderContentDao` defines the persistence contract for reader-only content:

| Operation | Annotation / Query | Purpose |
|---|---|---|
| Read by article | `@Query("SELECT * FROM reader_content WHERE articleId = :articleId")` | Loads one reader content row for an article |
| Insert or replace | `@Insert(onConflict = OnConflictStrategy.REPLACE)` | Upserts reader content by primary key |
| Delete by article | `@Query("DELETE FROM reader_content WHERE articleId = :articleId")` | Removes reader content for an article |

The DAO comment explicitly states that reader content is separated from `ArticleDao` so routine feed refreshes do not rewrite extracted text and reader payload can be dropped independently of the article row.

**Section sources**
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)

### ReaderContent Model

`ReaderContent` is a Room entity stored in the `reader_content` table. Its most important fields are:

| Field | Type | Meaning |
|---|---|---|
| `articleId` | `Long` | Primary key and foreign key to `Article.id` |
| `title` | `String` | Extracted plain-text title; may be empty |
| `byline` | `String` | Extracted plain-text byline; may be empty |
| `html` | `String` | Sanitized HTML body; this is the only payload handed to WebView |
| `fetchedAt` | `Long` | Epoch milliseconds when extraction occurred |

The entity uses `ForeignKey.CASCADE`, so deleting the parent article also deletes its reader content. The model documentation emphasizes that `Article.content` is feed-provided summary or description and may be rewritten during sync, while `ReaderContent.html` must never be mixed into that column.

**Section sources**
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)

### Separation Between Feed-Owned Article Content and Reader Content

| Aspect | Feed-Owned Article (`Article`) | Reader Content (`ReaderContent`) |
|---|---|---|
| Source | Feed parser and remote feed data | Extracted and sanitized full article page |
| Storage | `articles` table, including `content` and `description` | `reader_content` table |
| Lifecycle | Updated during regular feed sync | Created only when full-text extraction is requested and successful |
| Risk if overwritten | Normal sync may rewrite summary/description/body | Must remain stable across feed refreshes |
| Foreign key target | `Feed.id` | `Article.id` with cascade delete |

This separation protects reader experience: a feed update can change metadata, summaries, or even the feed-provided body without destroying previously extracted readable content.

**Section sources**
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReaderContent.kt:7-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L7-L38)

## Architecture Overview

The reader content flow begins in the UI layer. The activity decides whether full-text extraction is needed based on feed settings, article link presence, and whether the article already has usable content. If reader content is missing, it fetches the full page, extracts readable HTML, persists the sanitized result through the repository, and then renders it.

```mermaid
sequenceDiagram
participant UI as "ArticleDetailActivity"
participant Repo as "NewsRepository"
participant Dao as "ReaderContentDao"
participant Parser as "RssParser"
participant Extractor as "ReadabilityExtractor"
participant DB as "Room Database"
UI->>Repo : "getReaderContent(articleId)"
Repo->>Dao : "getByArticleId(articleId)"
Dao-->>Repo : "ReaderContent or null"
Repo-->>UI : "ReaderContent or null"
alt No cached reader content and full text is requested
UI->>Parser : "fetchFullContent(link)"
Parser-->>UI : "raw HTML"
UI->>Extractor : "extract(html, baseUrl)"
Extractor-->>UI : "ReaderDocument(title, byline, html)"
UI->>Repo : "saveReaderContent(ReaderContent)"
Repo->>Dao : "upsert(content)"
Dao->>DB : "INSERT OR REPLACE"
DB-->>Dao : "success"
Dao-->>Repo : "success"
Repo-->>UI : "success"
end
UI->>UI : "Render sanitized HTML in WebView"
```

**Diagram sources**
- [ArticleDetailActivity.kt:270-320](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L320)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ReaderContentDao.kt:15-22](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L15-L22)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)

## Detailed Component Analysis

### Reader Content Retrieval: `getReaderContent`

**Method signature**

`suspend fun getReaderContent(articleId: Long): ReaderContent?`

**Parameters**

- `articleId`: The primary key of the article whose extracted reader content should be returned.

**Return type**

- `ReaderContent?`: A nullable reader content object. Returns `null` when no matching row exists or when `readerContentDao` is not provided.

**Behavior**

- Calls `readerContentDao?.getByArticleId(articleId)`.
- Does not perform network I/O.
- Does not fall back to `Article.content` or `Article.description`; those are handled by the caller.
- Safe to call when `readerContentDao` is `null`; the method returns `null` instead of throwing.

**Usage example**

In the article detail screen, the UI checks whether full-text extraction is enabled and whether the article lacks usable body content. If so, it calls `getReaderContent` and uses the stored HTML only when it is non-empty.

```mermaid
flowchart TD
Start(["Call getReaderContent"]) --> CheckDao{"ReaderContentDao available?"}
CheckDao --> |No| ReturnNull["Return null"]
CheckDao --> |Yes| QueryDb["Query reader_content by articleId"]
QueryDb --> Found{"Row found?"}
Found --> |No| ReturnNull
Found --> |Yes| ReturnEntity["Return ReaderContent"]
ReturnNull --> End(["Exit"])
ReturnEntity --> End
```

**Diagram sources**
- [NewsRepository.kt:157-158](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L158)
- [ReaderContentDao.kt:15-16](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L15-L16)

**Section sources**
- [NewsRepository.kt:157-158](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L158)
- [ReaderContentDao.kt:15-16](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L15-L16)
- [ArticleDetailActivity.kt:276-282](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L276-L282)

### Reader Content Persistence: `saveReaderContent`

**Method signature**

`suspend fun saveReaderContent(content: ReaderContent): Unit`

**Parameters**

- `content`: A complete `ReaderContent` instance. It must include:
  - `articleId`: Links the reader content to the correct article.
  - `title`: Optional extracted title.
  - `byline`: Optional extracted byline.
  - `html`: Sanitized HTML body.
  - `fetchedAt`: Timestamp of extraction.

**Return type**

- `Unit`: No return value.

**Behavior**

- Calls `readerContentDao?.upsert(content)`.
- Uses `OnConflictStrategy.REPLACE`, so repeated saves for the same `articleId` overwrite previous reader content.
- Does not validate the content before saving; validation belongs to the extraction and UI layers.
- Safe when `readerContentDao` is `null`; the method does nothing.

**Usage example**

After successfully extracting readable HTML, the UI constructs a `ReaderContent` object and passes it to `saveReaderContent`. Only the sanitized HTML is persisted; the original raw page HTML is not stored.

```mermaid
flowchart TD
Start(["Call saveReaderContent"]) --> CheckDao{"ReaderContentDao available?"}
CheckDao --> |No| ExitNoop["Do nothing"]
CheckDao --> |Yes| Upsert["Insert or REPLACE reader_content"]
Upsert --> Success["Persisted"]
ExitNoop --> End(["Exit"])
Success --> End
```

**Diagram sources**
- [NewsRepository.kt:160-162](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L160-L162)
- [ReaderContentDao.kt:18-19](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L18-L19)

**Section sources**
- [NewsRepository.kt:160-162](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L160-L162)
- [ReaderContentDao.kt:18-19](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L18-L19)
- [ArticleDetailActivity.kt:298-307](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L298-L307)
- [ReaderContent.kt:27-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L27-L38)

### Reader Content Deletion: `deleteReaderContent`

**Method signature**

`suspend fun deleteReaderContent(articleId: Long): Unit`

**Parameters**

- `articleId`: The article whose reader content should be removed.

**Return type**

- `Unit`: No return value.

**Behavior**

- Calls `readerContentDao?.deleteByArticleId(articleId)`.
- Removes only the reader content row.
- Does not delete the parent `Article` row.
- Safe when `readerContentDao` is `null`; the method does nothing.

Note: In normal usage, deleting the parent article automatically removes reader content through the `CASCADE` foreign key constraint. Explicit deletion is useful when reader content needs to be cleared independently.

```mermaid
flowchart TD
Start(["Call deleteReaderContent"]) --> CheckDao{"ReaderContentDao available?"}
CheckDao --> |No| ExitNoop["Do nothing"]
CheckDao --> |Yes| DeleteRow["DELETE reader_content WHERE articleId"]
DeleteRow --> Success["Removed"]
ExitNoop --> End(["Exit"])
Success --> End
```

**Diagram sources**
- [NewsRepository.kt:164-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L164-L166)
- [ReaderContentDao.kt:21-22](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L21-L22)

**Section sources**
- [NewsRepository.kt:164-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L164-L166)
- [ReaderContentDao.kt:21-22](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L21-L22)
- [ReaderContent.kt:16-25](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L25)

### Optional Dependency Injection Pattern for `ReaderContentDao`

`NewsRepository` declares `readerContentDao` as an optional constructor parameter:

- Application code supplies the real DAO.
- Unit tests construct the repository without it.
- When absent, reader content methods become inert rather than failing.

This pattern preserves backward compatibility for existing DAO-focused tests while allowing the production app to use full reader content persistence.

```mermaid
classDiagram
class NewsRepository {
-CategoryDao categoryDao
-FeedDao feedDao
-ArticleDao articleDao
-RoomDatabase database
-ReaderContentDao readerContentDao
+getReaderContent(articleId) ReaderContent?
+saveReaderContent(content) void
+deleteReaderContent(articleId) void
}
class ReaderContentDao {
+getByArticleId(articleId) ReaderContent?
+upsert(content) void
+deleteByArticleId(articleId) void
}
NewsRepository --> ReaderContentDao : "optional dependency"
```

**Diagram sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)

**Section sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [NewsRepositoryTest.kt:32-36](file://app/src/test/java/com/newsreader/data/repository/NewsRepositoryTest.kt#L32-L36)

### Null-Safety Considerations

| Scenario | Expected Result | Reason |
|---|---|---|
| `readerContentDao` is `null` | All three methods are safe and either return `null` or do nothing | Repository uses safe delegation with `?.` |
| No reader content exists for an article | `getReaderContent` returns `null` | Room query returns no row |
| Reader content exists but `html` is empty | UI treats it as unavailable | Activity filters out empty HTML before rendering |
| Parent article is deleted | Reader content is deleted automatically | `ForeignKey.CASCADE` on `articleId` |
| Test constructs repository without `readerContentDao` | Reader content methods do not throw | Optional dependency pattern |

The UI layer adds another safety layer: it checks both the existence of `ReaderContent` and the non-emptiness of its `html` field before using cached reader content.

**Section sources**
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ReaderContent.kt:16-25](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L25)
- [ArticleDetailActivity.kt:278-282](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L278-L282)

## Dependency Analysis

```mermaid
graph LR
ArticleDetailActivity["ArticleDetailActivity"] --> NewsRepository["NewsRepository"]
NewsRepository --> ReaderContentDao["ReaderContentDao"]
ReaderContentDao --> ReaderContent["ReaderContent Entity"]
ReaderContent --> Article["Article Entity"]
ArticleDetailActivity --> ReadabilityExtractor["ReadabilityExtractor"]
```

**Diagram sources**
- [ArticleDetailActivity.kt:270-320](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L320)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ReaderContentDao.kt:14-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L14-L23)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)

### Coupling and Cohesion

- `NewsRepository` has low coupling to `ReaderContentDao` because the dependency is optional and accessed through safe delegation.
- `ReaderContentDao` is cohesive: it only exposes read, upsert, and delete operations for reader content.
- `ReaderContent` is decoupled from `Article.content`; the two models represent different concerns.
- `ArticleDetailActivity` coordinates extraction, caching, and rendering but delegates persistence to the repository.

### External Dependencies

- Room provides DAO annotations, queries, entities, and foreign keys.
- Jsoup powers HTML parsing in `ReadabilityExtractor`.
- The UI layer integrates with WebView for rendering sanitized HTML.

**Section sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ReaderContentDao.kt:9-23](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt#L9-L23)
- [ReaderContent.kt:16-38](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L38)
- [ReadabilityExtractor.kt:22-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L22-L66)
- [ArticleDetailActivity.kt:270-320](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L320)

## Performance Considerations

| Area | Consideration | Recommendation |
|---|---|---|
| Reader content lookup | Single-row query by `articleId` | Keep `articleId` indexed at the DAO level if future queries need it; current query is already targeted. |
| Caching strategy | Reader content is persisted in Room | Treat the database as the cache; avoid redundant extraction when sanitized HTML already exists. |
| Network cost | Full-page fetching happens only when needed | Respect feed settings and existing article content before requesting full text. |
| Parsing cost | HTML extraction runs on a background dispatcher | Use `Dispatchers.Default` for CPU-heavy parsing, as shown in the UI layer. |
| Optional dependency | Missing `readerContentDao` avoids unnecessary initialization | Useful for tests and lightweight repository consumers. |
| Write strategy | `REPLACE` conflict policy overwrites previous reader content | Acceptable for single-reader scenarios; consider versioning or timestamps if concurrent edits are introduced. |
| Cascade delete | Deleting an article deletes reader content | Prevents orphaned reader rows but means explicit deletion is rarely needed unless clearing reader state independently. |

The repository itself does not implement an in-memory cache. Reader content caching relies on Room persistence and the UI’s decision to skip extraction when cached HTML is available.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide

| Problem | Likely Cause | Resolution |
|---|---|---|
| Reader content is always `null` | `readerContentDao` was not injected | Ensure the application constructs `NewsRepository` with a real `ReaderContentDao`. |
| Reader content is not saved | Extraction returned null or empty HTML | Verify the source page contains extractable content and that `ReadabilityExtractor.extract` succeeds. |
| Reader content disappears after feed sync | Confusion between `Article.content` and `ReaderContent.html` | Remember that feed sync updates `Article`; reader content lives in a separate table. |
| Tests fail when accessing reader content | Repository built without `readerContentDao` | Inject a mocked `ReaderContentDao` or keep tests focused on non-reader repository behavior. |
| WebView shows blank reader content | Cached `html` is empty or extraction failed | Fall back to `Article.content`, then `Article.description`, then the explicit no-content state. |
| Reader content remains after article deletion | Expecting manual cleanup | Rely on `ForeignKey.CASCADE`; the database removes reader content when the article is deleted. |

**Section sources**
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [NewsRepository.kt:157-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L157-L166)
- [ArticleDetailActivity.kt:270-320](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L270-L320)
- [ReaderContent.kt:16-25](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt#L16-L25)
- [ReadabilityExtractor.kt:49-66](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt#L49-L66)

## Conclusion

The reader content API in `NewsRepository` provides a clean, reader-only surface for storing and retrieving extracted article text. Its design separates feed-owned article data from user-facing reader content, preventing routine synchronization from corrupting extracted HTML. The optional `ReaderContentDao` dependency enables robust testing while preserving production functionality.

For callers, the recommended workflow is:

1. Check whether full-text extraction is enabled.
2. Load cached reader content.
3. Fetch and extract full content only when necessary.
4. Persist only sanitized HTML.
5. Render reader HTML, falling back to feed-provided content when unavailable.

This approach balances performance, safety, and maintainability while keeping the repository interface simple and predictable.

[No sources needed since this section summarizes without analyzing specific files]