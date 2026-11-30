# List Adapters

<cite>
**Referenced Files in This Document**
- [ArticleAdapter.kt](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [item_article.xml](file://app/src/main/res/layout/item_article.xml)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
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
This document explains how NewsReader renders its article list efficiently and reactively. It focuses on the `ArticleAdapter` RecyclerView adapter, the `ArticleListUiState` reactive state model, and the `ArticleListViewModel` that coordinates filtering, sorting, search, and source selection. It also covers ViewHolder-based rendering, Glide image loading, memory considerations for large datasets, and the diffing strategy used to minimize UI work.

The goal is to help developers understand:
- How list items are bound and recycled.
- How user interactions such as item clicks and favorite toggles propagate through the architecture.
- How filtering, sorting, and search integrate with Room-backed data flows.
- What optimizations are already present and what additional techniques can be applied when scaling to very large lists.

## Project Structure
The list UI lives primarily under the `ui` package:
- `ui.adapter.ArticleAdapter` implements the RecyclerView adapter.
- `ui.main.ArticleListUiState` defines the query model and UI state sealed interface.
- `ui.main.ArticleListViewModel` owns the reactive query and maps repository results to UI state.
- `ui.MainActivity` wires the ViewModel, RecyclerView, filters, sort controls, search, and navigation.
- `res/layout/item_article.xml` defines the card layout for each article row.
- `data.model.Article` is the persisted entity representing an article.

```mermaid
graph TB
MainActivity["MainActivity<br/>RecyclerView setup, filters, search"] --> ArticleListViewModel["ArticleListViewModel<br/>query + uiState flow"]
ArticleListViewModel --> ArticleListUiState["ArticleListUiState<br/>Loading / Empty / Content"]
ArticleListViewModel --> Repository["NewsRepository<br/>Room queries"]
MainActivity --> ArticleAdapter["ArticleAdapter<br/>ListAdapter + DiffUtil"]
ArticleAdapter --> ItemLayout["item_article.xml<br/>Card layout"]
ArticleAdapter --> ArticleModel["Article<br/>Entity model"]
```

**Diagram sources**
- [MainActivity.kt:367-403](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L403)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleListUiState.kt:56-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L56-L60)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)
- [Article.kt:9-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L9-L61)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleAdapter.kt:1-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L1-L34)
- [ArticleListUiState.kt:1-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L1-L60)
- [ArticleListViewModel.kt:1-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L1-L57)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)
- [Article.kt:1-61](file://app/src/main/java/com/newsreader/data/model/Article.kt#L1-L61)

## Core Components
- **ArticleAdapter**: A `ListAdapter<Article, ArticleViewHolder>` that uses a `DiffUtil.ItemCallback` to compute minimal updates. It binds title, description, source name, date, thumbnail, and favorite state, and exposes click callbacks for opening an article and toggling favorites.
- **ArticleListUiState**: A sealed interface representing `Loading`, `Empty`, or `Content`. The `ArticleQuery` model carries source, filter, search text, and sort order.
- **ArticleListViewModel**: Holds a `MutableStateFlow<ArticleQuery>` and exposes a `StateFlow<ArticleListUiState>`. It forwards source, filter, search, and ordering to the repository and maps database results into UI states.
- **MainActivity**: Creates the adapter, sets up the RecyclerView, observes `uiState`, applies filters and sort options, integrates the toolbar SearchView, and handles navigation to the article detail screen.

Key responsibilities:
- Adapter: efficient binding, accessibility descriptions, Glide image loading, offline-safe image behavior.
- ViewModel: single source of truth for query parameters, saved-state persistence, and reactive mapping to UI state.
- Activity: lifecycle-aware observation, UI wiring, and user interaction handling.

**Section sources**
- [ArticleAdapter.kt:20-177](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L177)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)
- [ArticleListViewModel.kt:16-137](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L137)
- [MainActivity.kt:367-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L552)

