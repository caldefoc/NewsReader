# Repository Pattern Implementation

<cite>
**Referenced Files in This Document**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [FeedResponse.kt](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [README.md](file://README.md)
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
This document explains how NewsReader implements the repository pattern to provide a unified data access layer over local Room storage and remote feed fetching. The central component is `NewsRepository`, which abstracts categories, feeds, articles, and reader-only content behind a consistent API. It delegates persistence to Room DAOs, exposes reactive streams through Kotlin `Flow`, and coordinates database transactions for safe bulk writes.

The design follows an offline-first approach: the UI observes local data immediately, while background services synchronize with remote feeds using conditional HTTP requests. Caching is implemented through Room tables, size-bounded network responses, and separate reader-content storage. Data consistency is enforced by unique constraints, transactional updates, and careful separation between user-owned state (read/favorite flags) and server-owned metadata.

## Project Structure
The repository-related code lives under `app/src/main/java/com/newsreader/data`:

- `repository/NewsRepository.kt` — Unified data access facade.
- `dao/` — Room DAO interfaces for articles, categories, feeds, downloads, and reader content.
- `model/` — Room entities representing articles, categories, feeds, and related types.
- `remote/` — Network transport, response model, URL policy, and fetch orchestration.
- `ui/main/ArticleListViewModel.kt` — Example ViewModel that consumes repository flows.

```mermaid
graph TB
subgraph "UI Layer"
VM["ArticleListViewModel"]
end
subgraph "Data Layer"
Repo["NewsRepository"]
A_DAO["ArticleDao"]
F_DAO["FeedDao"]
C_DAO["CategoryDao"]
R_DAO["ReaderContentDao"]
DB[("Room Database")]
end
subgraph "Remote Layer"
Fetcher["FeedFetcher"]
Policy["FeedUrlPolicy"]
Response["FeedResponse"]
end
VM --> Repo
Repo --> A_DAO
Repo --> F_DAO
Repo --> C_DAO
Repo --> R_DAO
A_DAO --> DB
F_DAO --> DB
C_DAO --> DB
R_DAO --> DB
Fetcher --> Policy
Fetcher --> Response
```

**Diagram sources**
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [FeedFetcher.kt:26-260](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L260)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [FeedResponse.kt:12-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L12-L44)

**Section sources**
- [README.md:86-104](file://README.md#L86-L104)

## Core Components
This section summarizes the main responsibilities of each core file involved in the repository pattern.

| Component | Responsibility | Key Behaviors |
|---|---|---|
| `NewsRepository` | Unified data access facade | Exposes `Flow` queries, transactional writes, feed URL validation, article upserts, and optional reader-content operations. |
| `ArticleDao` | Article persistence and queries | Reactive article lists, unread counts, read/favorite updates, cache cleanup, and atomic upsert logic. |
| `FeedDao` | Feed persistence and sync metadata | CRUD for feeds, favorite toggles, sync failure tracking, validator storage, and add-request identity handling. |
| `CategoryDao` | Category persistence | CRUD and ordering for categories. |
| `ReaderContentDao` | Reader-only HTML storage | Optional per-article extracted HTML storage, decoupled from feed-owned article body. |
| `FeedFetcher` | Remote feed transport | HTTPS-only fetching, redirect handling, bounded retries, conditional requests, size limits, and typed exceptions. |
| `FeedUrlPolicy` | URL normalization and security | Canonical URL spelling, deduplication keys, scheme validation, and redirect safety. |
| `FeedResponse` | Network response model | Consumed bytes, MIME type, validators, not-modified flag, and safe exception classification. |
| `ArticleListViewModel` | UI state composition | Maps repository query parameters to a single reactive UI state stream. |

**Section sources**
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)
- [FeedFetcher.kt:26-260](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L260)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [FeedResponse.kt:12-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L12-L44)
- [ArticleListViewModel.kt:16-135](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L135)

## Architecture Overview
NewsReader separates concerns across three layers:

1. **UI Layer**: ViewModels hold UI state and compose repository flows into `StateFlow`. They do not perform direct network calls or raw SQL.
2. **Repository Layer**: `NewsRepository` hides whether data comes from Room or remote services. It provides a stable API for the UI and background workers.
3. **Data Sources**:
   - Local: Room DAOs expose reactive `Flow<List<T>>` and suspend functions.
   - Remote: `FeedFetcher` performs secure, bounded, conditional HTTP requests and returns structured responses.

```mermaid
sequenceDiagram
participant UI as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao"
participant DB as "Room Database"
UI->>Repo : observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)
Repo->>DAO : observeArticles(...)
DAO->>DB : Execute composed SQL query
DB-->>DAO : Flow<List<Article>>
DAO-->>Repo : Flow<List<Article>>
Repo-->>UI : Flow<List<Article>>
UI->>UI : Map empty list to Empty state<br/>Map non-empty list to Content state
```

**Diagram sources**
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Detailed Component Analysis

### NewsRepository: Unified Data Access Facade
`NewsRepository` is the single entry point for most data operations. It does not directly call OkHttp; instead, it encapsulates DAO interactions and shared policies. Its responsibilities include:

- Exposing reactive streams for categories, feeds, and articles.
- Providing synchronous helpers where needed.
- Grouping multi-step writes in a single Room transaction when a database handle is available.
- Validating feed URLs before insert/update.
- Managing article lifecycle operations such as insertion, upsert, read/favorite updates, content updates, and cache cleanup.
- Optionally managing reader-only content separately from feed-owned article fields.

Key behaviors:

| Area | Behavior |
|---|---|
| Transactions | `withTransaction` wraps block execution in a Room transaction when a database instance is present; otherwise it runs inline for tests. |
| Categories | Read-only flows plus insert/update/delete helpers. |
| Feeds | Reads, inserts, updates, favorites, sync metadata, validators, and duplicate URL validation. |
| Articles | Comprehensive read, write, filtering, sorting, and cache maintenance APIs. |
| Reader content | Optional DAO-based storage for extracted HTML, isolated from feed-owned content. |

```mermaid
classDiagram
class NewsRepository {
+getAllCategories() Flow~Category[]~
+getAllFeeds() Flow~Feed[]~
+observeArticles(...) Flow~Article[]~
+insertArticle(article) Long
+upsertArticleFromFetch(article) Long
+updateReadStatus(id, isRead) void
+updateFavoriteStatus(id, isFavorite) void
+saveReaderContent(content) void
+getReaderContent(articleId) ReaderContent?
+withTransaction(block) T
}
class ArticleDao {
+observeArticles(...) Flow~Article[]~
+upsertArticleFromFetch(article) Long
+updateReadStatus(id, isRead) void
+deleteOldReadArticles(cutoffTime, keepFavorites) void
}
class FeedDao
class CategoryDao
class ReaderContentDao
NewsRepository --> ArticleDao : "uses"
NewsRepository --> FeedDao : "uses"
NewsRepository --> CategoryDao : "uses"
NewsRepository --> ReaderContentDao : "optional"
```

**Diagram sources**
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)
- [ArticleDao.kt:11-203](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L11-L203)

**Section sources**
- [NewsRepository.kt:18-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L166)

### Separation of Concerns: Local Database vs Remote Network Calls
Local and remote concerns are separated by design:

- **Local database operations** are performed through Room DAOs. The repository exposes these as `Flow` for reactive UI updates and suspend functions for one-shot writes.
- **Remote network calls** are handled by `FeedFetcher`, which enforces HTTPS, validates content types, limits response sizes, handles redirects, supports conditional requests, and classifies errors.

Important separation points:

- The repository validates feed URLs using `FeedUrlPolicy` before persisting them.
- The repository does not construct HTTP requests; it delegates transport to `FeedFetcher`.
- `FeedResponse` carries only consumed bytes, MIME type, validators, and a not-modified flag, avoiding leaking request URLs into response objects.
- `FeedFetchException` provides user-safe messages and retryability hints without exposing internal stack traces.

```mermaid
flowchart TD
Start(["Repository Write"]) --> Validate["Validate Feed URL"]
Validate --> Normalize["Normalize URL"]
Normalize --> Deduplicate{"Duplicate?"}
Deduplicate --> |Yes| ThrowError["Throw DuplicateFeedUrlException"]
Deduplicate --> |No| Persist["Persist via DAO"]
Persist --> End(["Success"])
```

**Diagram sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedUrlPolicy.kt:7-16](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L16)

