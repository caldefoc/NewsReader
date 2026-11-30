# Architecture Overview

<cite>
**Referenced Files in This Document**   
- [README.md](file://README.md)
- [NewsReaderApplication.kt](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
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
This document describes NewsReader’s Clean Architecture implementation with a focus on the MVVM pattern, separation of concerns, and data flow between UI, business logic, and data layers. The app uses Activities as presentation controllers, ViewModels to own UI state through Kotlin Flow, and a Repository layer that abstracts Room DAOs and background sync operations. Dependency injection is application-scoped: `NewsReaderApplication` constructs the database, DAOs, repository, and exposes them to UI components. Data flows from Room queries through the repository into a ViewModel, which emits a sealed UI state for the Activity to render. Background synchronization is coordinated by `RssSyncService`, which writes results back through the repository so the UI observes consistent updates.

## Project Structure
The project follows a layered structure under `app/src/main/java/com/newsreader`:

- `ui`: Activities, fragments, adapters, dialogs, and ViewModel classes.
- `data`: Room entities, DAOs, models, preferences, remote transport, and the repository abstraction.
- `service`: RSS parsing, synchronization, notifications, and reader content extraction.
- `work`: WorkManager scheduling and cleanup workers.
- `receiver`: Broadcast receivers such as boot-time triggers.

```mermaid
graph TB
Application["NewsReaderApplication"]
Database["NewsReaderDatabase"]
DAOs["Room DAOs<br/>ArticleDao, FeedDao, CategoryDao,<br/>ReaderContentDao, DownloadDao"]
Repository["NewsRepository"]
ViewModel["ArticleListViewModel"]
Activity["MainActivity"]
Sync["RssSyncService"]
Application --> Database
Database --> DAOs
DAOs --> Repository
Repository --> ViewModel
ViewModel --> Activity
Activity --> Repository
Activity --> Sync
Sync --> Repository
```

**Diagram sources**
- [NewsReaderApplication.kt:11-33](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L11-L33)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleListViewModel.kt:16-19](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L19)
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)

