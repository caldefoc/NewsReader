# MVVM Pattern Implementation

<cite>
**Referenced Files in This Document**
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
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
This document explains how NewsReader implements the Model-View-ViewModel pattern for its main article list screen. Activities act as UI controllers that observe ViewModel state through Kotlin Flow and LiveData-style reactive streams. `ArticleListViewModel` is the central coordinator between the UI and business logic, owning query state, persisting configuration across configuration changes, and delegating data loading to `NewsRepository`. The reactive UI surface is represented by the `ArticleListUiState` sealed interface, which allows the Activity to render loading, empty, or content states without duplicating filtering or sorting logic.

The documentation covers:
- How `MainActivity` observes `ArticleListViewModel` and updates the UI.
- How `ArticleListViewModel` manages query state and maps repository results to UI state.
- How `ArticleListUiState` models reactive UI updates.
- Lifecycle management, state preservation during configuration changes, and error handling patterns.

## Project Structure
The MVVM implementation relevant to this document lives under the `ui` package:
- `MainActivity` is the UI controller.
- `ArticleListViewModel` owns view-model state and coordinates with the repository.
- `ArticleListUiState` defines the reactive UI state model.
- `NewsRepository` abstracts Room DAOs and background operations.

```mermaid
graph TB
MainActivity["MainActivity<br/>UI Controller"] --> ArticleListViewModel["ArticleListViewModel<br/>State Coordinator"]
ArticleListViewModel --> NewsRepository["NewsRepository<br/>Data Abstraction"]
ArticleListViewModel --> ArticleListUiState["ArticleListUiState<br/>Reactive UI State"]
MainActivity --> ArticleListUiState
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleListUiState.kt:56-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L56-L60)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleListUiState.kt:56-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L56-L60)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)

## Core Components
- **MainActivity**: Sets up the toolbar, drawer, RecyclerView, filters, FAB, and search. It observes `ArticleListViewModel.query` and `ArticleListViewModel.uiState`, translates user actions into ViewModel commands, and renders UI accordingly.
- **ArticleListViewModel**: Holds a mutable query state (`ArticleQuery`) and exposes it as a `StateFlow`. It derives `uiState` from the query using `flatMapLatest`, mapping repository results to `ArticleListUiState`. It persists query state via `SavedStateHandle`.
- **ArticleListUiState**: A sealed interface representing Loading, Empty, and Content states. `ArticleQuery` models source selection, filter type, search text, and sort order.
- **NewsRepository**: Provides `observeArticles` and other flows/suspend functions. It delegates filtering, searching, and ordering to Room so the ViewModel does not duplicate business rules.

Key responsibilities:
- UI controller behavior belongs in `MainActivity`.
- Business rules and data queries belong in `NewsRepository`.
- View state and coordination belong in `ArticleListViewModel`.
- Reactive UI representation belongs in `ArticleListUiState`.

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListUiState.kt:5-53](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L53)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)

## Architecture Overview
The MVVM flow centers on reactive state propagation:
1. User interactions in `MainActivity` call ViewModel setters such as `setSource`, `setFilter`, `setSearch`, and `setNewestFirst`.
2. `ArticleListViewModel` updates its internal `MutableStateFlow<ArticleQuery>` and persists the new query to `SavedStateHandle`.
3. `uiState` recomputes based on the latest query, calling `NewsRepository.observeArticles`.
4. `MainActivity` collects `uiState` and updates the adapter and empty state views.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "MainActivity"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant DB as "Room Database"
User->>Activity : Tap filter chip / change search / select feed
Activity->>VM : setSource()/setFilter()/setSearch()/setNewestFirst()
VM->>VM : updateQuery(newQuery)<br/>persist to SavedStateHandle
VM->>Repo : observeArticles(sourceType, sourceId, sourceIds, filterType, search, newestFirst)
Repo->>DB : Query articles with filters and ordering
DB-->>Repo : Flow<List<Article>>
Repo-->>VM : Flow<List<Article>>
VM->>VM : Map to ArticleListUiState
VM-->>Activity : StateFlow<ArticleListUiState>
Activity->>Activity : Update RecyclerView and empty state
```

**Diagram sources**
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [ArticleListViewModel.kt:21-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L21-L94)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)

## Detailed Component Analysis

### MainActivity as UI Controller
`MainActivity` is responsible for:
- Creating and configuring the `ArticleListViewModel` through a custom `AbstractSavedStateViewModelFactory` that injects `NewsRepository` and `SavedStateHandle`.
- Observing `articleListViewModel.query` to mirror filter chips and sort button state.
- Observing `articleListViewModel.uiState` to render Loading, Empty, or Content states.
- Handling user actions like drawer navigation, search input, refresh, and favorite toggles.