**Section sources**
- [FeedFetcher.kt:26-260](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L26-L260)
- [FeedResponse.kt:12-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L12-L44)
- [FeedUrlPolicy.kt:7-54](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L7-L54)
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)

### Caching Strategies
Caching in NewsReader is primarily Room-based, with additional safeguards at the network boundary:

- **Room as primary cache**: Articles, feeds, categories, and reader content are persisted locally. UI observes `Flow` streams so changes appear instantly without re-fetching.
- **Conditional caching**: Feed fetchers send `ETag` and `Last-Modified` headers. A `304 Not Modified` response is treated as a successful no-change update rather than an error.
- **Size-bounded responses**: Feed and article bodies are limited to fixed byte thresholds. Gzip overhead is accounted for, and oversized responses throw a dedicated exception.
- **Reader content isolation**: Extracted HTML is stored separately from feed-owned article fields, allowing offline reading even when the original summary is short.
- **Cache cleanup**: Old read articles can be deleted based on cutoff time and favorite settings, preserving user preferences.

```mermaid
flowchart TD
FetchStart(["Fetch Feed"]) --> Conditional["Send ETag / Last-Modified"]
Conditional --> Response{"Server Response"}
Response --> |304 Not Modified| NoChange["Return notModified response"]
Response --> |200 OK| ReadBody["Read and validate body"]
ReadBody --> SizeCheck{"Within size limit?"}
SizeCheck --> |No| TooLarge["Throw TOO_LARGE"]
SizeCheck --> |Yes| Parse["Parse feed document"]
Parse --> Store["Store validators and metadata"]
NoChange --> Store
Store --> Done(["Sync complete"])
```