**Section sources**
- [README.md:86-104](file://README.md#L86-L104)

## Core Components
The core MVVM components are:

- **Activity (`MainActivity`)**: Owns lifecycle-aware UI setup, observes ViewModel state, handles user actions, and coordinates background sync.
- **ViewModel (`ArticleListViewModel`)**: Holds query state, maps repository flows to a sealed UI state, and persists query state across configuration changes.
- **Repository (`NewsRepository`)**: Exposes domain-level operations over DAOs, provides transactional helpers, validates feed URLs, and centralizes article observation.
- **Data Layer**: Room database, DAOs, and models define persistence; `RssSyncService` orchestrates network fetching and persistence.

Key responsibilities:
- UI observes `ArticleListViewModel.uiState` via `Flow`.
- ViewModel composes `ArticleQuery` and delegates filtering/sorting/search to Room.
- Repository abstracts DAOs and optional reader content storage.
- Sync service reports structured results instead of throwing exceptions for every feed failure.

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

## Architecture Overview
The system separates presentation, business logic, and data access while keeping data reactive through Kotlin Flow.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "MainActivity"
participant ViewModel as "ArticleListViewModel"
participant Repository as "NewsRepository"
participant DAO as "ArticleDao"
participant DB as "Room Database"
participant Sync as "RssSyncService"
User->>Activity : Open main screen
Activity->>ViewModel : Create via ViewModelProvider
Activity->>Activity : Observe uiState.collectLatest()
ViewModel->>Repository : observeArticles(query)
Repository->>DAO : observeArticles(...)
DAO->>DB : Execute SQL query
DB-->>DAO : Flow<List<Article>>
DAO-->>Repository : Flow<List<Article>>
Repository-->>ViewModel : Flow<List<Article>>
ViewModel-->>Activity : StateFlow<ArticleListUiState>
Activity->>Activity : Render Loading/Empty/Content
User->>Activity : Pull-to-refresh or menu refresh
Activity->>Sync : syncAllFeeds(context, repository, MANUAL)
Sync->>Repository : getAllFeedsSync()
Sync->>Repository : upsertArticleFromFetch(...)
Repository->>DAO : insert/update articles
DAO->>DB : Persist changes
DB-->>DAO : Success
DAO-->>Repository : Success
Repository-->>Sync : Success
Sync-->>Activity : SyncResult
Activity->>Activity : Show user-visible feedback
```

**Diagram sources**
- [MainActivity.kt:88-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L88-L110)
- [MainActivity.kt:526-551](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L551)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)

## Detailed Component Analysis

### Activity Layer: MainActivity
`MainActivity` is the primary presentation controller. It:
- Retrieves the application-scoped `NewsRepository`.
- Creates `ArticleListViewModel` using `AbstractSavedStateViewModelFactory` and passes the repository and `SavedStateHandle`.
- Observes `uiState` and renders loading, empty, or content states.
- Updates the navigation drawer from repository flows for feeds, categories, and unread counts.
- Handles user interactions such as search, filters, sorting, favorites, marking read, and refreshing.
- Coordinates background sync through `RssSyncService` and displays user-visible errors or deferred messages.

```mermaid
flowchart TD
Start(["MainActivity.onCreate"]) --> GetRepo["Get NewsRepository from Application"]
GetRepo --> CreateVM["Create ArticleListViewModel with repository and SavedStateHandle"]
CreateVM --> SetupUI["Setup toolbar, drawer, RecyclerView, filters, FAB"]
SetupUI --> ObserveState["Observe uiState.collectLatest()"]
ObserveState --> Render{"UI State"}
Render --> |Loading| ShowLoading["Show loading text"]
Render --> |Empty| ShowEmpty["Show empty state and action"]
Render --> |Content| SubmitList["Submit article list to adapter"]
ShowLoading --> End(["Ready"])
ShowEmpty --> End
SubmitList --> End
```

**Diagram sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)
- [MainActivity.kt:526-551](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L551)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:367-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L433)
- [MainActivity.kt:526-551](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L551)
- [MainActivity.kt:635-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L635-L653)

### ViewModel Layer: ArticleListViewModel
`ArticleListViewModel` owns the reading surface query and maps it to a sealed UI state:
- `_query` is a `MutableStateFlow<ArticleQuery>` exposed as immutable `StateFlow`.
- `uiState` composes `query.flatMapLatest` with `repository.observeArticles`, then maps results to `Loading`, `Empty`, or `Content`.
- Query mutations update both the internal flow and `SavedStateHandle`, ensuring state survives configuration changes.
- The ViewModel does not perform in-memory filtering; Room evaluates source selection, filter type, search, and ordering.

```mermaid
classDiagram
class ArticleListViewModel {
-MutableStateFlow~ArticleQuery~ _query
+StateFlow~ArticleQuery~ query
+StateFlow~ArticleListUiState~ uiState
+setSource(source)
+setFilter(filter)
+setSearch(search)
+setNewestFirst(newestFirst)
-updateQuery(newQuery)
-restoreQuery()
}
class ArticleQuery {
+Source source
+Filter filter
+String search
+Boolean newestFirst
}
class ArticleListUiState {
<<sealed interface>>
}
class Loading
class Empty
class Content {
+Article[] articles
}
ArticleListViewModel --> ArticleQuery : "observes and mutates"
ArticleListViewModel --> ArticleListUiState : "emits"
ArticleListUiState <|-- Loading
ArticleListUiState <|-- Empty
ArticleListUiState <|-- Content
```

**Diagram sources**
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

**Section sources**
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListViewModel.kt:96-135](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L135)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

### Repository Layer: NewsRepository
`NewsRepository` abstracts data access and provides domain-level operations:
- Wraps DAOs for categories, feeds, articles, and reader content.
- Provides `withTransaction` when a real `RoomDatabase` is available; otherwise runs inline for tests.
- Validates feed URLs and prevents duplicate normalized URLs.
- Centralizes the single reading-surface flow through `observeArticles`, passing query tokens directly to Room.
- Separates reader-only content from feed-owned article metadata.

```mermaid
classDiagram
class NewsRepository {
-CategoryDao categoryDao
-FeedDao feedDao
-ArticleDao articleDao
-RoomDatabase? database
-ReaderContentDao? readerContentDao
+withTransaction(block) T
+getAllCategories() Flow
+getAllFeeds() Flow
+observeArticles(...) Flow
+markAllRead() Int
+updateFavoriteStatus(id, isFavorite)
+getReaderContent(articleId) ReaderContent?
+saveReaderContent(content)
}
class CategoryDao
class FeedDao
class ArticleDao
class ReaderContentDao
class RoomDatabase
NewsRepository --> CategoryDao : "uses"
NewsRepository --> FeedDao : "uses"
NewsRepository --> ArticleDao : "uses"
NewsRepository --> ReaderContentDao : "optional"
NewsRepository --> RoomDatabase : "transaction support"
```

**Diagram sources**
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)

**Section sources**
- [NewsRepository.kt:18-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L36)
- [NewsRepository.kt:58-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L58-L92)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [NewsRepository.kt:156-166](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L156-L166)

### Data Layer: Database, DAOs, and Models
The data layer uses Room for persistence:
- `NewsReaderDatabase` defines entities, migrations, and DAO accessors.
- `ArticleDao` contains the complex reading-surface query that combines source selection, filtering, search, and ordering in SQL.
- `Article` is an entity with indexes and foreign keys, including fields for enclosures, external URLs, and media duration.

```mermaid
erDiagram
FEEDS {
integer id PK
string url
string name
integer categoryId FK
boolean isFavorite
integer lastUpdateTime
integer lastSyncAttemptTime
string lastSyncError
string etag
string lastModified
}
ARTICLES {
integer id PK
integer feedId FK
string title
string link
string description
string content
integer pubDate
string author
string imageUrl
boolean isRead
boolean isFavorite
string guid
string enclosureUrl
string enclosureType
string externalUrl
integer mediaDurationMillis
}
CATEGORIES {
integer id PK
string name
}
READER_CONTENT {
integer articleId PK FK
string title
string byline
string html
integer fetchedAt
}
FEEDS ||--o{ ARTICLES : "owns"
CATEGORIES ||--o{ FEEDS : "contains"
ARTICLES ||--|| READER_CONTENT : "has"
```

**Diagram sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)
- [Article.kt:27-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L27-L61)

**Section sources**
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsReaderDatabase.kt:35-170](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L35-L170)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

### Background Synchronization: RssSyncService
`RssSyncService` coordinates feed synchronization:
- Checks network availability and WiFi-only policy before syncing.
- Iterates feeds, parses documents, and persists new or updated articles through the repository.
- Records per-feed success or failure and returns a structured `SyncResult`.
- Avoids treating cancellation as a feed failure so WorkManager retries are not misused.

```mermaid
flowchart TD
Start(["syncAllFeeds"]) --> CheckNetwork["Check network availability"]
CheckNetwork --> NetworkOk{"Network OK?"}
NetworkOk --> |No| DeferredNoNet["Return deferred result"]
NetworkOk --> |Yes| CheckWifi["Check WiFi-only policy"]
CheckWifi --> WifiOk{"WiFi allowed?"}
WifiOk --> |No| DeferredWifi["Return deferred result"]
WifiOk --> |Yes| IterateFeeds["Iterate feeds"]
IterateFeeds --> Parse["Parse feed and extract articles"]
Parse --> Upsert["upsertArticleFromFetch(...)"]
Upsert --> UpdateMeta["Update feed sync metadata and validators"]
UpdateMeta --> Collect["Collect inserted IDs and outcomes"]
Collect --> Return["Return SyncResult"]
DeferredNoNet --> End(["Done"])
DeferredWifi --> End
Return --> End
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)

**Section sources**
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)

## Dependency Analysis
Dependencies follow a clear direction:
- `NewsReaderApplication` depends on `NewsReaderDatabase` and constructs `NewsRepository`.
- `MainActivity` depends on `NewsRepository` and `ArticleListViewModel`.
- `ArticleListViewModel` depends on `NewsRepository` and `SavedStateHandle`.
- `NewsRepository` depends on Room DAOs and optionally `RoomDatabase`.
- `RssSyncService` depends on `NewsRepository` and Android connectivity services.

```mermaid
graph LR
App["NewsReaderApplication"] --> DB["NewsReaderDatabase"]
DB --> DAOs["Room DAOs"]
DAOs --> Repo["NewsRepository"]
Repo --> VM["ArticleListViewModel"]
VM --> UI["MainActivity"]
UI --> Repo
UI --> Sync["RssSyncService"]
Sync --> Repo
```

**Diagram sources**
- [NewsReaderApplication.kt:11-33](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L11-L33)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleListViewModel.kt:16-19](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L19)
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)

