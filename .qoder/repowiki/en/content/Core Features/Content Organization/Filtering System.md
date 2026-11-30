# Filtering System

<cite>
**Referenced Files in This Document**
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [activity_main.xml](file://app/src/main/res/layout/activity_main.xml)
- [filter_chip_icon_tint.xml](file://app/src/main/res/color/filter_chip_icon_tint.xml)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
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
This document explains the filtering system used by the article list screen. It covers:
- The `ArticleQuery.Filter` enum and its supported filter types.
- How the ViewModel manages filter state and persists it across app lifecycle events.
- How filters are applied to database queries through the repository and DAO.
- The UI implementation of filter chips, including selection states and visual feedback.
- Examples for extending filters, combining filters with sources and search, and optimizing query performance.
- Integration between filters and source selection such as feeds, categories, and favorite feeds.

The current implementation supports three filter values: all articles, unread articles, and favorites. Sorting is implemented separately as newest-first or oldest-first.

## Project Structure
The filtering system spans UI, ViewModel, repository, and data layers:

```mermaid
graph TB
UI["MainActivity<br/>Filter chip listeners"] --> VM["ArticleListViewModel<br/>Query state + persistence"]
VM --> Repo["NewsRepository<br/>observeArticles()"]
Repo --> DAO["ArticleDao<br/>observeArticles() SQL"]
DAO --> DB["Room / SQLite<br/>articles, feeds, reader_content"]
```

**Diagram sources**
- [MainActivity.kt:445-480](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L480)
- [ArticleListViewModel.kt:21-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L94)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [ArticleListUiState.kt:5-11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L11)
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Core Components
The filtering system is centered on a single query model:

| Component | Responsibility | Key Details |
|---|---|---|
| `ArticleQuery.Filter` | Defines available filters | Current values: `ALL`, `UNREAD`, `FAVORITES`. New values can be added here when extending filtering. |
| `ArticleQuery.Source` | Defines where articles come from | Includes `All`, `Uncategorized`, `Feed`, `Feeds`, `Category`, and `FavoriteFeeds`. Each source has a stable string key used by Room. |
| `ArticleListViewModel` | Owns query state, persists it, and maps repository results to UI state | Uses `SavedStateHandle` so filters survive configuration changes and process death. |
| `MainActivity` | Renders filter chips and forwards user selections to the ViewModel | Mirrors ViewModel state back into chip selection. |
| `NewsRepository.observeArticles` | Passes query parameters to the DAO | Converts boolean sort order to an integer for SQLite. |
| `ArticleDao.observeArticles` | Executes one combined SQL query | Applies source, filter, search, and ordering in the database layer. |

**Section sources**
- [ArticleListUiState.kt:5-53](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L53)
- [ArticleListViewModel.kt:16-135](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L135)
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Architecture Overview
The filtering flow is reactive and database-driven:

```mermaid
sequenceDiagram
participant User as "User"
participant UI as "MainActivity"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant DAO as "ArticleDao"
participant DB as "SQLite"
User->>UI : Tap filter chip
UI->>VM : setFilter(filter)
VM->>VM : updateQuery(newQuery)
VM->>Repo : observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)
Repo->>DAO : observeArticles(...)
DAO->>DB : Execute combined WHERE + ORDER BY
DB-->>DAO : Flow<List<Article>>
DAO-->>Repo : Flow<List<Article>>
Repo-->>VM : Flow<List<Article>>
VM-->>UI : ArticleListUiState.Content or Empty
UI->>UI : Update RecyclerView and empty state
```

**Diagram sources**
- [MainActivity.kt:452-479](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L452-L479)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Detailed Component Analysis

### Filter Model: `ArticleQuery.Filter`
The filter model is a small enum inside `ArticleQuery`:

- `ALL`: Show every article matching the selected source and search.
- `UNREAD`: Show only unread articles.
- `FAVORITES`: Show only favorited articles.

The ViewModel stores the current filter in `ArticleQuery.filter` and exposes it through a `StateFlow`. The UI reads this state to keep chip selection synchronized.

Important design points:
- The filter is persisted as a string name using `savedStateHandle`.
- Restoration uses safe parsing; invalid or missing values fall back to `ALL`.
- The ViewModel does not perform in-memory filtering; it delegates filtering to Room.

```mermaid
classDiagram
class ArticleQuery {
+Source source
+Filter filter
+String search
+Boolean newestFirst
}
class Filter {
<<enum>>
ALL
UNREAD
FAVORITES
}
ArticleQuery --> Filter : "uses"
```

**Diagram sources**
- [ArticleListUiState.kt:5-11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L11)

**Section sources**
- [ArticleListUiState.kt:5-11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L11)
- [ArticleListViewModel.kt:21-22](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L22)
- [ArticleListViewModel.kt:96-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L120)

### ViewModel Filter State Management
The ViewModel owns a single mutable query state and exposes it as immutable state:

- `_query` holds the current `ArticleQuery`.
- `uiState` derives from the query and calls `repository.observeArticles`.
- `setFilter`, `setSource`, `setSearch`, and `setNewestFirst` update the query.
- `updateQuery` persists the full query to `SavedStateHandle`.
- `restoreQuery` reconstructs the query after process death or configuration change.

Persistence keys include:
- Source type and optional source identifiers.
- Filter name.
- Search text.
- Newest-first flag.

```mermaid
flowchart TD
Start([ViewModel created]) --> Restore["Restore query from SavedStateHandle"]
Restore --> QueryState["Expose query as StateFlow"]
QueryState --> Observe["flatMapLatest -> repository.observeArticles"]
Observe --> MapResult["Map result to Loading/Empty/Content"]
MapResult --> UIState["Emit uiState"]
UIState --> UserAction{"User changes filter?"}
UserAction --> |Yes| UpdateQuery["updateQuery(newQuery)"]
UpdateQuery --> Persist["Persist source, filter, search, newestFirst"]
Persist --> Observe
UserAction --> |No| UIState
```

**Diagram sources**
- [ArticleListViewModel.kt:21-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L94)
- [ArticleListViewModel.kt:96-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L120)

**Section sources**
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListViewModel.kt:96-135](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L135)

### Applying Filters to Database Queries
The repository passes the filter as a string token to the DAO. The DAO composes source, filter, search, and sorting into one SQL statement:

- Source selection uses the stable `ArticleQuery.Source.key` values.
- Filter selection uses `ALL`, `UNREAD`, or `FAVORITES`.
- Search performs case-insensitive substring matching over title, description, content, author, and extracted HTML.
- Sorting uses a `CASE` expression based on the newest-first flag.

```mermaid
flowchart TD
Input["FilterType string"] --> CheckAll{"Is 'ALL'?"}
CheckAll --> |Yes| NoFilter["No additional WHERE clause"]
CheckAll --> |No| CheckUnread{"Is 'UNREAD'?"}
CheckUnread --> |Yes| UnreadClause["isRead = 0"]
CheckUnread --> |No| CheckFavorites{"Is 'FAVORITES'?"}
CheckFavorites --> |Yes| FavoriteClause["isFavorite = 1"]
CheckFavorites --> |No| Unknown["Unknown filter value"]
UnreadClause --> Combine["Combine with source AND search AND order"]
FavoriteClause --> Combine
NoFilter --> Combine
Unknown --> Combine
```

**Diagram sources**
- [ArticleDao.kt:45-75](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L75)

**Section sources**
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

### UI Implementation of Filter Chips
The main activity defines three filter chips:

| Chip | Text / Icon | Mapped Filter | Behavior |
|---|---|---|---|
| All | Text resource | `ArticleQuery.Filter.ALL` | Default chip, initially checked. |
| Unread | Text resource | `ArticleQuery.Filter.UNREAD` | Shows unread-only articles. |
| Favorites | Heart icon | `ArticleQuery.Filter.FAVORITES` | Shows favorited articles. |

Key UI behaviors:
- The chip group enforces single selection.
- Each chip listener updates the ViewModel when checked.
- The ViewModel’s query flow drives chip selection back into the UI.
- The favorites chip uses an icon instead of text, with a dedicated tint color.

```mermaid
sequenceDiagram
participant XML as "activity_main.xml"
participant Activity as "MainActivity"
participant VM as "ArticleListViewModel"
XML->>Activity : Inflate filter chips
Activity->>Activity : setupFilters()
Activity->>VM : setFilter(ALL/UNREAD/FAVORITES)
VM-->>Activity : query.collect { ... }
Activity->>Activity : articleFilterGroup.check(selectedChipId)
Activity->>Activity : updateSortButton(newestFirst)
```

**Diagram sources**
- [activity_main.xml:62-126](file://app/src/main/res/layout/activity_main.xml#L62-L126)
- [MainActivity.kt:445-490](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L490)

**Section sources**
- [activity_main.xml:62-126](file://app/src/main/res/layout/activity_main.xml#L62-L126)
- [MainActivity.kt:445-490](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L490)
- [filter_chip_icon_tint.xml](file://app/src/main/res/color/filter_chip_icon_tint.xml)

### Filter Persistence Across App Lifecycle
The ViewModel persists the complete query state:

- On every query change, the ViewModel writes source type, optional source IDs, filter name, search text, and newest-first flag.
- On creation, it restores these values before exposing the query.
- Invalid or missing filter names fall back to `ALL`.
- Source restoration handles single feed, multiple feeds, category, uncategorized, favorite feeds, and default-all cases.

```mermaid
stateDiagram-v2
[*] --> Restored
Restored --> Active : "User selects filter"
Active --> Persisted : "updateQuery()"
Persisted --> Active : "Process restart"
Active --> [*] : "App destroyed"
```

**Diagram sources**
- [ArticleListViewModel.kt:75-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L94)
- [ArticleListViewModel.kt:96-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L120)

**Section sources**
- [ArticleListViewModel.kt:75-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L120)

### Integration with Source Selection
Filters work together with source selection. The drawer and notification handling both set source and filter together:

| User Action | Source | Filter |
|---|---|---|
| Open “All Articles” | `ArticleQuery.Source.All` | `ALL` |
| Open “Unread” | `ArticleQuery.Source.All` | `UNREAD` |
| Open “Favorites” | `ArticleQuery.Source.All` | `FAVORITES` |
| Open “Favorite Feeds” | `ArticleQuery.Source.FavoriteFeeds` | `ALL` |
| Open a specific feed | `ArticleQuery.Source.Feed(id)` | `ALL` |
| Open a category | `ArticleQuery.Source.Category(id)` | `ALL` |
| Notification with feed IDs | `ArticleQuery.Source.Feed` or `ArticleQuery.Source.Feeds` | `ALL` |

```mermaid
flowchart TD
Drawer["Drawer row click"] --> SelectSource["selectSource(source, filter)"]
Notification["Notification intent"] --> ApplyNotification["applyNotificationSource()"]
SelectSource --> VM["ViewModel.setSource + setFilter"]
ApplyNotification --> VM
VM --> Query["ArticleQuery updated"]
Query --> Room["Room query recomputed"]
```

**Diagram sources**
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)
- [MainActivity.kt:204-255](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L204-L255)
- [MainActivity.kt:520-524](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L520-L524)

**Section sources**
- [MainActivity.kt:121-131](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L121-L131)
- [MainActivity.kt:204-255](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L204-L255)
- [MainActivity.kt:520-524](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L520-L524)

### Implementing Custom Filters
To add a new filter, follow this pattern:

1. Add a new enum value to `ArticleQuery.Filter`.
2. Extend the DAO query to handle the new filter token.
3. Add a new chip in the layout if needed.
4. Wire the chip listener to call `viewModel.setFilter(NewFilter)`.
5. Map the new filter to the correct chip ID in the ViewModel-to-UI mirror logic.
6. Update empty-state messaging if the new filter should show a special message.

Example pattern references:
- Enum definition: [ArticleListUiState.kt:11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L11)
- DAO filter condition: [ArticleDao.kt:57-61](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L57-L61)
- Chip listener mapping: [MainActivity.kt:452-460](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L452-L460)
- UI mirror mapping: [MainActivity.kt:467-472](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L467-L472)

**Section sources**
- [ArticleListUiState.kt:11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L11)
- [ArticleDao.kt:57-61](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L57-L61)
- [MainActivity.kt:452-472](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L452-L472)

### Combining Multiple Filters
In the current implementation, filters are mutually exclusive because the chip group allows only one selection. However, the underlying query model supports combining:

- One filter at a time: `ALL`, `UNREAD`, or `FAVORITES`.
- One source scope: all articles, a feed, multiple feeds, a category, uncategorized, or favorite feeds.
- Optional text search.
- One sort direction: newest-first or oldest-first.

If multi-select filters are desired later, the ViewModel would need to represent a set of active filters and the DAO query would need to combine them logically rather than relying on a single enum token.

**Section sources**
- [ArticleListUiState.kt:5-11](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L11)
- [ArticleDao.kt:45-75](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L75)

### Optimizing Query Performance When Filters Are Applied
The current design already avoids expensive in-memory filtering:

- The ViewModel does not filter lists locally.
- The repository delegates to Room.
- The DAO executes one combined query with source, filter, search, and ordering.
- Sorting uses deterministic tie-breaking by primary key.

Recommended optimization practices:
- Keep filter tokens stable strings that map directly to SQL conditions.
- Avoid large in-memory collections before applying filters.
- Use indexes on columns frequently filtered or sorted, such as `isRead`, `isFavorite`, `feedId`, and `pubDate`.
- Limit search length to avoid pathological substring scans; the ViewModel already caps search input.
- Prefer database-side filtering over post-processing in adapters.

Relevant implementation details:
- Search length cap: [ArticleListViewModel.kt:133-134](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L133-L134)
- Combined query composition: [ArticleDao.kt:45-75](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L75)
- Repository pass-through: [NewsRepository.kt:121-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L121-L135)

**Section sources**
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [ArticleListViewModel.kt:130-135](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L130-L135)
- [ArticleDao.kt:45-75](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L75)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)

## Dependency Analysis
The filtering system has clear layering:

```mermaid
graph LR
MainActivity["MainActivity"] --> ArticleListViewModel["ArticleListViewModel"]
ArticleListViewModel --> NewsRepository["NewsRepository"]
NewsRepository --> ArticleDao["ArticleDao"]
ArticleDao --> RoomDatabase["Room / SQLite"]
```

Coupling characteristics:
- The UI depends on the ViewModel for query state and actions.
- The ViewModel depends on the repository for observable article streams.
- The repository depends on the DAO for database access.
- The DAO contains the actual SQL composition for filtering.

Potential risks:
- Adding new filters requires coordinated changes in the enum, DAO query, UI chip mapping, and possibly empty-state messages.
- Changing filter semantics must preserve backward compatibility with persisted filter names.

**Diagram sources**
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [ArticleListViewModel.kt:21-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L94)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

**Section sources**
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [ArticleListViewModel.kt:21-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L94)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)
- [ArticleDao.kt:45-83](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt#L45-L83)

## Performance Considerations
- Filtering happens in the database, not in memory.
- The ViewModel emits loading, empty, or content states based on the size of the returned list.
- Search is substring-based and intentionally broad; keep search input bounded.
- Sorting uses publication date plus primary key to ensure deterministic order.
- The favorites chip uses a dedicated icon tint so it remains visible in light and dark themes.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their likely causes:

| Symptom | Likely Cause | Resolution |
|---|---|---|
| Filter chip selection does not match displayed articles | UI mirror logic not updated or chip group state out of sync | Ensure the ViewModel query flow updates `articleFilterGroup.checkedChipId`. |
| Filter survives rotation but disappears after process death | Missing or incorrect `SavedStateHandle` persistence | Verify `updateQuery` persists filter and `restoreQuery` parses it safely. |
| Favorites chip looks invisible | Missing or wrong icon tint | Confirm the favorites chip uses the dedicated tint resource. |
| Empty state shows unexpected message | Empty-state logic depends on source, filter, and feed availability | Review empty-state branch logic in the activity. |
| Adding a new filter breaks existing behavior | DAO query or UI mapping not updated | Update enum, DAO WHERE clause, chip listener, and UI mirror mapping. |

**Section sources**
- [MainActivity.kt:461-479](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L461-L479)
- [ArticleListViewModel.kt:75-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L120)
- [activity_main.xml:99-113](file://app/src/main/res/layout/activity_main.xml#L99-L113)
- [MainActivity.kt:554-567](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L554-L567)

## Conclusion
The filtering system is intentionally simple and database-centric. `ArticleQuery.Filter` defines the supported filter types, the ViewModel owns and persists query state, and the DAO applies filters efficiently in SQL. The UI uses Material filter chips with single selection and mirrors ViewModel state back into the view. Sources such as feeds, categories, and favorite feeds integrate cleanly with filters because they share the same query model and Room-backed stream. Extending the system requires coordinated changes across the enum, DAO query, UI chip mapping, and persistence logic.

[No sources needed since this section summarizes without analyzing specific files]