**Diagram sources**
- [FeedFetcher.kt:54-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L54-L101)
- [FeedFetcher.kt:133-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L133-L169)
- [FeedFetcher.kt:175-219](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L175-L219)

**Section sources**
- [FeedFetcher.kt:244-260](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L244-L260)
- [ArticleDao.kt:193-199](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L193-L199)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)

### Data Synchronization Patterns
Synchronization is coordinated by background services and workers outside the repository, but the repository provides the contract they consume:

- **Upsert semantics**: `upsertArticleFromFetch` ensures new GUIDs are inserted while known articles receive metadata-only updates. This preserves user-owned read and favorite states during routine sync.
- **Concurrency safety**: Insert uses `IGNORE` for concurrent duplicates, and the upsert method repairs metadata regardless of whether the insert won or lost the race.
- **Sync metadata**: Feed-level last update times, sync attempt times, error reasons, and HTTP validators are persisted so the UI can show meaningful status.
- **Transactional writes**: Bulk operations such as OPML import use `withTransaction` to ensure all-or-nothing behavior.

```mermaid
sequenceDiagram
participant Sync as "Background Sync"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao"
participant DB as "Room Database"
Sync->>Repo : upsertArticleFromFetch(article)
Repo->>DAO : upsertArticleFromFetch(article)
DAO->>DAO : Check existing guid
alt Already exists
DAO->>DB : Update fetched metadata only
else New or concurrent insert lost race
DAO->>DB : Insert if new
DAO->>DB : Update fetched metadata
end
DAO-->>Repo : Row id or not-new marker
Repo-->>Sync : Completion result
```

**Diagram sources**
- [NewsRepository.kt:146-147](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L146-L147)
- [ArticleDao.kt:131-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L131-L168)

**Section sources**
- [NewsRepository.kt:94-104](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L94-L104)
- [ArticleDao.kt:104-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L104-L168)

### Error Handling Mechanisms
Error handling is layered:

