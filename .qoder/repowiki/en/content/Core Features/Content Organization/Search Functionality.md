# Search Functionality

<cite>
**Referenced Files in This Document**
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [ArticleListViewModelTest.kt](file://app/src/test/java/com/newsreader/ui/main/ArticleListViewModelTest.kt)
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
This document explains how search is implemented across the article list screen. It covers input handling in the view model, query validation and length limits, debouncing behavior, database-level search queries, integration with other filters, UI state persistence, and performance considerations for large datasets. The goal is to make the end-to-end flow from user typing to displayed results clear and actionable for both developers and maintainers.

## Project Structure
Search spans several layers:
- UI layer: `MainActivity` hosts a `SearchView` and forwards text changes to the view model.
- View model layer: `ArticleListViewModel` owns the current search query, persists it, bounds its length, and maps repository flows to UI states.
- Repository layer: `NewsRepository` exposes a single reading-surface flow that delegates to Room.
- Data access layer: `ArticleDao` composes source selection, filtering, ordering, and text search into one SQL query.
- Data model: `Article` defines the searchable fields such as title, description, content, author, and related reader HTML.

```mermaid
graph TB
MainActivity["MainActivity<br/>SearchView"] --> ArticleListViewModel["ArticleListViewModel<br/>query + uiState"]
ArticleListViewModel --> NewsRepository["NewsRepository<br/>observeArticles(...)"]
NewsRepository --> ArticleDao["ArticleDao<br/>observeArticles(...)"]
ArticleDao --> ArticlesTable["articles table"]
ArticleDao --> FeedsTable["feeds table"]
ArticleDao --> ReaderContentTable["reader_content table"]
```

**Diagram sources**
- [MainActivity.kt:580-601](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L601)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [MainActivity.kt:580-601](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L601)
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Core Components
- `ArticleQuery`: Holds the active search scope (source), filter type, search string, and sort direction. Its sealed `Source` types map directly to tokens used by the SQL query.
- `ArticleListViewModel`: Owns the current query, persists it via `SavedStateHandle`, trims and bounds the search string, and streams results through `flatMapLatest`.
- `NewsRepository.observeArticles`: A single flow combining source, filter, search, and order; it does not perform additional in-memory filtering.
- `ArticleDao.observeArticles`: One comprehensive SQL query that joins articles, feeds, and reader content, applies source and filter predicates, performs case-insensitive substring matching, and orders results deterministically.

Key responsibilities:
- Input validation: trimming whitespace and enforcing a maximum search length.
- Debouncing strategy: no explicit debounce timer; instead, `flatMapLatest` ensures only the latest query stream is observed, canceling older work when the query changes rapidly.
- Database search: uses SQLite’s `instr(lower(...), lower(:search))` for case-insensitive substring matching across multiple columns.
- Filter integration: source selection, unread/favorite filtering, and ordering are all applied inside the same query.

**Section sources**
- [ArticleListUiState.kt:5-54](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L54)
- [ArticleListViewModel.kt:21-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L94)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Architecture Overview
The search pipeline is reactive and centralized:
1. User types in `SearchView`.
2. `MainActivity` calls `setSearch` on the view model.
3. `ArticleListViewModel` updates `query`, persists it, and recomputes `uiState`.
4. `uiState` uses `flatMapLatest` to switch to the latest repository flow.
5. `NewsRepository` forwards parameters to `ArticleDao.observeArticles`.
6. Room executes one composed query and emits updated lists to the UI.

```mermaid
sequenceDiagram
participant UI as "MainActivity"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao"
participant DB as "SQLite"
UI->>VM : setSearch(query)
VM->>VM : updateQuery()
VM->>Repo : observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)
Repo->>DAO : observeArticles(...)
DAO->>DB : execute composed SELECT with WHERE clauses
DB-->>DAO : Flow<List<Article>>
DAO-->>Repo : Flow<List<Article>>
Repo-->>VM : Flow<List<Article>>
VM->>VM : map to Loading/Empty/Content
VM-->>UI : StateFlow<ArticleListUiState>
UI->>UI : render adapter or empty state
```

**Diagram sources**
- [MainActivity.kt:588-599](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L588-L599)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Detailed Component Analysis

### Search Query Handling in ArticleListViewModel
- The view model stores the current query in a `MutableStateFlow` and exposes it as immutable `StateFlow`.
- Every change triggers `updateQuery`, which:
  - Persists source, filter, search, and sort settings using `SavedStateHandle`.
  - Ensures the source key matches what Room expects.
  - Normalizes multi-feed selections and removes invalid IDs.
- The `uiState` flow:
  - Uses `flatMapLatest` so rapid typing cancels previous repository subscriptions automatically.
  - Trims the search string and caps it at a maximum length before calling the repository.
  - Maps empty results to an `Empty` UI state and non-empty results to `Content`.

Input validation and limits:
- Whitespace trimming prevents accidental leading/trailing spaces from affecting search.
- Maximum search length is enforced to avoid pathological pastes; this is a substring scan, not an indexed lookup.

Debouncing strategy:
- There is no explicit delay-based debounce. Instead, `flatMapLatest` provides cancellation semantics: only the latest query is processed, preventing redundant work during fast typing.

Persistence:
- All query components are persisted, including the search string. On recreation, `restoreQuery` rebuilds the query from saved state.

```mermaid
flowchart TD
Start(["User types in SearchView"]) --> SetSearch["MainActivity.setSearch(query)"]
SetSearch --> UpdateQuery["ArticleListViewModel.updateQuery()"]
UpdateQuery --> Persist["Persist source/filter/search/sort"]
UpdateQuery --> Recompute["Recompute uiState via flatMapLatest"]
Recompute --> TrimAndBound["Trim and bound search length"]
TrimAndBound --> Observe["repository.observeArticles(...)"]
Observe --> MapState["Map to Loading/Empty/Content"]
MapState --> Render["MainActivity renders list or empty state"]
```

**Diagram sources**
- [ArticleListViewModel.kt:24-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L94)
- [MainActivity.kt:588-599](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L588-L599)

**Section sources**
- [ArticleListViewModel.kt:21-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L94)
- [ArticleListViewModelTest.kt:98-120](file://app/src/test/java/com/newsreader/ui/main/ArticleListViewModelTest.kt#L98-L120)

### Database-Level Search Queries
The core search query is defined in `ArticleDao.observeArticles`. It:
- Joins `articles` with `feeds` and `reader_content`.
- Applies source predicates (`ALL`, `UNCATEGORIZED`, `FEED`, `FEEDS`, `CATEGORY`, `FAVORITE_FEEDS`).
- Applies filter predicates (`ALL`, `UNREAD`, `FAVORITES`).
- Performs case-insensitive substring matching using `instr(lower(column), lower(search))`.
- Orders results by publication date and id, with deterministic tie-breaking.

Search scope:
- Title
- Description
- Content
- Author
- Extracted reader HTML

Case-insensitivity:
- Achieved by converting both column values and the search term to lowercase before comparison.

Malformed queries:
- The DAO treats an empty search string as “no text filter.”
- Wildcard characters in the search term are treated as ordinary text because `instr` is used rather than `LIKE`.

Integration with filters:
- Source selection, unread/favorite filtering, and ordering are all part of the same query, ensuring consistency between Room results and UI state.

```mermaid
flowchart TD
Params["Parameters:<br/>sourceType, sourceId, sourceIds,<br/>filterType, search, sortNewestFirst"] --> Where["WHERE clauses:<br/>source selection<br/>unread/favorite filter<br/>text match"]
Where --> Join["LEFT JOIN feeds AND reader_content"]
Join --> Order["ORDER BY pubDate/id with CASE"]
Order --> Result["Flow<List<Article>>"]
```

**Diagram sources**
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [ArticleDao.kt:31-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L31-L83)
- [Article.kt:9-25](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L25)

### Search UI Integration
`MainActivity` integrates search through `SearchView`:
- Initializes the menu item and sets hint and accessibility labels.
- Restores the current query from the view model before attaching listeners.
- Forwards submit and change events to `ArticleListViewModel.setSearch`.
- Clears focus after submission to keep the UI tidy.
- Renders empty state messages based on whether the query is empty or contains text.

Example implementation points:
- Menu setup and listener wiring: [MainActivity.kt:580-601](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L601)
- Empty state messaging for search: [MainActivity.kt:554-567](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L554-L567)

**Section sources**
- [MainActivity.kt:580-601](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L601)
- [MainActivity.kt:554-567](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L554-L567)

### Search State Persistence
Persistence is handled by `ArticleListViewModel.restoreQuery` and `updateQuery`:
- Keys include source type, source id(s), filter name, search string, and sort direction.
- Multi-feed selections are stored as arrays and restored as distinct positive IDs.
- Invalid or missing values fall back to safe defaults.

This guarantees that after process death or configuration changes, the user sees the same search context they left.

**Section sources**
- [ArticleListViewModel.kt:75-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L120)

### Performance Characteristics
- Cancellation: `flatMapLatest` avoids overlapping queries when the user types quickly.
- Length limit: search strings are capped to prevent expensive substring scans over very long inputs.
- Single query composition: all filtering and searching happen in Room, avoiding double filtering in memory.
- Deterministic ordering: ties are broken by id to ensure stable result lists.

Optimization opportunities:
- If search becomes slow on large datasets, consider adding full-text search indices or virtual tables for title/content/author.
- Consider pre-normalizing lowercased versions of frequently searched columns if collation behavior varies across devices.
- Avoid unnecessary recomposition by keeping UI logic minimal and relying on Room flows.

[No sources needed since this section provides general guidance]

## Dependency Analysis
The following diagram shows how search-related dependencies connect across layers.

```mermaid
graph LR
MainActivity["MainActivity"] --> ArticleListViewModel["ArticleListViewModel"]
ArticleListViewModel --> NewsRepository["NewsRepository"]
NewsRepository --> ArticleDao["ArticleDao"]
ArticleDao --> ArticleModel["Article"]
ArticleDao --> FeedsModel["Feed"]
ArticleDao --> ReaderContentModel["ReaderContent"]
```

**Diagram sources**
- [MainActivity.kt:580-601](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L601)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Performance Considerations
- Use `flatMapLatest` to cancel stale queries; do not add a separate debounce unless you need to throttle network-heavy operations elsewhere.
- Keep search strings short; the current cap protects against pathological inputs.
- Prefer database-side filtering and sorting to avoid loading large pages into memory and filtering them again.
- Monitor query plans if search becomes slow; consider full-text search features if substring scanning is insufficient.
- Ensure indexes exist for frequently filtered columns like `pubDate`, `isRead`, and `isFavorite`; these already exist in the schema.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- No results appear after typing:
  - Verify the search string is not empty and not just whitespace.
  - Check that the selected source and filter are correct.
  - Confirm that the data exists in the relevant columns (title, description, content, author, reader HTML).
- Slow typing causes lag:
  - Rely on `flatMapLatest` cancellation; avoid manual debounce unless necessary.
  - Validate that the search string is bounded and trimmed.
- Results flicker or reorder unexpectedly:
  - Ensure ordering includes deterministic tie-breakers (id).
  - Confirm that the query parameters are consistent across recompositions.
- Malformed queries cause unexpected behavior:
  - The DAO treats wildcards as literal characters due to `instr`; avoid assuming `LIKE` semantics.
  - Empty search disables the text filter.

Validation references:
- Search length bounding is tested to ensure the repository receives a capped string.
- Rapid source changes are tested to confirm only the latest stream is rendered.

**Section sources**
- [ArticleListViewModelTest.kt:98-120](file://app/src/test/java/com/newsreader/ui/main/ArticleListViewModelTest.kt#L98-L120)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Conclusion
Search in this application is implemented as a reactive, database-driven pipeline. The view model validates and persists the query, the repository exposes a single flow, and Room composes source selection, filtering, ordering, and case-insensitive substring matching into one efficient query. The UI integrates cleanly through `SearchView`, and state persistence ensures continuity across lifecycle changes. For large datasets, consider extending search capabilities with full-text search while preserving the existing cancellation and length-limit safeguards.