Lifecycle-aware observation uses `lifecycleScope.launch` and `repeatOnLifecycle(Lifecycle.State.STARTED)` to avoid collecting when the Activity is not visible.

```mermaid
flowchart TD
Start(["MainActivity.onCreate"]) --> Setup["Setup ViewModel, Toolbar, Drawer, RecyclerView, Filters, FAB"]
Setup --> ObserveQuery["Observe ViewModel.query<br/>Mirror filter chips and sort button"]
Setup --> ObserveState["Observe ViewModel.uiState<br/>Render Loading/Empty/Content"]
ObserveQuery --> UserAction["User changes filter/search/source"]
ObserveState --> Render["Update Adapter and Empty State"]
UserAction --> SetCommand["Call ViewModel.set* methods"]
SetCommand --> Persist["Persist query to SavedStateHandle"]
Persist --> ObserveState
```

**Diagram sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [MainActivity.kt:526-551](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L551)

**Section sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [MainActivity.kt:526-551](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L551)

### ArticleListViewModel as Central Coordinator
`ArticleListViewModel` owns:
- `_query`: a `MutableStateFlow<ArticleQuery>` initialized from `restoreQuery()`.
- `query`: an immutable `StateFlow<ArticleQuery>` exposed to observers.
- `uiState`: a derived `StateFlow<ArticleListUiState>` computed from `query` using `flatMapLatest`.

Business rule delegation:
- Source selection, unread/favorite filtering, search text, and ordering are passed to `NewsRepository.observeArticles`.
- The ViewModel only maps the resulting article list to `ArticleListUiState.Empty` or `ArticleListUiState.Content`.

State persistence:
- `updateQuery` writes source type, source id(s), filter name, search text, and sort order into `SavedStateHandle`.
- `restoreQuery` reconstructs `ArticleQuery` from saved values, ensuring stable restoration after process death or configuration changes.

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
<<sealed>>
}
class NewsRepository {
+observeArticles(...)
}
ArticleListViewModel --> ArticleQuery : "owns"
ArticleListViewModel --> ArticleListUiState : "produces"
ArticleListViewModel --> NewsRepository : "delegates data loading"
```

**Diagram sources**
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListUiState.kt:5-53](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L53)
- [NewsRepository.kt:117-135](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L117-L135)

**Section sources**
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListViewModel.kt:96-120](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L96-L120)

### ArticleListUiState Data Model
`ArticleListUiState` is a sealed interface with three states:
- `Loading`: Indicates initial loading before articles are available.
- `Empty`: Indicates no articles match the current query.
- `Content(articles)`: Indicates successful loading with a list of articles.

`ArticleQuery` models:
- `source`: A sealed interface with variants for All, Uncategorized, Feed, Feeds, Category, and FavoriteFeeds. Each variant has a stable `key` used by Room queries.
- `filter`: An enum with ALL, UNREAD, FAVORITES.
- `search`: Trimmed and bounded search string.
- `newestFirst`: Boolean controlling sort order.

This design ensures:
- The UI can exhaustively handle all possible states.
- The ViewModel avoids duplicating filtering logic.
- The source keys remain consistent between ViewModel, repository, and database queries.

```mermaid
classDiagram
class ArticleListUiState {
<<sealed>>
}
class Loading {
<<data object>>
}
class Empty {
<<data object>>
}
class Content {
+Article[] articles
}
ArticleListUiState <|-- Loading
ArticleListUiState <|-- Empty
ArticleListUiState <|-- Content
class ArticleQuery {
+Source source
+Filter filter
+String search
+Boolean newestFirst
}
class Source {
<<sealed interface>>
+String key
}
class All
class Uncategorized
class Feed
class Feeds
class Category
class FavoriteFeeds
Source <|-- All
Source <|-- Uncategorized
Source <|-- Feed
Source <|-- Feeds
Source <|-- Category
Source <|-- FavoriteFeeds
```

**Diagram sources**
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

**Section sources**
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

### Example: MainActivity Observing ViewModel Changes
`MainActivity` demonstrates typical MVVM observation:
- It creates `ArticleListViewModel` with a factory that supplies `NewsRepository` and `SavedStateHandle`.
- It observes `articleListViewModel.query` to keep filter chips and sort button synchronized with the ViewModel’s single source of truth.
- It observes `articleListViewModel.uiState` to render Loading, Empty, or Content states.
- It calls ViewModel setters when the user interacts with the UI.

```mermaid
sequenceDiagram
participant Activity as "MainActivity"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
Activity->>VM : create via AbstractSavedStateViewModelFactory
Activity->>VM : setFilter(Filter.ALL/UNREAD/FAVORITES)
Activity->>VM : setSearch(query)
Activity->>VM : setNewestFirst(boolean)
VM-->>Activity : StateFlow<ArticleListUiState>
Activity->>Activity : Update RecyclerView adapter and empty state
```

**Diagram sources**
- [MainActivity.kt:88-101](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L88-L101)
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [MainActivity.kt:526-551](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L551)

**Section sources**
- [MainActivity.kt:88-101](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L88-L101)
- [MainActivity.kt:445-509](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L509)
- [MainActivity.kt:526-551](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L551)

## Dependency Analysis
The MVVM layer depends on the repository abstraction rather than directly on DAOs. This keeps the UI and ViewModel testable and decoupled from database details.

```mermaid
graph LR
MainActivity["MainActivity"] --> ArticleListViewModel["ArticleListViewModel"]
ArticleListViewModel --> NewsRepository["NewsRepository"]
NewsRepository --> ArticleDao["ArticleDao"]
NewsRepository --> FeedDao["FeedDao"]
NewsRepository --> CategoryDao["CategoryDao"]
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [NewsRepository.kt:18-29](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L29)