- **Network layer**: `FeedFetcher` converts IO failures, timeouts, unsupported content types, oversized bodies, redirects, and HTTP status codes into `FeedFetchException` with a `Reason`.
- **Retryability**: Exceptions expose a `retryable` property indicating whether higher-level logic should retry.
- **URL policy errors**: Invalid URLs, cleartext attempts, and malformed redirects throw typed exceptions early.
- **Repository-level validation**: Duplicate feed URLs throw `DuplicateFeedUrlException`, preventing invalid state from reaching the database.
- **User-facing safety**: Exception messages avoid leaking credentials, full URLs, or internal stack traces.

```mermaid
flowchart TD
Request(["HTTP Request"]) --> Status{"Status Code"}
Status --> |304| NotModified["Not Modified"]
Status --> |Redirect| Redirect["Follow Redirect"]
Status --> |Retryable| Retry["Apply Retry-After Backoff"]
Status --> |Error| ThrowException["Throw FeedFetchException"]
Redirect --> Request
Retry --> Request
NotModified --> Success["Return FeedResponse"]
ThrowException --> Classify["Classify Reason"]
Classify --> SafeMessage["Safe User Message"]
```

**Diagram sources**
- [FeedFetcher.kt:59-101](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L59-L101)
- [FeedFetcher.kt:112-169](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L112-L169)
- [FeedResponse.kt:23-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L23-L44)

**Section sources**
- [FeedFetcher.kt:221-241](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L221-L241)
- [FeedResponse.kt:23-44](file://app/src/main/java/com/newsreader/data/remote/FeedResponse.kt#L23-L44)
- [NewsRepository.kt:169-174](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L169-L174)

### ViewModel Interaction and State Management
`ArticleListViewModel` demonstrates how ViewModels interact with the repository:

- It holds a mutable `StateFlow` query and exposes an immutable `StateFlow<ArticleQuery>`.
- It composes repository flows using `flatMapLatest`, so changing the query cancels the previous observation and starts a new one.
- It maps repository results to UI states: `Empty` for no articles, `Content` for article lists.
- It persists query state through `SavedStateHandle`, ensuring configuration changes and process recreation restore the same view.

```mermaid
sequenceDiagram
participant UI as "Fragment / Activity"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao"
UI->>VM : setSource(...)
UI->>VM : setFilter(...)
UI->>VM : setSearch(...)
VM->>VM : updateQuery(newQuery)
VM->>Repo : observeArticles(...)
Repo->>DAO : observeArticles(...)
DAO-->>Repo : Flow<List<Article>>
Repo-->>VM : Flow<List<Article>>
VM->>VM : Map to ArticleListUiState
VM-->>UI : StateFlow<ArticleListUiState>
```

**Diagram sources**
- [ArticleListViewModel.kt:21-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L57)
- [ArticleListViewModel.kt:75-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L94)
- [ArticleListViewModel.kt:96-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L120)

**Section sources**
- [ArticleListViewModel.kt:16-135](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L135)

### Offline-First Architecture Principles
Offline-first principles are visible in several places:

- The UI reads from Room through `Flow`, so it works immediately after app start or when offline.
- Background synchronization updates the same tables, so the UI sees refreshed data without explicit refresh logic in the ViewModel.
- Reader content is stored separately, enabling offline reading of extracted HTML even when the feed only publishes summaries.
- Cache cleanup is configurable, balancing storage usage with user preference for keeping favorites.

```mermaid
stateDiagram-v2
[*] --> Loading
Loading --> Empty : "No articles match"
Loading --> Content : "Articles available"
Content --> Empty : "Filters remove all matches"
Empty --> Content : "New articles synced"
Content --> Content : "Read/favorite changes"
Content --> Content : "Search/filter changes"
```

**Diagram sources**
- [ArticleListViewModel.kt:45-51](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L45-L51)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)

### Data Consistency Strategies Across Data Sources
Consistency is maintained through:

- **Unique constraints**: Articles use `(guid, feedId)` uniqueness; feeds and categories support add-request identity for resilient imports.
- **Metadata-only updates**: Sync updates title, link, description, content, dates, author, media, and external links without resetting read or favorite flags.
- **Transaction boundaries**: Multi-step writes are grouped so partial failures do not corrupt state.
- **Normalized URLs**: Feed URLs are normalized and deduplicated before persistence.
- **Separate reader content**: Extracted HTML is isolated from feed-owned fields, reducing accidental overwrite risks.

