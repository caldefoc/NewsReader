# UI Layer Architecture

<cite>
**Referenced Files in This Document**   
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [ManageFeedsActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt)
- [ManageCategoriesActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt)
- [ArticleAdapter.kt](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt)
- [AddFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt)
- [EditFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt)
- [AddCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt)
- [EditCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt)
- [DialogMutationViewModel.kt](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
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
This document explains the UI layer architecture of NewsReader, focusing on how Activities coordinate user interactions, how ViewModels own query state and delegate business logic to repositories, and how RecyclerView adapters render efficient lists. It also documents dialog-based input components, navigation patterns, fragment result handling, Material Design usage, responsive layout behavior, accessibility considerations, and performance techniques used across the UI layer.

The UI is centered around:
- `MainActivity` for the article list, drawer navigation, filters, search, and sync status.
- `ArticleDetailActivity` for reading articles with a secure WebView.
- `ManageFeedsActivity` and `ManageCategoriesActivity` for CRUD management screens.
- Dialog fragments for adding or editing feeds and categories.
- A single `ArticleListViewModel` that exposes a typed UI state flow consumed by the main screen.
- `ArticleAdapter`, an adapter built on `ListAdapter` with `DiffUtil` for efficient list updates.

## Project Structure
The UI layer lives under `com.newsreader.ui`. The most relevant packages are:
- `ui`: top-level Activities and shared UI helpers.
- `ui.adapter`: RecyclerView adapters.
- `ui.dialog`: DialogFragment implementations for feed/category mutations.
- `ui.main`: ViewModel and UI state models for the article list.

```mermaid
graph TB
MainActivity["MainActivity<br/>List, Drawer, Filters, Search"] --> ArticleListViewModel["ArticleListViewModel<br/>Query + UI State Flow"]
MainActivity --> ArticleAdapter["ArticleAdapter<br/>RecyclerView Adapter"]
MainActivity --> AddFeedDialog["AddFeedDialog<br/>Add Feed Input"]
MainActivity --> ManageFeedsActivity["ManageFeedsActivity<br/>Feed Management"]
MainActivity --> ManageCategoriesActivity["ManageCategoriesActivity<br/>Category Management"]
ArticleDetailActivity["ArticleDetailActivity<br/>WebView Reader"] --> Repository["NewsRepository<br/>Data Access"]
MainActivity --> Repository
ManageFeedsActivity --> Repository
ManageCategoriesActivity --> Repository
AddFeedDialog --> Repository
EditFeedDialog["EditFeedDialog<br/>Edit/Delete Feed"] --> Repository
AddCategoryDialog["AddCategoryDialog<br/>Add Category"] --> DialogMutationViewModel["DialogMutationViewModel<br/>Shared Mutation Operations"]
EditCategoryDialog["EditCategoryDialog<br/>Edit/Delete Category"] --> DialogMutationViewModel
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)
- [DialogMutationViewModel.kt:13-54](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L54)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)

## Core Components
- **MainActivity**: Entry point for the app’s primary screen. It sets up the toolbar, drawer, RecyclerView, filter chips, sort popup, floating action button, search bar, and offline/sync status labels. It observes repository flows and delegates data queries to `ArticleListViewModel`.
- **ArticleListViewModel**: Owns the current query (source, filter, search text, sort order), persists it through `SavedStateHandle`, and maps repository article flows into a sealed `ArticleListUiState` (`Loading`, `Empty`, `Content`).
- **ArticleAdapter**: Efficiently renders articles using `ListAdapter` and `DiffUtil`, binds thumbnails via Glide, formats dates, strips HTML from descriptions, and provides accessible content descriptions.
- **ArticleDetailActivity**: Renders article content in a hardened WebView, handles offline image placeholders, external link safety, read/favorite toggles, downloads, sharing, and browser opening.
- **ManageFeedsActivity / ManageCategoriesActivity**: List screens backed by repository flows, showing empty states and delegating add/edit/delete operations to dialog fragments.
- **Dialog Fragments**: `AddFeedDialog`, `EditFeedDialog`, `AddCategoryDialog`, `EditCategoryDialog` collect user input, validate fields, enqueue WorkManager tasks when needed, and communicate results back to their parent Activity via `FragmentResultListener`.
- **DialogMutationViewModel**: Shared activity-scoped ViewModel for category/feed mutation operations, deduplicating concurrent operations by UUID.

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleListViewModel.kt:16-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L57)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)
- [EditFeedDialog.kt:32-82](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L82)
- [AddCategoryDialog.kt:21-43](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L43)
- [EditCategoryDialog.kt:25-53](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L53)
- [DialogMutationViewModel.kt:13-54](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L54)

## Architecture Overview
The UI follows a clear separation:
- Activities handle lifecycle, user interaction, and view setup.
- ViewModels hold UI state and transform repository flows into UI-friendly states.
- Adapters bind data to views efficiently.
- Dialogs encapsulate focused user tasks and return structured results.

```mermaid
sequenceDiagram
participant User as "User"
participant Main as "MainActivity"
participant VM as "ArticleListViewModel"
participant Repo as "NewsRepository"
participant RV as "RecyclerView"
participant AD as "ArticleAdapter"
User->>Main : Open App
Main->>VM : Create ViewModel with SavedStateHandle
Main->>RV : Setup LinearLayoutManager + Adapter
Main->>AD : Bind click handlers
Main->>VM : Observe uiState
VM->>Repo : observeArticles(query)
Repo-->>VM : Articles flow
VM-->>Main : Loading -> Empty/Content
Main->>AD : submitList(articles)
AD-->>RV : Efficient diffed update
User->>AD : Tap article
AD-->>Main : onItemClick(article)
Main->>Main : openArticleDetail(article)
```

**Diagram sources**
- [MainActivity.kt:367-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L433)
- [MainActivity.kt:526-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L552)
- [ArticleListViewModel.kt:24-57](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L24-L57)
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)

## Detailed Component Analysis

### MainActivity: Coordinator for List, Drawer, Filters, and Sync
Responsibilities:
- Initialize repository, ViewModel, toolbar, drawer, RecyclerView, filters, FAB, and search.
- Rebuild the drawer dynamically from feeds, categories, and unread counts.
- Mirror ViewModel query state onto chip selections and sort button.
- Handle pull-to-refresh and menu refresh actions via `RssSyncService.syncAllFeeds`.
- Render honest offline and sync status messages.
- Navigate to `ArticleDetailActivity` and mark articles read.

Key behaviors:
- Drawer rows are plain Views with explicit content descriptions for accessibility.
- Filter chips are updated from the ViewModel’s query flow to avoid UI drift.
- Notification intents can preselect feed sources and reset filters/search.

```mermaid
flowchart TD
Start(["MainActivity onCreate"]) --> Init["Initialize Repository, ViewModel, Toolbar, Drawer, RecyclerView"]
Init --> ObserveFeeds["Observe Feeds for Drawer & Adapter"]
ObserveFeeds --> BuildDrawer["Rebuild Drawer Rows"]
BuildDrawer --> ObserveUI["Observe ViewModel.uiState"]
ObserveUI --> UpdateList{"UI State?"}
UpdateList --> |Loading| ShowLoading["Show loading message"]
UpdateList --> |Empty| ShowEmpty["Render empty state"]
UpdateList --> |Content| SubmitList["Submit articles to ArticleAdapter"]
SubmitList --> End(["Ready for Interaction"])
```

**Diagram sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:445-480](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L480)
- [MainActivity.kt:526-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L552)

**Section sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:367-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L433)
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [MainActivity.kt:526-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L526-L578)

### ArticleListViewModel and ArticleListUiState: Query-Centric State Machine
Responsibilities:
- Maintain a single source of truth for the current query.
- Persist query state across configuration changes via `SavedStateHandle`.
- Map repository article flows into `ArticleListUiState.Loading`, `.Empty`, or `.Content`.
- Bound search length to prevent pathological queries.

Design notes:
- The sealed `Source` enum keys match Room query tokens, preventing parallel representations of where articles come from.
- Filtering and ordering are delegated to the repository; the ViewModel only transforms results into UI states.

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
}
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
class ArticleListUiState {
<<sealed interface>>
}
class Loading
class Empty
class Content {
+Article[] articles
}
ArticleListViewModel --> ArticleQuery : "owns"
ArticleQuery --> Source : "uses"
ArticleListUiState <|-- Loading
ArticleListUiState <|-- Empty
ArticleListUiState <|-- Content
```

**Diagram sources**
- [ArticleListViewModel.kt:16-94](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L94)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

**Section sources**
- [ArticleListViewModel.kt:16-137](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt#L16-L137)
- [ArticleListUiState.kt:5-60](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt#L5-L60)

### ArticleAdapter: Efficient RecyclerView Population
Responsibilities:
- Inflate item layouts and bind article data.
- Use `DiffUtil.ItemCallback` to minimize recomposition and redraws.
- Format relative dates and strip HTML from descriptions.
- Load thumbnails via Glide with cache-only mode when offline.
- Provide comprehensive content descriptions for accessibility.

Optimization highlights:
- `ListAdapter.submitList` triggers efficient diffing.
- Offline images use placeholder resources instead of network requests.
- Date formatting uses pluralized strings and locale-aware patterns.

```mermaid
classDiagram
class ArticleAdapter {
-onItemClick(Article)
-onFavoriteClick(Article)
-feedMap : Map~Long,String~
+onCreateViewHolder(...)
+onBindViewHolder(...)
}
class ArticleViewHolder {
+bind(Article)
-bindThumbnail(String)
-stripHtml(String) String
-formatDate(Long) String
}
class ArticleDiffCallback {
+areItemsTheSame(oldItem,newItem) Boolean
+areContentsTheSame(oldItem,newItem) Boolean
}
ArticleAdapter --> ArticleViewHolder : "creates"
ArticleAdapter --> ArticleDiffCallback : "uses"
```

**Diagram sources**
- [ArticleAdapter.kt:20-34](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L34)
- [ArticleAdapter.kt:36-93](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L36-L93)
- [ArticleAdapter.kt:168-176](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L168-L176)

**Section sources**
- [ArticleAdapter.kt:20-178](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L20-L178)

### Dialog-Based UI Components: AddFeedDialog, EditFeedDialog, AddCategoryDialog, EditCategoryDialog
Responsibilities:
- Collect user input for feeds and categories.
- Validate URLs and required fields.
- Enqueue WorkManager tasks for feed addition and fetch.
- Share mutation operations via `DialogMutationViewModel`.
- Communicate results back to parent Activities using `FragmentResultListener`.

Lifecycle resilience:
- Dialogs persist pending operation IDs and restore state after rotation.
- They disable buttons while operations are in progress and re-enable them on errors.
- They safely dismiss themselves when entities are missing or when the FragmentManager is not ready.

```mermaid
sequenceDiagram
participant Parent as "Parent Activity"
participant Dialog as "DialogFragment"
participant Repo as "NewsRepository"
participant WM as "WorkManager"
Parent->>Dialog : show()
Dialog->>Repo : load categories / current entity
Dialog->>Dialog : validate inputs
alt Add Feed
Dialog->>WM : enqueueNewFeed(workId)
WM-->>Dialog : WorkInfo updates
Dialog->>Parent : setFragmentResult(feed_id, work_id)
else Edit/Delete
Dialog->>Repo : update/delete via DialogMutationViewModel
Dialog->>Parent : setFragmentResult(feed_id/category_id, deleted?)
end
```

**Diagram sources**
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [EditFeedDialog.kt:188-251](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L188-L251)
- [AddCategoryDialog.kt:72-108](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L72-L108)
- [EditCategoryDialog.kt:121-182](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L121-L182)

**Section sources**
- [AddFeedDialog.kt:36-376](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L376)
- [EditFeedDialog.kt:32-343](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L343)
- [AddCategoryDialog.kt:21-158](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L158)
- [EditCategoryDialog.kt:25-251](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L251)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)

### Navigation Patterns and Fragment Management
Patterns observed:
- Activity-to-Activity navigation via explicit Intents for article detail, settings, and about screens.
- Fragment dialogs launched via `supportFragmentManager.show(...)` for add/edit operations.
- Result communication via `FragmentResultListener` and `setFragmentResult`, avoiding deprecated request codes.
- Drawer navigation selects sources and filters, then closes the drawer.

Examples:
- `MainActivity.openArticleDetail` starts `ArticleDetailActivity` and marks the article read.
- `ManageFeedsActivity` and `ManageCategoriesActivity` register listeners for dialog results and show contextual Toasts.

**Section sources**
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)
- [MainActivity.kt:580-627](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L627)
- [ManageFeedsActivity.kt:77-94](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L77-L94)
- [ManageCategoriesActivity.kt:65-81](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L65-L81)

### UI State Synchronization
- `MainActivity` mirrors ViewModel query state onto ChipGroup selections and sort button icons.
- Drawer selection updates both source and filter, ensuring consistent list filtering.
- `ArticleDetailActivity` observes the same repository row as the list, so marking an article read updates the list behind it without re-entering the screen.

**Section sources**
- [MainActivity.kt:445-480](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L480)
- [MainActivity.kt:520-524](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L520-L524)
- [ArticleDetailActivity.kt:184-204](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L184-L204)

### Material Design Implementation
- Uses Material components such as `Toolbar`, `Chip`, `ChipGroup`, `FloatingActionButton`, and `AlertDialog`.
- Applies edge-to-edge insets consistently across Activities.
- Uses color roles for WebView background and text to match app theme.

Accessibility:
- Explicit content descriptions for drawer rows, article rows, favorite buttons, and manage list items.
- Accessibility headings for article titles in the reader.
- Safe URL validation before opening links.

Responsive Layouts:
- Edge-to-edge support ensures proper padding around system bars.
- Dialog windows adjust around the IME for better input visibility.

**Section sources**
- [MainActivity.kt:71-75](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L75)
- [MainActivity.kt:264-295](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L264-L295)
- [ArticleAdapter.kt:58-84](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt#L58-L84)
- [ArticleDetailActivity.kt:332-379](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L332-L379)
- [AddFeedDialog.kt:86-96](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L86-L96)
- [EditFeedDialog.kt:84-100](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L84-L100)
- [AddCategoryDialog.kt:45-55](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L45-L55)
- [EditCategoryDialog.kt:55-71](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L55-L71)

## Dependency Analysis
The UI layer depends on:
- Data layer via `NewsRepository` for all reads and writes.
- WorkManager for background feed fetching and download scheduling.
- Glide for image loading.
- AndroidX lifecycle and coroutines for reactive flows and lifecycle-aware scopes.

```mermaid
graph LR
MainActivity --> ArticleListViewModel
MainActivity --> ArticleAdapter
MainActivity --> AddFeedDialog
MainActivity --> ManageFeedsActivity
MainActivity --> ManageCategoriesActivity
ArticleDetailActivity --> Repository
MainActivity --> Repository
ManageFeedsActivity --> Repository
ManageCategoriesActivity --> Repository
AddFeedDialog --> Repository
EditFeedDialog --> Repository
AddCategoryDialog --> DialogMutationViewModel
EditCategoryDialog --> DialogMutationViewModel
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)
- [EditFeedDialog.kt:32-82](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L82)
- [AddCategoryDialog.kt:21-43](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L43)
- [EditCategoryDialog.kt:25-53](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L53)
- [DialogMutationViewModel.kt:13-54](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L54)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ArticleDetailActivity.kt:49-81](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L49-L81)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)
- [ManageCategoriesActivity.kt:26-63](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt#L26-L63)
- [AddFeedDialog.kt:36-84](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L84)
- [EditFeedDialog.kt:32-82](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L82)
- [AddCategoryDialog.kt:21-43](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L43)
- [EditCategoryDialog.kt:25-53](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L53)
- [DialogMutationViewModel.kt:13-54](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L54)

## Performance Considerations
- **Efficient List Updates**: `ArticleAdapter` uses `ListAdapter` with `DiffUtil` to minimize UI churn.
- **Image Caching**: Glide loads thumbnails with cache-only mode when offline, preserving visual consistency without network calls.
- **Reactive Flows**: Repository flows are collected with `repeatOnLifecycle` to avoid leaks and unnecessary work.
- **State Sharing**: `ArticleListViewModel` centralizes query state and persists it, reducing redundant computations.
- **WebView Optimization**: `ArticleDetailActivity` avoids JavaScript, restricts file access, and sanitizes content to reduce overhead and risk.
- **Offline Handling**: Offline checks prevent unnecessary network requests and provide stable placeholders.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- **Dialog loses state after rotation**: Ensure pending operation IDs and selected categories are saved/restored; verify `onSaveInstanceState` and restoration paths.
- **Duplicate feed URL errors**: Validate URLs early and surface field-level errors; check `DuplicateFeedUrlException` handling.
- **WorkManager task lost**: Recover pruned tasks by checking repository by add request ID and WorkManager info; ensure observers are removed appropriately.
- **WebView crashes or blank content**: Verify safe URL validation, offline image placeholders, and content sanitization; confirm lifecycle cancellation before destroying WebView.
- **Sync status misleading**: Prefer failure messages over stale timestamps; ensure empty feed lists do not cause exceptions.

**Section sources**
- [AddFeedDialog.kt:241-305](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L241-L305)
- [EditFeedDialog.kt:286-306](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L286-L306)
- [ArticleDetailActivity.kt:117-170](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt#L117-L170)
- [MainActivity.kt:439-443](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L439-L443)

## Conclusion
NewsReader’s UI layer cleanly separates concerns: Activities orchestrate user interactions, ViewModels own query state and map repository flows to UI states, and adapters render lists efficiently. Dialog fragments encapsulate focused tasks and communicate results reliably. The implementation emphasizes accessibility, responsive layouts, Material Design components, and robust error handling. These patterns make the UI maintainable, testable, and resilient across device configurations and connectivity conditions.

[No sources needed since this section summarizes without analyzing specific files]