**Section sources**
- [NewsReaderApplication.kt:11-33](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt#L11-L33)
- [NewsReaderDatabase.kt:22-33](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt#L22-L33)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)
- [ArticleListViewModel.kt:16-19](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L19)
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [RssSyncService.kt:19-39](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L39)

## Performance Considerations
- **Room-based filtering and sorting**: The ViewModel delegates filtering, search, and ordering to `ArticleDao.observeArticles`, avoiding expensive in-memory processing.
- **Reactive streams**: Both UI and drawer use `Flow` to stay synchronized with database changes without manual refresh.
- **Conditional requests**: The sync service stores ETag and Last-Modified values to reduce bandwidth and improve sync performance.
- **Bounded search length**: The ViewModel limits search input to prevent pathological queries.
- **Indexed queries**: The `Article` entity includes indexes for common query patterns such as `feedId`, `pubDate`, `isRead`, `isFavorite`, and unique `guid`+`feedId`.
- **Lazy initialization**: The application lazily constructs the database, repository, and download store to avoid unnecessary startup cost.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their architectural handling:

- **Refresh failures**: `MainActivity` catches exceptions from `RssSyncService.syncAllFeeds`, logs errors, and shows user-visible feedback. Cancellation is rethrown to avoid masking coroutine cancellation.
- **Offline mode**: The activity shows an offline indicator based on `NetworkStatus`; sync defers when no network or WiFi-only restrictions apply.
- **Duplicate feed URLs**: `NewsRepository.validateFeedUrl` throws `DuplicateFeedUrlException` after normalizing and deduplicating URLs.
- **Sync failures**: `RssSyncService.recordSyncFailure` writes per-feed error metadata, allowing the UI to display honest status rather than stale timestamps.
- **Empty database edge cases**: The sync status line avoids unsafe operations on empty feed lists, preventing crashes during first launch.

**Section sources**
- [MainActivity.kt:405-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L433)
- [MainActivity.kt:635-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L635-L653)
- [NewsRepository.kt:79-92](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L79-L92)
- [NewsRepository.kt:169-175](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L169-L175)
- [RssSyncService.kt:165-171](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L165-L171)

## Conclusion
NewsReader implements a clean, reactive MVVM architecture where Activities observe ViewModel state, ViewModels coordinate between repository and UI, and the repository abstracts Room DAOs and background synchronization. Dependency injection is centralized in `NewsReaderApplication`, keeping UI components decoupled from infrastructure. Data flows through Kotlin Flow, ensuring consistency between the list, drawer, and background sync. Error handling, logging, and testing strategies are built around value-based results, transactional boundaries, and DAO-focused unit tests, making the system robust and maintainable.

[No sources needed since this section summarizes without analyzing specific files]