## Architecture Overview
The list UI follows a unidirectional data flow:
1. User actions in `MainActivity` update `ArticleListViewModel.query`.
2. `ArticleListViewModel` composes repository flows using `flatMapLatest` and maps results to `ArticleListUiState`.
3. `MainActivity` collects `uiState` and calls `articleAdapter.submitList(...)`.
4. `ArticleAdapter` computes diffs via `DiffUtil` and binds only changed rows.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "MainActivity"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant State as "ArticleListUiState"
participant Adapter as "ArticleAdapter"
User->>Activity : Tap filter / sort / search
Activity->>VM : setFilter/setNewestFirst/setSearch
VM->>Repo : observeArticles(source, filter, search, newestFirst)
Repo-->>VM : Flow<List<Article>>
VM->>VM : map to Loading/Empty/Content
VM-->>Activity : StateFlow<ArticleListUiState>
Activity->>Adapter : submitList(articles or empty list)
Adapter->>Adapter : DiffUtil.computeDiff()
Adapter-->>Activity : RecyclerView updates
```

**Diagram sources**
- [MainActivity.kt:445-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L552)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [ArticleAdapter.kt:168-176](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L168-L176)

## Detailed Component Analysis

### ArticleAdapter: ViewHolder Pattern, Click Handling, and Image Loading
`ArticleAdapter` extends `ListAdapter<Article, ArticleViewHolder>` and delegates most binding logic to an inner `ArticleViewHolder`.

Highlights:
- **ViewHolder pattern**: Each row inflates `item_article.xml` once and caches view references.
- **Item click handling**: The whole row opens the article; the star button toggles favorites.
- **Swipe-to-action gestures**: Not implemented in this adapter. Swipe actions would require adding a `ItemTouchHelper` and swipe callbacks in the activity or a dedicated helper class.
- **Image loading**: Uses Glide with placeholder/error drawable and cache-only mode when offline.
- **Accessibility**: Sets content descriptions for the row and star button.
- **Date formatting**: Formats timestamps into relative strings like “just now”, “hours ago”, “yesterday”, or localized date patterns.
- **HTML stripping**: Cleans HTML tags from descriptions before display.

```mermaid
classDiagram
class ArticleAdapter {
-onItemClick(article)
-onFavoriteClick(article)
-feedMap
+onCreateViewHolder(parent, viewType)
+onBindViewHolder(holder, position)
}
class ArticleViewHolder {
-titleTextView
-descriptionTextView
-sourceTextView
-dateTextView
-favoriteButton
-thumbnailView
+bind(article)
-bindThumbnail(url)
-stripHtml(html)
-formatDate(timestamp)
}
class ArticleDiffCallback {
+areItemsTheSame(oldItem, newItem)
+areContentsTheSame(oldItem, newItem)
}
ArticleAdapter --> ArticleViewHolder : "creates"
ArticleAdapter --> ArticleDiffCallback : "uses"
```

**Diagram sources**
- [ArticleAdapter.kt:20-177](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L177)

**Section sources**
- [ArticleAdapter.kt:20-177](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L177)
- [item_article.xml:1-95](file://app/src/main/res/layout/item_article.xml#L1-L95)

#### ViewHolder Binding Flow
```mermaid
flowchart TD
Start(["bind(article)"]) --> ResolveSource["Resolve feed name from feedMap"]
ResolveSource --> FormatDate["Format pubDate"]
FormatDate --> SetTexts["Set title, description, source, date"]
SetTexts --> Accessibility["Set row contentDescription"]
Accessibility --> ThumbnailCheck{"imageUrl blank?"}
ThumbnailCheck --> |Yes| HideThumbnail["Hide thumbnail and clear drawable"]
ThumbnailCheck --> |No| LoadGlide["Load with Glide<br/>placeholder/error<br/>cache-only if offline"]
HideThumbnail --> FavoriteState["Apply favorite icon and color"]
LoadGlide --> FavoriteState
FavoriteState --> ClickHandlers["Attach favorite and row click listeners"]
ClickHandlers --> End(["Binding complete"])
```

**Diagram sources**
- [ArticleAdapter.kt:44-115](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L44-L115)

### ArticleListUiState: Reactive UI State Model
`ArticleListUiState` is a sealed interface with three states:
- `Loading`: Initial or transitional state while data is being fetched.
- `Empty`: No articles match the current query.
- `Content`: Contains the list of articles to render.

`ArticleQuery` encapsulates:
- `source`: Where articles come from (all feeds, uncategorized, specific feed, multiple feeds, category, favorite feeds).
- `filter`: All, unread, or favorites.
- `search`: Text query bounded to a maximum length.
- `newestFirst`: Sort direction.

This design keeps the UI representation separate from the query representation, reducing drift between UI controls and database queries.

**Section sources**
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

### ArticleListViewModel: Query Coordination and Reactive Mapping
`ArticleListViewModel` owns:
- `_query`: A `MutableStateFlow<ArticleQuery>` updated by UI actions.
- `uiState`: A `StateFlow<ArticleListUiState>` derived from the query.

Key behaviors:
- `flatMapLatest` ensures that when the query changes, the previous repository flow is canceled and a new one is subscribed.
- Repository parameters are derived directly from `ArticleQuery.Source.key`, avoiding parallel in-memory filtering.
- Search text is trimmed and bounded to prevent pathological queries.
- Saved state persists source type, IDs, filter, search, and sort order across configuration changes.

```mermaid
flowchart TD
QueryChange["query updated"] --> FlatMap["flatMapLatest(currentQuery)"]
FlatMap --> MapParams["Map Source, Filter, Search, Order"]
MapParams --> ObserveRepo["repository.observeArticles(...)"]
ObserveRepo --> Articles["List<Article>"]
Articles --> MapState{"articles.isEmpty()?"}
MapState --> |Yes| Empty["ArticleListUiState.Empty"]
MapState --> |No| Content["ArticleListUiState.Content(articles)"]
Empty --> StateIn["stateIn(viewModelScope, WhileSubscribed, Loading)"]
Content --> StateIn
```

**Diagram sources**
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)

**Section sources**
- [ArticleListViewModel.kt:16-137](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L137)

### MainActivity: List Rendering and Interaction Wiring
`MainActivity` connects the UI to the adapter and ViewModel:
- Creates `ArticleAdapter` with click handlers for opening articles and toggling favorites.
- Configures `LinearLayoutManager` and assigns the adapter to the RecyclerView.
- Observes `uiState` and calls `submitList` with either an empty list or the article list.
- Updates the feed name map and triggers adapter refresh when feed metadata changes.
- Integrates chip filters, sort popup, and toolbar SearchView.

```mermaid
sequenceDiagram
participant Activity as "MainActivity"
participant Adapter as "ArticleAdapter"
participant VM as "ArticleListViewModel"
Activity->>Adapter : Construct with onItemClick/onFavoriteClick/feedMap
Activity->>Activity : LinearLayoutManager + adapter
Activity->>VM : collect uiState
VM-->>Activity : Loading/Empty/Content
Activity->>Adapter : submitList(empty or articles)
Activity->>VM : setFilter/setNewestFirst/setSearch
```

**Diagram sources**
- [MainActivity.kt:367-403](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L403)
- [MainActivity.kt:526-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L552)
- [MainActivity.kt:580-602](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L602)

**Section sources**
- [MainActivity.kt:367-403](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L403)
- [MainActivity.kt:445-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L552)
- [MainActivity.kt:580-602](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L602)

## Dependency Analysis
The list layer depends on:
- `Article` model for data binding and diffing identity.
- `NewsRepository` for observing filtered, sorted, and searched articles.
- `NetworkStatus` for deciding whether Glide should use cache-only mode.
- Glide for image loading.
- `DiffUtil` for efficient list updates.

```mermaid
graph LR
Article["Article.kt"] --> Adapter["ArticleAdapter.kt"]
NetworkStatus["NetworkStatus"] --> Adapter
Glide["Glide"] --> Adapter
DiffUtil["DiffUtil.ItemCallback"] --> Adapter
Repository["NewsRepository"] --> ViewModel["ArticleListViewModel.kt"]
ViewModel --> UiState["ArticleListUiState.kt"]
MainActivity["MainActivity.kt"] --> Adapter
MainActivity --> ViewModel
```

**Diagram sources**
- [ArticleAdapter.kt:10-18](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L10-L18)
- [ArticleListViewModel.kt:6-14](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L6-L14)
- [MainActivity.kt:47-51](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L47-L51)

**Section sources**
- [ArticleAdapter.kt:10-18](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L10-L18)
- [ArticleListViewModel.kt:6-14](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L6-L14)
- [MainActivity.kt:47-51](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L47-L51)

## Performance Considerations
Already implemented optimizations:
- **ListAdapter with DiffUtil**: Minimizes UI updates by computing differences based on article ID equality and full object equality for content.
- **View recycling**: ViewHolder pattern avoids repeated inflation and findViewById calls.
- **Glide caching**: Thumbnails use Glide’s cache; offline requests are marked cache-only to avoid network fetches and show placeholders when images are missing.
- **Reactive flow composition**: `flatMapLatest` cancels stale queries when the user changes filters or search input quickly.
- **Search bounds**: Search text is trimmed and limited to a maximum length to reduce expensive substring scans.

Recommended additional optimizations for very large datasets:
- **Pagination**: Load articles in pages rather than all at once to reduce memory pressure and initial load time.
- **Stable IDs**: Enable stable IDs on the RecyclerView if item identities are stable beyond the current diff callback.
- **Image sizing**: Use Glide size constraints appropriate for thumbnails to avoid decoding oversized bitmaps.
- **Background processing**: Keep heavy operations off the main thread; the current Glide usage is already lifecycle-scoped to the ImageView.
- **Memory management**: Reuse formatters and avoid creating unnecessary objects inside `bind`; consider moving reusable formatting helpers out of the ViewHolder where possible.
- **Avoid notifyDataSetChanged**: The adapter currently uses `submitList` for data changes; ensure feed metadata updates do not trigger full invalidation unless necessary.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- **Images not showing offline**: Ensure Glide is configured with cache-only mode when offline; verify that the image URL is valid and cached from a prior online request.
- **Slow list scrolling**: Check for heavy operations in `bind`, excessive string processing, or unnecessary view lookups. Move formatting and parsing outside hot paths if needed.
- **Incorrect favorite state after toggle**: Confirm that the repository update propagates back through the flow and that `submitList` receives the updated article list.
- **Search causing lag**: Verify that search input is debounced if needed and that the maximum search length is respected.
- **Missing swipe-to-action**: The current adapter does not implement swipe gestures. Add `ItemTouchHelper` and swipe callbacks in the activity or a dedicated helper if swipe actions are required.

**Section sources**
- [ArticleAdapter.kt:95-115](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L95-L115)
- [ArticleListViewModel.kt:67-73](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L67-L73)
- [MainActivity.kt:371-388](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L371-L388)

## Conclusion
NewsReader’s list implementation combines a clean separation of concerns with performance-conscious defaults. `ArticleAdapter` uses the ViewHolder pattern and Glide for efficient rendering, while `ArticleListViewModel` centralizes query state and reactive mapping to `ArticleListUiState`. `MainActivity` ties everything together, handling user interactions and driving the adapter through `submitList`.

For production-scale lists, consider adding pagination, stable IDs, and explicit image sizing. The current architecture already supports these enhancements without major refactoring because the data flow is centralized and the adapter is decoupled from repository logic.

[No sources needed since this section summarizes without analyzing specific files]