## Performance Considerations
- **Single source of truth**: `ArticleListViewModel` holds one `ArticleQuery`; UI components mirror it instead of maintaining separate state.
- **Room-based filtering**: Filtering, searching, and ordering are delegated to `NewsRepository.observeArticles`, avoiding redundant in-memory processing.
- **Efficient collection**: `MainActivity` uses `collectLatest` to ensure only the latest state triggers UI updates.
- **Sharing strategy**: `uiState` uses `stateIn` with `SharingStarted.WhileSubscribed(5000)` to start sharing when observed and stop after subscribers disappear, reducing unnecessary work.
- **Search bounds**: Search strings are trimmed and bounded to prevent pathological inputs from degrading performance.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their architectural handling:

- **Configuration changes**:
  - `MainActivity` constructs `ArticleListViewModel` with `AbstractSavedStateViewModelFactory`, passing `SavedStateHandle`.
  - `ArticleListViewModel` persists query state to `SavedStateHandle` and restores it on creation.
  - Result: Filter, source, search, and sort order survive rotation and process recreation.

- **Empty database or no matching articles**:
  - `ArticleListUiState.Empty` represents no articles; `MainActivity` renders appropriate empty-state text and optional action.
  - `MainActivity.renderEmptyState` chooses messages based on query context (no feeds, no articles, no search results).

- **Sync errors and refresh failures**:
  - Pull-to-refresh and menu refresh call `RssSyncService.syncAllFeeds` and handle `SyncResult.userVisibleError` and deferred sync cases.
  - Exceptions are caught, logged, and surfaced to the user via Toast, while ensuring the refresh spinner stops.

- **Offline status**:
  - `MainActivity.updateOfflineStatus` checks network availability and shows/hides an offline indicator.

```mermaid
flowchart TD
Start(["User Action or System Event"]) --> CheckState{"ViewModel.uiState"}
CheckState --> |Loading| ShowLoading["Show Loading Text"]
CheckState --> |Empty| ShowEmpty["Show Empty State<br/>Choose message by query context"]
CheckState --> |Content| ShowContent["Submit Articles to Adapter"]
Start --> SyncAction{"Refresh or Sync Triggered?"}
SyncAction --> |Yes| TrySync["Call RssSyncService.syncAllFeeds"]
TrySync --> HandleResult{"Result Has Error or Deferred?"}
HandleResult --> |Yes| ShowToast["Show User-Facing Message"]
HandleResult --> |No| StopSpinner["Stop Refresh Spinner"]
SyncAction --> |No| End(["Idle"])
ShowLoading --> End
ShowEmpty --> End
ShowContent --> End
ShowToast --> End
StopSpinner --> End
```

**Diagram sources**
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [MainActivity.kt:526-567](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L567)
- [ArticleListViewModel.kt:75-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L94)

**Section sources**
- [MainActivity.kt:88-101](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L88-L101)
- [MainActivity.kt:405-432](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L432)
- [MainActivity.kt:526-567](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L567)
- [ArticleListViewModel.kt:75-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L75-L94)

## Conclusion
NewsReader’s MVVM implementation cleanly separates concerns:
- `MainActivity` handles UI setup, user interaction, and lifecycle-aware observation.
- `ArticleListViewModel` owns query state, persists configuration, and maps repository results to UI state.
- `ArticleListUiState` provides a safe, exhaustive model for reactive UI updates.
- `NewsRepository` encapsulates data access and business rules, keeping the ViewModel focused on coordination.

This architecture supports robust state preservation, efficient reactive updates, and clear error handling, making the main article list screen maintainable and testable.