```mermaid
flowchart TD
Change(["Data Change"]) --> Type{"Change Type"}
Type --> |User Action| UserOwned["Update user-owned fields"]
Type --> |Sync| ServerOwned["Update server-owned metadata"]
UserOwned --> Preserve["Preserve read/favorite state"]
ServerOwned --> Repair["Repair title/content/dates"]
Preserve --> Commit["Commit in transaction"]
Repair --> Commit
Commit --> Observe["Room emits Flow change"]
```

**Diagram sources**
- [ArticleDao.kt:115-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L115-L168)
- [NewsRepository.kt:30-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L30-L36)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)

**Section sources**
- [ArticleDao.kt:115-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L115-L168)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [Feed.kt:38-60](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L38-L60)

## Dependency Analysis
The repository depends on DAOs and shared policies, while the ViewModel depends only on the repository interface. This keeps UI code independent of Room internals and network implementation details.

```mermaid
graph LR
VM["ArticleListViewModel"] --> Repo["NewsRepository"]
Repo --> A_DAO["ArticleDao"]
Repo --> F_DAO["FeedDao"]
Repo --> C_DAO["CategoryDao"]
Repo --> R_DAO["ReaderContentDao"]
Repo --> Policy["FeedUrlPolicy"]
Repo -. optional .-> DB[("RoomDatabase")]
```

**Diagram sources**
- [ArticleListViewModel.kt:16-18](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L18)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)

**Section sources**
- [ArticleListViewModel.kt:16-18](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L18)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)

## Performance Considerations
- **Reactive queries**: All major lists are exposed as `Flow`, letting Room compute results efficiently and avoiding manual pagination or in-memory filtering in the ViewModel.
- **Single query surface**: The composite `observeArticles` query evaluates source selection, filters, search, and ordering in SQL, preventing double-filtering.
- **Bounded network I/O**: Feed and article responses have strict byte limits, protecting memory and CPU from malicious or unexpectedly large documents.
- **Conditional requests**: `ETag` and `Last-Modified` reduce bandwidth and server load.
- **Gzip handling**: Compression is decoded safely with explicit size checks.
- **Retry backoff**: Automatic retries respect `Retry-After` headers but are clamped to prevent hostile servers from blocking indefinitely.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | Resolution Strategy |
|---|---|---|
| Feed cannot be added because the URL already exists | Duplicate normalized URL detected | Remove or edit the conflicting feed; check normalized URL and trailing slash behavior. |
| Network fetch fails with timeout | Slow or unreachable server | Use retryable exception classification and allow higher-level retry logic. |
| Fetch fails due to unsupported content type | Server returned unexpected MIME type or encoding | Verify feed endpoint and accept types; inspect `FeedResponse.contentType`. |
| Large feed crashes or throws size limit error | Body exceeds configured maximum | Reduce feed size or adjust expectations; investigate publisher behavior. |
| UI shows stale data after sync | Missing flow subscription or incorrect query parameters | Ensure ViewModel subscribes to repository flows and passes correct source/filter/search values. |
| Read or favorite state disappears after sync | Incorrect upsert or metadata update scope | Verify `upsertArticleFromFetch` and metadata-only update paths preserve user-owned fields. |

**Section sources**
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [FeedFetcher.kt:221-241](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt#L221-L241)
- [ArticleDao.kt:131-168](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L131-L168)

## Conclusion
NewsReader’s repository pattern cleanly separates UI concerns from data persistence and network transport. `NewsRepository` provides a unified API over Room DAOs, while `FeedFetcher` and `FeedUrlPolicy` encapsulate remote fetching and URL safety. The architecture supports offline-first operation through reactive Room queries, conditional network caching, and carefully scoped metadata updates. Error handling is explicit and safe, and data consistency is enforced through transactions, unique constraints, and clear ownership of user-owned versus server-owned fields.

[No sources needed since this section summarizes without analyzing specific files]